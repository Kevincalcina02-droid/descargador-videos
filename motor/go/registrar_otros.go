//go:build !windows

package main

import (
	"os"
	"path/filepath"
)

// En Linux/Mac el puente se instala copiando el manifiesto a las carpetas del navegador.
func registrarHost(chrome, firefox string) error {
	home, _ := os.UserHomeDir()
	b, err := os.ReadFile(chrome)
	if err != nil {
		return err
	}
	dirs := []string{".config/google-chrome", ".config/chromium", ".config/opera", ".config/BraveSoftware/Brave-Browser", ".config/microsoft-edge"}
	if extra := os.Getenv("DV_PERFIL"); extra != "" {
		dirs = append(dirs, extra)
	}
	for _, d := range dirs {
		if !filepath.IsAbs(d) {
			d = filepath.Join(home, d)
		}
		dd := filepath.Join(d, "NativeMessagingHosts")
		os.MkdirAll(dd, 0755)
		if err := os.WriteFile(filepath.Join(dd, nombreHost+".json"), b, 0644); err != nil {
			return err
		}
	}
	return nil
}
