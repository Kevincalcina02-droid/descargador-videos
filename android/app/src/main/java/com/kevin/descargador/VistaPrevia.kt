package com.kevin.descargador

import android.text.Html
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Vista previa instantánea (título, canal, miniatura) usando los servicios públicos
 * "oEmbed" de cada sitio. Tarda menos de un segundo, mientras yt-dlp busca las calidades.
 */
object VistaPrevia {
    private val cache = HashMap<String, InfoVideo>()

    fun idYoutube(url: String): String? =
        if (plataforma(url) != "YouTube") null
        else Regex("(?:[?&]v=|youtu\\.be/|shorts/|live/|embed/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)

    /** Lo que se puede saber sin internet: plataforma y, en YouTube, la miniatura. */
    fun basica(url: String): InfoVideo {
        val u = url.trim()
        val plat = plataforma(u)
        return InfoVideo(
            url = u,
            titulo = if (plat.isNotBlank()) "Video de $plat" else "Video",
            miniatura = idYoutube(u)?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" },
            duracion = 0.0, autor = "", sitio = plat, calidades = emptyList(), completa = false,
        )
    }

    suspend fun obtener(url: String): InfoVideo = withContext(Dispatchers.IO) {
        val u = url.trim()
        synchronized(cache) { cache[u] }?.let { return@withContext it }
        val base = basica(u)
        val e = URLEncoder.encode(u, "UTF-8")
        val servicio = when (base.sitio) {
            "YouTube" -> "https://www.youtube.com/oembed?format=json&url=$e"
            "TikTok" -> "https://www.tiktok.com/oembed?url=$e"
            "Vimeo" -> "https://vimeo.com/api/oembed.json?url=$e"
            "X" -> "https://publish.twitter.com/oembed?omit_script=1&url=$e"
            "SoundCloud" -> "https://soundcloud.com/oembed?format=json&url=$e"
            "Reddit" -> "https://www.reddit.com/oembed?url=$e"
            else -> null
        } ?: return@withContext base
        val inicio = System.currentTimeMillis()
        val r = try {
            val con = URL(servicio).openConnection() as HttpURLConnection
            con.connectTimeout = 4000
            con.readTimeout = 4000
            con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            if (con.responseCode != 200) base
            else {
                val j = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
                var titulo = j.optString("title")
                if (base.sitio == "X") {
                    // X no da título: se usa el texto del post
                    titulo = Html.fromHtml(j.optString("html"), Html.FROM_HTML_MODE_COMPACT).toString()
                        .lineSequence().firstOrNull { it.isNotBlank() }?.take(140) ?: ""
                }
                base.copy(
                    titulo = titulo.ifBlank { base.titulo },
                    autor = j.optString("author_name"),
                    miniatura = base.miniatura ?: j.optString("thumbnail_url").ifBlank { null },
                )
            }
        } catch (_: Exception) { base }
        Log.i("Descargador", "TIEMPO vista previa ${System.currentTimeMillis() - inicio} ms (${base.sitio})")
        synchronized(cache) { cache[u] = r }
        r
    }
}
