"""Prueba la lógica del oído con un micrófono y un Vosk de mentira."""

import json
import sys
import threading
import types
import unittest

from boxi.config import cargar as cargar_config


class _Rec:
    """Bloques b"F:texto" terminan una frase con ese texto; el resto es audio sin frase completa."""

    def __init__(self, *a):
        self.texto = ""

    def AcceptWaveform(self, bloque):
        if bloque.startswith(b"F:"):
            self.texto = bloque[2:].decode()
            return True
        return False

    def Result(self):
        return json.dumps({"text": self.texto})

    def PartialResult(self):
        return json.dumps({"partial": ""})

    def Reset(self):
        pass


class _Stream:
    def __init__(self, **kw):
        pass

    def __enter__(self):
        return self

    def __exit__(self, *a):
        return False


class _Voz:
    def __init__(self):
        self.hablando = threading.Event()
        self.sonidos = []

    def sonido(self, nombre):
        self.sonidos.append(nombre)


class Oido(unittest.TestCase):
    def setUp(self):
        sys.modules["vosk"] = types.SimpleNamespace(Model=lambda ruta: None, KaldiRecognizer=_Rec,
                                                    SetLogLevel=lambda n: None)
        sys.modules["sounddevice"] = types.SimpleNamespace(RawInputStream=_Stream)
        from boxi.oido import Oido as OidoReal
        self.voz = _Voz()
        self.oido = OidoReal(cargar_config(None), self.voz)
        self.ordenes = self.oido.ordenes()

    def tearDown(self):
        sys.modules.pop("vosk", None)
        sys.modules.pop("sounddevice", None)

    def decir(self, *bloques):
        for b in bloques:
            self.oido.cola.put(b)

    def test_todo_junto(self):
        self.decir(b"audio", b"F:hola como estas", b"F:boxi que hora es")
        self.assertEqual(next(self.ordenes), "que hora es")
        self.assertEqual(self.voz.sonidos, [])

    def despues(self, segundos, accion):
        threading.Timer(segundos, accion).start()

    def test_en_dos_partes(self):
        # Primero "Boxi", suena el aviso y después (ya con el micrófono limpio) llega la orden.
        self.decir(b"F:boxy")
        self.despues(0.2, lambda: self.decir(b"F:pon el canal cinco"))
        self.assertEqual(next(self.ordenes), "pon el canal cinco")
        self.assertEqual(self.voz.sonidos, ["escucho"])

    def test_ignora_lo_que_dice_boxi(self):
        self.voz.hablando.set()
        self.decir(b"F:boxi esto lo dijo el parlante")

        def termina_de_hablar():
            self.voz.hablando.clear()
            self.decir(b"F:boxi chiste")

        self.despues(0.2, termina_de_hablar)
        self.assertEqual(next(self.ordenes), "chiste")


if __name__ == "__main__":
    unittest.main()
