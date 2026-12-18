#!/bin/bash
# Simulación de uso de la app en un celular Android virtual.
PKG=com.kevin.descargador
OUT=resultados
mkdir -p $OUT
R=$OUT/resumen.txt
log() { echo "$(date +%H:%M:%S) $*" | tee -a $R; }
foto() { adb exec-out screencap -p > $OUT/$1.png; }
tocar() { python3 .github/sim/tocar.py "$1" | tee -a $R; sleep 1; }
vivo() { if adb shell pidof $PKG > /dev/null; then log "OK app abierta: $1"; else log "FALLA app cerrada: $1"; fi; }
esperar() { # esperar "texto en el registro" segundos
  for i in $(seq 1 $2); do grep -q "$1" $OUT/logcat.txt && return 0; sleep 1; done; return 1; }
compartir() {
  adb shell "am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '$1' -n $PKG/.MainActivity" > /dev/null
}

# sin animaciones (para poder leer la pantalla) y permisos
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r android/app/build/outputs/apk/release/app-x86_64-release.apk | tee -a $R
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb logcat -c
adb logcat -v time > $OUT/logcat.txt &

log "=== 1. Abrir la app desde el ícono"
T0=$(date +%s)
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null
esperar "TIEMPO motor listo" 120 && log "motor listo en $(( $(date +%s) - T0 )) s" || log "FALLA motor no inició"
esperar "TIEMPO precalentado" 60
sleep 2; foto 01_inicio; vivo "inicio"

log "=== 2. Compartir un video de YouTube"
T0=$(date +%s)
compartir "https://www.youtube.com/watch?v=jNQXAC9IVRw"
sleep 2; foto 02_vista_previa
if esperar "TIEMPO info" 120; then log "calidades de YouTube en $(( $(date +%s) - T0 )) s"; else log "AVISO YouTube no respondió (puede bloquear servidores de GitHub)"; fi
grep "info falló" $OUT/logcat.txt | tail -1 | tee -a $R
sleep 2; foto 03_youtube_info; vivo "info youtube"

log "=== 3. Descargar MP4 de YouTube"
tocar "Descargar MP4"
sleep 3; foto 04_descargando
esperar "TIEMPO descarga" 120 && log "descarga YouTube terminada" || log "AVISO descarga YouTube no terminó"

log "=== 4. Video de otro sitio (archivo directo) en MP3"
T0=$(date +%s)
compartir "https://download.samplelib.com/mp4/sample-15s.mp4"
esperar "TIEMPO info .*Generic" 90 && log "info sitio genérico en $(( $(date +%s) - T0 )) s"
sleep 2
tocar "MP3 · Audio"
sleep 1; foto 05_mp3
tocar "Descargar MP3"
sleep 2

log "=== 5. Cambiar las 8 paletas (con descargas en curso)"
tocar "Colores"
sleep 1
for p in "Rojo gamer" "Océano" "Bosque" "Atardecer" "Rosa" "Negro" "Claro" "Morado GX" "Océano"; do
  tocar "$p"; sleep 1; vivo "paleta $p"
done
foto 06_colores

log "=== 6. Color personalizado"
tocar "Botón principal"
sleep 1; foto 07_selector
tocar "Aplicar"
sleep 1; vivo "color personalizado"

log "=== 7. Historial"
tocar "Historial"
sleep 2; foto 08_historial
esperar "TIEMPO descarga .*mp3" 120 && log "descarga MP3 terminada" || log "AVISO MP3 no terminó"
sleep 2; foto 09_historial_final

log "=== 8. Elegir Océano, salir con Inicio (aquí se cambia el ícono) y volver a abrir"
tocar "Colores"
tocar "Océano"
adb shell input keyevent KEYCODE_HOME
sleep 4
grep "ícono cambiado" $OUT/logcat.txt | tail -1 | tee -a $R
adb shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep -o "$PKG/[.A-Za-z_]*" | sort -u | sed 's/^/acceso activo: /' | tee -a $R
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null
sleep 5; foto 10_reabierta; vivo "reabrir tras cambiar ícono"

log "=== 9. Girar la pantalla"
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 3; foto 11_horizontal; vivo "horizontal"
adb shell settings put system user_rotation 0
sleep 2; vivo "vertical"

log "=== 10. Salir con Atrás y volver"
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 3
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null
sleep 5; vivo "reabrir tras Atrás"; foto 12_final

log "=== Pantalla de tiempos (Colores)"
tocar "Colores"
adb shell input swipe 160 550 160 100 300; sleep 1; adb shell input swipe 160 550 160 100 300; sleep 1
foto 13_tiempos

log "=== Archivos descargados"
adb shell ls -l /sdcard/Download/DescargadorVideos/ | tee -a $R

log "=== Tiempos medidos por la app"
grep "TIEMPO" $OUT/logcat.txt | sed 's/.*Descargador[^:]*: //' | tee -a $R

log "=== Errores graves"
grep -A25 "FATAL EXCEPTION" $OUT/logcat.txt | tee -a $R
grep -i "ANR in $PKG" $OUT/logcat.txt | tee -a $R
grep -c "FATAL EXCEPTION" $OUT/logcat.txt | sed 's/^/cierres inesperados: /' | tee -a $R
grep "Descargador" $OUT/logcat.txt > $OUT/logcat_app.txt
kill %1 2>/dev/null
exit 0
