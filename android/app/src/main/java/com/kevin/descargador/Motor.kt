package com.kevin.descargador

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URI

data class Calidad(val alto: Int, val tamano: Long, val hd: Boolean)

data class InfoVideo(
    val url: String,
    val titulo: String,
    val miniatura: String?,
    val duracion: Double,
    val autor: String,
    val sitio: String,
    val calidades: List<Calidad>,
)

/** Envoltorio sobre yt-dlp (incluido en la app). */
object Motor {

    suspend fun info(url: String): InfoVideo = withContext(Dispatchers.IO) {
        val req = YoutubeDLRequest(url)
        req.addOption("--dump-single-json")
        req.addOption("--no-playlist")
        req.addOption("--no-warnings")
        val resp = try {
            YoutubeDL.getInstance().execute(req)
        } catch (e: Exception) {
            throw Exception(errorLegible(e.message))
        }
        var j = JSONObject(resp.out)
        val entradas = j.optJSONArray("entries")
        if (entradas != null && entradas.length() > 0) j = entradas.getJSONObject(0)
        InfoVideo(
            url = url,
            titulo = j.optString("title").ifBlank { "Video" },
            miniatura = j.optString("thumbnail").ifBlank { null },
            duracion = j.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it },
            autor = j.optString("uploader").ifBlank { j.optString("channel") },
            sitio = j.optString("extractor_key"),
            calidades = calidadesDe(j),
        )
    }

    /** Para cada altura estima el peso final (video elegido + mejor audio). */
    private fun calidadesDe(j: JSONObject): List<Calidad> {
        val fs = j.optJSONArray("formats") ?: return emptyList()
        val dur = j.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it }
        var audioAac = 0.0
        var audioOtro = 0.0
        data class Cand(val avc: Boolean, val peso: Double, val conAudio: Boolean)
        val porAlto = HashMap<Int, Cand>()
        for (i in 0 until fs.length()) {
            val f = fs.optJSONObject(i) ?: continue
            val vc = f.optString("vcodec", "")
            val ac = f.optString("acodec", "")
            val h = f.optInt("height", 0)
            var peso = f.optDouble("filesize", 0.0)
            if (peso.isNaN() || peso <= 0) peso = f.optDouble("filesize_approx", 0.0)
            if (peso.isNaN() || peso <= 0) peso = f.optDouble("tbr", 0.0).let { if (it.isNaN()) 0.0 else it } * 125 * dur
            if ((vc == "none" || h == 0) && ac.isNotEmpty() && ac != "none") {
                if (ac.startsWith("mp4a") && peso > audioAac) audioAac = peso
                if (peso > audioOtro) audioOtro = peso
                continue
            }
            if (h < 144 || vc == "none") continue
            val c = Cand(vc.startsWith("avc"), peso, ac.isNotEmpty() && ac != "none")
            val prev = porAlto[h]
            if (prev == null || (c.avc && !prev.avc) || (c.avc == prev.avc && c.peso > prev.peso)) porAlto[h] = c
        }
        return porAlto.keys.sortedDescending().take(9).map { h ->
            val c = porAlto.getValue(h)
            var p = c.peso
            if (!c.conAudio && p > 0) p += if (c.avc && audioAac > 0) audioAac else audioOtro
            Calidad(h, p.toLong(), h >= 720)
        }
    }

    /**
     * Descarga a una carpeta temporal y luego copia el archivo a Descargas/DescargadorVideos.
     * Devuelve (uri, nombre, tamaño).
     */
    suspend fun descargar(
        ctx: Context,
        d: Descarga,
        progreso: (Float, Long, String) -> Unit,
    ): Triple<Uri, String, Long> = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "descargas/${d.id}")
        dir.deleteRecursively()
        dir.mkdirs()
        val req = YoutubeDLRequest(d.url)
        req.addOption("--no-playlist")
        req.addOption("--no-mtime")
        req.addOption("--windows-filenames")
        req.addOption("-o", dir.absolutePath + "/%(title).120B.%(ext)s")
        if (d.formato == "MP3") {
            val kbps = d.calidad.removePrefix("mp3-").ifBlank { "192" }
            req.addOption("-f", "ba/b")
            req.addOption("-x")
            req.addOption("--audio-format", "mp3")
            req.addOption("--audio-quality", "${kbps}K")
        } else {
            val h = d.calidad.toIntOrNull()
            val f = if (h != null) {
                "bv*[height=$h][vcodec^=avc]+ba[acodec^=mp4a]/bv*[height=$h]+ba/" +
                    "bv*[height<=$h]+ba/b[height<=$h]/b"
            } else "bv*[vcodec^=avc]+ba[acodec^=mp4a]/bv*+ba/b"
            req.addOption("-f", f)
            req.addOption("--merge-output-format", "mp4")
        }
        try {
            YoutubeDL.getInstance().execute(req, d.id) { p, eta, linea -> progreso(p, eta, linea) }
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw Exception(errorLegible(e.message))
        }
        val archivo = dir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.contains(".temp.") }
            ?.maxByOrNull { it.length() }
            ?: throw Exception("No se encontró el archivo descargado.")
        val uri = guardarEnDescargas(ctx, archivo)
        val res = Triple(uri, archivo.name, archivo.length())
        dir.deleteRecursively()
        res
    }

    fun cancelar(id: String) {
        try { YoutubeDL.getInstance().destroyProcessById(id) } catch (_: Exception) {}
    }

    fun mime(nombre: String): String {
        val ext = nombre.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    private fun guardarEnDescargas(ctx: Context, archivo: File): Uri {
        val r = ctx.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, archivo.name)
            put(MediaStore.Downloads.MIME_TYPE, mime(archivo.name))
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DescargadorVideos")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
            ?: throw Exception("No se pudo guardar en Descargas.")
        r.openOutputStream(uri)?.use { out -> archivo.inputStream().use { it.copyTo(out) } }
            ?: throw Exception("No se pudo escribir el archivo.")
        v.clear()
        v.put(MediaStore.Downloads.IS_PENDING, 0)
        r.update(uri, v, null, null)
        return uri
    }

    fun version(ctx: Context): String = try {
        YoutubeDL.getInstance().version(ctx) ?: "?"
    } catch (_: Exception) { "?" }

    /** Actualiza yt-dlp a la última versión estable. Devuelve un texto para mostrar. */
    suspend fun actualizar(ctx: Context): String = withContext(Dispatchers.IO) {
        try {
            val r = YoutubeDL.getInstance().updateYoutubeDL(ctx, YoutubeDL.UpdateChannel.STABLE)
            Ajustes.ultimaActualizacion = System.currentTimeMillis()
            if (r == YoutubeDL.UpdateStatus.DONE) "Actualizado a ${version(ctx)}" else "Ya tienes la última versión (${version(ctx)})"
        } catch (e: Exception) {
            "No se pudo actualizar: ${e.message?.take(120)}"
        }
    }

    fun errorLegible(m: String?): String {
        val s = (m ?: "").lines().lastOrNull { it.contains("ERROR") } ?: (m ?: "")
        val b = s.lowercase()
        return when {
            "sign in" in b || "login" in b || "cookies" in b -> "El sitio pide iniciar sesión para este video."
            "unsupported url" in b -> "Ese enlace no es compatible o no contiene un video."
            "private" in b -> "El video es privado."
            "unable to download" in b || "network" in b || "timed out" in b -> "Sin conexión o el sitio no respondió. Revisa tu internet."
            s.isBlank() -> "Error desconocido."
            else -> s.removePrefix("ERROR: ").take(300)
        }
    }
}

