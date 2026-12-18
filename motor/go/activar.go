package main

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"time"
)

// Escribe los manifiestos del puente (Native Messaging) junto al .exe.
func escribirManifiestos() (chrome, firefox string, err error) {
	yo, err := os.Executable()
	if err != nil {
		return
	}
	yo, _ = filepath.Abs(yo)
	dir := filepath.Dir(yo)
	base := map[string]any{
		"name":        nombreHost,
		"description": "Motor del Descargador de videos",
		"path":        yo,
		"type":        "stdio",
	}
	chrome = filepath.Join(dir, nombreHost+".json")
	base["allowed_origins"] = []string{"chrome-extension://" + idExtension + "/"}
	b, _ := json.MarshalIndent(base, "", "  ")
	if err = os.WriteFile(chrome, b, 0644); err != nil {
		return
	}
	delete(base, "allowed_origins")
	base["allowed_extensions"] = []string{"descargador-videos@kevin.local"}
	firefox = filepath.Join(dir, nombreHost+".firefox.json")
	b, _ = json.MarshalIndent(base, "", "  ")
	err = os.WriteFile(firefox, b, 0644)
	return
}

func activar() {
	fmt.Println()
	fmt.Println("  DESCARGADOR DE VIDEOS - activando la extensión...")
	fmt.Println()
	chrome, firefox, err := escribirManifiestos()
	if err == nil {
		err = registrarHost(chrome, firefox)
	}
	if err != nil {
		fmt.Println("  No se pudo activar:", err)
		fmt.Println("  Mueve la carpeta a Documentos y vuelve a intentarlo.")
		time.Sleep(15 * time.Second)
		return
	}
	fmt.Println("  [OK] Puente instalado para Opera / Opera GX, Chrome, Edge, Brave y Firefox.")
	if !motorEncendido() {
		lanzarMotor()
	}
	fmt.Println("  [OK] Motor encendido (funciona oculto, sin ventanas).")
	fmt.Println()
	fmt.Println("  Listo. Ya no necesitas abrir este programa: la extensión")
	fmt.Println("  lo enciende sola cada vez que la usas.")
	fmt.Println()
	fmt.Println("  IMPORTANTE: no muevas ni borres la carpeta de la extensión.")
	fmt.Println("  Si la mueves, vuelve a abrir este programa una vez.")
	fmt.Println()
	if runtime.GOOS == "windows" {
		fmt.Println("  Esta ventana se cierra sola en 10 segundos...")
		time.Sleep(10 * time.Second)
	}
}
