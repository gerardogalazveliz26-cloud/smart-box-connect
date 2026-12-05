"""Cerebro en la nube: Claude responde lo que las habilidades locales no entienden.

Claude recibe las mismas acciones de las habilidades como herramientas, así que también
puede cumplir órdenes dichas de forma libre ("quiero ver deportes", "avísame en un ratito").
"""

from __future__ import annotations

import logging
import time
from datetime import datetime

from .habilidades.base import Herramienta
from .habilidades.hora import DIAS, MESES
from .texto import para_voz

log = logging.getLogger("boxi.ia")

# Fijo a propósito: si cambia entre pedidos se pierde la caché del prompt.
SISTEMA = """Eres Boxi, la asistente de voz de Smart Box Connect. Vives en un parlante en la casa \
del usuario y todo lo que escribes se lee en voz alta.

Cómo responder:
- Español latinoamericano, cálido y directo. Habla de "tú".
- Respuestas cortas: una a tres oraciones. Si el tema da para más, resume y ofrece ampliar.
- Solo texto para leer en voz alta: sin listas, viñetas, markdown, emojis, enlaces ni tablas.
- Escribe los números como se dicen cuando ayude a pronunciarlos bien.
- Si una herramienta puede hacer lo que piden, úsala en vez de explicar cómo hacerlo.
- Si no puedes hacer algo, dilo en una oración.
- Cada mensaje del usuario empieza con la fecha y hora actual entre corchetes; úsala si hace falta \
y no la repitas si no te la piden.
- Lo que escribe el usuario viene de un reconocedor de voz y puede tener errores: interpreta la \
intención más probable. Si de verdad no se entiende, pide que lo repita."""

MAX_VUELTAS = 8


def _marca_de_tiempo() -> str:
    ahora = datetime.now()
    return f"[{DIAS[ahora.weekday()]} {ahora.day} de {MESES[ahora.month - 1]} de {ahora.year}, {ahora:%H:%M}]"


class CerebroClaude:
    def __init__(self, config: dict, herramientas: list[Herramienta], cliente=None):
        import anthropic

        self._anthropic = anthropic
        self.cfg = config["ia"]
        self.cliente = cliente or anthropic.Anthropic()
        self.herramientas = {h.nombre: h for h in herramientas}
        self.tools: list[dict] = [h.para_api() for h in herramientas]
        if self.cfg.get("busqueda_web"):
            self.tools.append({"type": "web_search_20260318", "name": "web_search", "max_uses": 3})
        self._olvidar()

    def _olvidar(self):
        # La conversación solo se agrega al final, nunca se edita: así lo exige el modelo para
        # reutilizar su razonamiento, y así funciona la caché. Para "olvidar" se empieza de cero.
        self.historial: list[dict] = []
        self.contenedor: str | None = None
        self.ultimo = 0.0

    def preguntar(self, texto: str) -> str:
        if time.time() - self.ultimo > self.cfg["olvidar_tras_segundos"]:
            self._olvidar()
        self.ultimo = time.time()
        self.historial.append({"role": "user", "content": f"{_marca_de_tiempo()} {texto}"})
        a = self._anthropic
        try:
            return self._conversar()
        except a.AuthenticationError:
            self._olvidar()
            return "No puedo conectarme a mi cerebro en la nube: revisa la clave de Anthropic."
        except a.RateLimitError:
            self._olvidar()
            return "Estoy recibiendo demasiadas preguntas. Inténtalo en un momento."
        except a.APIStatusError as e:
            log.error("Error de la API (%s): %s", e.status_code, e.message)
            self._olvidar()
            return "Tuve un problema para pensar la respuesta. Inténtalo de nuevo."
        except a.APIConnectionError:
            self._olvidar()
            return "No tengo conexión a internet ahora mismo."
        except TypeError as e:
            if "authentication" not in str(e):
                raise
            self._olvidar()   # el SDK no encontró credenciales (ni ANTHROPIC_API_KEY ni ant auth login)
            return "Para responder eso necesito mi cerebro en la nube, y todavía no tengo credenciales de Anthropic."

    def _conversar(self) -> str:
        for _ in range(MAX_VUELTAS):
            extra = {"container": self.contenedor} if self.contenedor else {}
            r = self.cliente.beta.messages.create(
                model=self.cfg["modelo"],
                max_tokens=16000,
                system=SISTEMA,
                tools=self.tools,
                messages=self.historial,
                output_config={"effort": self.cfg["esfuerzo"]},
                cache_control={"type": "ephemeral"},
                # Si el modelo declina por política, la API reintenta con el modelo de respaldo.
                betas=["server-side-fallback-2026-07-01"],
                fallbacks="default",
                **extra,
            )
            if getattr(r, "container", None):
                self.contenedor = r.container.id

            if r.stop_reason == "refusal":
                self._olvidar()
                return "Prefiero no responder eso."

            self.historial.append({"role": "assistant", "content": r.content})

            if r.stop_reason == "pause_turn":       # la búsqueda web sigue trabajando
                continue
            resultados = self._usar_herramientas(r.content) if r.stop_reason == "tool_use" else []
            if resultados:
                self.historial.append({"role": "user", "content": resultados})
                continue

            texto = " ".join(b.text for b in r.content if b.type == "text")
            if r.stop_reason == "max_tokens":
                log.warning("Respuesta cortada por max_tokens")
            return para_voz(texto) or "Listo."

        self._olvidar()
        return "Me enredé con eso. ¿Me lo pides de otra forma?"

    def _usar_herramientas(self, contenido) -> list[dict]:
        resultados = []
        for bloque in contenido:
            if bloque.type != "tool_use":
                continue
            h = self.herramientas.get(bloque.name)
            try:
                if h is None:
                    raise ValueError(f"herramienta desconocida: {bloque.name}")
                datos = bloque.input if isinstance(bloque.input, dict) else {}
                log.info("Herramienta %s %s", bloque.name, datos)
                salida, error = h.funcion(**datos) or "Hecho.", False
            except Exception as e:   # el error vuelve a Claude para que lo explique o corrija
                log.exception("Falló la herramienta %s", bloque.name)
                salida, error = f"Error: {e}", True
            resultados.append({"type": "tool_result", "tool_use_id": bloque.id,
                               "content": salida, "is_error": error})
        return resultados
