"""
Descargador de videos (YouTube, Instagram, X/Twitter, TikTok, Facebook y +1000 sitios)
Servidor local con interfaz web compatible con cualquier navegador moderno.

Uso:
    python app.py            -> solo este computador  (http://localhost:8765)
    python app.py --red      -> también desde el celular en la misma Wi-Fi
"""
import os
import sys
import uuid
import socket
import shutil
import threading
import webbrowser
from pathlib import Path

from flask import Flask, jsonify, request, send_file, send_from_directory, abort
import yt_dlp

PUERTO = 8765
BASE = Path(__file__).resolve().parent
CARPETA = Path.home() / "Downloads" / "DescargadorVideos"
CARPETA.mkdir(parents=True, exist_ok=True)
TEMP = Path.home() / ".descargador-videos-temp"
shutil.rmtree(TEMP, ignore_errors=True)

# ---------- ffmpeg (para unir video+audio y convertir a MP3) ----------
def buscar_ffmpeg():
    exe = shutil.which("ffmpeg")
    if exe:
        return exe
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:
        return None

FFMPEG = buscar_ffmpeg()

# ---------- Deno (motor JavaScript que YouTube ahora exige) ----------
try:
    import deno
    _deno_bin = deno.find_deno_bin()
    os.environ["PATH"] = str(Path(_deno_bin).parent) + os.pathsep + os.environ.get("PATH", "")
except Exception:
    pass

app = Flask(__name__)
TRABAJOS = {}
ORDEN = []
LOCK = threading.Lock()

CALIDADES = {
    "mejor": "bv*+ba/b",
    "1080": "bv*[height<=1080]+ba/b[height<=1080]/b",
    "720":  "bv*[height<=720]+ba/b[height<=720]/b",
    "480":  "bv*[height<=480]+ba/b[height<=480]/b",
    "audio": "ba/b",
}


def opciones_base(cookies=None):
    o = {
        "quiet": True,
        "no_warnings": True,
        "noplaylist": True,
        "restrictfilenames": False,
        "windowsfilenames": True,
        "trim_file_name": 120,
    }
    if FFMPEG:
        o["ffmpeg_location"] = FFMPEG
    if cookies in ("firefox", "chrome", "edge", "brave", "opera", "safari", "chromium", "vivaldi"):
        o["cookiesfrombrowser"] = (cookies,)
    return o


def error_legible(e):
    t = str(e)
    if "Sign in" in t or "login" in t.lower() or "cookies" in t.lower():
        return ("El sitio pide iniciar sesión. Inicia sesión en ese sitio en Firefox "
                "y elige 'Firefox' en 'Usar sesión del navegador'.")
    if "Unsupported URL" in t:
        return "Ese enlace no es compatible o no contiene un video."
    if "Private" in t or "private" in t:
        return "El video es privado."
    return t.replace("ERROR: ", "")[:400]


@app.get("/")
def inicio():
    return send_from_directory(BASE, "index.html")


@app.post("/api/info")
def info():
    datos = request.get_json(silent=True) or {}
    url = (datos.get("url") or "").strip()
    if not url.startswith(("http://", "https://")):
        return jsonify(error="Pega un enlace válido (debe empezar con http)."), 400
    try:
        with yt_dlp.YoutubeDL(opciones_base(datos.get("cookies"))) as ydl:
            i = ydl.extract_info(url, download=False)
        if i.get("_type") == "playlist" and i.get("entries"):
            i = next(e for e in i["entries"] if e)
        alturas = sorted({f.get("height") for f in i.get("formats", []) if f.get("height")}, reverse=True)
        return jsonify(
            titulo=i.get("title") or "Video",
            miniatura=i.get("thumbnail"),
            duracion=i.get("duration"),
            autor=i.get("uploader") or i.get("channel") or "",
            sitio=i.get("extractor_key", ""),
            alturas=alturas[:8],
            maxAltura=alturas[0] if alturas else 0,
            calidades=[{"alto": h, "tamano": 0, "hd": h >= 720} for h in alturas if h >= 144][:8],
        )
    except Exception as e:
        return jsonify(error=error_legible(e)), 400


