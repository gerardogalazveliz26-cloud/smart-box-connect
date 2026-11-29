"""Genera app/src/main/assets/logos.json (nombre de canal -> logo) desde la base pública de iptv-org.

Uso:  python3 herramientas/generar_logos.py
La normalización de nombres debe coincidir con Logos.clave() en la app.
"""
import csv, io, json, re, unicodedata, urllib.request

BASE = "https://raw.githubusercontent.com/iptv-org/database/master/data/"
PAISES = {"CL", "AR", "MX", "CO", "PE", "UY", "PY", "BO", "EC", "VE", "ES", "US", "CR", "DO",
          "GT", "HN", "SV", "NI", "PA", "PR", "CU", "BR"}
CALIDAD = r"\b(hd|fhd|uhd|sd|4k|hevc|h265|h264|1080p?|720p?|480p?|backup|alt|latino|latam)\b"


def leer(nombre):
    with urllib.request.urlopen(BASE + nombre) as r:
        return list(csv.DictReader(io.StringIO(r.read().decode("utf-8"))))


def clave(n):
    n = n.lower()
    n = re.sub(r"^\s*[\[\(]?[a-z]{2,3}[\]\)]?\s*[:|\-]\s*", "", n)
    n = re.sub(r"\(.*?\)|\[.*?\]", "", n)
    n = re.sub(CALIDAD, "", n)
    n = unicodedata.normalize("NFD", n)
    return re.sub(r"[^a-z0-9]", "", n)


logos = {}
for r in leer("logos.csv"):
    if r["feed"] or r.get("in_use", "TRUE") != "TRUE":
        continue
    w = int(r["width"] or 0)
    puntaje = ((r["format"] or "").upper() in ("PNG", "WEBP"), min(w, 600))
    if r["channel"] not in logos or puntaje > logos[r["channel"]][0]:
        logos[r["channel"]] = (puntaje, r["url"])

indice = {}
for r in leer("channels.csv"):
    if r["country"] not in PAISES or r["is_nsfw"] == "TRUE" or r["closed"]:
        continue
    lg = logos.get(r["id"])
    if not lg:
        continue
    prioridad = 0 if r["country"] in ("US", "BR") else 1
    for nombre in [r["name"]] + [a for a in (r["alt_names"] or "").split(";") if a]:
        k = clave(nombre)
        if len(k) >= 2 and (k not in indice or prioridad > indice[k][0]):
            indice[k] = (prioridad, lg[1])

salida = {k: v[1] for k, v in sorted(indice.items())}
with open("app/src/main/assets/logos.json", "w", encoding="utf-8") as f:
    json.dump(salida, f, ensure_ascii=False, separators=(",", ":"))
print(len(salida), "nombres con logo")
