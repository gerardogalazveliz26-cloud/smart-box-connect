# Boxi: asistente de voz de Smart Box Connect

Boxi es un parlante inteligente propio, como Alexa o Google Home. Le dices **"Boxi"** y le hablas:

> "Boxi, ¿qué hora es?" · "Boxi, pon un temporizador de diez minutos" · "Boxi, ¿va a llover mañana?"
> "Boxi, pon el canal doce" · "Boxi, pon ESPN" · "Boxi, enciende la luz de la sala"
> "Boxi, ¿quién ganó el partido de anoche?" · "Boxi, cuéntame un chiste"

Este es un **prototipo** que corre en una Raspberry Pi con un micrófono y un parlante.

## Cómo funciona

```
 micrófono ──► OÍDO ──────────► CEREBRO ─────────────────────────► BOCA ──► parlante
              Vosk, sin         1) habilidades locales             Piper, sin
              internet:            (hora, temporizador, TV,         internet
              detecta "Boxi"       volumen, luces, clima, chistes)
              y transcribe      2) si no entiende: Claude
                                   (preguntas libres y búsqueda web,
                                    y puede usar las mismas habilidades)
```

- **El audio nunca sale de la casa.** Escuchar, transcribir y hablar se hacen en la Raspberry Pi.
  Solo el *texto* de las preguntas que Boxi no entiende sola va a Claude.
- **Sin internet** Boxi igual da la hora, pone temporizadores, cambia canales y controla
  el volumen y las luces de la red local.

## Qué comprar

| Pieza | Recomendado | Precio aprox. |
|---|---|---|
| Computador | Raspberry Pi 5 de 4 GB (sirve una Pi 4 de 4 GB) | USD 60–70 |
| Micrófono + parlante | Un **altavoz de manos libres USB** (de los de videollamada): trae micrófono que capta de lejos, parlante y cancelación de eco, todo en uno | USD 30–80 |
| Memoria | microSD de 32 GB | USD 8 |
| Alimentación | Fuente oficial de la Raspberry Pi | USD 12 |
| Opcional | Caja impresa en 3D con el logo de Boxi | — |

Alternativa más barata: un micrófono USB y cualquier parlante con entrada de 3,5 mm o USB.
Para probar, también sirve cualquier computador con Linux.

## Instalación

1. Instala **Raspberry Pi OS Lite (64 bits)** en la microSD con Raspberry Pi Imager
   (activa SSH y el Wi-Fi en las opciones).
2. Copia esta carpeta `boxi/` a la Raspberry Pi y ejecuta:

   ```bash
   cd boxi
   ./instalar.sh
   ```

   Instala lo necesario y descarga el modelo de reconocimiento de voz en español (Vosk, ~40 MB)
   y la voz de Boxi (Piper `es_MX-ald-medium`, ~60 MB).
3. Edita `config.toml` (se crea a partir de `config.ejemplo.toml`): tu ciudad, la IP del TV Box, etc.

### Probar paso a paso

```bash
.venv/bin/python -m boxi --texto            # escribes y Boxi responde en pantalla
.venv/bin/python -m boxi --texto --hablar   # escribes y Boxi responde en voz alta
.venv/bin/python -m boxi --decir "Hola"     # prueba solo la voz
.venv/bin/python -m boxi --oir              # muestra lo que transcribe el micrófono
.venv/bin/python -m boxi                    # modo parlante completo
```

Para que arranque sola al encender la Raspberry Pi: `./instalar.sh --servicio`
(mensajes con `journalctl -u boxi -f`).

## El cerebro con Claude

Las habilidades locales funcionan sin nada más. Para que Boxi responda preguntas libres
("¿cuánto mide la Torre Eiffel?", "dame una receta con pollo", "¿cómo salió Colo-Colo?"),
necesita credenciales de Anthropic en la Raspberry Pi:

```bash
ant auth login    # o pon ANTHROPIC_API_KEY=... en el archivo .env
```

- Claude recibe las mismas acciones de Boxi como herramientas: "quiero ver deportes",
  "avísame en un ratito" o "apaga todo en la sala" también funcionan.
- `esfuerzo = "low"` en `config.toml` hace que responda rápido, que es lo que importa en voz.
- La búsqueda web (`busqueda_web = true`) sirve para noticias y resultados; cada búsqueda tiene un costo.
- Boxi recuerda la conversación durante 5 minutos ("¿y mañana?" después de preguntar el clima).
- Con `activada = false`, Boxi no usa internet ni tiene costo.

## La palabra "Boxi"

