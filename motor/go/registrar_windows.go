//go:build windows

package main

import (
	"fmt"
	"os/exec"
)

func reg(args ...string) error {
	c := exec.Command("reg", args...)
	ocultar(c)
	out, err := c.CombinedOutput()
	if err != nil {
		return fmt.Errorf("%v: %s", err, out)
	}
	return nil
}

// Registra el puente en el usuario actual (no requiere permisos de administrador).
func registrarHost(chrome, firefox string) error {
	claves := []string{
		`HKCU\Software\Google\Chrome\NativeMessagingHosts\`, // Chrome, Opera, Opera GX, Brave, Vivaldi
		`HKCU\Software\Microsoft\Edge\NativeMessagingHosts\`,
		`HKCU\Software\Chromium\NativeMessagingHosts\`,
		`HKCU\Software\BraveSoftware\Brave-Browser\NativeMessagingHosts\`,
	}
	for _, k := range claves {
		if err := reg("add", k+nombreHost, "/ve", "/t", "REG_SZ", "/d", chrome, "/f"); err != nil {
			return err
		}
	}
	return reg("add", `HKCU\Software\Mozilla\NativeMessagingHosts\`+nombreHost, "/ve", "/t", "REG_SZ", "/d", firefox, "/f")
}
