#!/bin/bash
# Compila un ffmpeg mínimo: solo lo que el Descargador necesita
# (unir audio y video, convertir a MP3, reparar HLS). Uso: compilar.sh linux|windows
set -euo pipefail
DESTINO=$1
RAIZ=$PWD/compilacion-$DESTINO
PREFIJO=$RAIZ/prefijo
mkdir -p $RAIZ $PREFIJO
cd $RAIZ

# --- LAME (codificador MP3) ---
if [ ! -d lame-3.100 ]; then
  curl -sSfL -o lame.tar.gz https://deb.debian.org/debian/pool/main/l/lame/lame_3.100.orig.tar.gz \
    || curl -sSfL -o lame.tar.gz https://downloads.sourceforge.net/project/lame/lame/3.100/lame-3.100.tar.gz
  tar xzf lame.tar.gz
fi
cd lame-3.100
HOST=""
[ "$DESTINO" = windows ] && HOST="--host=x86_64-w64-mingw32"
./configure $HOST --prefix=$PREFIJO --enable-static --disable-shared --disable-frontend --disable-decoder --disable-gtktest -q
make -j$(nproc) -s && make install -s
cd ..

# --- FFmpeg ---
[ -d FFmpeg ] || git clone -q --depth 1 --branch n7.1.1 https://github.com/FFmpeg/FFmpeg.git
cd FFmpeg
OPCIONES=(
  --disable-everything --disable-autodetect --disable-doc --disable-debug --disable-network
  --disable-ffplay --disable-ffprobe --disable-avdevice --disable-postproc
  --enable-small --enable-swresample --enable-libmp3lame
  --enable-protocol=file,pipe
  --enable-demuxer=mov,matroska,mp3,aac,mpegts,ogg,flv,wav,flac,m4v,h264,hevc,ac3,eac3,concat,ffmetadata,webvtt,srt,ass
  --enable-muxer=mp4,mov,ipod,mp3,matroska,webm,adts,ogg,opus,flac,wav,mpegts,ffmetadata,null
  --enable-decoder=aac,aac_latm,mp3,mp3float,opus,vorbis,flac,alac,ac3,eac3,pcm_s16le,pcm_s24le,pcm_f32le,h264,hevc,vp8,vp9,av1
  --enable-encoder=libmp3lame,pcm_s16le
  --enable-parser=aac,aac_latm,h264,hevc,vp8,vp9,av1,opus,vorbis,mpegaudio,flac,ac3
  --enable-bsf=aac_adtstoasc,h264_mp4toannexb,hevc_mp4toannexb,extract_extradata,vp9_superframe,vp9_superframe_split,av1_frame_split,null,setts,dump_extra
  --enable-filter=aresample,aformat,anull,null,atrim,trim,format,volume,copy,acopy
  --extra-cflags=-I$PREFIJO/include --extra-ldflags=-L$PREFIJO/lib
)
if [ "$DESTINO" = windows ]; then
  OPCIONES+=(--target-os=mingw32 --arch=x86_64 --cross-prefix=x86_64-w64-mingw32- --extra-ldflags=-static)
else
  OPCIONES+=(--extra-ldflags=-static)
fi
./configure "${OPCIONES[@]}" > ../configure.log || { tail -40 ffbuild/config.log; exit 1; }
make -j$(nproc) -s
if [ "$DESTINO" = windows ]; then
  x86_64-w64-mingw32-strip ffmpeg.exe
  cp ffmpeg.exe $RAIZ/ffmpeg-ligero-win64.exe
  echo "DLL que necesita:"; x86_64-w64-mingw32-objdump -p ffmpeg.exe | grep "DLL Name" || true
else
  strip ffmpeg
  cp ffmpeg $RAIZ/ffmpeg-ligero-linux
fi
ls -la $RAIZ/ffmpeg-ligero-*
