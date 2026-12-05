"""Clima con Open-Meteo (gratis y sin clave): "Boxi, ¿qué tiempo hace?", "¿va a llover mañana?"."""

import json
import logging
import re
import urllib.parse
import urllib.request

from ..numeros import en_palabras
from ..texto import normalizar
from .base import Habilidad, Herramienta, Intencion, patron

log = logging.getLogger("boxi.clima")

# Códigos del tiempo de la OMM que entrega Open-Meteo.
CODIGOS = {
    0: "cielo despejado", 1: "mayormente despejado", 2: "parcialmente nublado", 3: "nublado",
    45: "neblina", 48: "neblina con escarcha", 51: "llovizna débil", 53: "llovizna",
    55: "llovizna intensa", 56: "llovizna helada", 57: "llovizna helada intensa",
    61: "lluvia débil", 63: "lluvia", 65: "lluvia intensa", 66: "lluvia helada",
    67: "lluvia helada intensa", 71: "nevada débil", 73: "nieve", 75: "nevada intensa",
    77: "granizo fino", 80: "chubascos débiles", 81: "chubascos", 82: "chubascos fuertes",
    85: "chubascos de nieve", 86: "chubascos de nieve fuertes", 95: "tormenta",
    96: "tormenta con granizo", 99: "tormenta fuerte con granizo",
}


def _obtener_json(url: str) -> dict:
    with urllib.request.urlopen(url, timeout=8) as r:
        return json.load(r)


def _grados(valor: float) -> str:
    n = round(valor)
    return f"{en_palabras(n, 'un')} {'grado' if abs(n) == 1 else 'grados'}"


class Clima(Habilidad):
    def __init__(self, ctx, obtener_json=_obtener_json):
        super().__init__(ctx)
        self._obtener = obtener_json
        self._lugares: dict[str, tuple[float, float, str]] = {}

    def _ubicar(self, ciudad: str) -> tuple[float, float, str] | None:
        clave = normalizar(ciudad)
        if clave in self._lugares:
            return self._lugares[clave]
        nombre, _, pais = ciudad.partition(",")
        q = urllib.parse.urlencode({"name": nombre.strip(), "count": 10, "language": "es", "format": "json"})
        datos = self._obtener(f"https://geocoding-api.open-meteo.com/v1/search?{q}")
        resultados = datos.get("results") or []
        if pais.strip():
            filtrados = [r for r in resultados if normalizar(pais) in normalizar(r.get("country", ""))]
            resultados = filtrados or resultados
        if not resultados:
            return None
        r = resultados[0]
        lugar = (r["latitude"], r["longitude"], r.get("name", nombre.strip()))
        self._lugares[clave] = lugar
        return lugar

    def consultar(self, ciudad: str = "", dia: str = "hoy") -> str:
        try:
            return self._consultar(ciudad, dia)
        except (OSError, KeyError, ValueError) as e:   # sin internet, servicio caído o respuesta rara
            log.warning("No pude consultar el clima: %s", e)
            return "No pude consultar el clima ahora. Revisa la conexión a internet."

    def _consultar(self, ciudad: str, dia: str) -> str:
        ciudad = ciudad.strip() or self.ctx.config["clima"]["ciudad"]
        if not ciudad:
            return "Primero dime tu ciudad en la configuración de Boxi."
        lugar = self._ubicar(ciudad)
        if not lugar:
            return f"No encontré la ciudad {ciudad}."
        lat, lon, nombre = lugar
        q = urllib.parse.urlencode({
            "latitude": lat, "longitude": lon, "timezone": "auto", "forecast_days": 2,
            "current": "temperature_2m,weather_code",
            "daily": "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
        })
        d = self._obtener(f"https://api.open-meteo.com/v1/forecast?{q}")
        diario = d["daily"]
        i = 1 if dia == "manana" else 0
        maxima = _grados(diario["temperature_2m_max"][i])
        minima = _grados(diario["temperature_2m_min"][i])
        lluvia = (diario.get("precipitation_probability_max") or [None, None])[i]
        lluvia_txt = f", con {en_palabras(int(lluvia))} por ciento de probabilidad de lluvia" if lluvia else ""
        if i == 1:
            cielo = CODIGOS.get(diario["weather_code"][1], "tiempo variable")
            return f"Mañana en {nombre}: {cielo}, máxima de {maxima} y mínima de {minima}{lluvia_txt}."
        actual = d["current"]
        cielo = CODIGOS.get(actual["weather_code"], "tiempo variable")
        return (f"En {nombre} hay {_grados(actual['temperature_2m'])} y {cielo}. "
                f"Hoy la máxima será de {maxima} y la mínima de {minima}{lluvia_txt}.")

    def _desde_frase(self, m, texto):
        dia = "manana" if re.search(r"\bmanana\b", texto) and not re.search(r"\b(?:esta|en la|por la) manana\b", texto) else "hoy"
        ciudad = re.search(r"\b(?:en|de) ((?!la manana|hoy|manana)[a-zñ ]+)$", texto)
        nombre = ciudad.group(1) if ciudad else ""
        nombre = re.sub(r"\b(?:hoy|manana|ahora)\b", "", nombre).strip()
        return self.consultar(nombre, dia)

    def intenciones(self):
        return [Intencion(
            patron(r"que tiempo (?:hace|va a hacer|hara)", r"como esta el (?:clima|tiempo)",
                   r"(?:el )?clima", r"pronostico", r"va a llover", r"llovera", r"hace (?:frio|calor)",
                   r"temperatura (?:hace|hay)", r"cuantos grados"),
            self._desde_frase)]

    def herramientas(self):
        return [Herramienta(
            "consultar_clima",
            "Clima actual y pronóstico de hoy o mañana. Sin ciudad usa la ciudad de la casa.",
            lambda ciudad="", dia="hoy": self.consultar(ciudad, dia),
            {
                "ciudad": {"type": "string", "description": "Ciudad (y país si hace falta). Vacío = ciudad de la casa."},
                "dia": {"type": "string", "enum": ["hoy", "manana"]},
            },
        )]
