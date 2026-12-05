#!/usr/bin/env bash
# Instala Boxi en una Raspberry Pi (Raspberry Pi OS Bookworm) o en cualquier Linux con Debian.
#
#   ./instalar.sh             # instala dependencias, modelos de voz y config.toml
#   ./instalar.sh --servicio  # además deja a Boxi arrancando sola al encender
set -euo pipefail
cd "$(dirname "$0")"
CARPETA="$(pwd)"

VOSK="vosk-model-small-es-0.42"
VOZ="es_MX-ald-medium"

echo "==> Paquetes del sistema"
sudo apt-get update
sudo apt-get install -y python3-venv python3-dev libportaudio2 alsa-utils espeak-ng adb unzip curl

echo "==> Entorno de Python"
[ -d .venv ] || python3 -m venv .venv
.venv/bin/pip install --upgrade pip
.venv/bin/pip install -r requirements.txt

echo "==> Modelos"
mkdir -p modelos
if [ ! -d "modelos/$VOSK" ]; then
  curl -L -o /tmp/vosk.zip "https://alphacephei.com/vosk/models/$VOSK.zip"
  unzip -q /tmp/vosk.zip -d modelos
  rm /tmp/vosk.zip
fi
if [ ! -f "modelos/$VOZ.onnx" ]; then
  .venv/bin/python -m piper_tts.download_voices "$VOZ" --download-dir modelos
fi

[ -f config.toml ] || cp config.ejemplo.toml config.toml
[ -f .env ] || { printf '# ANTHROPIC_API_KEY=\n# BOXI_HA_TOKEN=\n' > .env; chmod 600 .env; }

if [ "${1:-}" = "--servicio" ]; then
  echo "==> Servicio de arranque"
  sed -e "s|USUARIO|$USER|g" -e "s|CARPETA|$CARPETA|g" boxi.service | sudo tee /etc/systemd/system/boxi.service > /dev/null
  sudo systemctl daemon-reload
  sudo systemctl enable --now boxi
  echo "Boxi quedó corriendo. Ver mensajes: journalctl -u boxi -f"
fi

cat <<EOF

Listo. Próximos pasos:
  1. Edita config.toml (ciudad, TV Box, Home Assistant).
  2. Para el cerebro con Claude: ant auth login   (o pon ANTHROPIC_API_KEY en .env)
  3. Prueba sin micrófono:   .venv/bin/python -m boxi --texto
     Prueba el micrófono:    .venv/bin/python -m boxi --oir
     Modo parlante:          .venv/bin/python -m boxi
EOF
