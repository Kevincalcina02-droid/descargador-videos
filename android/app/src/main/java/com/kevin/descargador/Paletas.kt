package com.kevin.descargador

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb

/** Paletas de colores: las mismas que usa la extensión del navegador. */
data class Paleta(
    val id: String,
    val nombre: String,
    val fondo: Color,
    val tarjeta: Color,
    val acento: Color,
    val principal: Color,
)

val PALETAS = listOf(
    Paleta("gx", "Morado GX", Color(0xFF1C1838), Color(0xFF27224D), Color(0xFF8B7CF6), Color(0xFFF5A524)),
    Paleta("gamer", "Rojo gamer", Color(0xFF150C10), Color(0xFF25141B), Color(0xFFFF4D6D), Color(0xFFFA1E4E)),
    Paleta("oceano", "Océano", Color(0xFF0B1622), Color(0xFF13263A), Color(0xFF38BDF8), Color(0xFF22D3EE)),
    Paleta("bosque", "Bosque", Color(0xFF0E1912), Color(0xFF17291E), Color(0xFF4ADE80), Color(0xFF22C55E)),
    Paleta("atardecer", "Atardecer", Color(0xFF1D1210), Color(0xFF2D1C18), Color(0xFFFB923C), Color(0xFFF97316)),
    Paleta("rosa", "Rosa", Color(0xFF1D1020), Color(0xFF2C1832), Color(0xFFF472B6), Color(0xFFEC4899)),
    Paleta("noche", "Negro", Color(0xFF0A0A0B), Color(0xFF18181B), Color(0xFFA1A1AA), Color(0xFFFAFAFA)),
    Paleta("claro", "Claro", Color(0xFFF4F3FA), Color(0xFFFFFFFF), Color(0xFF6D5DFC), Color(0xFFF59E0B)),
)

/** Todos los tonos de la interfaz, calculados a partir de los 4 colores base. */
data class Colores(
    val fondo: Color, val tarjeta: Color, val tarjeta2: Color, val hondo: Color, val borde: Color,
    val texto: Color, val sub: Color, val acento: Color, val principal: Color,
    val sobrePrincipal: Color, val sobreAcento: Color, val chip: Color, val claro: Boolean,
)

fun derivar(p: Paleta): Colores {
    val claro = p.fondo.luminance() > 0.5f
    val texto = if (claro) Color(0xFF1C1838) else Color(0xFFF1EFFF)
    return Colores(
        fondo = p.fondo,
        tarjeta = p.tarjeta,
        tarjeta2 = lerp(p.tarjeta, p.acento, 0.14f),
        hondo = lerp(p.fondo, if (claro) Color.White else Color.Black, 0.25f),
        borde = lerp(p.tarjeta, p.acento, 0.28f),
        texto = texto,
        sub = lerp(texto, p.fondo, 0.38f),
        acento = p.acento,
        principal = p.principal,
        sobrePrincipal = if (p.principal.luminance() > 0.35f) Color(0xFF16131F) else Color.White,
        sobreAcento = if (p.acento.luminance() > 0.4f) Color(0xFF16131F) else Color.White,
        chip = lerp(p.tarjeta, p.acento, 0.3f),
        claro = claro,
    )
}

val LocalColores = staticCompositionLocalOf { derivar(PALETAS[0]) }

/** Preferencias guardadas: paleta elegida, colores propios e ícono. */
object Ajustes {
    private lateinit var prefs: SharedPreferences
    val paleta = mutableStateOf(PALETAS[0])
    val cambiarIcono = mutableStateOf(true)

    fun cargar(ctx: Context) {
        prefs = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
        cambiarIcono.value = prefs.getBoolean("cambiarIcono", true)
        val id = prefs.getString("tema", "gx")
        paleta.value = if (id == "propio") propiaGuardada() else PALETAS.firstOrNull { it.id == id } ?: PALETAS[0]
    }

    fun propiaGuardada(): Paleta {
        val base = PALETAS[0]
        fun c(k: String, d: Color) = Color(prefs.getInt(k, d.toArgb()))
        return Paleta("propio", "Personalizada", c("pFondo", base.fondo), c("pTarjeta", base.tarjeta),
            c("pAcento", base.acento), c("pPrincipal", base.principal))
    }

    fun elegir(ctx: Context, p: Paleta) {
        paleta.value = p
        val e = prefs.edit().putString("tema", p.id)
        if (p.id == "propio") {
            e.putInt("pFondo", p.fondo.toArgb()).putInt("pTarjeta", p.tarjeta.toArgb())
                .putInt("pAcento", p.acento.toArgb()).putInt("pPrincipal", p.principal.toArgb())
        }
        e.apply()
        // el ícono NO se cambia ahora: Android cierra la app si se desactiva el acceso con que se abrió.
        // Se aplica al salir de la app (ver MainActivity).
        Iconos.pendiente = true
        Log.i("Descargador", "paleta elegida: ${p.id}")
    }

    fun ponerCambiarIcono(ctx: Context, si: Boolean) {
        cambiarIcono.value = si
        prefs.edit().putBoolean("cambiarIcono", si).apply()
        Iconos.pendiente = true
    }

    var ultimaActualizacion: Long
        get() = prefs.getLong("ultimaActualizacion", 0)
        set(v) = prefs.edit().putLong("ultimaActualizacion", v).apply()
}

/** Cambia el ícono de la app activando el acceso (activity-alias) de la paleta. */
object Iconos {
    @Volatile
    var pendiente = false

    /** Se llama al salir de la app (Inicio, Recientes o atrás). */
    fun aplicarPendiente(ctx: Context) {
        if (!pendiente) return
        pendiente = false
        try {
            aplicar(ctx, if (Ajustes.cambiarIcono.value) Ajustes.paleta.value else PALETAS[0])
        } catch (e: Exception) {
            Log.e("Descargador", "no se pudo cambiar el ícono", e)
        }
    }

    private fun aplicar(ctx: Context, p: Paleta) {
        val destino = if (PALETAS.any { it.id == p.id }) p.id else masParecida(p).id
        val pm = ctx.packageManager
        fun comp(id: String) = ComponentName(ctx.packageName, "com.kevin.descargador.Icono_$id")
        fun activo(id: String): Boolean {
            val st = pm.getComponentEnabledSetting(comp(id))
            return st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && id == PALETAS[0].id)
        }
        val cambios = PALETAS.filter { activo(it.id) != (it.id == destino) }
        if (cambios.isEmpty()) return // ya está el ícono correcto: no tocar nada
        // primero se activa el nuevo, para que la app nunca quede sin ícono
        pm.setComponentEnabledSetting(comp(destino), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        PALETAS.filter { it.id != destino && activo(it.id) }.forEach {
            pm.setComponentEnabledSetting(comp(it.id), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        Log.i("Descargador", "ícono cambiado a $destino")
    }

    private fun masParecida(p: Paleta): Paleta {
        fun d(a: Color, b: Color) = (a.red - b.red).let { it * it } + (a.green - b.green).let { it * it } + (a.blue - b.blue).let { it * it }
        return PALETAS.minBy { d(it.fondo, p.fondo) + 2 * d(it.principal, p.principal) + d(it.acento, p.acento) }
    }
}
