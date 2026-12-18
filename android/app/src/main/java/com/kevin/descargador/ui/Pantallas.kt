package com.kevin.descargador.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kevin.descargador.Ajustes
import com.kevin.descargador.App
import com.kevin.descargador.Compartido
import com.kevin.descargador.Descarga
import com.kevin.descargador.DescargaService
import com.kevin.descargador.Historial
import com.kevin.descargador.InfoVideo
import com.kevin.descargador.LocalColores
import com.kevin.descargador.Motor
import com.kevin.descargador.PALETAS
import com.kevin.descargador.Paleta
import com.kevin.descargador.extraerEnlace
import com.kevin.descargador.mb
import com.kevin.descargador.plataforma
import com.kevin.descargador.tiempo
import com.kevin.descargador.VistaPrevia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ======================= raíz con barra inferior =======================

@Composable
fun AppRaiz() {
    val c = LocalColores.current
    val pestana = Compartido.pestana
    val activas = Historial.lista.collectAsState().value.count { it.activa }
    Scaffold(
        containerColor = c.fondo,
        bottomBar = {
            NavigationBar(containerColor = c.tarjeta) {
                val colores = NavigationBarItemDefaults.colors(
                    selectedIconColor = c.texto, selectedTextColor = c.texto, indicatorColor = c.tarjeta2,
                    unselectedIconColor = c.sub, unselectedTextColor = c.sub,
                )
                listOf(
                    Triple("Descargar", Icons.Filled.Download, 0),
                    Triple(if (activas > 0) "Historial ($activas)" else "Historial", Icons.Filled.History, 1),
                    Triple("Colores", Icons.Filled.Palette, 2),
                ).forEach { (t, ic, i) ->
                    NavigationBarItem(
                        selected = pestana.intValue == i, onClick = { pestana.intValue = i },
                        icon = { Icon(ic, null) }, label = { Text(t) }, colors = colores,
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (pestana.intValue) {
                0 -> PantallaDescargar()
                1 -> PantallaHistorial()
                else -> PantallaAjustes()
            }
        }
    }
}

// ======================= Descargar =======================

@Composable
fun PantallaDescargar() {
    val c = LocalColores.current
    val ctx = LocalContext.current
    val portapapeles = LocalClipboardManager.current
    val estadoMotor by App.estadoMotor.collectAsState()
    var url by Compartido.url
    var info by remember { mutableStateOf<InfoVideo?>(null) }
    var buscando by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var modo by remember { mutableStateOf("MP4") }
    var elegida by remember { mutableStateOf<String?>(null) }
    var intento by remember { mutableIntStateOf(0) }
    var segundos by remember { mutableIntStateOf(0) }

    // 1) vista previa al instante  2) calidades con yt-dlp en segundo plano
    LaunchedEffect(url, intento) {
        val u = url.trim()
        if (!u.startsWith("http")) { info = null; error = null; buscando = false; return@LaunchedEffect }
        if (info?.url == u && info?.completa == true) return@LaunchedEffect
        // al escribir a mano se espera un poco; al pegar o compartir, no
        if (!Compartido.instantaneo) delay(700)
        Compartido.instantaneo = false
        error = null; elegida = null
        Motor.enCache(u)?.let { info = it; buscando = false; return@LaunchedEffect }
        info = VistaPrevia.basica(u)
        buscando = true
        coroutineScope {
            launch {
                val p = VistaPrevia.obtener(u)
                if (info?.completa != true && url.trim() == u) info = p
            }
            try {
                if (App.motorListo.await()) {
                    val completa = Motor.info(ctx, u)
                    if (url.trim() == u) info = completa
                } else error = App.estadoMotor.value
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            }
        }
        buscando = false
    }
    LaunchedEffect(buscando) {
        segundos = 0
        while (buscando) { delay(1000); segundos++ }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(30.dp)
            Spacer(Modifier.width(10.dp))
            Text("Descargador", color = c.texto, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            val plat = plataforma(url).ifBlank { info?.sitio ?: "" }
            if (plat.isNotBlank()) Chip(plat)
        }
        Spacer(Modifier.height(14.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = url, onValueChange = { url = it }, singleLine = true,
                placeholder = { Text("Pega el enlace de un video", color = c.sub) },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = c.texto, unfocusedTextColor = c.texto, focusedBorderColor = c.acento,
                    unfocusedBorderColor = c.borde, focusedContainerColor = c.tarjeta, unfocusedContainerColor = c.tarjeta,
                    cursorColor = c.acento,
                ),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)).background(c.tarjeta)
                    .border(1.dp, c.borde, RoundedCornerShape(12.dp))
                    .clickable {
                        val t = portapapeles.getText()?.text
                        Compartido.instantaneo = true
                        url = extraerEnlace(t) ?: t?.trim() ?: ""
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.ContentPaste, "Pegar", tint = c.sub) }
        }
        Spacer(Modifier.height(14.dp))

        val actual = info
        if (url.isBlank() || actual == null) {
            Tarjeta(Modifier.fillMaxWidth()) {
                Text("¿Cómo se usa?", color = c.texto, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "En YouTube, Instagram, X, TikTok o Facebook toca Compartir y elige Descargador.\n" +
                        "O copia el enlace del video y toca el botón de pegar.",
                    color = c.sub, fontSize = 14.sp, lineHeight = 20.sp,
                )
                if (estadoMotor != "listo") {
                    Spacer(Modifier.height(10.dp))
                    EstadoPequeno(estadoMotor, !estadoMotor.startsWith("No se pudo"))
                }
            }
        } else {
            TarjetaVideo(
                info = actual, modo = modo, cambiarModo = { modo = it; elegida = null }, elegida = elegida, elegir = { elegida = it },
                estado = when {
                    error != null -> null
                    estadoMotor != "listo" -> "Preparando el motor (solo la primera vez)…"
                    buscando && !actual.completa -> "Detectando calidades… ${segundos} s" +
                        if (segundos >= 8) "\nPuedes descargar ya: se elige la mejor calidad disponible." else ""
                    else -> null
                },
                error = error, reintentar = { intento++ },
            ) { calidad, etiqueta ->
                DescargaService.encolar(ctx, actual, modo, calidad, etiqueta)
                Toast.makeText(ctx, "Descargando $modo · $etiqueta", Toast.LENGTH_SHORT).show()
            }
        }

        val activas = Historial.lista.collectAsState().value.filter { it.activa }
        if (activas.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("EN CURSO", color = c.sub, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            activas.forEach { FilaDescarga(it); Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun EstadoPequeno(texto: String, girando: Boolean) {
    val c = LocalColores.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (girando) CircularProgressIndicator(Modifier.size(16.dp), color = c.principal, strokeWidth = 2.dp)
        if (girando) Spacer(Modifier.width(8.dp))
        Text(texto, color = c.sub, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

private data class Opcion(val calidad: String, val etiqueta: String, val sub: String, val marca: String?)

@Composable
private fun TarjetaVideo(
    info: InfoVideo, modo: String, cambiarModo: (String) -> Unit,
    elegida: String?, elegir: (String) -> Unit,
    estado: String?, error: String?, reintentar: () -> Unit,
    descargar: (String, String) -> Unit,
) {
    val c = LocalColores.current
    val opciones = if (modo == "MP4") {
        when {
            info.calidades.isNotEmpty() -> info.calidades.map {
                Opcion(it.alto.toString(), "${it.alto}p", if (it.tamano > 0) "~" + mb(it.tamano) else "", if (it.hd) "HD" else null)
            }
            !info.completa -> listOf(1080, 720, 480, 360, 240, 144).map { Opcion("$it", "${it}p", "", if (it >= 720) "HD" else null) }
            else -> listOf(Opcion("mejor", "Mejor", "calidad", null))
        }
    } else listOf(320, 192, 128).map { k ->
        Opcion("mp3-$k", "$k kbps", if (info.duracion > 0) "~" + mb((info.duracion * k * 125).toLong()) else "", if (k == 320) "HQ" else null)
    }
    val porDefecto = if (modo == "MP4") opciones.firstOrNull { (it.calidad.toIntOrNull() ?: 0) in 1..1080 } ?: opciones[0] else opciones[1]
    val sel = opciones.firstOrNull { it.calidad == elegida } ?: porDefecto

    Tarjeta(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ImagenRemota(info.miniatura, Modifier.width(128.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(info.titulo, color = c.texto, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                val sub = listOf(info.autor, tiempo(info.duracion)).filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, color = c.acento, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(14.dp))
        // pestañas MP4 / MP3
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.hondo).padding(4.dp)) {
            listOf("MP4" to "MP4 · Video", "MP3" to "MP3 · Audio").forEach { (m, t) ->
                val activa = modo == m
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                        .background(if (activa) c.tarjeta2 else Color.Transparent)
                        .then(if (activa) Modifier.border(1.dp, c.borde, RoundedCornerShape(9.dp)) else Modifier)
                        .clickable { cambiarModo(m) }.padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(t, color = if (activa) c.texto else c.sub, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
            }
        }
        if (estado != null) {
            Spacer(Modifier.height(10.dp))
            EstadoPequeno(estado, true)
        }
        Spacer(Modifier.height(12.dp))
        // cuadrícula de calidades (3 por fila)
        opciones.chunked(3).forEach { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fila.forEach { o ->
                    val es = o.calidad == sel.calidad
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(if (es) c.tarjeta2 else c.hondo)
                            .border(1.5.dp, if (es) c.principal else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable { elegir(o.calidad) }.padding(top = 18.dp, bottom = 10.dp),
                    ) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(o.etiqueta, color = c.texto, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                            Text(o.sub.ifBlank { " " }, color = c.sub, fontSize = 12.sp, maxLines = 1)
                        }
                        if (o.marca != null) Box(Modifier.align(Alignment.TopEnd).offset(x = (-4).dp, y = (-14).dp)) {
                            Insignia(o.marca, c.principal, c.sobrePrincipal, chica = true)
                        }
                    }
                }
                repeat(3 - fila.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (error != null) {
            Text(error, color = Color(0xFFF87171), fontSize = 13.sp)
            BotonTexto("Reintentar", reintentar)
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { descargar(sel.calidad, sel.etiqueta) },
            enabled = error == null,
            modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(13.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = c.principal, contentColor = c.sobrePrincipal,
                disabledContainerColor = c.hondo, disabledContentColor = c.sub,
            ),
        ) {
            Icon(Icons.Filled.Download, null)
            Spacer(Modifier.width(8.dp))
            Text("Descargar $modo · ${sel.etiqueta}", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1)
        }
    }
}

// ======================= Historial =======================

@Composable
fun PantallaHistorial() {
    val c = LocalColores.current
    val lista by Historial.lista.collectAsState()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Historial", color = c.texto, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (lista.any { !it.activa }) BotonTexto("Limpiar") { Historial.limpiar() }
        }
        if (lista.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Aún no hay descargas.\nLo que descargues aparecerá aquí.", color = c.sub, textAlign = TextAlign.Center)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(lista, key = { it.id }) { FilaDescarga(it) }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
fun FilaDescarga(d: Descarga) {
    val c = LocalColores.current
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.tarjeta)
            .border(1.dp, c.borde, RoundedCornerShape(14.dp))
            .clickable(enabled = d.estado == "listo") { abrir(ctx, d) }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ImagenRemota(d.miniatura, Modifier.width(72.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(8.dp)))
            Box(Modifier.align(Alignment.BottomStart).padding(3.dp)) {
                if (d.formato == "MP3") Insignia("MP3", c.acento, c.sobreAcento) else Insignia("MP4", c.principal, c.sobrePrincipal)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(d.titulo, color = c.texto, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            val (texto, color) = when (d.estado) {
                "listo" -> listOf("Listo", d.etiqueta, mb(d.tamano)).filter { it.isNotBlank() }.joinToString(" · ") to c.sub
                "error" -> ("Error · " + (d.error ?: "")) to Color(0xFFF87171)
                "cancelado" -> "Cancelado" to c.sub
                "en_cola" -> "En espera…" to c.sub
                else -> d.detalle.ifBlank { "Descargando…" } to c.sub
            }
            Text(texto, color = color, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (d.activa) {
                Spacer(Modifier.height(6.dp))
                if (d.estado == "procesando" || d.progreso <= 0f) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)), color = c.principal, trackColor = c.hondo)
                } else {
                    LinearProgressIndicator(
                        progress = { d.progreso / 100f },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = c.principal, trackColor = c.hondo,
                    )
                }
            }
        }
        when {
            d.activa -> BotonIcono(Icons.Filled.Close, "Cancelar") { DescargaService.cancelar(ctx, d.id) }
            d.estado == "listo" -> {
                BotonIcono(Icons.Filled.Share, "Compartir") { compartir(ctx, d) }
                BotonIcono(Icons.Filled.Delete, "Quitar del historial") { Historial.eliminar(d.id) }
            }
            else -> {
                BotonIcono(Icons.Filled.Refresh, "Reintentar") { DescargaService.reintentar(ctx, d) }
                BotonIcono(Icons.Filled.Delete, "Quitar del historial") { Historial.eliminar(d.id) }
            }
        }
    }
}

@Composable
private fun BotonIcono(icono: ImageVector, desc: String, onClick: () -> Unit) {
    val c = LocalColores.current
    IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) { Icon(icono, desc, tint = c.sub, modifier = Modifier.size(20.dp)) }
}

private fun abrir(ctx: Context, d: Descarga) {
    val u = d.uri ?: return
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(u), Motor.mime(d.nombre ?: ""))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(ctx, "No hay una app para abrir este archivo", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
        Toast.makeText(ctx, "El archivo ya no existe", Toast.LENGTH_SHORT).show()
    }
}

private fun compartir(ctx: Context, d: Descarga) {
    val u = d.uri ?: return
    val i = Intent(Intent.ACTION_SEND).setType(Motor.mime(d.nombre ?: "")).putExtra(Intent.EXTRA_STREAM, Uri.parse(u))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, "Compartir").addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION))
}

// ======================= Colores y ajustes =======================

@Composable
fun PantallaAjustes() {
    val c = LocalColores.current
    val ctx = LocalContext.current
    val alcance = rememberCoroutineScope()
    val actual by Ajustes.paleta
    var editando by remember { mutableStateOf<String?>(null) }
    var estadoAct by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (App.motorListo.await()) version = Motor.version(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Colores", color = c.texto, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Elige una paleta para la app y su ícono.", color = c.sub, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        PALETAS.chunked(2).forEach { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fila.forEach { p ->
                    val es = actual.id == p.id
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(c.tarjeta)
                            .border(1.5.dp, if (es) c.principal else c.borde, RoundedCornerShape(12.dp))
                            .clickable { Ajustes.elegir(ctx, p) }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Logo(34.dp, p)
                        Spacer(Modifier.width(10.dp))
                        Text(p.nombre, color = c.texto, fontSize = 14.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(6.dp))
        Tarjeta(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Personalizada", color = c.texto, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (actual.id == "propio") Insignia("EN USO", c.principal, c.sobrePrincipal)
            }
            Spacer(Modifier.height(6.dp))
            val propia = if (actual.id == "propio") actual else Ajustes.propiaGuardada()
            listOf("Fondo" to propia.fondo, "Tarjetas" to propia.tarjeta, "Detalles" to propia.acento, "Botón principal" to propia.principal)
                .forEach { (nombre, color) ->
                    Row(Modifier.fillMaxWidth().clickable { editando = nombre }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(nombre, color = c.texto, modifier = Modifier.weight(1f))
                        Box(Modifier.size(width = 46.dp, height = 28.dp).clip(RoundedCornerShape(8.dp)).background(color).border(1.dp, c.borde, RoundedCornerShape(8.dp)))
                    }
                }
        }

        Spacer(Modifier.height(10.dp))
        Tarjeta(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Cambiar el ícono con la paleta", color = c.texto)
                    Text("El ícono cambia cuando sales de la app. En algunos teléfonos hay que volver a ponerlo en la pantalla de inicio.",
                        color = c.sub, fontSize = 12.sp, lineHeight = 16.sp)
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = Ajustes.cambiarIcono.value, onCheckedChange = { Ajustes.ponerCambiarIcono(ctx, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = c.principal, checkedThumbColor = c.sobrePrincipal,
                        uncheckedTrackColor = c.hondo, uncheckedThumbColor = c.sub, uncheckedBorderColor = c.borde),
                )
            }
        }

        Spacer(Modifier.height(22.dp))
        Text("Motor de descargas", color = c.texto, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Tarjeta(Modifier.fillMaxWidth()) {
            Text("yt-dlp ${version.ifBlank { "…" }}", color = c.texto)
            Text("Se actualiza solo una vez al día. Si un sitio deja de funcionar, actualiza aquí.", color = c.sub, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    estadoAct = "Buscando actualización…"
                    alcance.launch { estadoAct = Motor.actualizar(ctx); version = Motor.version(ctx) }
                },
                colors = ButtonDefaults.buttonColors(containerColor = c.tarjeta2, contentColor = c.texto),
                border = BorderStroke(1.dp, c.borde), shape = RoundedCornerShape(10.dp),
            ) { Text("Buscar actualización") }
            if (estadoAct.isNotBlank()) { Spacer(Modifier.height(6.dp)); Text(estadoAct, color = c.sub, fontSize = 12.sp) }
        }
        val tiempos by Motor.tiempos.collectAsState()
        if (tiempos.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Tarjeta(Modifier.fillMaxWidth()) {
                Text("Tiempos recientes", color = c.texto, fontWeight = FontWeight.SemiBold)
                Text("Si algo va lento, envía una captura de esta lista.", color = c.sub, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                tiempos.forEach { Text(it, color = c.sub, fontSize = 12.sp, lineHeight = 16.sp) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Los archivos se guardan en Descargas/DescargadorVideos.\nDescarga solo videos propios o que tengas permiso de guardar.",
            color = c.sub, fontSize = 12.sp, lineHeight = 17.sp)
        Spacer(Modifier.height(20.dp))
    }

    editando?.let { campo ->
        val base = if (actual.id == "propio") actual else Ajustes.propiaGuardada()
        val inicial = when (campo) { "Fondo" -> base.fondo; "Tarjetas" -> base.tarjeta; "Detalles" -> base.acento; else -> base.principal }
        SelectorColor(campo, inicial, { editando = null }) { nuevo ->
            val p = when (campo) {
                "Fondo" -> base.copy(fondo = nuevo)
                "Tarjetas" -> base.copy(tarjeta = nuevo)
                "Detalles" -> base.copy(acento = nuevo)
                else -> base.copy(principal = nuevo)
            }
            Ajustes.elegir(ctx, p.copy(id = "propio", nombre = "Personalizada"))
            editando = null
        }
    }
}

/** Selector de color con tono, saturación y brillo. */
@Composable
private fun SelectorColor(titulo: String, inicial: Color, cerrar: () -> Unit, aceptar: (Color) -> Unit) {
    val c = LocalColores.current
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(inicial.toArgb(), it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    val color = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    val sliderColores = SliderDefaults.colors(thumbColor = c.principal, activeTrackColor = c.acento, inactiveTrackColor = c.hondo)
    AlertDialog(
        onDismissRequest = cerrar,
        containerColor = c.tarjeta,
        title = { Text(titulo, color = c.texto) },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp)).background(color).border(1.dp, c.borde, RoundedCornerShape(12.dp)))
                Spacer(Modifier.height(12.dp))
                Text("Tono", color = c.sub, fontSize = 12.sp)
                Slider(h, { h = it }, valueRange = 0f..360f, colors = sliderColores)
                Text("Intensidad", color = c.sub, fontSize = 12.sp)
                Slider(s, { s = it }, colors = sliderColores)
                Text("Brillo", color = c.sub, fontSize = 12.sp)
                Slider(v, { v = it }, colors = sliderColores)
                Text(String.format("#%06X", color.toArgb() and 0xFFFFFF), color = c.sub, fontSize = 12.sp)
            }
        },
        confirmButton = { BotonTexto("Aplicar") { aceptar(color) } },
        dismissButton = { BotonTexto("Cancelar", cerrar) },
    )
}
