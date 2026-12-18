//go:build !windows

package main

import (
	"os/exec"
	"runtime"
	"syscall"
)

func ocultar(c *exec.Cmd) {}

func abrirNavegador(url string) {
	if runtime.GOOS == "darwin" {
		exec.Command("open", url).Start()
		return
	}
	exec.Command("xdg-open", url).Start()
}

func iniciarDesacoplado(exe string, args ...string) error {
	c := exec.Command(exe, args...)
	c.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
	if err := c.Start(); err != nil {
		return err
	}
	return c.Process.Release()
}
