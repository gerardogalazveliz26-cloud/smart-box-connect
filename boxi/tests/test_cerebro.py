import subprocess
import unittest
from datetime import datetime
from types import SimpleNamespace

from boxi.cerebro import Cerebro
from boxi.config import cargar as cargar_config
from boxi.habilidades import Contexto, cargar
from boxi.habilidades.casa import Casa
from boxi.habilidades.clima import Clima
from boxi.habilidades.hora import Hora, hora_hablada
from boxi.habilidades.temporizador import Temporizador
from boxi.habilidades.tv import TV
from boxi.habilidades.volumen import Volumen
from boxi.oido import patron_palabra, separar_orden


def contexto(**cambios):
    config = cargar_config(None)
    for seccion, valores in cambios.items():
        config[seccion].update(valores)
    avisos = []
    return Contexto(config=config, anunciar=avisos.append), avisos


class AdbFalso:
    def __init__(self):
        self.comandos = []

    def __call__(self, args):
        self.comandos.append(args)
        return subprocess.CompletedProcess(args, 0, "", "")


class Intenciones(unittest.TestCase):
    def test_hora(self):
        self.assertEqual(hora_hablada(datetime(2026, 1, 1, 13, 0)), "Es la una en punto de la tarde.")
        self.assertEqual(hora_hablada(datetime(2026, 1, 1, 21, 21)), "Son las nueve y veintiuno de la noche.")
        ctx, _ = contexto()
        cerebro = Cerebro([Hora(ctx, reloj=lambda: datetime(2026, 12, 5, 8, 30))])
        self.assertEqual(cerebro.responder("¿Qué hora es?"), "Son las ocho y media de la mañana.")

    def test_tv(self):
        adb = AdbFalso()
        ctx, _ = contexto(tv={"ip": "192.168.1.50", "canales": {"ESPN": 12, "Canal 13": 7}})
        cerebro = Cerebro([Temporizador(ctx), TV(ctx, ejecutar=adb), Volumen(ctx, amixer=lambda *a: "")])

        self.assertEqual(cerebro.responder("pon el canal veintitrés"), "Canal veintitrés.")
        self.assertEqual(adb.comandos[0], ["adb", "connect", "192.168.1.50:5555"])
        self.assertEqual(adb.comandos[1][-2:], ["9", "10"])   # teclas 2 y 3

        self.assertEqual(cerebro.responder("pon ESPN"), "Canal doce.")
        self.assertEqual(cerebro.responder("quiero ver canal 13 en la tele"), "Canal siete.")
        self.assertEqual(cerebro.responder("sube el volumen de la tele"), "")
        self.assertEqual(adb.comandos[-1][-1], "24")
        self.assertEqual(cerebro.responder("abre la tele"), "Abriendo SBC TV.")
        self.assertIn("com.smartboxconnect.sbctv", adb.comandos[-1])
        # "pon un temporizador" no debe confundirse con un canal
        self.assertTrue(cerebro.responder("pon un temporizador de un minuto").startswith("Listo"))

    def test_tv_desconocido_pasa_a_la_ia(self):
        ctx, _ = contexto(tv={"ip": "10.0.0.2"})
        ia = SimpleNamespace(preguntar=lambda t: f"IA: {t}")
        cerebro = Cerebro([TV(ctx, ejecutar=AdbFalso())], ia=ia)
        self.assertEqual(cerebro.responder("pon música relajante"), "IA: pon música relajante")

    def test_volumen(self):
        llamadas = []

        def amixer(*args):
            llamadas.append(args)
            return "Mono: Playback 40 [62%] [on]"

        ctx, _ = contexto()
        cerebro = Cerebro([Volumen(ctx, amixer=amixer)])
        self.assertEqual(cerebro.responder("sube el volumen"), "Volumen al sesenta y dos por ciento.")
        self.assertEqual(llamadas[-1], ("sset", "Master", "10%+"))
        cerebro.responder("pon el volumen al treinta")
        self.assertEqual(llamadas[-1], ("sset", "Master", "30%"))

    def test_casa(self):
        llamadas = []
        ctx, _ = contexto(casa={"url": "http://ha:8123", "token": "x",
                                "dispositivos": {"luz de la sala": "light.sala", "luz": "light.pasillo"}})
        casa = Casa(ctx, llamar=lambda url, token, servicio, entidad: llamadas.append((servicio, entidad)))
        cerebro = Cerebro([casa])
        self.assertEqual(cerebro.responder("Enciende la luz de la sala"), "")
        self.assertEqual(llamadas[-1], ("turn_on", "light.sala"))
        cerebro.responder("apaga la luz")
        self.assertEqual(llamadas[-1], ("turn_off", "light.pasillo"))

    def test_clima(self):
        def falso(url):
            if "geocoding" in url:
                return {"results": [{"name": "Santiago", "latitude": -33.4, "longitude": -70.6, "country": "Chile"}]}
            return {"current": {"temperature_2m": 18.4, "weather_code": 0},
                    "daily": {"weather_code": [0, 61], "temperature_2m_max": [25, 21],
                              "temperature_2m_min": [9.2, 8], "precipitation_probability_max": [0, 70]}}

        ctx, _ = contexto(clima={"ciudad": "Santiago, Chile"})
        cerebro = Cerebro([Clima(ctx, obtener_json=falso)])
        self.assertEqual(cerebro.responder("¿qué tiempo hace?"),
                         "En Santiago hay dieciocho grados y cielo despejado. "
                         "Hoy la máxima será de veinticinco grados y la mínima de nueve grados.")
        self.assertIn("lluvia débil", cerebro.responder("¿va a llover mañana?"))

    def test_temporizador_suena(self):
        ctx, avisos = contexto()
        t = Temporizador(ctx)
        t.poner(1, "los fideos")
        t._activos[0].hilo.join(3)
        self.assertEqual(avisos, ["¡Terminó el temporizador de los fideos!"])

    def test_carga_por_defecto(self):
        ctx, _ = contexto()
        nombres = [type(h).__name__ for h in cargar(ctx)]
        self.assertNotIn("TV", nombres)     # sin IP configurada
        self.assertNotIn("Casa", nombres)   # sin Home Assistant


