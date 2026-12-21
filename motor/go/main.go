// Descargador de videos: un .exe que se instala solo, sirve una interfaz web
// local y usa yt-dlp (YouTube, Instagram, X, TikTok, Facebook y +1000 sitios).
package main

import (
	"archive/zip"
	"bufio"
	"bytes"
	_ "embed"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"hash/fnv"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"runtime/debug"
	"strconv"
	"strings"
	"sync"
	"time"
)

//go:embed index.html
var indexHTML []byte

const (
	puerto    = 8765
	puertoRed = 8766
	nombreApp = "Descargador de videos"
)

var (
	dirApp, dirBin, carpeta string
	esWin                   = runtime.GOOS == "windows"
	recienInstalado         bool
)

// ---------------- estado de la preparación inicial ----------------

type Preparacion struct {
	sync.Mutex
	Listo      bool    `json:"listo"`
	Paso       string  `json:"paso"`
	Porcentaje float64 `json:"porcentaje"`
	Error      string  `json:"error"`
}

var prep = &Preparacion{Paso: "Iniciando…"}

func (p *Preparacion) set(paso string, pct float64) {
	p.Lock()
	p.Paso, p.Porcentaje = paso, pct
	p.Unlock()
}

func exe(n string) string {
	if esWin {
		return n + ".exe"
	}
	return n
}

func rutaDeno() string { return filepath.Join(dirBin, exe("deno")) }

func rutaFfmpeg() string {
	propio := filepath.Join(dirBin, exe("ffmpeg"))
	if existe(propio) {
		return propio
	}
	if p, err := exec.LookPath("ffmpeg"); err == nil {
		return p
	}
	return ""
}

func existe(p string) bool { _, err := os.Stat(p); return err == nil }

// descarga un archivo mostrando avance en la pantalla de preparación
func bajar(url, destino, paso string) error {
	cli := &http.Client{Timeout: 30 * time.Minute}
	r, err := cli.Get(url)
	if err != nil {
		return err
	}
	defer r.Body.Close()
	if r.StatusCode != 200 {
		return fmt.Errorf("HTTP %d al bajar %s", r.StatusCode, url)
	}
	tmp := destino + ".parcial"
	f, err := os.Create(tmp)
	if err != nil {
		return err
	}
	total := r.ContentLength
	var hecho int64
	buf := make([]byte, 256*1024)
	for {
		n, e := r.Body.Read(buf)
		if n > 0 {
			if _, we := f.Write(buf[:n]); we != nil {
				f.Close()
				return we
			}
			hecho += int64(n)
			if total > 0 {
				prep.set(fmt.Sprintf("%s (%.0f de %.0f MB)", paso, float64(hecho)/1e6, float64(total)/1e6),
					float64(hecho)*100/float64(total))
			}
		}
		if e == io.EOF {
			break
		}
		if e != nil {
			f.Close()
			return e
		}
	}
	f.Close()
	return os.Rename(tmp, destino)
}

// extrae de un zip el primer archivo cuyo nombre cumple la condición
func extraer(zipRuta string, cond func(string) bool, destino string) error {
	z, err := zip.OpenReader(zipRuta)
	if err != nil {
		return err
	}
	defer z.Close()
	for _, f := range z.File {
		if cond(f.Name) {
			rc, err := f.Open()
			if err != nil {
				return err
			}
			out, err := os.OpenFile(destino, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0755)
			if err != nil {
				rc.Close()
				return err
			}
			_, err = io.Copy(out, rc)
			rc.Close()
			out.Close()
			return err
		}
	}
	return errors.New("no se encontró el archivo dentro del zip")
}

func urlFfmpegWindows() (string, error) {
	r, err := http.Get("https://pypi.org/pypi/imageio-ffmpeg/json")
	if err != nil {
		return "", err
	}
	defer r.Body.Close()
	var d struct {
		URLs []struct{ Filename, URL string } `json:"urls"`
	}
	if err := json.NewDecoder(r.Body).Decode(&d); err != nil {
		return "", err
	}
	for _, u := range d.URLs {
		if strings.Contains(u.Filename, "win_amd64") {
			return u.URL, nil
		}
	}
	return "", errors.New("no se encontró ffmpeg para Windows")
}

