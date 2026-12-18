package com.kevin.descargador

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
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
            try {
                YoutubeDL.getInstance().init(this@App)
                FFmpeg.getInstance().init(this@App)
                estadoMotor.value = "listo"
                motorListo.complete(true)
            } catch (e: Exception) {
                estadoMotor.value = "No se pudo iniciar el motor: ${e.message}"
                motorListo.complete(false)
                return@launch
            }
            // los sitios cambian seguido: actualizar yt-dlp una vez al día
            if (System.currentTimeMillis() - Ajustes.ultimaActualizacion > 24L * 3600 * 1000) {
                Motor.actualizar(this@App)
            }
        }
    }
}