class PalabraDeActivacion(unittest.TestCase):
    def test_separar(self):
        p = patron_palabra(["boxi", "boxy", "box i"])
        self.assertEqual(separar_orden("Boxi, ¿qué hora es?", p), "que hora es")
        self.assertEqual(separar_orden("box i pon el canal 5", p), "pon el canal 5")
        self.assertEqual(separar_orden("boxi", p), "")
        self.assertIsNone(separar_orden("las cajas de boxeo", p))


class IA(unittest.TestCase):
    """Comprueba el ciclo de herramientas sin llamar a la API."""

    def test_usa_herramienta_y_responde(self):
        from boxi.ia import CerebroClaude

        ctx, _ = contexto()
        temporizador = Temporizador(ctx)
        bloque = lambda **kw: SimpleNamespace(**kw)
        respuestas = [
            SimpleNamespace(stop_reason="tool_use", container=None, content=[
                bloque(type="tool_use", id="t1", name="poner_temporizador", input={"segundos": 600})]),
            SimpleNamespace(stop_reason="end_turn", container=None, content=[
                bloque(type="text", text="**Listo**, te aviso en diez minutos.")]),
        ]
        pedidos = []

        def crear(**kw):
            pedidos.append(kw)
            return respuestas[len(pedidos) - 1]

        cliente = SimpleNamespace(beta=SimpleNamespace(messages=SimpleNamespace(create=crear)))
        ia = CerebroClaude(ctx.config, temporizador.herramientas(), cliente=cliente)
        self.assertEqual(ia.preguntar("avísame en diez minutos"), "Listo, te aviso en diez minutos.")
        self.assertEqual(len(temporizador._activos), 1)
        resultado = ia.historial[2]["content"][0]
        self.assertEqual(resultado["tool_use_id"], "t1")
        self.assertFalse(resultado["is_error"])
        self.assertEqual(pedidos[0]["model"], "claude-opus-5-5")
        self.assertEqual(pedidos[0]["fallbacks"], "default")
        temporizador.cancelar()


if __name__ == "__main__":
    unittest.main()