func preparar() {
	err := func() error {
		os.MkdirAll(dirBin, 0755)
		// 1) yt-dlp (versión descomprimida: arranca más rápido en cada búsqueda)
		if err := instalarYtdlpSiFalta(); err != nil {
			return fmt.Errorf("yt-dlp: %w", err)
		}
		// 2) Deno (YouTube lo exige)
		if !existe(rutaDeno()) {
			n := "deno-x86_64-unknown-linux-gnu.zip"
			switch runtime.GOOS {
			case "windows":
				n = "deno-x86_64-pc-windows-msvc.zip"
			case "darwin":
				n = "deno-aarch64-apple-darwin.zip"
			}
			z := filepath.Join(dirBin, "deno.zip")
			if err := bajar("https://github.com/denoland/deno/releases/latest/download/"+n, z, "Bajando Deno (necesario para YouTube)"); err != nil {
				return fmt.Errorf("deno: %w", err)
			}
			if err := extraer(z, func(s string) bool { return s == exe("deno") }, rutaDeno()); err != nil {
				return fmt.Errorf("deno: %w", err)
			}
			os.Remove(z)
		}
		// 3) ffmpeg (unir audio+video y convertir a MP3)
		if rutaFfmpeg() == "" {
			if !esWin {
				return errors.New("instala ffmpeg con el gestor de paquetes de tu sistema")
			}
			// primero el ffmpeg liviano (pocos MB); si no se puede, el completo
			if err := bajarFfmpegLiviano(filepath.Join(dirBin, "ffmpeg.exe"), "Bajando ffmpeg"); err == nil {
				return nil
			} else {
				log.Printf("ffmpeg liviano no disponible, se usa el completo: %v", err)
			}
			u, err := urlFfmpegWindows()
			if err != nil {
				return fmt.Errorf("ffmpeg: %w", err)
			}
			z := filepath.Join(dirBin, "ffmpeg.zip")
			if err := bajar(u, z, "Bajando ffmpeg"); err != nil {
				return fmt.Errorf("ffmpeg: %w", err)
			}
			cond := func(s string) bool {
				b := filepath.Base(s)
				return strings.Contains(s, "binaries/") && strings.HasPrefix(b, "ffmpeg") && strings.HasSuffix(b, ".exe")
			}
			if err := extraer(z, cond, filepath.Join(dirBin, "ffmpeg.exe")); err != nil {
				return fmt.Errorf("ffmpeg: %w", err)
			}
			os.Remove(z)
		}
		return nil
	}()
	prep.Lock()
	defer prep.Unlock()
	if err != nil {
		log.Printf("error de preparación: %v", err)
		prep.Error = "No se pudo preparar el programa: " + err.Error() + ". Revisa tu conexión a internet y vuelve a abrirlo."
		return
	}
	prep.Listo, prep.Paso, prep.Porcentaje = true, "Listo", 100
	// mantenimiento en segundo plano: no hace esperar ni corta descargas
	debug.FreeOSMemory()
	go func() {
		actualizarYtdlpDiario()
		aliviarFfmpeg()
		debug.FreeOSMemory() // devolver a Windows la memoria usada al descomprimir
	}()
}

// ---------------- llamadas a yt-dlp ----------------

func argsBase(cookies string) []string {
	a := []string{"--no-playlist", "--encoding", "utf-8", "--no-warnings"}
	if f := rutaFfmpeg(); f != "" {
		a = append(a, "--ffmpeg-location", f)
	}
	if existe(rutaDeno()) {
		a = append(a, "--js-runtimes", "deno:"+rutaDeno())
	}
	switch cookies {
	case "firefox", "chrome", "edge", "brave", "opera", "safari", "chromium", "vivaldi":
		a = append(a, "--cookies-from-browser", cookies)
	}
	return a
}