Por defecto Boxi usa el mismo reconocedor de voz para darse cuenta de que la llamaron: busca
"boxi" en lo que transcribe. Como "Boxi" no es una palabra del diccionario, el reconocedor la
puede escribir de distintas formas ("boxy", "bocsi"…). Para ajustarlo a tu voz:

1. Ejecuta `.venv/bin/python -m boxi --oir` y di "Boxi" varias veces.
2. Agrega a `variantes` en `config.toml` lo que aparezca y no esté en la lista.

Puedes decir todo junto (**"Boxi, ¿qué hora es?"**) o decir **"Boxi"**, esperar el sonido y hablar.

**Más preciso:** entrena un modelo propio de "Boxi" con
[openWakeWord](https://github.com/dscripka/openWakeWord) (tiene un cuaderno de entrenamiento
que genera las muestras de voz solo), copia el `.onnx` a `modelos/boxi.onnx`, instala
`openwakeword` y pon `motor = "openwakeword"`.

## Control de la TV (SBC TV)

Boxi maneja la app SBC TV del TV Box enviando las mismas teclas que el control remoto, por la
red (ADB):

1. En el TV Box: **Ajustes → Acerca de** → toca 7 veces **Compilación** para activar las
   opciones de desarrollador. Luego **Opciones de desarrollador → Depuración por red (ADB)**.
2. Dale al TV Box una IP fija en el router y escríbela en `config.toml` → `[tv] ip`.
3. La primera vez que Boxi se conecte, aparece un aviso en la TV: elige **Permitir siempre**.

Frases: "pon el canal 12", "canal siguiente", "canal anterior", "sube el volumen de la tele",
"silencia la tele", "pausa la tele", "agrega a favoritos", "abre la tele", "apaga la tele".

Para pedir canales por nombre ("pon ESPN"), agrégalos en `[tv.canales]` con su número de SBC TV.

## Casa inteligente (Home Assistant)

Si tienes [Home Assistant](https://www.home-assistant.io/), Boxi puede encender y apagar lo que
este controle (luces, enchufes, ventiladores):

1. En Home Assistant, crea un **token de acceso de larga duración** (en tu perfil) y ponlo en
   `.env` como `BOXI_HA_TOKEN=...`.
2. En `config.toml`, completa `[casa] url` y los nombres en `[casa.dispositivos]`.

## Agregar una habilidad

Cada habilidad es un archivo en `boxi/habilidades/`. Ejemplo mínimo:

```python
from .base import Habilidad, Herramienta, Intencion, patron

class Saludo(Habilidad):
    def intenciones(self):        # frases que Boxi entiende sola
        return [Intencion(patron(r"buenos dias"), lambda m, texto: "¡Buenos días!")]

    def herramientas(self):       # la misma acción, descrita para Claude (opcional)
        return []
```

Luego agrégala a la lista en `boxi/habilidades/__init__.py`. El texto llega sin tildes ni
mayúsculas ("¿Qué día es?" → `que dia es`).

## Archivos

```
boxi/
├── boxi/
│   ├── __main__.py     arranque y modos (--texto, --oir, --decir)
│   ├── oido.py         micrófono, palabra "Boxi" y transcripción
│   ├── cerebro.py      decide quién responde
│   ├── ia.py           conversación con Claude y uso de herramientas
│   ├── voz.py          voz (Piper) y sonidos
│   ├── numeros.py      "veinticinco" ⇄ 25, duraciones
│   └── habilidades/    hora, temporizador, clima, tv, volumen, casa, chistes, sistema
├── tests/              pruebas (python -m unittest discover -s tests)
├── config.ejemplo.toml
├── instalar.sh
└── boxi.service        arranque automático con systemd
```

## Problemas comunes

| Síntoma | Qué revisar |
|---|---|
| No reacciona a "Boxi" | `python -m boxi --oir`: ¿aparece lo que dices? Agrega la variante. Revisa el micrófono con `arecord -l` y elige otro en `[oido] dispositivo` (lista: `python -m sounddevice`). |
| Se activa solo con la TV | Baja el volumen de la TV o usa el motor `openwakeword`. |
| No se oye nada | `speaker-test -t wav`; elige la salida con `sudo raspi-config` → System → Audio. |
| La voz suena robótica | No encontró el modelo de Piper y usa espeak: revisa `modelos/`. |
| "No pude conectarme al TV Box" | `adb connect IP:5555` a mano y acepta el aviso en la TV. |
| "Todavía no tengo credenciales" | `ant auth login` o `ANTHROPIC_API_KEY` en `.env`. |
