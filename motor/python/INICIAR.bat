@echo off
chcp 65001 >nul
title Descargador de videos
cd /d "%~dp0"

set PY=
where py >nul 2>nul && set PY=py -3
if "%PY%"=="" ( where python >nul 2>nul && set PY=python )
if "%PY%"=="" (
  echo.
  echo  No se encontro Python. Instala Python 3.10 o superior desde https://www.python.org/downloads/
  echo  IMPORTANTE: marca la casilla "Add python.exe to PATH" al instalar.
  echo.
  pause
  exit /b
)

if not exist ".venv\Scripts\python.exe" (
  echo  Primera vez: preparando el entorno, espera unos minutos...
  %PY% -m venv .venv
)
echo  Actualizando yt-dlp (los sitios cambian seguido)...
".venv\Scripts\python.exe" -m pip install -q --upgrade pip
".venv\Scripts\python.exe" -m pip install -q -U -r requirements.txt

".venv\Scripts\python.exe" app.py %*
pause