// Devuelve el comando y una función que se llama al terminar (libera las herramientas).
func comando(args ...string) (*exec.Cmd, func()) {
	ruta, soltar := usarHerramientas()
	c := exec.Command(ruta, args...)
	c.Env = append(os.Environ(),
		"PATH="+dirBin+string(os.PathListSeparator)+os.Getenv("PATH"),
		"PYTHONIOENCODING=utf-8", "PYTHONUTF8=1")
	ocultar(c)
	return c, soltar
}

func errorLegible(s string) string {
	s = strings.TrimSpace(s)
	lineas := strings.Split(s, "\n")
	for i := len(lineas) - 1; i >= 0; i-- {
		if strings.Contains(lineas[i], "ERROR") {
			s = lineas[i]
			break
		}
	}
	bajo := strings.ToLower(s)
	switch {
	case strings.Contains(bajo, "sign in") || strings.Contains(bajo, "login") || strings.Contains(bajo, "cookies"):
		return "El sitio pide iniciar sesión. Inicia sesión en ese sitio en Firefox y elige 'Firefox' en 'Usar sesión del navegador'."
	case strings.Contains(bajo, "unsupported url"):
		return "Ese enlace no es compatible o no contiene un video."
	case strings.Contains(bajo, "private"):
		return "El video es privado."
	case s == "":
		return "Error desconocido. Revisa el enlace e inténtalo de nuevo."
	}
	s = strings.TrimPrefix(s, "ERROR: ")
	if len(s) > 400 {
		s = s[:400]
	}
	return s
}

type Trabajo struct {
	sync.Mutex
	Estado     string   `json:"estado"`
	Porcentaje *float64 `json:"porcentaje"`
	Velocidad  float64  `json:"velocidad"`
	ETA        float64  `json:"eta"`
	Nombre     string   `json:"nombre"`
	Tamano     int64    `json:"tamano"`
	Error      string   `json:"error"`
	ID         string   `json:"id"`
	Titulo     string   `json:"titulo"`
	URL        string   `json:"url"`
	archivo    string
}

var (
	trabajos   = map[string]*Trabajo{}
	orden      []string
	trabajosMu sync.Mutex
	contador   int
)

// ---------- caché de información de videos ----------

const vigenciaInfo = 3 * time.Hour

var (
	cacheInfo   = map[string]infoGuardada{}
	cacheInfoMu sync.Mutex
)

type infoGuardada struct {
	cuando time.Time
	res    map[string]any
}

func rutaInfo(url string) string {
	h := fnv.New64a()
	h.Write([]byte(url))
	return filepath.Join(dirApp, "info", fmt.Sprintf("%x.json", h.Sum64()))
}

func guardarInfo(url string, crudo []byte, res map[string]any) {
	os.MkdirAll(filepath.Join(dirApp, "info"), 0755)
	os.WriteFile(rutaInfo(url), crudo, 0644)
	cacheInfoMu.Lock()
	cacheInfo[url] = infoGuardada{time.Now(), res}
	cacheInfoMu.Unlock()
}

func infoEnCache(url string) (map[string]any, bool) {
	cacheInfoMu.Lock()
	defer cacheInfoMu.Unlock()
	g, ok := cacheInfo[url]
	if !ok || time.Since(g.cuando) > vigenciaInfo {
		return nil, false
	}
	return g.res, true
}

func archivoInfoVigente(url string) (string, bool) {
	f := rutaInfo(url)
	st, err := os.Stat(f)
	if err != nil || time.Since(st.ModTime()) > vigenciaInfo {
		return "", false
	}
	return f, true
}

