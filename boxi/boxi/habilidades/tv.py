"""Control del TV Box con SBC TV por la red (ADB): "Boxi, pon el canal doce", "pon ESPN".

Requiere activar la depuración ADB por red en el TV Box (ver README). Boxi envía las mismas
teclas que el control remoto: los dígitos marcan el canal (SBC TV lo abre a los 1,5 s).
"""

import logging
import re
import shutil
import subprocess
import threading

from ..numeros import en_palabras, extraer_numero
from ..texto import normalizar
from .base import Habilidad, Herramienta, Intencion, patron

log = logging.getLogger("boxi.tv")

# Códigos de tecla de Android (KeyEvent).
TECLAS = {
    "siguiente": 166,      # CH+
    "anterior": 167,       # CH−
    "subir_volumen": 24,
    "bajar_volumen": 25,
    "silenciar": 164,
    "pausa": 85,           # reproducir / pausar
    "info": 165,
    "favorito": 185,       # tecla amarilla: agrega o quita de favoritos en SBC TV
    "atras": 4,
    "inicio": 3,
    "encender_apagar": 26,
}
SIN_TV = ("No pude conectarme al TV Box. Revisa que esté encendido, en la misma red "
          "y con la depuración ADB por red activada.")
TELE = r"(?:la )?(?:tele|tv|television|smart box|sbc)"


def _ejecutar(args: list[str]) -> subprocess.CompletedProcess:
    return subprocess.run(args, capture_output=True, text=True, timeout=10)


