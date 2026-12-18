package com.kevin.descargador

import android.app.Application
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class App : Application() {

    companion object {
        /** true cuando yt-dlp y ffmpeg quedaron listos */
        val motorListo = CompletableDeferred<Boolean>()
        val estadoMotor = MutableStateFlow("Preparando el motor…")
        val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onCreate() {
        super.onCreate()
        Ajustes.cargar(this)
        Historial.cargar(this)
        alcance.launch {
            val inicio = System.currentTimeMillis()
            try {
                YoutubeDL.getInstance().init(this@App)
                FFmpeg.getInstance().init(this@App)
                estadoMotor.value = "listo"
                motorListo.complete(true)
                Log.i("Descargador", "TIEMPO motor listo ${System.currentTimeMillis() - inicio} ms")
                Motor.anotar("Motor listo en ${String.format("%.1f s", (System.currentTimeMillis() - inicio) / 1000.0)}")
            } catch (e: Exception) {
                estadoMotor.value = "No se pudo iniciar el motor: ${e.message}"
                motorListo.complete(false)
                return@launch
            }
            Motor.limpiarInfoVieja(this@App)
            // precalentar: la primera búsqueda no paga el arranque en frío de Python
            try {
                val t = System.currentTimeMillis()
                YoutubeDL.getInstance().execute(YoutubeDLRequest(emptyList<String>()).apply { addOption("--version") })
                Log.i("Descargador", "TIEMPO precalentado ${System.currentTimeMillis() - t} ms")
                Motor.anotar("Arranque de yt-dlp: ${String.format("%.1f s", (System.currentTimeMillis() - t) / 1000.0)}")
            } catch (_: Exception) {}
            // los sitios cambian seguido: actualizar yt-dlp una vez al día,
            // pero no al abrir (para no competir con la primera búsqueda) ni con descargas en curso
            if (System.currentTimeMillis() - Ajustes.ultimaActualizacion > 24L * 3600 * 1000) {
                delay(90_000)
                while (Historial.lista.value.any { it.activa }) delay(30_000)
                Log.i("Descargador", Motor.actualizar(this@App))
            }
        }
    }
}