// Para cada altura disponible estima el peso del archivo final (video elegido + mejor audio).
func calidadesDe(i map[string]any) ([]map[string]any, int) {
	fs, _ := i["formats"].([]any)
	dur, _ := i["duration"].(float64)
	nf := func(m map[string]any, k string) float64 { v, _ := m[k].(float64); return v }
	sf := func(m map[string]any, k string) string { v, _ := m[k].(string); return v }
	peso := func(m map[string]any) float64 {
		if v := nf(m, "filesize"); v > 0 {
			return v
		}
		if v := nf(m, "filesize_approx"); v > 0 {
			return v
		}
		return nf(m, "tbr") * 125 * dur
	}
	audioAAC, audioOtro := 0.0, 0.0
	type cand struct {
		avc  bool
		peso float64
		conA bool
	}
	porAlto := map[int]cand{}
	for _, x := range fs {
		m, ok := x.(map[string]any)
		if !ok {
			continue
		}
		vc, ac := sf(m, "vcodec"), sf(m, "acodec")
		h := int(nf(m, "height"))
		if (vc == "none" || h == 0) && ac != "" && ac != "none" {
			p := peso(m)
			if strings.HasPrefix(ac, "mp4a") && p > audioAAC {
				audioAAC = p
			}
			if p > audioOtro {
				audioOtro = p
			}
			continue
		}
		if h < 144 || vc == "none" {
			continue
		}
		c := cand{avc: strings.HasPrefix(vc, "avc"), peso: peso(m), conA: ac != "" && ac != "none"}
		prev, hay := porAlto[h]
		if !hay || (c.avc && !prev.avc) || (c.avc == prev.avc && c.peso > prev.peso) {
			porAlto[h] = c
		}
	}
	altos := []int{}
	for h := range porAlto {
		altos = append(altos, h)
	}
	for x := 0; x < len(altos); x++ {
		for y := x + 1; y < len(altos); y++ {
			if altos[y] > altos[x] {
				altos[x], altos[y] = altos[y], altos[x]
			}
		}
	}
	out := []map[string]any{}
	for _, h := range altos {
		c := porAlto[h]
		p := c.peso
		if !c.conA && p > 0 {
			if c.avc && audioAAC > 0 {
				p += audioAAC
			} else {
				p += audioOtro
			}
		}
		out = append(out, map[string]any{"alto": h, "tamano": int64(p), "hd": h >= 720})
		if len(out) == 8 {
			break
		}
	}
	max := 0
	if len(altos) > 0 {
		max = altos[0]
	}
	return out, max
}

func num(s string) float64 { f, _ := strconv.ParseFloat(s, 64); return f }