class TV(Habilidad):
    def __init__(self, ctx, ejecutar=_ejecutar):
        super().__init__(ctx)
        self._ejecutar = ejecutar
        self._conectado = False
        self._lock = threading.Lock()

    @property
    def cfg(self):
        return self.ctx.config["tv"]

    @property
    def activa(self):
        return bool(self.cfg.get("ip")) and (self._ejecutar is not _ejecutar or shutil.which("adb") is not None)

    @property
    def _destino(self):
        return f"{self.cfg['ip']}:{self.cfg.get('puerto', 5555)}"

    def _canales(self) -> dict[str, int]:
        return {normalizar(k): int(v) for k, v in (self.cfg.get("canales") or {}).items()}

    # ---- ADB ----

    def _adb(self, *comando: str) -> None:
        with self._lock:
            for intento in range(2):
                if not self._conectado:
                    self._ejecutar(["adb", "connect", self._destino])
                    self._conectado = True
                r = self._ejecutar(["adb", "-s", self._destino, *comando])
                if r.returncode == 0:
                    return
                self._conectado = False
            raise RuntimeError(r.stderr.strip() or "no pude hablar con el TV Box")

    def _teclas(self, *codigos: int) -> None:
        self._adb("shell", "input", "keyevent", *map(str, codigos))

    def _intentar(self, accion, respuesta: str) -> str:
        try:
            accion()
        except (RuntimeError, OSError, subprocess.TimeoutExpired) as e:
            log.warning("ADB falló: %s", e)
            return SIN_TV
        return respuesta

    # ---- acciones ----

    def poner_canal(self, numero: int) -> str:
        numero = int(numero)
        if numero <= 0 or numero > 9999:
            return "Ese número de canal no existe."
        digitos = [7 + int(d) for d in str(numero)]   # KEYCODE_0 = 7
        return self._intentar(lambda: self._teclas(*digitos), f"Canal {en_palabras(numero)}.")

    def poner_canal_por_nombre(self, nombre: str) -> str:
        canales = self._canales()
        buscado = normalizar(nombre)
        numero = canales.get(buscado)
        if numero is None:
            parecidos = [n for k, n in canales.items() if buscado and (buscado in k or k in buscado)]
            numero = parecidos[0] if parecidos else None
        if numero is None:
            conocidos = ", ".join(sorted(canales)) or "ninguno"
            return f"No conozco el canal {nombre}. Canales con nombre configurados: {conocidos}."
        return self.poner_canal(numero)

    def tecla(self, accion: str) -> str:
        if accion == "abrir":
            return self._intentar(lambda: self._adb("shell", "monkey", "-p", self.cfg["paquete"], "-c",
                                                    "android.intent.category.LAUNCHER", "1"),
                                  "Abriendo SBC TV.")
        if accion not in TECLAS:
            return f"No sé hacer {accion} en la tele."
        return self._intentar(lambda: self._teclas(TECLAS[accion]), "")   # "" = solo el sonido de listo

    # ---- voz y Claude ----

    def _canal_por_numero(self, m, texto):
        n = extraer_numero(texto[m.end():])
        return self.poner_canal(n) if n else None

    def _canal_por_nombre(self, m, texto):
        resto = re.sub(rf"\b(?:en|a) {TELE}$", "", m.group("nombre")).strip()
        canales = self._canales()
        while resto not in canales:
            sin_prefijo = re.sub(r"^(?:el|la|los|las|canal|a|al) ", "", resto)
            if sin_prefijo == resto:
                return None   # no es un canal conocido: que lo vea otra habilidad o Claude
            resto = sin_prefijo
        return self.poner_canal(canales[resto])

    def intenciones(self):
        return [
            Intencion(patron(r"(?:sube|subele|aumenta) (?:el )?volumen (?:de|a|en) " + TELE),
                      lambda m, t: self.tecla("subir_volumen")),
            Intencion(patron(r"(?:baja|bajale) (?:el )?volumen (?:de|a|en) " + TELE),
                      lambda m, t: self.tecla("bajar_volumen")),
            Intencion(patron(r"(?:silencia|mutea) " + TELE, r"quita el sonido (?:de|a) " + TELE),
                      lambda m, t: self.tecla("silenciar")),
            Intencion(patron(r"(?:siguiente canal|canal siguiente|sube (?:el |de )?canal|cambia de canal)"),
                      lambda m, t: self.tecla("siguiente")),
            Intencion(patron(r"(?:canal anterior|baja (?:el |de )?canal)"),
                      lambda m, t: self.tecla("anterior")),
            Intencion(patron(r"(?:pon|cambia|ve|vete|ir|ponme|pasa)(?: a| al)? (?:el )?canal"),
                      self._canal_por_numero),
            Intencion(patron(r"(?:abre|enciende|prende|pon) " + TELE),
                      lambda m, t: self.tecla("abrir")),
            Intencion(patron(r"apaga " + TELE), lambda m, t: self.tecla("encender_apagar")),
            Intencion(patron(r"(?:pausa|pausar|reanuda|continua) " + TELE),
                      lambda m, t: self.tecla("pausa")),
            Intencion(patron(r"(?:agrega|anade|guarda|quita)(?: este canal)? (?:a|de|en) (?:los )?favoritos"),
                      lambda m, t: self.tecla("favorito")),
            Intencion(re.compile(r"\b(?:pon|ponme|pone|cambia a|quiero ver|ver) (?P<nombre>.+)$"),
                      self._canal_por_nombre),
        ]

    def herramientas(self):
        canales = self._canales()
        lista = ", ".join(f"{k} ({v})" for k, v in sorted(canales.items(), key=lambda kv: kv[1]))
        return [
            Herramienta(
                "tv_poner_canal",
                "Cambia la TV (app SBC TV en el TV Box) a un canal por su número. "
                + (f"Canales conocidos por nombre: {lista}." if lista else ""),
                lambda numero: self.poner_canal(numero),
                {"numero": {"type": "integer", "description": "Número del canal en SBC TV."}},
                ["numero"],
            ),
            Herramienta(
                "tv_control",
                "Presiona una tecla del control del TV Box o abre la app SBC TV.",
                lambda accion: self.tecla(accion) or "Hecho.",
                {"accion": {"type": "string", "enum": ["abrir", *TECLAS]}},
                ["accion"],
            ),
        ]
