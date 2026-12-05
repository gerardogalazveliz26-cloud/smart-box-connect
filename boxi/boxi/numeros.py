"""Números en español: de palabras a cifras ("veinticinco" -> 25) y de cifras a palabras.

El reconocedor de voz Vosk escribe los números con letras y Whisper con cifras;
aquí se aceptan las dos formas.
"""

import re

_UNIDADES = {
    "cero": 0, "un": 1, "uno": 1, "una": 1, "dos": 2, "tres": 3, "cuatro": 4, "cinco": 5,
    "seis": 6, "siete": 7, "ocho": 8, "nueve": 9, "diez": 10, "once": 11, "doce": 12,
    "trece": 13, "catorce": 14, "quince": 15, "dieciseis": 16, "diecisiete": 17,
    "dieciocho": 18, "diecinueve": 19, "veinte": 20, "veintiun": 21, "veintiuno": 21,
    "veintiuna": 21, "veintidos": 22, "veintitres": 23, "veinticuatro": 24,
    "veinticinco": 25, "veintiseis": 26, "veintisiete": 27, "veintiocho": 28,
    "veintinueve": 29,
}
_DECENAS = {
    "treinta": 30, "cuarenta": 40, "cincuenta": 50, "sesenta": 60,
    "setenta": 70, "ochenta": 80, "noventa": 90,
}
_CENTENAS = {
    "cien": 100, "ciento": 100, "doscientos": 200, "doscientas": 200, "trescientos": 300,
    "trescientas": 300, "cuatrocientos": 400, "cuatrocientas": 400, "quinientos": 500,
    "quinientas": 500, "seiscientos": 600, "seiscientas": 600, "setecientos": 700,
    "setecientas": 700, "ochocientos": 800, "ochocientas": 800, "novecientos": 900,
    "novecientas": 900,
}


def es_palabra_numero(p: str) -> bool:
    return p.isdigit() or p in _UNIDADES or p in _DECENAS or p in _CENTENAS or p == "mil"


def palabras_a_numero(palabras: list[str]) -> int | None:
    """["ciento", "veinte"] -> 120. Admite "y" entre decenas y unidades. None si no es un número."""
    total, actual, visto = 0, 0, False
    for p in palabras:
        if p == "y" and visto:
            continue
        if p.isdigit():
            actual += int(p)
        elif p in _UNIDADES:
            actual += _UNIDADES[p]
        elif p in _DECENAS:
            actual += _DECENAS[p]
        elif p in _CENTENAS:
            actual += _CENTENAS[p]
        elif p == "mil":
            total += (actual or 1) * 1000
            actual = 0
        else:
            return None
        visto = True
    return total + actual if visto else None


def extraer_numero(texto: str) -> int | None:
    """Primer número que aparezca en un texto normalizado: "pon el canal doce" -> 12."""
    palabras = texto.split()
    for i, p in enumerate(palabras):
        if not es_palabra_numero(p):
            continue
        fin = i
        while fin + 1 < len(palabras) and (
            es_palabra_numero(palabras[fin + 1])
            or (palabras[fin + 1] == "y" and fin + 2 < len(palabras) and es_palabra_numero(palabras[fin + 2]))
        ):
            fin += 1
        return palabras_a_numero(palabras[i:fin + 1])
    return None


_SEG_UNIDAD = {
    "segundo": 1, "segundos": 1, "minuto": 60, "minutos": 60, "min": 60,
    "hora": 3600, "horas": 3600,
}


def extraer_duracion(texto: str) -> int | None:
    """Duración en segundos dentro de un texto normalizado.

    "cinco minutos" -> 300, "una hora y media" -> 5400, "media hora" -> 1800,
    "1 minuto y 30 segundos" -> 90, "un cuarto de hora" -> 900.
    """
    t = re.sub(r"\bun cuarto de hora\b", "15 minutos", texto)
    t = re.sub(r"\btres cuartos de hora\b", "45 minutos", t)
    palabras = t.split()
    total, numero, ultima_unidad, hubo = 0.0, [], 0, False
    i = 0
    while i < len(palabras):
        p = palabras[i]
        if p in _SEG_UNIDAD:
            if numero:
                n = palabras_a_numero(numero)
            elif i > 0 and palabras[i - 1] in ("media", "medio"):
                n = 0.5
            else:
                n = 1
            total += (n or 0) * _SEG_UNIDAD[p]
            ultima_unidad, numero, hubo = _SEG_UNIDAD[p], [], True
        elif p in ("media", "medio") and i > 0 and palabras[i - 1] == "y" and ultima_unidad:
            total += ultima_unidad / 2
        elif es_palabra_numero(p) or (p == "y" and numero):
            numero.append(p)
        elif numero and p != "y":
            numero = []
        i += 1
    return int(total) if hubo and total > 0 else None


_PAL_UNIDADES = [
    "cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez",
    "once", "doce", "trece", "catorce", "quince", "dieciséis", "diecisiete", "dieciocho",
    "diecinueve", "veinte", "veintiuno", "veintidós", "veintitrés", "veinticuatro",
    "veinticinco", "veintiséis", "veintisiete", "veintiocho", "veintinueve",
]
_PAL_DECENAS = {30: "treinta", 40: "cuarenta", 50: "cincuenta", 60: "sesenta",
                70: "setenta", 80: "ochenta", 90: "noventa"}
_PAL_CENTENAS = {1: "ciento", 2: "doscientos", 3: "trescientos", 4: "cuatrocientos",
                 5: "quinientos", 6: "seiscientos", 7: "setecientos", 8: "ochocientos",
                 9: "novecientos"}


def en_palabras(n: int, genero: str = "o") -> str:
    """12 -> "doce". genero="a" para "una"/"veintiuna" (la una, veintiuna horas);
    genero="un" para delante de un sustantivo masculino ("un minuto", "veintiún segundos")."""
    if n < 0:
        return "menos " + en_palabras(-n, genero)
    if n >= 1000:
        miles, resto = divmod(n, 1000)
        cabeza = "mil" if miles == 1 else en_palabras(miles, "un") + " mil"
        return cabeza if resto == 0 else f"{cabeza} {en_palabras(resto, genero)}"
    if n >= 100:
        c, resto = divmod(n, 100)
        if n == 100:
            return "cien"
        cabeza = _PAL_CENTENAS[c]
        return cabeza if resto == 0 else f"{cabeza} {en_palabras(resto, genero)}"
    if n >= 30:
        d, u = divmod(n, 10)
        cabeza = _PAL_DECENAS[d * 10]
        return cabeza if u == 0 else f"{cabeza} y {en_palabras(u, genero)}"
    palabra = _PAL_UNIDADES[n]
    if n in (1, 21):
        if genero == "a":
            palabra = palabra[:-1] + "a"
        elif genero == "un":
            palabra = "un" if n == 1 else "veintiún"
    return palabra


def duracion_en_palabras(segundos: int) -> str:
    """330 -> "cinco minutos y treinta segundos"."""
    h, resto = divmod(int(segundos), 3600)
    m, s = divmod(resto, 60)
    partes = []
    for valor, sing, plur in ((h, "hora", "horas"), (m, "minuto", "minutos"), (s, "segundo", "segundos")):
        if valor:
            genero = "a" if sing == "hora" else "un"
            partes.append(f"{en_palabras(valor, genero)} {sing if valor == 1 else plur}")
    if not partes:
        return "cero segundos"
    return partes[0] if len(partes) == 1 else ", ".join(partes[:-1]) + " y " + partes[-1]
