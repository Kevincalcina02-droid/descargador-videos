package com.kevin.descargador

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Servicio que procesa la cola de descargas, aunque la app esté cerrada. */
class DescargaService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val trabajadores = AtomicInteger(0)
    private var ultimaNotif = 0L

    companion object {
        private const val CANAL = "descargas"
        private const val ID_PROGRESO = 1
        private const val MAX_SIMULTANEAS = 2
        private val cancelados: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

        fun encolar(ctx: Context, info: InfoVideo, formato: String, calidad: String, etiqueta: String) {
            Historial.agregar(
                Descarga(
                    id = UUID.randomUUID().toString().take(12), url = info.url, titulo = info.titulo,
                    miniatura = info.miniatura, formato = formato, calidad = calidad, etiqueta = etiqueta, estado = "en_cola",
                )
            )
            iniciar(ctx)
        }

        fun reintentar(ctx: Context, d: Descarga) {
            Historial.actualizar(d.id) { it.copy(estado = "en_cola", error = null, progreso = 0f, detalle = "") }
            iniciar(ctx)
        }

        fun cancelar(ctx: Context, id: String) {
            val d = Historial.buscar(id) ?: return
            cancelados.add(id)
            if (d.estado == "en_cola") Historial.actualizar(id) { it.copy(estado = "cancelado") }
            else Motor.cancelar(id)
        }

        private fun iniciar(ctx: Context) {
            val i = Intent(ctx, DescargaService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun crearCanal(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CANAL, "Descargas", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        crearCanal(this)
        val n = notifProgreso("Preparando descarga…", null, 0f)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_PROGRESO, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ID_PROGRESO, n)
        }
        intent?.getStringExtra("cancelar")?.let { cancelar(this, it) }
        repeat(MAX_SIMULTANEAS) { arrancar() }
        return START_NOT_STICKY
    }

    /** Hasta 2 descargas a la vez. */
    private fun arrancar() {
        while (true) {
            val n = trabajadores.get()
            if (n >= MAX_SIMULTANEAS) return
            if (trabajadores.compareAndSet(n, n + 1)) break
        }
        scope.launch {
            val ok = App.motorListo.await()
            if (ok) {
                while (true) {
                    val d = Historial.tomarSiguiente() ?: break
                    ejecutar(d)
                }
            } else {
                Historial.lista.value.filter { it.estado == "en_cola" }.forEach { d ->
                    Historial.actualizar(d.id) { it.copy(estado = "error", error = "El motor no pudo iniciar.") }
                }
            }
            val quedan = trabajadores.decrementAndGet()
            if (Historial.siguiente() != null) arrancar()
            else if (quedan == 0) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun ejecutar(d: Descarga) {
        val velocidad = Regex("at\\s+([\\d.]+\\s*[KMG]?i?B/s)")
        try {
            val (uri, nombre, tamano) = Motor.descargar(this, d) { p, eta, linea ->
                val vel = velocidad.find(linea)?.groupValues?.get(1)?.replace("iB", "B") ?: ""
                val enProceso = p >= 100f || linea.contains("[Merger]") || linea.contains("[ExtractAudio]")
                val det = if (enProceso) (if (d.formato == "MP3") "Convirtiendo a MP3…" else "Uniendo audio y video…")
                else listOf("${p.toInt()}%", vel, if (eta > 0) tiempo(eta.toDouble()) else "").filter { it.isNotEmpty() }.joinToString(" · ")
                Historial.actualizarRapido(d.id) {
                    it.copy(estado = if (enProceso) "procesando" else "descargando", progreso = p.coerceIn(0f, 100f), detalle = det)
                }
                val ahora = System.currentTimeMillis()
                if (ahora - ultimaNotif > 700) {
                    ultimaNotif = ahora
                    val enCurso = Historial.lista.value.count { it.activa }
                    val titulo = if (enCurso > 1) "$enCurso descargas · ${d.titulo}" else d.titulo
                    mostrar(ID_PROGRESO, notifProgreso(titulo, d.id, p, det))
                }
            }
            if (cancelados.remove(d.id)) throw Exception("cancelada")
            Historial.actualizar(d.id) {
                it.copy(estado = "listo", progreso = 100f, uri = uri.toString(), nombre = nombre, tamano = tamano, detalle = "")
            }
            notifLista(d, uri, nombre)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val cancelada = cancelados.remove(d.id) || e.message == "cancelada"
            Historial.actualizar(d.id) {
                if (cancelada) it.copy(estado = "cancelado", detalle = "")
                else it.copy(estado = "error", error = e.message ?: "Error desconocido", detalle = "")
            }
        }
    }

    private fun notifProgreso(titulo: String, id: String?, p: Float, det: String = ""): android.app.Notification {
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(titulo)
            .setContentText(det.ifBlank { "Descargando…" })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(abrir)
            .setProgress(100, p.toInt(), p <= 0f || p >= 100f)
        if (id != null) {
            val cancelar = PendingIntent.getService(this, id.hashCode(),
                Intent(this, DescargaService::class.java).putExtra("cancelar", id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(0, "Cancelar", cancelar)
        }
        return b.build()
    }

    private fun notifLista(d: Descarga, uri: Uri, nombre: String) {
        val ver = Intent(Intent.ACTION_VIEW).setDataAndType(uri, Motor.mime(nombre))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, d.id.hashCode(), ver,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Descarga lista")
            .setContentText(d.titulo)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        mostrar(d.id.hashCode(), n)
    }

    private fun mostrar(id: Int, n: android.app.Notification) {
        try { NotificationManagerCompat.from(this).notify(id, n) } catch (_: SecurityException) {}
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
