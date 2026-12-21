package main

// Manejo de las herramientas del motor:
//  - yt-dlp en versión "descomprimida" (no se extrae a la carpeta temporal en cada búsqueda).
//    Esa versión no se actualiza sola, así que el motor la actualiza y la cambia
//    solo cuando no hay ninguna búsqueda ni descarga en curso.
//  - ffmpeg liviano compilado a medida (con respaldo al ffmpeg completo).

import (
	"archive/zip"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"path"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

var (
	cambioMu sync.Mutex // protege el reemplazo de herramientas
	enUso    int32      // procesos de yt-dlp corriendo
)

func dirYtdlp() string { return filepath.Join(dirBin, "yt-dlp-dir") }

// Ruta del yt-dlp a usar: el descomprimido si existe, si no el de un solo archivo (versión anterior).
func rutaYtdlp() string {
	if p := filepath.Join(dirYtdlp(), exe("yt-dlp")); existe(p) {
		return p
	}
	return filepath.Join(dirBin, exe("yt-dlp"))
}

// Marca un uso de yt-dlp: mientras dure, ninguna herramienta se reemplaza.
func usarHerramientas() (ruta string, soltar func()) {
	cambioMu.Lock()
	atomic.AddInt32(&enUso, 1)
	ruta = rutaYtdlp()
	cambioMu.Unlock()
	var una sync.Once
	return ruta, func() { una.Do(func() { atomic.AddInt32(&enUso, -1) }) }
}

// Reemplaza herramientas solo si nada las está usando. Devuelve true si lo hizo.
func siEstaLibre(f func() error) (bool, error) {
	cambioMu.Lock()
	defer cambioMu.Unlock()
	if atomic.LoadInt32(&enUso) > 0 {
		return false, nil
	}
	return true, f()
}

func urlBaseYtdlp() string {
	if u := os.Getenv("DV_YTDLP_BASE"); u != "" {
		return u
	}
	return "https://github.com/yt-dlp/yt-dlp/releases/latest/download/"
}

func zipYtdlp() string {
	switch runtime.GOOS {
	case "windows":
		return "yt-dlp_win.zip"
	case "darwin":
		return "yt-dlp_macos.zip"
	}
	return "yt-dlp_linux.zip"
}

// Versión más reciente publicada, leída de la redirección de descarga
// (…/releases/download/2026.12.12/yt-dlp_win.zip), sin usar la API de GitHub.
func ultimaVersionYtdlp() (string, error) {
	cli := &http.Client{Timeout: 20 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	r, err := cli.Head(urlBaseYtdlp() + zipYtdlp())
	if err != nil {
		return "", err
	}
	r.Body.Close()
	loc := r.Header.Get("Location")
	partes := strings.Split(loc, "/")
	if len(partes) < 2 {
		return "", fmt.Errorf("respuesta inesperada (%d)", r.StatusCode)
	}
	return partes[len(partes)-2], nil
}

func versionInstalada() string {
	b, _ := os.ReadFile(filepath.Join(dirYtdlp(), "version.txt"))
	return strings.TrimSpace(string(b))
}

// Extrae todo el zip en una carpeta.
func extraerTodo(zipRuta, destino string) error {
	z, err := zip.OpenReader(zipRuta)
	if err != nil {
		return err
	}
	defer z.Close()
	for _, f := range z.File {
		p := filepath.Join(destino, filepath.FromSlash(path.Clean("/"+f.Name)))
		if !strings.HasPrefix(p, filepath.Clean(destino)+string(os.PathSeparator)) {
			continue // ruta sospechosa dentro del zip
		}
		if f.FileInfo().IsDir() {
			os.MkdirAll(p, 0755)
			continue
		}
		os.MkdirAll(filepath.Dir(p), 0755)
		rc, err := f.Open()
		if err != nil {
			return err
		}
		out, err := os.OpenFile(p, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, f.Mode()|0644)
		if err != nil {
			rc.Close()
			return err
		}
		_, err = io.Copy(out, rc)
		rc.Close()
		out.Close()
		if err != nil {
			return err
		}
	}
	return nil
}

// Baja y prepara yt-dlp descomprimido en "yt-dlp-dir.nuevo". Devuelve esa carpeta.
func prepararYtdlpNuevo(version, paso string) (string, error) {
	nuevo := dirYtdlp() + ".nuevo"
	os.RemoveAll(nuevo)
	z := filepath.Join(dirBin, "yt-dlp.zip")
	if err := bajar(urlBaseYtdlp()+zipYtdlp(), z, paso); err != nil {
		return "", err
	}
	defer os.Remove(z)
	if err := extraerTodo(z, nuevo); err != nil {
		os.RemoveAll(nuevo)
		return "", err
	}
	// el ejecutable principal se llama distinto según el sistema: se deja como "yt-dlp(.exe)"
	principal := ""
	for _, n := range []string{"yt-dlp.exe", "yt-dlp_linux", "yt-dlp_macos"} {
		if existe(filepath.Join(nuevo, n)) {
			principal = n
			break
		}
	}
	if principal == "" {
		os.RemoveAll(nuevo)
		return "", errors.New("el zip de yt-dlp no trae el ejecutable")
	}
	if principal != exe("yt-dlp") {
		os.Rename(filepath.Join(nuevo, principal), filepath.Join(nuevo, exe("yt-dlp")))
	}
	os.Chmod(filepath.Join(nuevo, exe("yt-dlp")), 0755)
	os.WriteFile(filepath.Join(nuevo, "version.txt"), []byte(version), 0644)
	return nuevo, nil
}

func colocarYtdlp(nuevo string) error {
	viejo := dirYtdlp() + ".viejo"
	os.RemoveAll(viejo)
	if existe(dirYtdlp()) {
		if err := os.Rename(dirYtdlp(), viejo); err != nil {
			return err
		}
	}
	if err := os.Rename(nuevo, dirYtdlp()); err != nil {
		os.Rename(viejo, dirYtdlp())
		return err
	}
	os.RemoveAll(viejo)
	os.Remove(filepath.Join(dirBin, exe("yt-dlp"))) // versión anterior de un solo archivo
	return nil
}

// Primera instalación (o paso desde la versión anterior): se hace durante la preparación.
func instalarYtdlpSiFalta() error {
	if existe(filepath.Join(dirYtdlp(), exe("yt-dlp"))) {
		return nil
	}
	version, _ := ultimaVersionYtdlp()
	paso := "Bajando yt-dlp"
	if existe(filepath.Join(dirBin, exe("yt-dlp"))) {
		paso = "Mejorando yt-dlp (solo una vez)"
	}
	nuevo, err := prepararYtdlpNuevo(version, paso)
	if err != nil {
		if existe(filepath.Join(dirBin, exe("yt-dlp"))) {
			log.Printf("no se pudo mejorar yt-dlp, se sigue con el anterior: %v", err)
			return nil
		}
		return err
	}
	_, err = siEstaLibre(func() error { return colocarYtdlp(nuevo) })
	return err
}

// Actualización diaria en segundo plano: no bloquea ni corta descargas.
func actualizarYtdlpDiario() {
	marca := filepath.Join(dirBin, "actualizado.txt")
	if st, err := os.Stat(marca); err == nil && time.Since(st.ModTime()) < 24*time.Hour {
		return
	}
	ultima, err := ultimaVersionYtdlp()
	if err != nil || ultima == "" {
		log.Printf("no se pudo consultar la versión de yt-dlp: %v", err)
		return
	}
	os.WriteFile(marca, []byte(time.Now().String()), 0644)
	if ultima == versionInstalada() {
		log.Printf("yt-dlp al día (%s)", ultima)
		return
	}
	nuevo, err := prepararYtdlpNuevo(ultima, "Actualizando yt-dlp")
	if err != nil {
		log.Printf("no se pudo actualizar yt-dlp: %v", err)
		return
	}
	for i := 0; i < 240; i++ { // espera hasta 2 horas a que no haya descargas
		hecho, err := siEstaLibre(func() error { return colocarYtdlp(nuevo) })
		if hecho {
			log.Printf("yt-dlp actualizado a %s (err=%v)", ultima, err)
			return
		}
		time.Sleep(30 * time.Second)
	}
	os.RemoveAll(nuevo)
}

// ---------------- ffmpeg liviano ----------------

const ffmpegLiviano = "https://github.com/Kevincalcina02-droid/descargador-videos/releases/download/herramientas/ffmpeg-ligero-win64.exe"

func urlFfmpegLiviano() string {
	if u := os.Getenv("DV_FFMPEG_URL"); u != "" {
		return u
	}
	return ffmpegLiviano
}

// Baja el ffmpeg liviano y comprueba su huella (sha256) antes de usarlo.
func bajarFfmpegLiviano(destino, paso string) error {
	u := urlFfmpegLiviano()
	if err := bajar(u, destino, paso); err != nil {
		return err
	}
	r, err := http.Get(u + ".sha256")
	if err != nil {
		os.Remove(destino)
		return err
	}
	defer r.Body.Close()
	b, _ := io.ReadAll(io.LimitReader(r.Body, 4096))
	esperado := strings.Fields(string(b))
	f, err := os.Open(destino)
	if err != nil {
		return err
	}
	h := sha256.New()
	io.Copy(h, f)
	f.Close()
	if r.StatusCode != 200 || len(esperado) == 0 || !strings.EqualFold(esperado[0], hex.EncodeToString(h.Sum(nil))) {
		os.Remove(destino)
		return errors.New("el ffmpeg liviano no pasó la comprobación")
	}
	os.Chmod(destino, 0755)
	return nil
}

// Cambia el ffmpeg completo (100 MB) de la versión anterior por el liviano.
func aliviarFfmpeg() {
	actual := filepath.Join(dirBin, exe("ffmpeg"))
	st, err := os.Stat(actual)
	if err != nil || st.Size() < 40<<20 {
		return // no existe o ya es el liviano
	}
	nuevo := actual + ".nuevo"
	if err := bajarFfmpegLiviano(nuevo, "Aligerando ffmpeg"); err != nil {
		log.Printf("ffmpeg liviano no disponible, se mantiene el completo: %v", err)
		return
	}
	for i := 0; i < 240; i++ {
		hecho, err := siEstaLibre(func() error {
			os.Remove(actual)
			return os.Rename(nuevo, actual)
		})
		if hecho {
			log.Printf("ffmpeg cambiado por el liviano (err=%v)", err)
			return
		}
		time.Sleep(30 * time.Second)
	}
	os.Remove(nuevo)
}
