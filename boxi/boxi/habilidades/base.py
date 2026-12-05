"""Piezas comunes de las habilidades de Boxi.

Cada habilidad ofrece dos cosas:

* **Intenciones**: frases que Boxi entiende sola, sin internet (expresiones regulares sobre
  el texto normalizado). Son rápidas y gratis.
* **Herramientas**: las mismas acciones descritas para Claude, que las usa cuando la frase
  no coincide con ninguna intención ("quiero ver fútbol", "despiértame en un rato").
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from typing import Any, Callable


@dataclass
class Intencion:
    patron: re.Pattern
    # Recibe el resultado de la búsqueda y el texto normalizado completo.
    # Devuelve la respuesta hablada, "" para no decir nada, o None si al final no le corresponde.
    accion: Callable[[re.Match, str], str | None]


@dataclass
class Herramienta:
    nombre: str
    descripcion: str
    funcion: Callable[..., str]
    parametros: dict[str, Any] = field(default_factory=dict)
    requeridos: list[str] = field(default_factory=list)

    def para_api(self) -> dict:
        return {
            "name": self.nombre,
            "description": self.descripcion,
            "input_schema": {
                "type": "object",
                "properties": self.parametros,
                "required": self.requeridos,
            },
        }


@dataclass
class Contexto:
    config: dict
    # Interrumpe lo que pase y dice algo con sonido de alarma (temporizadores).
    anunciar: Callable[[str], None] = lambda texto: print(f"[anuncio] {texto}")


class Habilidad:
    """Clase base. Una habilidad se desactiva devolviendo False en `activa`."""

    def __init__(self, ctx: Contexto):
        self.ctx = ctx

    @property
    def activa(self) -> bool:
        return True

    def intenciones(self) -> list[Intencion]:
        return []

    def herramientas(self) -> list[Herramienta]:
        return []


def patron(*frases: str) -> re.Pattern:
    """Une varias expresiones como alternativas que deben empezar y terminar en palabra completa."""
    return re.compile(r"\b(?:" + "|".join(frases) + r")\b")
