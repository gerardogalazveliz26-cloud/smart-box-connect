"""Decide quién responde: primero las habilidades locales (rápidas, sin internet), luego Claude."""

import logging

from .habilidades import Habilidad
from .texto import normalizar

log = logging.getLogger("boxi.cerebro")

SIN_IA = ("Todavía no sé responder eso. Puedo decirte la hora, el clima, poner un temporizador "
          "o contarte un chiste.")


class Cerebro:
    def __init__(self, habilidades: list[Habilidad], ia=None):
        self.habilidades = habilidades
        self.intenciones = [(type(h).__name__, i) for h in habilidades for i in h.intenciones()]
        self.ia = ia

    def responder(self, texto: str) -> str:
        """Devuelve lo que Boxi debe decir. "" significa responder solo con el sonido de "listo"."""
        normal = normalizar(texto)
        if not normal:
            return ""
        for nombre, intencion in self.intenciones:
            m = intencion.patron.search(normal)
            if not m:
                continue
            try:
                respuesta = intencion.accion(m, normal)
            except Exception:
                log.exception("Falló la habilidad %s con %r", nombre, texto)
                return "Tuve un problema con eso."
            if respuesta is not None:
                log.info("Respondió %s", nombre)
                return respuesta
        if self.ia is not None:
            log.info("Le pregunto a Claude")
            return self.ia.preguntar(texto)
        return SIN_IA
