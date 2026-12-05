"""Boca de Boxi: convierte texto en voz (Piper, sin internet) y reproduce sonidos cortos."""

from __future__ import annotations

import io
import logging
import math
import shutil
import struct
import subprocess
import threading
import wave

log = logging.getLogger("boxi.voz")

TASA_SONIDOS = 22050


def _tono(notas: list[tuple[float, float]], volumen: float = 0.35) -> bytes:
    """PCM 16 bits mono a partir de (frecuencia Hz, duración s). Frecuencia 0 = silencio."""
    muestras = []
    for frec, dur in notas:
        n = int(TASA_SONIDOS * dur)
        rampa = max(1, int(TASA_SONIDOS * 0.01))
        for i in range(n):
            env = min(1.0, i / rampa, (n - i) / rampa)
            v = math.sin(2 * math.pi * frec * i / TASA_SONIDOS) if frec else 0.0
            muestras.append(int(32767 * volumen * env * v))
    return struct.pack(f"<{len(muestras)}h", *muestras)


SONIDOS = {
    "escucho": [(880, 0.08), (1320, 0.12)],                  # dijiste "Boxi"
    "listo": [(1320, 0.07), (0, 0.03), (1760, 0.09)],        # orden cumplida sin respuesta hablada
    "nada": [(660, 0.09), (440, 0.14)],                      # no escuchó ninguna orden
    "alarma": [(1760, 0.12), (0, 0.06)] * 3 + [(0, 0.3)] + [(1760, 0.12), (0, 0.06)] * 3,
}


class Voz:
    def __init__(self, config: dict):
        self.cfg = config["voz"]
        self.motor = self.cfg["motor"]
        self.hablando = threading.Event()     # el oído ignora el micrófono mientras está activo
        self._lock = threading.Lock()
        self._piper = None
        self._sd = None
        try:
            import sounddevice
            self._sd = sounddevice
        except (ImportError, OSError):
            log.info("sounddevice no disponible; reproduzco con aplay")
        if self.motor == "piper":
            try:
                try:
                    from piper_tts import PiperVoice
                except ImportError:
                    from piper import PiperVoice
                self._piper = PiperVoice.load(self.cfg["modelo_piper"])
            except Exception as e:
                log.warning("No pude cargar Piper (%s); uso espeak-ng", e)
                self.motor = "espeak" if shutil.which("espeak-ng") else "consola"

    # ---- API pública ----

    def decir(self, texto: str) -> None:
        if not texto:
            return
        print(f"Boxi: {texto}", flush=True)
        if self.motor == "consola":
            return
        with self._lock:
            self.hablando.set()
            try:
                if self.motor == "piper":
                    pcm, tasa = self._sintetizar_piper(texto)
                    self._reproducir(pcm, tasa)
                else:
                    subprocess.run(["espeak-ng", "-v", self.cfg["voz_espeak"],
                                    "-s", str(int(160 * self.cfg["velocidad"])), texto], check=False)
            except Exception:
                log.exception("No pude hablar")
            finally:
                self.hablando.clear()

    def sonido(self, nombre: str) -> None:
        if self.motor == "consola":
            print(f"[{nombre}]", flush=True)
            return
        with self._lock:
            self.hablando.set()
            try:
                self._reproducir(_tono(SONIDOS[nombre]), TASA_SONIDOS)
            except Exception:
                log.exception("No pude reproducir el sonido %s", nombre)
            finally:
                self.hablando.clear()

    def anunciar(self, texto: str) -> None:
        """Para avisos que llegan solos (temporizadores): alarma y luego el texto."""
        self.sonido("alarma")
        self.decir(texto)

    # ---- interno ----

    def _sintetizar_piper(self, texto: str) -> tuple[bytes, int]:
        try:
            from piper_tts.config import SynthesisConfig
        except ImportError:
            from piper.config import SynthesisConfig
        ajustes = SynthesisConfig(length_scale=1.0 / float(self.cfg["velocidad"]))
        buf = io.BytesIO()
        with wave.open(buf, "wb") as w:
            self._piper.synthesize_wav(texto, w, syn_config=ajustes)
        buf.seek(0)
        with wave.open(buf, "rb") as w:
            return w.readframes(w.getnframes()), w.getframerate()

    def _reproducir(self, pcm: bytes, tasa: int) -> None:
        pcm += bytes(int(tasa * 0.15) * 2)   # un poco de silencio para no cortar la última sílaba
        if self._sd is not None:
            dispositivo = self.cfg["dispositivo"] or None
            with self._sd.RawOutputStream(samplerate=tasa, channels=1, dtype="int16", device=dispositivo) as s:
                s.write(pcm)
            return
        buf = io.BytesIO()
        with wave.open(buf, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(tasa)
            w.writeframes(pcm)
        args = ["aplay", "-q"] + (["-D", self.cfg["dispositivo"]] if self.cfg["dispositivo"] else []) + ["-"]
        subprocess.run(args, input=buf.getvalue(), check=False)
