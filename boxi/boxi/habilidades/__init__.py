"""Registro de habilidades. El orden importa: la primera intención que coincide gana.

Para agregar una habilidad nueva: crea un archivo en esta carpeta con una clase que herede de
`Habilidad` y agrégala a la lista de `cargar`.
"""

from .base import Contexto, Habilidad, Herramienta, Intencion
from .casa import Casa
from .chistes import Chistes
from .clima import Clima
from .hora import Hora
from .sistema import Sistema
from .temporizador import Temporizador
from .tv import TV
from .volumen import Volumen


def cargar(ctx: Contexto) -> list[Habilidad]:
    habilidades: list[Habilidad] = []
    sistema = Sistema(ctx, lambda: [type(h).__name__ for h in habilidades])
    candidatas = [
        sistema,
        Temporizador(ctx),
        TV(ctx),          # antes que Volumen y Casa: "sube el volumen de la tele", "apaga la tele"
        Volumen(ctx),
        Casa(ctx),
        Hora(ctx),
        Clima(ctx),
        Chistes(ctx),
    ]
    habilidades.extend(h for h in candidatas if h.activa)
    return habilidades


__all__ = ["Contexto", "Habilidad", "Herramienta", "Intencion", "cargar"]