func ejecutar(t *Trabajo, url, calidad, cookies, destino string) {
	dir := carpeta
	if destino == "navegador" {
		// el archivo se entrega al gestor de descargas del navegador
		dir = filepath.Join(dirApp, "temp", t.ID)
		os.MkdirAll(dir, 0755)
	}
	a := argsBase(cookies)
	if f, ok := archivoInfoVigente(url); ok {
		// la descarga empieza al instante: no vuelve a consultar el video
		// (si los enlaces vencieron, yt-dlp lo vuelve a buscar solo)
		a = append(a, "--load-info-json", f)
	}
	a = append(a, "--concurrent-fragments", "4")
	a = append(a, "-o", filepath.Join(dir, "%(title)s.%(ext)s"),
		"--windows-filenames", "--trim-filenames", "120",
		"--newline", "--progress", "--no-simulate",
		"--progress-template", "download:PROG|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s",
		"--print", "after_move:FINAL|%(filepath)s")
	switch {
	case calidad == "audio" || strings.HasPrefix(calidad, "mp3"):
		kbps := strings.TrimPrefix(strings.TrimPrefix(calidad, "audio"), "mp3-")
		if kbps != "320" && kbps != "128" {
			kbps = "192"
		}
		a = append(a, "-f", "ba/b", "-x", "--audio-format", "mp3", "--audio-quality", kbps+"K")
	default:
		alto, _ := strconv.Atoi(calidad)
		f := "bv*[vcodec^=avc]+ba[acodec^=mp4a]/bv*+ba/b"
		if alto > 0 {
			h := strconv.Itoa(alto)
			// la altura exacta elegida, preferentemente H.264/AAC (se reproduce en todos lados)
			f = "bv*[height=" + h + "][vcodec^=avc]+ba[acodec^=mp4a]/bv*[height=" + h + "]+ba/" +
				"bv*[height<=" + h + "]+ba/b[height<=" + h + "]/b"
		}
		a = append(a, "-f", f, "--merge-output-format", "mp4")
	}
	a = append(a, "--", url)

	c, soltar := comando(a...)
	defer soltar()
	var errBuf bytes.Buffer
	c.Stderr = &errBuf
	out, _ := c.StdoutPipe()
	if err := c.Start(); err != nil {
		t.Lock()
		t.Estado, t.Error = "error", err.Error()
		t.Unlock()
		return
	}
	final := ""
	sc := bufio.NewScanner(out)
	sc.Buffer(make([]byte, 64*1024), 1024*1024)
	for sc.Scan() {
		l := strings.TrimSpace(sc.Text())
		switch {
		case strings.HasPrefix(l, "PROG|"):
			p := strings.Split(l, "|")
			if len(p) < 6 {
				continue
			}
			hecho, total := num(p[1]), num(p[2])
			if total == 0 {
				total = num(p[3])
			}
			t.Lock()
			t.Estado = "descargando"
			if total > 0 {
				v := float64(int(hecho*1000/total)) / 10
				t.Porcentaje = &v
				if v >= 100 {
					t.Estado = "procesando"
				}
			}
			t.Velocidad, t.ETA = num(p[4]), num(p[5])
			t.Unlock()
		case strings.HasPrefix(l, "FINAL|"):
			final = strings.TrimPrefix(l, "FINAL|")
		}
	}
	err := c.Wait()
	t.Lock()
	defer t.Unlock()
	if final != "" && existe(final) {
		st, _ := os.Stat(final)
		cien := 100.0
		t.Estado, t.archivo, t.Nombre, t.Tamano, t.Porcentaje = "listo", final, filepath.Base(final), st.Size(), &cien
		if destino == "navegador" {
			time.AfterFunc(30*time.Minute, func() { os.RemoveAll(dir) })
		}
		return
	}
	log.Printf("fallo de descarga (%v): %s", err, errBuf.String())
	t.Estado, t.Error = "error", errorLegible(errBuf.String())
}

// ---------------- HTTP ----------------

func esLocal(r *http.Request) bool {
	h, _, _ := net.SplitHostPort(r.RemoteAddr)
	ip := net.ParseIP(h)
	return ip != nil && ip.IsLoopback()
}

func jsonR(w http.ResponseWriter, code int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(code)
	json.NewEncoder(w).Encode(v)
}

func leer(r *http.Request) map[string]string {
	m := map[string]string{}
	json.NewDecoder(io.LimitReader(r.Body, 1<<16)).Decode(&m)
	return m
}

func urlValida(u string) bool {
	return strings.HasPrefix(u, "http://") || strings.HasPrefix(u, "https://")
}

var (
	srvRed   *http.Server
	srvRedMu sync.Mutex
)

func ipLocal() string {
	c, err := net.Dial("udp", "8.8.8.8:80")
	if err != nil {
		return "127.0.0.1"
	}
	defer c.Close()
	return c.LocalAddr().(*net.UDPAddr).IP.String()
}

