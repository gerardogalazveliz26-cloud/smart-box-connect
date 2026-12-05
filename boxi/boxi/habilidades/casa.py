"""Casa inteligente con Home Assistant: "Boxi, enciende la luz de la sala".

Los nombres que entiende Boxi se definen en config.toml, en [casa.dispositivos].
"""

import json
import os
import re
import urllib.request

from ..texto import normalizar
from .base import Habilidad, Herramienta, Intencion, patron


def _llamar_servicio(url: str, token: str, servicio: str, entidad: str) -> None:
    pedido = urllib.request.Request(
        f"{url.rstrip('/')}/api/services/homeassistant/{servicio}",
        data=json.dumps({"entity_id": entidad}).encode(),
        headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(pedido, timeout=8):
        pass


class Casa(Habilidad):
    def __init__(self, ctx, llamar=_llamar_servicio):
        super().__init__(ctx)
        self._llamar = llamar

    @property
    def cfg(self):
        return self.ctx.config["casa"]

    @property
    def _token(self):
        return os.environ.get("BOXI_HA_TOKEN") or self.cfg.get("token", "")

    @property
    def activa(self):
        return bool(self.cfg.get("url") and self._token and self.cfg.get("dispositivos"))

    def _dispositivos(self) -> dict[str, str]:
        return {normalizar(k): v for k, v in self.cfg["dispositivos"].items()}

    def cambiar(self, nombre: str, accion: str) -> str:
        dispositivos = self._dispositivos()
        entidad = dispositivos.get(normalizar(nombre))
        if not entidad:
            return f"No conozco {nombre}. Conozco: {', '.join(dispositivos)}."
        servicio = {"encender": "turn_on", "apagar": "turn_off", "alternar": "toggle"}.get(accion)
        if not servicio:
            return "Solo puedo encender, apagar o alternar."
        try:
            self._llamar(self.cfg["url"], self._token, servicio, entidad)
        except OSError as e:
            return f"No pude hablar con Home Assistant: {e}"
        return ""   # basta con el sonido de confirmación

    def _desde_frase(self, m, texto):
        accion = "apagar" if m.group(1) in ("apaga", "desactiva") else "encender"
        resto = texto[m.end():]
        # El nombre configurado más largo que aparezca en la frase ("luz de la sala" gana a "luz").
        candidatos = [n for n in self._dispositivos() if re.search(rf"\b{re.escape(n)}\b", resto)]
        if not candidatos:
            return None
        return self.cambiar(max(candidatos, key=len), accion)

    def intenciones(self):
        return [Intencion(patron(r"(enciende|prende|apaga|activa|desactiva)"), self._desde_frase)]

    def herramientas(self):
        nombres = list(self.cfg["dispositivos"])
        return [Herramienta(
            "casa_dispositivo",
            "Enciende o apaga un dispositivo de la casa (luces, enchufes) por Home Assistant.",
            lambda nombre, accion: self.cambiar(nombre, accion) or "Hecho.",
            {
                "nombre": {"type": "string", "enum": nombres},
                "accion": {"type": "string", "enum": ["encender", "apagar", "alternar"]},
            },
            ["nombre", "accion"],
        )]
