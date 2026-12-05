import unittest

from boxi.numeros import duracion_en_palabras, en_palabras, extraer_duracion, extraer_numero


class Numeros(unittest.TestCase):
    def test_extraer_numero(self):
        casos = {
            "pon el canal doce": 12,
            "canal 105": 105,
            "volumen al cincuenta y cinco": 55,
            "canal ciento veinte": 120,
            "canal veintiuno": 21,
            "mil doscientos": 1200,
            "sin numeros": None,
        }
        for texto, esperado in casos.items():
            self.assertEqual(extraer_numero(texto), esperado, texto)

    def test_extraer_duracion(self):
        casos = {
            "pon un temporizador de cinco minutos": 300,
            "temporizador de 10 minutos": 600,
            "una hora y media": 5400,
            "media hora": 1800,
            "dos minutos y medio": 150,
            "1 minuto y 30 segundos": 90,
            "un cuarto de hora": 900,
            "cuarenta y cinco segundos": 45,
            "temporizador": None,
        }
        for texto, esperado in casos.items():
            self.assertEqual(extraer_duracion(texto), esperado, texto)

    def test_en_palabras(self):
        self.assertEqual(en_palabras(1, "a"), "una")
        self.assertEqual(en_palabras(21, "un"), "veintiún")
        self.assertEqual(en_palabras(35), "treinta y cinco")
        self.assertEqual(en_palabras(2026), "dos mil veintiséis")
        self.assertEqual(en_palabras(-3, "un"), "menos tres")
        self.assertEqual(duracion_en_palabras(61), "un minuto y un segundo")
        self.assertEqual(duracion_en_palabras(3600 * 2 + 300), "dos horas y cinco minutos")


if __name__ == "__main__":
    unittest.main()
