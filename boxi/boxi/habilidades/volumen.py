"""Volumen del propio parlante de Boxi (ALSA, con amixer)."""

import re
import shutil
import subprocess

from ..numeros import en_palabras, extraer_numero
from .base import Habilidad, Herramienta, Intencion, patron


def _amixer(*args: str) -> str:
    r = subprocess.run(["amixer", *args], capture_output=True, text=True, timeout=5)
    if r.returncode != 0:
        raise RuntimeError(r.stderr.strip() or "amixer falló")
    return r.stdout


class Volumen(Habilidad):
    def __init__(self, ctx, amixer=_amixer):
        super().__init__(ctx)
        self._amixer = amixer

    @property
    def activa(self):
        return self._amixer is not _amixer or shutil.which("amixer") is not None

    def _control(self):
        return self.ctx.config["volumen"]["control"]

    def ajustar(self, accion: str, nivel: int | None = None) -> str:
        paso = int(self.ctx.config["volumen"]["paso"])
        if accion == "subir":
            arg = f"{paso}%+"
        elif accion == "bajar":
            arg = f"{paso}%-"
        elif accion == "fijar" and nivel is not None:
            arg = f"{max(0, min(100, int(nivel)))}%"
        else:
            return "¿A cuánto pongo el volumen?"
        salida = self._amixer("sset", self._control(), arg)
        m = re.search(r"\[(\d+)%\]", salida)
        if m:
            return f"Volumen al {en_palabras(int(m.group(1)))} por ciento."
        return "Listo."

    def _fijar_desde_frase(self, m, texto):
        n = extraer_numero(texto)
        if n is None:
            return None
        return self.ajustar("fijar", n)

    def intenciones(self):
        return [
            Intencion(patron(r"(?:sube|subele|aumenta|mas) (?:el |un poco el |un poco )?(?:volumen|fuerte)",
                             r"habla mas fuerte", r"no te escucho"),
                      lambda m, t: self.ajustar("subir")),
            Intencion(patron(r"(?:baja|bajale|disminuye) (?:el |un poco el |un poco )?(?:volumen)",
                             r"habla mas (?:bajo|despacio)", r"mas bajito"),
                      lambda m, t: self.ajustar("bajar")),
            Intencion(patron(r"(?:pon|deja|ajusta|cambia) (?:el )?volumen (?:al|a|en)"),
                      self._fijar_desde_frase),
        ]

    def herramientas(self):
        return [Herramienta(
            "volumen_parlante",
            "Sube, baja o fija el volumen del parlante de Boxi (no el de la TV).",
            lambda accion, nivel=None: self.ajustar(accion, nivel),
            {
                "accion": {"type": "string", "enum": ["subir", "bajar", "fijar"]},
                "nivel": {"type": "integer", "description": "0 a 100; solo con accion=fijar."},
            },
            ["accion"],
        )]
