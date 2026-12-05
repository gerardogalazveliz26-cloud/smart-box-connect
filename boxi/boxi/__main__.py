"""Arranque de Boxi.

    python -m boxi                 # modo parlante: micrófono + voz
    python -m boxi --texto         # escribir en vez de hablar (para probar sin micrófono)
    python -m boxi --oir           # muestra lo que transcribe el micrófono (para ajustar "Boxi")
    python -m boxi --decir "Hola"  # prueba la voz
"""

import argparse
import logging
import os
import sys
from pathlib import Path

from . import __version__
from .cerebro import Cerebro
from .config import cargar as cargar_config
from .habilidades import Contexto, cargar as cargar_habilidades
from .voz import Voz

log = logging.getLogger("boxi")


def _buscar_config(ruta: str | None) -> Path | None:
    if ruta:
        return Path(ruta)
    for candidata in (Path("config.toml"), Path.home() / ".config" / "boxi" / "config.toml"):
        if candidata.exists():
            return candidata
    return None


def _cargar_env(carpeta: Path) -> None:
    """Lee claves del archivo .env (ANTHROPIC_API_KEY, BOXI_HA_TOKEN) sin pisar las ya definidas."""
    env = carpeta / ".env"
    if not env.exists():
        return
    for linea in env.read_text(encoding="utf-8").splitlines():
        clave, igual, valor = linea.strip().partition("=")
        if igual and clave and not clave.startswith("#"):
            os.environ.setdefault(clave.strip(), valor.strip().strip('"').strip("'"))


def _crear_ia(config, habilidades):
    if not config["ia"]["activada"]:
        return None
    try:
        from .ia import CerebroClaude
    except ImportError:
        log.warning("Falta el paquete anthropic: Boxi funciona solo con sus habilidades locales")
        return None
    herramientas = [h for hab in habilidades for h in hab.herramientas()]
    return CerebroClaude(config, herramientas)


def main(argv=None) -> int:
    p = argparse.ArgumentParser(prog="boxi", description="Boxi, asistente de voz de Smart Box Connect")
    p.add_argument("-c", "--config", help="ruta de config.toml")
    p.add_argument("--texto", action="store_true", help="escribir las órdenes en el teclado")
    p.add_argument("--hablar", action="store_true", help="con --texto, decir las respuestas en voz alta")
    p.add_argument("--oir", action="store_true", help="solo mostrar lo que se escucha")
    p.add_argument("--decir", metavar="TEXTO", help="decir un texto y salir")
    p.add_argument("-v", "--detalle", action="store_true", help="mostrar más mensajes")
    p.add_argument("--version", action="version", version=f"Boxi {__version__}")
    args = p.parse_args(argv)

    logging.basicConfig(level=logging.DEBUG if args.detalle else logging.INFO,
                        format="%(asctime)s %(name)s: %(message)s", datefmt="%H:%M:%S")
    for ruido in ("httpx", "httpcore", "anthropic"):
        logging.getLogger(ruido).setLevel(logging.WARNING)

    ruta = _buscar_config(args.config)
    config = cargar_config(ruta)
    _cargar_env(ruta.resolve().parent if ruta else Path.cwd())
    log.info("Configuración: %s", ruta or "valores por defecto")
    if args.texto and not args.hablar:
        config["voz"]["motor"] = "consola"

    voz = Voz(config)
    if args.decir:
        voz.decir(args.decir)
        return 0

    ctx = Contexto(config=config, anunciar=voz.anunciar)
    habilidades = cargar_habilidades(ctx)
    log.info("Habilidades: %s", ", ".join(type(h).__name__ for h in habilidades))
    cerebro = Cerebro(habilidades, _crear_ia(config, habilidades))
    if cerebro.ia is None:
        log.info("Sin Claude: solo habilidades locales")

    def atender(orden: str):
        respuesta = cerebro.responder(orden)
        if respuesta:
            voz.decir(respuesta)
        else:
            voz.sonido("listo")

    try:
        if args.texto:
            print("Escribe lo que le dirías a Boxi (Ctrl+D para salir).")
            for linea in sys.stdin if not sys.stdin.isatty() else iter(lambda: input("Tú: "), None):
                if linea.strip():
                    atender(linea.strip())
            return 0

        from .oido import Oido
        oido = Oido(config, voz)
        if args.oir:
            print("Habla cerca del micrófono. Ctrl+C para salir.")
            for _ in oido.ordenes(solo_mostrar=True):
                pass
        voz.sonido("escucho")
        for orden in oido.ordenes():
            print(f"Tú: {orden}", flush=True)
            atender(orden)
    except (KeyboardInterrupt, EOFError):
        print()
    return 0


if __name__ == "__main__":
    os.environ.setdefault("PYTHONUNBUFFERED", "1")
    sys.exit(main())
