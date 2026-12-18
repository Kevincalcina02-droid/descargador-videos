//go:build windows

package main

import (
	"os/exec"
	"syscall"
)

const (
	crearSinVentana   = 0x08000000
	nuevoGrupo        = 0x00000200
	separarDelTrabajo = 0x01000000
)

// Los procesos hijos (yt-dlp, ffmpeg) corren sin abrir ventanas.
func ocultar(c *exec.Cmd) {
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: crearSinVentana}
}

func abrirNavegador(url string) {
	exec.Command("rundll32", "url.dll,FileProtocolHandler", url).Start()
}

// Inicia el motor independiente del navegador (sigue vivo aunque el host termine).
func iniciarDesacoplado(exe string, args ...string) error {
	c := exec.Command(exe, args...)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: crearSinVentana | nuevoGrupo | separarDelTrabajo}
	if err := c.Start(); err != nil {
		c = exec.Command(exe, args...)
		c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: crearSinVentana | nuevoGrupo}
		if err := c.Start(); err != nil {
			return err
		}
	}
	return c.Process.Release()
}
