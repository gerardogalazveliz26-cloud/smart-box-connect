"""Configuración: valores por defecto + config.toml del usuario."""

import copy
import tomllib
from pathlib import Path

DEFECTO = {
    "palabra_activacion": {
        # "vosk": reconoce "Boxi" en lo que transcribe (no hay que entrenar nada).
        # "openwakeword": modelo entrenado para "Boxi" (más preciso y gasta menos CPU).
        "motor": "vosk",
        "variantes": ["boxi", "boxy", "bocsi", "boksi", "boxie", "voxi", "vocsi", "box i", "box y", "bo xi"],
        "modelo_openwakeword": "modelos/boxi.onnx",
        "umbral": 0.5,
        "segundos_para_orden": 6,
    },
    "oido": {
        "modelo_vosk": "modelos/vosk-model-small-es-0.42",
        "dispositivo": "",
        "motor_transcripcion": "vosk",   # o "whisper" (faster-whisper, más preciso, más lento)
        "modelo_whisper": "base",
    },
    "voz": {
        "motor": "piper",                # piper | espeak | consola
        "modelo_piper": "modelos/es_MX-ald-medium.onnx",
        "velocidad": 1.0,
        "voz_espeak": "es-419",
        "dispositivo": "",
    },
    "ia": {
        "activada": True,
        "modelo": "claude-opus-5-5",
        "esfuerzo": "low",               # low = respuestas más rápidas; medium/high = piensa más
        "busqueda_web": True,
        "olvidar_tras_segundos": 300,
    },
    "clima": {"ciudad": ""},
    "volumen": {"control": "Master", "paso": 10},
    "tv": {"ip": "", "puerto": 5555, "paquete": "com.smartboxconnect.sbctv", "canales": {}},
    "casa": {"url": "", "token": "", "dispositivos": {}},
}

# Claves que son rutas a archivos: se resuelven respecto de la carpeta de config.toml.
_RUTAS = [("palabra_activacion", "modelo_openwakeword"), ("oido", "modelo_vosk"), ("voz", "modelo_piper")]


def _mezclar(base: dict, extra: dict) -> dict:
    for clave, valor in extra.items():
        if isinstance(valor, dict) and isinstance(base.get(clave), dict) and clave not in ("canales", "dispositivos"):
            _mezclar(base[clave], valor)
        else:
            base[clave] = valor
    return base


def cargar(ruta: str | Path | None) -> dict:
    config = copy.deepcopy(DEFECTO)
    carpeta = Path.cwd()
    if ruta:
        ruta = Path(ruta)
        with open(ruta, "rb") as f:
            _mezclar(config, tomllib.load(f))
        carpeta = ruta.resolve().parent
    for seccion, clave in _RUTAS:
        p = Path(config[seccion][clave]).expanduser()
        config[seccion][clave] = str(p if p.is_absolute() else carpeta / p)
    return config