func rutas() *http.ServeMux {
	m := http.NewServeMux()
	m.HandleFunc("GET /{$}", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		w.Write(indexHTML)
	})
	m.HandleFunc("GET /api/estado", func(w http.ResponseWriter, r *http.Request) {
		prep.Lock()
		p := map[string]any{"listo": prep.Listo, "paso": prep.Paso, "porcentaje": prep.Porcentaje, "error": prep.Error}
		prep.Unlock()
		srvRedMu.Lock()
		red := ""
		if srvRed != nil {
			red = fmt.Sprintf("http://%s:%d", ipLocal(), puertoRed)
		}
		srvRedMu.Unlock()
		jsonR(w, 200, map[string]any{"preparacion": p, "carpeta": carpeta, "local": esLocal(r),
			"red": red, "windows": esWin, "recienInstalado": recienInstalado})
	})
	m.HandleFunc("POST /api/info", func(w http.ResponseWriter, r *http.Request) {
		d := leer(r)
		u := strings.TrimSpace(d["url"])
		if !urlValida(u) {
			jsonR(w, 400, map[string]string{"error": "Pega un enlace válido (debe empezar con http)."})
			return
		}
		if r, ok := infoEnCache(u); ok {
			jsonR(w, 200, r)
			return
		}
		a := append(argsBase(d["cookies"]), "-J", "--extractor-args", "youtube:skip=translated_subs", "--", u)
		var errBuf bytes.Buffer
		c, soltar := comando(a...)
		c.Stderr = &errBuf
		inicio := time.Now()
		out, err := c.Output()
		soltar()
		log.Printf("info en %v: %s", time.Since(inicio).Round(time.Millisecond), u)
		if err != nil {
			jsonR(w, 400, map[string]string{"error": errorLegible(errBuf.String())})
			return
		}
		var i map[string]any
		if json.Unmarshal(out, &i) != nil {
			jsonR(w, 400, map[string]string{"error": "Respuesta inesperada del sitio."})
			return
		}
		if es, ok := i["entries"].([]any); ok && len(es) > 0 {
			if e, ok := es[0].(map[string]any); ok {
				i = e
			}
		}
		calidades, max := calidadesDe(i)
		str := func(k string) string { s, _ := i[k].(string); return s }
		autor := str("uploader")
		if autor == "" {
			autor = str("channel")
		}
		titulo := str("title")
		if titulo == "" {
			titulo = "Video"
		}
		res := map[string]any{"titulo": titulo, "miniatura": str("thumbnail"), "duracion": i["duration"],
			"autor": autor, "sitio": str("extractor_key"), "maxAltura": max, "calidades": calidades}
		guardarInfo(u, out, res)
		jsonR(w, 200, res)
	})
	m.HandleFunc("POST /api/descargar", func(w http.ResponseWriter, r *http.Request) {
		d := leer(r)
		u := strings.TrimSpace(d["url"])
		if !urlValida(u) {
			jsonR(w, 400, map[string]string{"error": "Enlace no válido."})
			return
		}
		trabajosMu.Lock()
		contador++
		id := fmt.Sprintf("t%d%d", time.Now().UnixNano()%1e6, contador)
		t := &Trabajo{Estado: "iniciando", ID: id, Titulo: d["titulo"], URL: u}
		trabajos[id] = t
		orden = append(orden, id)
		trabajosMu.Unlock()
		go ejecutar(t, u, d["calidad"], d["cookies"], d["destino"])
		jsonR(w, 200, map[string]string{"id": id})
	})
	m.HandleFunc("GET /api/progreso/{id}", func(w http.ResponseWriter, r *http.Request) {
		trabajosMu.Lock()
		t := trabajos[r.PathValue("id")]
		trabajosMu.Unlock()
		if t == nil {
			jsonR(w, 404, map[string]string{"error": "No existe"})
			return
		}
		t.Lock()
		defer t.Unlock()
		jsonR(w, 200, t)
	})
	m.HandleFunc("GET /api/trabajos", func(w http.ResponseWriter, r *http.Request) {
		trabajosMu.Lock()
		lista := []map[string]any{}
		for i := len(orden) - 1; i >= 0 && len(lista) < 15; i-- {
			t := trabajos[orden[i]]
			t.Lock()
			lista = append(lista, map[string]any{"id": t.ID, "estado": t.Estado, "porcentaje": t.Porcentaje,
				"velocidad": t.Velocidad, "eta": t.ETA, "nombre": t.Nombre, "tamano": t.Tamano,
				"error": t.Error, "titulo": t.Titulo, "url": t.URL})
			t.Unlock()
		}
		trabajosMu.Unlock()
		jsonR(w, 200, lista)
	})
	m.HandleFunc("GET /api/archivo/{id}", func(w http.ResponseWriter, r *http.Request) {
		trabajosMu.Lock()
		t := trabajos[r.PathValue("id")]
		trabajosMu.Unlock()
		if t == nil {
			http.NotFound(w, r)
			return
		}
		t.Lock()
		archivo, nombre, listo := t.archivo, t.Nombre, t.Estado == "listo"
		t.Unlock()
		if !listo || archivo == "" || !existe(archivo) {
			http.NotFound(w, r) // ya se entregó y se liberó
			return
		}
		w.Header().Set("Content-Disposition", "attachment; filename*=UTF-8''"+escaparNombre(nombre))
		http.ServeFile(w, r, archivo)
	})
	// controles solo desde este mismo computador
	m.HandleFunc("POST /api/red", func(w http.ResponseWriter, r *http.Request) {
		if !esLocal(r) {
			http.Error(w, "solo local", 403)
			return
		}
		activar := leer(r)["activar"] == "si"
		srvRedMu.Lock()
		defer srvRedMu.Unlock()
		if activar && srvRed == nil {
			ln, err := net.Listen("tcp", fmt.Sprintf("0.0.0.0:%d", puertoRed))
			if err != nil {
				jsonR(w, 500, map[string]string{"error": err.Error()})
				return
			}
			srvRed = &http.Server{Handler: rutas()}
			go srvRed.Serve(ln)
		} else if !activar && srvRed != nil {
			srvRed.Close()
			srvRed = nil
		}
		url := ""
		if srvRed != nil {
			url = fmt.Sprintf("http://%s:%d", ipLocal(), puertoRed)
		}
		jsonR(w, 200, map[string]string{"red": url})
	})
	m.HandleFunc("POST /api/liberar", func(w http.ResponseWriter, r *http.Request) {
		if !esLocal(r) {
			http.Error(w, "solo local", 403)
			return
		}
		id := leer(r)["id"]
		trabajosMu.Lock()
		t := trabajos[id]
		trabajosMu.Unlock()
		if t != nil {
			t.Lock()
			temp := filepath.Join(dirApp, "temp") + string(os.PathSeparator)
			if t.archivo != "" && strings.HasPrefix(t.archivo, temp) {
				os.RemoveAll(filepath.Dir(t.archivo))
				log.Printf("temporal liberado: %s", t.Nombre)
				t.archivo = ""
			}
			t.Unlock()
		}
		jsonR(w, 200, map[string]string{})
	})
	m.HandleFunc("POST /api/abrir-carpeta", func(w http.ResponseWriter, r *http.Request) {
		if !esLocal(r) {
			http.Error(w, "solo local", 403)
			return
		}
		abrirCarpeta(carpeta)
		jsonR(w, 200, map[string]string{})
	})
	m.HandleFunc("POST /api/salir", func(w http.ResponseWriter, r *http.Request) {
		if !esLocal(r) {
			http.Error(w, "solo local", 403)
			return
		}
		jsonR(w, 200, map[string]string{})
		go func() { time.Sleep(300 * time.Millisecond); os.Exit(0) }()
	})
	return m
}

