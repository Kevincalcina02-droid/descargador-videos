package com.kevin.descargador

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Descarga(
    val id: String,
    val url: String,
    val titulo: String,
    val miniatura: String?,
    val formato: String,     // MP4 | MP3
    val calidad: String,     // "1080", "mp3-192"...
    val etiqueta: String,    // "1080p", "192 kbps"
    val estado: String,      // en_cola | descargando | procesando | listo | error | cancelado
    val progreso: Float = 0f,
    val detalle: String = "",
    val tamano: Long = 0,
    val uri: String? = null,
    val nombre: String? = null,
    val error: String? = null,
    val fecha: Long = System.currentTimeMillis(),
) {
    val activa get() = estado == "en_cola" || estado == "descargando" || estado == "procesando"
}

/** Historial de descargas, guardado en el teléfono. */
object Historial {
    private lateinit var archivo: File
    private val _lista = MutableStateFlow<List<Descarga>>(emptyList())
    val lista: StateFlow<List<Descarga>> = _lista

    fun cargar(ctx: Context) {
        archivo = File(ctx.filesDir, "historial.json")
        val l = mutableListOf<Descarga>()
        try {
            val a = JSONArray(archivo.readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                var d = Descarga(
                    id = o.getString("id"), url = o.optString("url"), titulo = o.optString("titulo"),
                    miniatura = o.optString("miniatura").ifBlank { null }, formato = o.optString("formato", "MP4"),
                    calidad = o.optString("calidad"), etiqueta = o.optString("etiqueta"), estado = o.optString("estado"),
                    tamano = o.optLong("tamano"), uri = o.optString("uri").ifBlank { null },
                    nombre = o.optString("nombre").ifBlank { null }, error = o.optString("error").ifBlank { null },
                    fecha = o.optLong("fecha"),
                )
                // si la app se cerró a la fuerza en medio de una descarga
                if (d.activa) d = d.copy(estado = "error", error = "Se interrumpió. Vuelve a intentarlo.")
                l.add(d)
            }
        } catch (_: Exception) {}
        _lista.value = l
    }

    @Synchronized
    private fun guardar(l: List<Descarga>) {
        _lista.value = l
        val a = JSONArray()
        l.take(200).forEach { d ->
            a.put(JSONObject().apply {
                put("id", d.id); put("url", d.url); put("titulo", d.titulo); put("miniatura", d.miniatura ?: "")
                put("formato", d.formato); put("calidad", d.calidad); put("etiqueta", d.etiqueta); put("estado", d.estado)
                put("tamano", d.tamano); put("uri", d.uri ?: ""); put("nombre", d.nombre ?: ""); put("error", d.error ?: "")
                put("fecha", d.fecha)
            })
        }
        try { archivo.writeText(a.toString()) } catch (_: Exception) {}
    }

    @Synchronized
    fun agregar(d: Descarga) = guardar(listOf(d) + _lista.value)

    @Synchronized
    fun actualizar(id: String, cambio: (Descarga) -> Descarga) =
        guardar(_lista.value.map { if (it.id == id) cambio(it) else it })

    /** Cambios frecuentes (progreso): solo en memoria, sin escribir el archivo cada vez. */
    @Synchronized
    fun actualizarRapido(id: String, cambio: (Descarga) -> Descarga) {
        _lista.value = _lista.value.map { if (it.id == id) cambio(it) else it }
    }

    @Synchronized
    fun eliminar(id: String) = guardar(_lista.value.filter { it.id != id })

    @Synchronized
    fun limpiar() = guardar(_lista.value.filter { it.activa })

    @Synchronized
    fun siguiente(): Descarga? = _lista.value.lastOrNull { it.estado == "en_cola" }

    /** Toma la descarga en espera más antigua y la marca como iniciada (seguro entre hilos). */
    @Synchronized
    fun tomarSiguiente(): Descarga? {
        val d = siguiente() ?: return null
        actualizar(d.id) { it.copy(estado = "descargando", progreso = 0f, detalle = "Conectando…") }
        return d
    }

    fun buscar(id: String) = _lista.value.firstOrNull { it.id == id }
}
