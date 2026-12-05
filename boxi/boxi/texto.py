"""Utilidades de texto: normalizar lo que se escucha y limpiar lo que se va a decir."""

import re
import unicodedata


def normalizar(texto: str) -> str:
    """Minúsculas, sin tildes ni signos, con espacios simples.

    "¿Qué HORA es?" -> "que hora es"
    """
    t = unicodedata.normalize("NFD", texto.lower())
    t = "".join(c for c in t if unicodedata.category(c) != "Mn")
    t = re.sub(r"[^a-z0-9ñ%:\s]", " ", t)
    return re.sub(r"\s+", " ", t).strip()


def para_voz(texto: str) -> str:
    """Quita lo que no se puede leer en voz alta: markdown, enlaces y emojis."""
    t = re.sub(r"https?://\S+", "", texto)
    t = re.sub(r"[*_`#>|]+", "", t)
    t = re.sub(r"^\s*[-•]\s*", "", t, flags=re.MULTILINE)
    t = "".join(c for c in t if unicodedata.category(c) not in ("So", "Cs"))
    return re.sub(r"\s+", " ", t).strip()
