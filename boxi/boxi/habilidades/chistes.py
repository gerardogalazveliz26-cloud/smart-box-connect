"""Chistes cortos para decir en voz alta."""

import random

from .base import Habilidad, Intencion, patron

CHISTES = [
    "¿Qué le dice un techo a otro techo? Techo de menos.",
    "¿Por qué el libro de matemáticas estaba triste? Porque tenía demasiados problemas.",
    "¿Qué hace una abeja en el gimnasio? ¡Zumba!",
    "¿Cuál es el café más peligroso del mundo? El ex-preso.",
    "¿Qué le dijo el número uno al número diez? Para ser como yo, tienes que ser sincero.",
    "¿Cómo se despiden los químicos? Ácido un placer.",
    "¿Qué le dice una iguana a su hermana gemela? Somos iguanitas.",
    "¿Por qué los pájaros no usan Facebook? Porque ya tienen Twitter.",
    "¿Qué hace un perro con un taladro? Taladrando.",
    "¿Cómo se dice pañuelo en japonés? Saka-moko.",
    "Le pregunté a mi televisor si quería ser mi amigo. Me cambió de canal.",
    "¿Qué le dijo una caja a otra caja? Tengo muchas cosas guardadas para ti.",
]


class Chistes(Habilidad):
    def __init__(self, ctx):
        super().__init__(ctx)
        self._pendientes: list[str] = []

    def contar(self) -> str:
        if not self._pendientes:
            self._pendientes = random.sample(CHISTES, len(CHISTES))
        return self._pendientes.pop()

    def intenciones(self):
        return [Intencion(patron(r"chiste", r"hazme reir", r"algo gracioso"), lambda m, t: self.contar())]
