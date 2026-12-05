"""Hora y fecha."""

from datetime import datetime

from ..numeros import en_palabras
from .base import Habilidad, Intencion, patron

DIAS = ["lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"]
MESES = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
         "septiembre", "octubre", "noviembre", "diciembre"]


def hora_hablada(ahora: datetime) -> str:
    h, m = ahora.hour, ahora.minute
    h12 = h % 12 or 12
    inicio = "Es la una" if h12 == 1 else f"Son las {en_palabras(h12, 'a')}"
    if m == 0:
        minutos = " en punto"
    elif m == 15:
        minutos = " y cuarto"
    elif m == 30:
        minutos = " y media"
    else:
        minutos = f" y {en_palabras(m)}"
    if h < 6:
        parte = "de la madrugada"
    elif h < 12:
        parte = "de la mañana"
    elif h < 20:
        parte = "de la tarde"
    else:
        parte = "de la noche"
    return f"{inicio}{minutos} {parte}."


def fecha_hablada(ahora: datetime) -> str:
    return (f"Hoy es {DIAS[ahora.weekday()]} {en_palabras(ahora.day)} "
            f"de {MESES[ahora.month - 1]} de {en_palabras(ahora.year)}.")


class Hora(Habilidad):
    def __init__(self, ctx, reloj=datetime.now):
        super().__init__(ctx)
        self.reloj = reloj

    def intenciones(self):
        return [
            Intencion(patron(r"que hora es", r"dime la hora", r"que horas son", r"me dices la hora"),
                      lambda m, t: hora_hablada(self.reloj())),
            Intencion(patron(r"que (?:dia|fecha) es", r"a cuanto estamos", r"que dia estamos",
                             r"dime la fecha"),
                      lambda m, t: fecha_hablada(self.reloj())),
        ]
