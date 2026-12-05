"""Oído de Boxi: escucha el micrófono, detecta "Boxi" y transcribe la orden.

Funciona sin internet con Vosk. Dos formas de detectar la palabra "Boxi":

* motor "vosk" (por defecto): Vosk transcribe todo lo que oye y Boxi busca "boxi" (o cómo lo
  haya escrito el reconocedor: "boxy", "bocsi"…) en el texto. No hay que entrenar nada.
  Se puede decir todo junto ("Boxi, ¿qué hora es?") o primero "Boxi", esperar el sonido y hablar.
* motor "openwakeword": un modelo entrenado solo para "Boxi". Más preciso y usa menos CPU.
"""

from __future__ import annotations

import json
import logging
import queue
import re
import time
from typing import Iterator

from .texto import normalizar

log = logging.getLogger("boxi.oido")

TASA = 16000
BLOQUE = 1280            # 80 ms: el tamaño que espera openWakeWord


def patron_palabra(variantes: list[str]) -> re.Pattern:
    alternativas = sorted({normalizar(v) for v in variantes if v.strip()}, key=len, reverse=True)
    return re.compile(r"\b(?:" + "|".join(re.escape(a) for a in alternativas) + r")\b")


def separar_orden(texto: str, palabra: re.Pattern) -> str | None:
    """Si el texto contiene la palabra de activación, devuelve lo que viene después.

    "boxi que hora es" -> "que hora es"; "boxi" -> ""; "hola que tal" -> None.
    """
    m = palabra.search(normalizar(texto))
    if not m:
        return None
    return normalizar(texto)[m.end():].strip()


class Oido:
    def __init__(self, config: dict, voz):
        import sounddevice as sd
        import vosk

        self.cfg = config
        self.voz = voz
        vosk.SetLogLevel(-1)
        self.modelo = vosk.Model(config["oido"]["modelo_vosk"])
        self.rec = vosk.KaldiRecognizer(self.modelo, TASA)
        self.palabra = patron_palabra(config["palabra_activacion"]["variantes"])
        self.cola: queue.Queue[bytes] = queue.Queue()
        self.stream = sd.RawInputStream(
            samplerate=TASA, blocksize=BLOQUE, dtype="int16", channels=1,
            device=config["oido"]["dispositivo"] or None,
            callback=lambda datos, frames, t, estado: self.cola.put(bytes(datos)),
        )
        self.oww = None
        if config["palabra_activacion"]["motor"] == "openwakeword":
            from openwakeword.model import Model
            self.oww = Model(wakeword_models=[config["palabra_activacion"]["modelo_openwakeword"]],
                             inference_framework="onnx")
        self.whisper = None
        if config["oido"]["motor_transcripcion"] == "whisper":
            from faster_whisper import WhisperModel
            self.whisper = WhisperModel(config["oido"]["modelo_whisper"], device="cpu", compute_type="int8")

    # ---- interno ----

    def _limpiar(self):
        """Descarta lo grabado mientras Boxi hablaba (para que no se escuche a sí misma)."""
        while not self.cola.empty():
            try:
                self.cola.get_nowait()
            except queue.Empty:
                break
        self.rec.Reset()
        if self.oww is not None:
            self.oww.reset()

    def _transcribir_whisper(self, audio: bytes) -> str:
        import numpy as np
        muestras = np.frombuffer(audio, dtype=np.int16).astype(np.float32) / 32768.0
        segmentos, _ = self.whisper.transcribe(muestras, language="es", beam_size=1)
        return " ".join(s.text for s in segmentos).strip()

    def _detecto_oww(self, bloque: bytes) -> bool:
        import numpy as np
        puntajes = self.oww.predict(np.frombuffer(bloque, dtype=np.int16))
        return max(puntajes.values(), default=0) >= self.cfg["palabra_activacion"]["umbral"]

    # ---- API pública ----

    def ordenes(self, solo_mostrar: bool = False) -> Iterator[str]:
        """Genera cada orden dicha después de "Boxi". Con solo_mostrar, imprime todo lo que oye."""
        espera = self.cfg["palabra_activacion"]["segundos_para_orden"]
        esperando_orden = False
        limite = 0.0
        audio_frase = bytearray()     # audio de la frase actual (para Whisper)
        with self.stream:
            log.info("Escuchando…")
            while True:
                bloque = self.cola.get()
                if self.voz.hablando.is_set():
                    self._limpiar()
                    audio_frase.clear()
                    continue

                if self.oww is not None and not esperando_orden:
                    if self._detecto_oww(bloque):
                        if solo_mostrar:
                            print("¡Detecté Boxi!", flush=True)
                            self.oww.reset()
                            continue
                        self.voz.sonido("escucho")
                        self._limpiar()
                        audio_frase.clear()
                        esperando_orden, limite = True, time.time() + espera
                    continue

                audio_frase.extend(bloque)
                if not self.rec.AcceptWaveform(bloque):
                    parcial = json.loads(self.rec.PartialResult()).get("partial", "")
                    if esperando_orden and not parcial and time.time() > limite:
                        esperando_orden = False
                        self.voz.sonido("nada")
                        self._limpiar()
                        audio_frase.clear()
                    continue

                texto = json.loads(self.rec.Result()).get("text", "")
                audio, audio_frase = bytes(audio_frase), bytearray()
                if not texto:
                    continue
                if solo_mostrar:
                    marca = "  <- ¡detecté la palabra!" if separar_orden(texto, self.palabra) is not None else ""
                    print(f"Oí: {texto}{marca}", flush=True)
                    continue

                orden = separar_orden(texto, self.palabra)
                if not esperando_orden:
                    if orden is None:
                        continue          # conversación normal de la casa: no era para Boxi
                    if not orden:         # solo dijo "Boxi": suena y espera la orden
                        self.voz.sonido("escucho")
                        self._limpiar()
                        esperando_orden, limite = True, time.time() + espera
                        continue
                if self.whisper is not None:
                    # Whisper entiende mejor la frase; Vosk ya decidió que era para Boxi.
                    texto = self._transcribir_whisper(audio) or texto
                    orden = separar_orden(texto, self.palabra)
                if orden is None:
                    orden = normalizar(texto)

                esperando_orden = False
                log.info("Orden: %s", orden)
                yield orden
                self._limpiar()
