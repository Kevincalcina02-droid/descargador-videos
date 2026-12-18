package com.kevin.descargador.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kevin.descargador.LocalColores
import com.kevin.descargador.Paleta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

private val cacheImagenes = HashMap<String, ImageBitmap>()

/** Miniatura cargada desde internet (sin librerías extra). */
@Composable
fun ImagenRemota(url: String?, modifier: Modifier = Modifier) {
    val c = LocalColores.current
    val bmp by produceState<ImageBitmap?>(initialValue = url?.let { cacheImagenes[it] }, url) {
        if (url == null || value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                val con = URL(url).openConnection()
                con.setRequestProperty("User-Agent", "Mozilla/5.0")
                con.connectTimeout = 10000
                val opciones = BitmapFactory.Options().apply { inSampleSize = 2 }
                con.getInputStream().use { BitmapFactory.decodeStream(it, null, opciones) }
                    ?.asImageBitmap()?.also { cacheImagenes[url] = it }
            } catch (_: Exception) { null }
        }
    }
    Box(modifier.background(c.hondo)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Logo de la app dibujado con los colores de la paleta (igual que el ícono). */
@Composable
fun Logo(tam: Dp = 30.dp, paleta: Paleta? = null) {
    val c = LocalColores.current
    val claro: Boolean
    val fondo: Color
    val flecha: Color
    if (paleta != null) {
        val lum = paleta.fondo.red * 0.3f + paleta.fondo.green * 0.59f + paleta.fondo.blue * 0.11f
        claro = lum > 0.6f
        fondo = if (claro) paleta.acento else lerp(paleta.tarjeta, paleta.acento, 0.18f)
        flecha = if (claro) Color.White else paleta.principal
    } else {
        claro = c.claro
        fondo = if (claro) c.acento else lerp(c.tarjeta, c.acento, 0.18f)
        flecha = if (claro) Color.White else c.principal
    }
    Canvas(Modifier.size(tam)) {
        val n = size.width
        drawRoundRect(fondo, cornerRadius = CornerRadius(n * 0.24f))
        val cx = n / 2
        val w = n * 0.15f
        drawRect(flecha, Offset(cx - w / 2, n * 0.16f), Size(w, n * 0.34f))
        drawPath(Path().apply {
            moveTo(cx - n * 0.27f, n * 0.43f); lineTo(cx + n * 0.27f, n * 0.43f); lineTo(cx, n * 0.72f); close()
        }, flecha)
        drawRect(flecha, Offset(n * 0.2f, n * 0.78f), Size(n * 0.6f, n * 0.09f))
    }
}

@Composable
fun Tarjeta(modifier: Modifier = Modifier, contenido: @Composable () -> Unit) {
    val c = LocalColores.current
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(c.tarjeta)
            .border(1.dp, c.borde, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) { contenido() }
}

@Composable
fun Insignia(texto: String, fondo: Color, color: Color, chica: Boolean = false) {
    Box(
        Modifier.clip(RoundedCornerShape(5.dp)).background(fondo)
            .padding(horizontal = if (chica) 5.dp else 7.dp, vertical = if (chica) 1.dp else 3.dp),
        contentAlignment = Alignment.Center,
    ) { Text(texto, color = color, fontSize = if (chica) 9.sp else 11.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 11.sp) }
}

@Composable
fun Chip(texto: String) {
    val c = LocalColores.current
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(c.chip).border(1.dp, c.borde, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) { Text(texto, color = c.texto, fontSize = 12.sp) }
}

@Composable
fun BotonTexto(texto: String, onClick: () -> Unit) {
    val c = LocalColores.current
    Text(texto, color = c.acento, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(8.dp))
}