def ejecutar(tid, url, calidad, cookies):
    t = TRABAJOS[tid]

    def gancho(d):
        if d["status"] == "downloading":
            total = d.get("total_bytes") or d.get("total_bytes_estimate") or 0
            hecho = d.get("downloaded_bytes") or 0
            t.update(estado="descargando",
                     porcentaje=round(hecho * 100 / total, 1) if total else None,
                     velocidad=d.get("speed"), eta=d.get("eta"))
        elif d["status"] == "finished":
            t.update(estado="procesando", porcentaje=100)

    destino_dir = CARPETA
    if t.get("destino") == "navegador":
        destino_dir = TEMP / tid
        destino_dir.mkdir(parents=True, exist_ok=True)
    o = opciones_base(cookies)
    o.update(outtmpl=str(destino_dir / "%(title)s.%(ext)s"), progress_hooks=[gancho])

    if calidad == "audio" or calidad.startswith("mp3"):
        kbps = calidad.replace("mp3-", "") if calidad.startswith("mp3-") else "192"
        o["format"] = "ba/b"
        if FFMPEG:
            o["postprocessors"] = [{"key": "FFmpegExtractAudio",
                                    "preferredcodec": "mp3", "preferredquality": kbps}]
    elif FFMPEG:
        h = calidad if calidad.isdigit() else ""
        o["format"] = (f"bv*[height={h}][vcodec^=avc]+ba[acodec^=mp4a]/bv*[height={h}]+ba/"
                       f"bv*[height<={h}]+ba/b[height<={h}]/b") if h else "bv*[vcodec^=avc]+ba[acodec^=mp4a]/bv*+ba/b"
        o["merge_output_format"] = "mp4"
    else:
        o["format"] = "b[ext=mp4]/b"

    try:
        with yt_dlp.YoutubeDL(o) as ydl:
            i = ydl.extract_info(url, download=True)
            if i.get("_type") == "playlist" and i.get("entries"):
                i = next(e for e in i["entries"] if e)
            ruta = Path(i["requested_downloads"][0]["filepath"])
        t.update(estado="listo", archivo=str(ruta), nombre=ruta.name,
                 tamano=ruta.stat().st_size)
    except Exception as e:
        t.update(estado="error", error=error_legible(e))


@app.post("/api/descargar")
def descargar():
    datos = request.get_json(silent=True) or {}
    url = (datos.get("url") or "").strip()
    calidad = datos.get("calidad", "mejor")
    if not url.startswith(("http://", "https://")):
        return jsonify(error="Enlace no válido."), 400
    tid = uuid.uuid4().hex[:12]
    with LOCK:
        TRABAJOS[tid] = {"estado": "iniciando", "porcentaje": 0, "id": tid, "destino": datos.get("destino", ""),
                         "titulo": datos.get("titulo", ""), "url": url}
        ORDEN.append(tid)
    threading.Thread(target=ejecutar, args=(tid, url, calidad, datos.get("cookies")),
                     daemon=True).start()
    return jsonify(id=tid)


@app.get("/api/progreso/<tid>")
def progreso(tid):
    t = TRABAJOS.get(tid)
    if not t:
        return jsonify(error="No existe"), 404
    return jsonify({k: v for k, v in t.items() if k != "archivo"})


@app.get("/api/trabajos")
def lista_trabajos():
    ids = ORDEN[::-1][:15]
    return jsonify([{k: v for k, v in TRABAJOS[i].items() if k != "archivo"} for i in ids])


@app.post("/api/abrir-carpeta")
def abrir_carpeta():
    if request.remote_addr not in ("127.0.0.1", "::1"):
        abort(403)
    if sys.platform.startswith("win"):
        os.startfile(CARPETA)
    elif sys.platform == "darwin":
        os.system(f'open "{CARPETA}"')
    else:
        os.system(f'xdg-open "{CARPETA}"')
    return jsonify({})


@app.get("/api/archivo/<tid>")
def archivo(tid):
    t = TRABAJOS.get(tid)
    if not t or t.get("estado") != "listo":
        abort(404)
    return send_file(t["archivo"], as_attachment=True, download_name=t["nombre"])


@app.get("/api/estado")
def estado():
    return jsonify(ffmpeg=bool(FFMPEG), version=yt_dlp.version.__version__,
                   carpeta=str(CARPETA), local=request.remote_addr in ("127.0.0.1", "::1"),
                   preparacion={"listo": True, "paso": "Listo", "porcentaje": 100, "error": ""})


def ip_local():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


if __name__ == "__main__":
    en_red = "--red" in sys.argv
    host = "0.0.0.0" if en_red else "127.0.0.1"
    print("=" * 60)
    print(" DESCARGADOR DE VIDEOS  -  yt-dlp", yt_dlp.version.__version__)
    print(f" Abre en el navegador:  http://localhost:{PUERTO}")
    if en_red:
        print(f" Desde el celular (misma Wi-Fi):  http://{ip_local()}:{PUERTO}")
    print(f" Los archivos también quedan en: {CARPETA}")
    print(" ffmpeg:", "OK" if FFMPEG else "NO encontrado (calidad limitada)")
    print(" Para cerrar: cierra esta ventana o presiona Ctrl+C")
    print("=" * 60)
    if "--sin-navegador" not in sys.argv:
        threading.Timer(1.2, lambda: webbrowser.open(f"http://localhost:{PUERTO}")).start()
    app.run(host=host, port=PUERTO, threaded=True)
