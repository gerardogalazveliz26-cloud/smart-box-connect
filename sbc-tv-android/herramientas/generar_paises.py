"""Genera app/src/main/assets/paises.json (nombre de canal -> código de país) desde la base pública de iptv-org.

Uso:  python3 herramientas/generar_paises.py
La normalización de nombres es la misma de generar_logos.py (Logos.clave() en la app).
Si un mismo nombre existe en varios países, gana el primero de PRIORIDAD.
"""
import csv, io, json, re, unicodedata, urllib.request, sys

BASE = "https://raw.githubusercontent.com/iptv-org/database/master/data/"
PRIORIDAD = ["CL", "AR", "MX", "CO", "PE", "UY", "PY", "BO", "EC", "VE", "CR", "DO", "GT", "HN", "SV",
             "NI", "PA", "PR", "CU", "US", "ES", "BR", "PT", "CA", "GB", "IT", "FR", "DE"]
CALIDAD = r"\b(hd|fhd|uhd|sd|4k|hevc|h265|h264|1080p?|720p?|480p?|backup|alt|latino|latam)\b"


def leer(nombre):
    if len(sys.argv) > 1:  # copia local
        with open(sys.argv[1], encoding="utf-8") as f:
            return list(csv.DictReader(f))
    with urllib.request.urlopen(BASE + nombre) as r:
        return list(csv.DictReader(io.StringIO(r.read().decode("utf-8"))))


def clave(n):
    n = n.lower()
    n = re.sub(r"^\s*[\[\(]?[a-z]{2,3}[\]\)]?\s*[:|\-]\s*", "", n)
    n = re.sub(r"\(.*?\)|\[.*?\]", "", n)
    n = re.sub(CALIDAD, "", n)
    n = unicodedata.normalize("NFD", n)
    return re.sub(r"[^a-z0-9]", "", n)


orden = {p: i for i, p in enumerate(PRIORIDAD)}
indice = {}
paises = {}  # nombre -> países donde existe
for r in leer("channels.csv"):
    p = r["country"]
    if r["is_nsfw"] == "TRUE":
        continue
    for nombre in [r["name"]] + [a for a in (r["alt_names"] or "").split(";") if a]:
        k = clave(nombre)
        if len(k) < 3:
            continue
        paises.setdefault(k, set()).add(p)  # todos los países del mundo, para reconocer marcas internacionales
        if p not in orden or r["closed"]:
            continue
        if k not in indice or orden[p] < orden[indice[k]]:
            indice[k] = p

# Marcas internacionales (History, HBO, ESPN…): están en 5 o más países y no se les pone bandera.
# Los nombres chilenos (TVN, Mega…) se aceptan con hasta 6: la app nace en Chile.
salida = {k: v for k, v in sorted(indice.items()) if len(paises[k]) < (7 if v == "CL" else 5)}
with open("app/src/main/assets/paises.json", "w", encoding="utf-8") as f:
    json.dump(salida, f, ensure_ascii=False, separators=(",", ":"))
print(len(salida), "nombres con país")
