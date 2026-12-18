# Descargador de videos

Descarga videos y audio de YouTube, Instagram, X, TikTok, Facebook, Twitch, Kick y más de 1000 sitios, usando [yt-dlp](https://github.com/yt-dlp/yt-dlp).

| Carpeta | Qué es |
|---|---|
| `android/` | App para celular Android (Kotlin + Jetpack Compose). GitHub la compila sola. |
| `extension/` | Extensión para Opera GX, Chrome, Edge y Brave. |
| `motor/go/` | Motor para Windows que usa la extensión (se enciende solo). |
| `motor/python/` | Motor alternativo en Python. |

## App Android

1. Entra a **Releases** (a la derecha) desde el celular y descarga el `.apk` más reciente.
2. Ábrelo e instálalo. Si Android pregunta, permite *Instalar apps desconocidas*.
3. En YouTube, Instagram, X o TikTok toca **Compartir → Descargador**, o pega el enlace en la app.

Incluye: MP4 en varias calidades con peso estimado, MP3 (320/192/128 kbps), descargas en segundo plano,
historial, paletas de colores (también cambian el ícono) y actualización automática de yt-dlp.
Los archivos quedan en `Descargas/DescargadorVideos`.

> No se puede publicar en Google Play: Google no permite apps que descarguen de YouTube.

Descarga solo videos propios o que tengas permiso de guardar.
