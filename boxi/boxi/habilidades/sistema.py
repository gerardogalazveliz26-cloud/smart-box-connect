"""Frases sobre Boxi misma: presentarse, ayuda, gracias, "para"."""

import re

from .base import Habilidad, Intencion, patron


class Sistema(Habilidad):
    def __init__(self, ctx, nombres_habilidades=lambda: []):
        super().__init__(ctx)
        self._nombres = nombres_habilidades

    def ayuda(self) -> str:
        cosas = ["decirte la hora", "poner temporizadores", "darte el clima", "contarte un chiste"]
        activas = self._nombres()
        if "TV" in activas:
            cosas.append("cambiar los canales de la tele")
        if "Casa" in activas:
            cosas.append("encender y apagar las luces")
        if "Volumen" in activas:
            cosas.append("subir o bajar mi volumen")
        if self.ctx.config["ia"]["activada"]:
            cosas.append("responder casi cualquier pregunta")
        return "Puedo " + ", ".join(cosas[:-1]) + " y " + cosas[-1] + "."

    def intenciones(self):
        return [
            # "Boxi, para" / "cállate": solo si es la frase entera, para no chocar con "para qué sirve…".
            Intencion(re.compile(r"^(?:para|detente|callate|silencio|nada|olvidalo|cancela|deja)$"),
                      lambda m, t: ""),
            Intencion(patron(r"quien eres", r"como te llamas", r"que eres"),
                      lambda m, t: "Soy Boxi, la asistente de voz de Smart Box Connect."),
            Intencion(patron(r"que (?:puedes|sabes) hacer", r"en que me (?:puedes )?ayudar", r"^ayuda$"),
                      lambda m, t: self.ayuda()),
            Intencion(re.compile(r"^(?:muchas )?gracias(?: boxi)?$"), lambda m, t: "¡De nada!"),
        ]
