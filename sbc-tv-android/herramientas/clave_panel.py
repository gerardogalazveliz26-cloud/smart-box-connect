"""Clave del panel para compilar SBC TV, comprobada contra las listas reales del panel.

Uso (en GitHub Actions):
  python3 herramientas/clave_panel.py elegir    -> escribe SBCTV_CLAVE_PANEL en $GITHUB_ENV
  python3 herramientas/clave_panel.py verificar APK -> falla si la APK no abre las listas

«elegir» usa el secreto SBCTV_CLAVE_PANEL si abre updates/sbc-tv-listas.json. Si no lo abre
(como pasó con la 2.9.7, compilada con otra clave), toma la clave de la última APK que sí
leía el panel (SBC TV 2.9.6). La clave nunca se imprime: se enmascara en el registro.
«verificar» saca la clave de la APK compilada y comprueba que abre las listas del panel,
así nunca se vuelve a publicar una versión que no lee el panel.
"""
import base64
import hashlib
import json
import os
import re
import struct
import sys
import urllib.request
import zipfile
from pathlib import Path

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

RAIZ = Path(__file__).resolve().parents[2]
LISTAS = RAIZ / "updates" / "sbc-tv-listas.json"
APK_BUENA = ("https://github.com/gerardogalazveliz26-cloud/smart-box-connect/releases/download/"
             "v1.0/SBC-TV-2.9.6-Web-Video-Caster.apk")
OFUSCADO = b"SBC-TV-2026"  # igual que ofuscar() en app/build.gradle.kts


def abre(clave: str) -> int:
    """Cantidad de listas si la clave abre el panel; -1 si no."""
    f = json.loads(LISTAS.read_text())
    try:
        key = hashlib.pbkdf2_hmac("sha256", clave.encode(), base64.b64decode(f["salt"]), f.get("iter", 60000), 32)
        plano = json.loads(AESGCM(key).decrypt(base64.b64decode(f["iv"]), base64.b64decode(f["data"]), None))
        return len(plano.get("listas", []))
    except Exception:
        return -1


def _uleb(b, o):
    r = s = 0
    while True:
        x = b[o]; o += 1
        r |= (x & 0x7F) << s; s += 7
        if x < 0x80:
            return r, o


def claves_de_apk(apk) -> set:
    """Textos ofuscados con ofuscar() que hay en el código de la APK."""
    out = set()
    with zipfile.ZipFile(apk) as z:
        for n in z.namelist():
            if not re.fullmatch(r"classes\d*\.dex", n):
                continue
            d = z.read(n)
            cant, off = struct.unpack_from("<II", d, 0x38)
            for i in range(cant):
                p = _uleb(d, struct.unpack_from("<I", d, off + 4 * i)[0])[1]
                s = d[p:d.index(b"\0", p)]
                if not (8 <= len(s) <= 200 and re.fullmatch(rb"[A-Za-z0-9+/]+={0,2}", s)):
                    continue
                try:
                    b = base64.b64decode(s, validate=True)
                except Exception:
                    continue
                t = bytes(c ^ OFUSCADO[j % len(OFUSCADO)] for j, c in enumerate(b))
                if len(t) >= 6 and all(32 <= c < 127 for c in t):
                    out.add(t.decode())
    return out


def mascara(clave):
    if os.environ.get("GITHUB_ACTIONS"):
        print(f"::add-mask::{clave}")


def elegir():
    secreto = os.environ.get("SBCTV_CLAVE_PANEL", "").strip()
    clave = None
    if secreto:
        mascara(secreto)
        n = abre(secreto)
        print(f"Secreto SBCTV_CLAVE_PANEL: {'abre ' + str(n) + ' listas' if n >= 0 else 'NO abre las listas del panel'}")
        if n >= 0:
            clave = secreto
    if clave is None:
        destino = Path(os.environ.get("RUNNER_TEMP", "/tmp")) / "sbc-tv-2.9.6.apk"
        urllib.request.urlretrieve(APK_BUENA, destino)
        for c in claves_de_apk(destino):
            mascara(c)
            n = abre(c)
            if n >= 0:
                print(f"Clave recuperada de SBC TV 2.9.6: abre {n} listas")
                clave = c
                break
    if clave is None:
        sys.exit("Ninguna clave abre las listas del panel: no se compila.")
    with open(os.environ["GITHUB_ENV"], "a") as env:
        env.write(f"SBCTV_CLAVE_PANEL={clave}\n")


def verificar(apk):
    for c in claves_de_apk(apk):
        mascara(c)
        n = abre(c)
        if n >= 0:
            print(f"OK: la APK abre las listas del panel ({n} listas)")
            return
    sys.exit("La APK NO abre las listas del panel: no se publica.")


if __name__ == "__main__":
    if sys.argv[1:2] == ["elegir"]:
        elegir()
    elif sys.argv[1:2] == ["verificar"] and len(sys.argv) == 3:
        verificar(sys.argv[2])
    else:
        sys.exit(__doc__)
