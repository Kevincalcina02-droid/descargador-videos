package main

import "testing"

func TestNoSeCambiaConDescargasEnCurso(t *testing.T) {
	_, soltar := usarHerramientas()
	hecho, _ := siEstaLibre(func() error { t.Fatal("no debía reemplazar"); return nil })
	if hecho {
		t.Fatal("reemplazó con una descarga en curso")
	}
	soltar()
	soltar() // llamar dos veces no debe descontar dos veces
	llamado := false
	hecho, _ = siEstaLibre(func() error { llamado = true; return nil })
	if !hecho || !llamado {
		t.Fatal("no reemplazó estando libre")
	}
	if enUso != 0 {
		t.Fatalf("contador quedó en %d", enUso)
	}
}