private val PLATAFORMAS = listOf(
    Regex("(^|\\.)(youtube\\.com|youtu\\.be)$") to "YouTube",
    Regex("(^|\\.)instagram\\.com$") to "Instagram",
    Regex("(^|\\.)(x\\.com|twitter\\.com)$") to "X",
    Regex("(^|\\.)tiktok\\.com$") to "TikTok",
    Regex("(^|\\.)(facebook\\.com|fb\\.watch)$") to "Facebook",
    Regex("(^|\\.)twitch\\.tv$") to "Twitch",
    Regex("(^|\\.)kick\\.com$") to "Kick",
    Regex("(^|\\.)vimeo\\.com$") to "Vimeo",
    Regex("(^|\\.)reddit\\.com$") to "Reddit",
    Regex("(^|\\.)soundcloud\\.com$") to "SoundCloud",
    Regex("(^|\\.)threads\\.net$") to "Threads",
    Regex("(^|\\.)pinterest\\.[a-z.]+$") to "Pinterest",
)

fun plataforma(url: String): String = try {
    val h = URI(url.trim()).host?.removePrefix("www.")?.removePrefix("m.") ?: ""
    PLATAFORMAS.firstOrNull { it.first.containsMatchIn(h) }?.second ?: ""
} catch (_: Exception) { "" }

/** Saca el primer enlace http(s) de un texto compartido. */
fun extraerEnlace(texto: String?): String? =
    texto?.let { Regex("https?://\\S+").find(it)?.value?.trimEnd('.', ',', ')', '"') }

fun mb(b: Long): String = when {
    b <= 0 -> ""
    b >= 1L shl 30 -> String.format("%.2f GB", b / 1073741824.0)
    else -> String.format("%.1f MB", b / 1048576.0)
}

fun tiempo(s: Double): String {
    if (s <= 0) return ""
    val t = s.toLong()
    val h = t / 3600
    val m = (t % 3600) / 60
    val x = t % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, x) else String.format("%d:%02d", m, x)
}
