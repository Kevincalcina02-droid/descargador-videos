#!/bin/bash
# Prueba el ffmpeg liviano con yt-dlp en los casos reales del Descargador.
# Uso: probar.sh RUTA_FFMPEG
set -uo pipefail
FF=$(readlink -f $1)
T=$(mktemp -d); cd $T
FALLAS=0
ok()   { echo "OK    $*"; }
mal()  { echo "FALLA $*"; FALLAS=$((FALLAS+1)); }
codecs() { ffprobe -v error -show_entries stream=codec_name -of csv=p=0 "$1" | sort | tr '\n' ' '; }

# medios de prueba (con el ffmpeg completo del sistema)
mkdir -p web/dash web/dashwebm web/hls
ffmpeg -loglevel error -f lavfi -i testsrc=size=1280x720:rate=25 -f lavfi -i sine=f=440 -t 6 \
  -map 0:v -map 0:v -map 1:a -c:v libx264 -preset ultrafast -c:a aac -filter:v:1 scale=854:480 \
  -adaptation_sets "id=0,streams=v id=1,streams=a" -f dash web/dash/v.mpd
ffmpeg -loglevel error -f lavfi -i testsrc=size=640x360:rate=25 -f lavfi -i sine=f=330 -t 6 \
  -c:v libvpx-vp9 -deadline realtime -b:v 300k -c:a libopus -dash_segment_type webm \
  -adaptation_sets "id=0,streams=v id=1,streams=a" -f dash web/dashwebm/v.mpd
mkdir -p web/dashav1
ffmpeg -loglevel error -f lavfi -i testsrc=size=320x180:rate=25 -f lavfi -i sine=f=660 -t 3 \
  -c:v libaom-av1 -cpu-used 8 -row-mt 1 -b:v 150k -c:a libopus -dash_segment_type webm \
  -adaptation_sets "id=0,streams=v id=1,streams=a" -f dash web/dashav1/v.mpd
ffmpeg -loglevel error -f lavfi -i testsrc=size=640x360:rate=25 -f lavfi -i sine=f=550 -t 6 \
  -c:v libx264 -preset ultrafast -c:a aac -f hls -hls_time 2 -hls_playlist_type vod web/hls/v.m3u8
(cd web && python3 -m http.server 9100 >/dev/null 2>&1 &)
sleep 1
Y="yt-dlp -q --no-warnings --ffmpeg-location $FF"

$Y -f "bv*[height=480]+ba" --merge-output-format mp4 -o m1.mp4 http://localhost:9100/dash/v.mpd
[[ "$(codecs m1.mp4)" == "aac h264 " ]] && ok "unir H.264 + AAC en MP4 (480p)" || mal "unir H.264 + AAC: $(codecs m1.mp4 2>&1)"

$Y -f "bv*+ba" --merge-output-format mp4 -o m2.mp4 http://localhost:9100/dashwebm/v.mpd
[[ "$(codecs m2.mp4)" == "opus vp9 " ]] && ok "unir VP9 + Opus en MP4" || mal "unir VP9 + Opus: $(codecs m2.mp4 2>&1)"

$Y -f "bv*+ba" --merge-output-format mp4 -o m3.mp4 http://localhost:9100/dashav1/v.mpd
[[ "$(codecs m3.mp4)" == "av1 opus " ]] && ok "unir AV1 + Opus en MP4" || mal "unir AV1 + Opus: $(codecs m3.mp4 2>&1)"

$Y -f "ba" -x --audio-format mp3 --audio-quality 320K -o "a1.%(ext)s" http://localhost:9100/dashwebm/v.mpd
[[ "$(codecs a1.mp3)" == "mp3 " ]] && ok "MP3 desde Opus" || mal "MP3 desde Opus: $(codecs a1.mp3 2>&1)"

$Y -f "ba" -x --audio-format mp3 --audio-quality 128K -o "a2.%(ext)s" http://localhost:9100/dash/v.mpd
[[ "$(codecs a2.mp3)" == "mp3 " ]] && ok "MP3 desde AAC" || mal "MP3 desde AAC: $(codecs a2.mp3 2>&1)"

$Y -o h1.mp4 http://localhost:9100/hls/v.m3u8
[[ "$(codecs h1.mp4)" == "aac h264 " ]] && ok "video HLS reparado a MP4" || mal "HLS: $(codecs h1.mp4 2>&1)"

D=$(ffprobe -v error -show_entries format=duration -of csv=p=0 m1.mp4 | cut -d. -f1)
[[ "$D" -ge 5 ]] && ok "duración correcta ($D s)" || mal "duración $D"

pkill -f "http.server 9100"
echo "fallas: $FALLAS"
exit $FALLAS
