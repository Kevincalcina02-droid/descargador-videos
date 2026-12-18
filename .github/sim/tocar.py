"""Toca en el celular virtual el elemento cuyo texto contiene el argumento."""
import re, subprocess, sys, time

buscado = sys.argv[1].lower()
for intento in range(6):
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True)
    xml = subprocess.run(["adb", "shell", "cat", "/sdcard/ui.xml"], capture_output=True, text=True).stdout
    for m in re.finditer(r'<node [^>]*>', xml):
        nodo = m.group(0)
        texto = (re.search(r'text="([^"]*)"', nodo) or [None, ""])[1]
        desc = (re.search(r'content-desc="([^"]*)"', nodo) or [None, ""])[1]
        if buscado in texto.lower() or buscado in desc.lower():
            x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', nodo).groups())
            subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)])
            print(f"TOCADO '{sys.argv[1]}' en {(x1 + x2) // 2},{(y1 + y2) // 2}")
            sys.exit(0)
    time.sleep(2)
print(f"NO ENCONTRADO '{sys.argv[1]}'")
sys.exit(1)
