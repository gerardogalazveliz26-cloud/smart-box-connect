"""Temporizadores: "Boxi, pon un temporizador de cinco minutos"."""

import threading
import time
from dataclasses import dataclass

from ..numeros import duracion_en_palabras, extraer_duracion
from .base import Habilidad, Herramienta, Intencion, patron


@dataclass
class _Temporizador:
    segundos: int
    termina: float
    nombre: str
    hilo: threading.Timer


class Temporizador(Habilidad):
    def __init__(self, ctx):
        super().__init__(ctx)
        self._activos: list[_Temporizador] = []
        self._lock = threading.Lock()

    # ---- acciones ----

    def poner(self, segundos: int, nombre: str = "") -> str:
        segundos = int(segundos)
        if segundos <= 0 or segundos > 24 * 3600:
            return "Puedo poner temporizadores de un segundo hasta veinticuatro horas."
        nombre = (nombre or "").strip()
        dicho = duracion_en_palabras(segundos)
        t = _Temporizador(segundos, time.time() + segundos, nombre, None)  # type: ignore[arg-type]
        t.hilo = threading.Timer(segundos, self._sonar, args=(t,))
        t.hilo.daemon = True
        with self._lock:
            self._activos.append(t)
        t.hilo.start()
        return f"Listo, temporizador {'de ' + nombre + ' ' if nombre else ''}de {dicho}."

    def _sonar(self, t: _Temporizador):
        with self._lock:
            if t in self._activos:
                self._activos.remove(t)
        que = f"de {t.nombre}" if t.nombre else f"de {duracion_en_palabras(t.segundos)}"
        self.ctx.anunciar(f"¡Terminó el temporizador {que}!")

    def cancelar(self) -> str:
        with self._lock:
            activos, self._activos = self._activos, []
        for t in activos:
            t.hilo.cancel()
        if not activos:
            return "No hay temporizadores activos."
        return "Cancelé el temporizador." if len(activos) == 1 else f"Cancelé {len(activos)} temporizadores."

    def cuanto_falta(self) -> str:
        with self._lock:
            activos = sorted(self._activos, key=lambda t: t.termina)
        if not activos:
            return "No hay temporizadores activos."
        partes = []
        for t in activos:
            resto = max(1, round(t.termina - time.time()))
            partes.append(f"{duracion_en_palabras(resto)}{' para ' + t.nombre if t.nombre else ''}")
        return "Faltan " + "; y ".join(partes) + "."

    # ---- voz y Claude ----

    def _desde_frase(self, m, texto):
        segundos = extraer_duracion(texto)
        if not segundos:
            return "¿De cuánto tiempo pongo el temporizador?"
        return self.poner(segundos)

    def intenciones(self):
        return [
            Intencion(patron(r"(?:cancela|quita|borra|para|deten|apaga)(?: el| los| todos los)? (?:temporizador|temporizadores|timer)"),
                      lambda m, t: self.cancelar()),
            Intencion(patron(r"cuanto (?:le )?(?:falta|queda)", r"cuanto tiempo (?:le )?(?:falta|queda)"),
                      lambda m, t: self.cuanto_falta()),
            Intencion(patron(r"(?:temporizador|timer|cronometro|cuenta regresiva)",
                             r"avisame en", r"avisame cuando pasen"),
                      self._desde_frase),
        ]

    def herramientas(self):
        return [
            Herramienta(
                "poner_temporizador",
                "Pone un temporizador que suena y avisa en voz alta cuando termina.",
                lambda segundos, nombre="": self.poner(segundos, nombre),
                {
                    "segundos": {"type": "integer", "description": "Duración en segundos (1 a 86400)."},
                    "nombre": {"type": "string", "description": "Para qué es, si el usuario lo dijo (p. ej. 'los fideos'). Vacío si no."},
                },
                ["segundos"],
            ),
            Herramienta("cancelar_temporizadores", "Cancela todos los temporizadores activos.",
                        lambda: self.cancelar()),
            Herramienta("consultar_temporizadores", "Dice cuánto le falta a cada temporizador activo.",
                        lambda: self.cuanto_falta()),
        ]