func escaparNombre(s string) string {
	var b strings.Builder
	for _, c := range []byte(s) {
		if (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || strings.IndexByte("-._~", c) >= 0 {
			b.WriteByte(c)
		} else {
			fmt.Fprintf(&b, "%%%02X", c)
		}
	}
	return b.String()
}

func abrirCarpeta(p string) {
	var c *exec.Cmd
	switch runtime.GOOS {
	case "windows":
		c = exec.Command("explorer", p)
	case "darwin":
		c = exec.Command("open", p)
	default:
		c = exec.Command("xdg-open", p)
	}
	c.Start()
}

const nombreHost = "com.kevin.descargador"

var idExtension = "iobjcdhobeojfcefbjdojomaaghokpde"

var ultimaActividad = time.Now()
var actividadMu sync.Mutex

func marcarActividad() {
	actividadMu.Lock()
	ultimaActividad = time.Now()
	actividadMu.Unlock()
}

func motorEncendido() bool {
	cli := http.Client{Timeout: 1500 * time.Millisecond}
	r, err := cli.Get(fmt.Sprintf("http://127.0.0.1:%d/api/estado", puerto))
	if err != nil {
		return false
	}
	r.Body.Close()
	return true
}

// Se apaga solo tras 10 minutos sin uso y sin descargas en curso.
func apagadoPorInactividad() {
	for range time.Tick(time.Minute) {
		actividadMu.Lock()
		quieto := time.Since(ultimaActividad) > 10*time.Minute
		actividadMu.Unlock()
		if !quieto {
			continue
		}
		ocupado := false
		trabajosMu.Lock()
		for _, t := range trabajos {
			t.Lock()
			if t.Estado != "listo" && t.Estado != "error" {
				ocupado = true
			}
			t.Unlock()
		}
		trabajosMu.Unlock()
		if !ocupado {
			log.Printf("apagado por inactividad")
			os.Exit(0)
		}
	}
}

func main() {
	home, _ := os.UserHomeDir()
	if esWin {
		dirApp = filepath.Join(os.Getenv("LOCALAPPDATA"), "DescargadorVideos")
	} else {
		dirApp = filepath.Join(home, ".descargador-videos")
	}
	dirBin = filepath.Join(dirApp, "bin")
	carpeta = filepath.Join(home, "Downloads", "DescargadorVideos")
	os.MkdirAll(dirBin, 0755)
	os.MkdirAll(carpeta, 0755)

	log.SetFlags(log.Ldate | log.Ltime)
	if lf, err := os.OpenFile(filepath.Join(dirApp, "registro.txt"), os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0644); err == nil {
		log.SetOutput(lf) // nunca a la consola: el navegador usa stdout para hablar con el host
	} else {
		log.SetOutput(io.Discard)
	}

	args := os.Args[1:]
	tiene := func(f string) bool {
		for _, a := range args {
			if a == f {
				return true
			}
		}
		return false
	}

	// 1) Lo abre el navegador (Native Messaging): encender el motor y salir
	for _, a := range args {
		if strings.HasPrefix(a, "chrome-extension://") || strings.HasSuffix(a, ".json") || strings.Contains(a, "@") {
			hostNativo()
			return
		}
	}

	// 2) Modo motor (oculto, lo enciende la extensión)
	if tiene("--motor") || tiene("--sin-navegador") {
		if motorEncendido() {
			return
		}
		ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", puerto))
		if err != nil {
			log.Fatalf("no se pudo abrir el puerto %d: %v", puerto, err)
		}
		os.RemoveAll(filepath.Join(dirApp, "temp"))
		os.RemoveAll(filepath.Join(dirApp, "info"))
		go preparar()
		go apagadoPorInactividad()
		log.Printf("motor iniciado en 127.0.0.1:%d", puerto)
		mux := rutas()
		log.Fatal(http.Serve(ln, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			marcarActividad()
			mux.ServeHTTP(w, r)
		})))
	}

	// 3) Doble clic: activar el puente con los navegadores
	activar()
}

// Responde al navegador por Native Messaging: enciende el motor si hace falta.
func hostNativo() {
	var largo uint32
	if err := binary.Read(os.Stdin, binary.LittleEndian, &largo); err != nil || largo > 1<<20 {
		return
	}
	io.CopyN(io.Discard, os.Stdin, int64(largo))
	resp := map[string]any{"ok": true}
	if !motorEncendido() {
		if err := lanzarMotor(); err != nil {
			resp = map[string]any{"ok": false, "error": err.Error()}
		} else {
			listo := false
			for i := 0; i < 40 && !listo; i++ {
				time.Sleep(200 * time.Millisecond)
				listo = motorEncendido()
			}
			if !listo {
				resp = map[string]any{"ok": false, "error": "el motor no respondió"}
			}
		}
	}
	b, _ := json.Marshal(resp)
	binary.Write(os.Stdout, binary.LittleEndian, uint32(len(b)))
	os.Stdout.Write(b)
}

func lanzarMotor() error {
	yo, err := os.Executable()
	if err != nil {
		return err
	}
	return iniciarDesacoplado(yo, "--motor")
}
