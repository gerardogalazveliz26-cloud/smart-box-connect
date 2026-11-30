# BoxiLink VPN 0.8.0 LAB

BoxiLink usa **solo OpenVPN UDP** con servidores públicos de VPN Gate. Los servidores que solo ofrecen TCP se descartan. Solo la aplicación elegida pasa por el túnel.

## Estructura

| Carpeta | Qué es |
|---|---|
| `boxilink-core/` | El motor sin pantallas (VPN, medición, reconexión). Se puede integrar en cualquier app: ver `boxilink-core/INTEGRAR.md`. |
| `app/` | La app BoxiLink: elige país, tiempo y app destino, y usa el motor. |
| `ejemplo-anfitrion/` | App mínima de ejemplo que conecta BoxiLink al arrancar. |

## Cómo elige el servidor

- Solo usa servidores de **Canadá, Singapur, Emiratos Árabes Unidos, Japón, Indonesia, India y Tailandia**. Los servidores de otros países se ignoran.
- **Automático** elige entre esos 7 países.
- Antes de conectar, BoxiLink **mide desde el propio equipo** hasta 64 servidores UDP en paralelo, en unos 4 segundos. Les envía el saludo de OpenVPN por UDP y anota cuánto tardan en responder.
- Se conecta primero al que responde **más rápido**. VPN Gate ordena su lista con una puntuación medida desde Japón; por eso la versión 0.6.3 casi siempre terminaba en un servidor japonés.
- Al elegir un país, solo se usan servidores de ese país.

## Cómo se mantiene conectado

- Si un servidor no conecta en 18 segundos, prueba el siguiente de la lista medida (hasta 10). Si ninguno funciona, descarga la lista de nuevo, vuelve a medir y repite. Antes de rendirse prueba hasta 30 servidores en 3 rondas.
- Si la conexión **se cae después de conectar**, ya no se cierra la sesión: el motor intenta recuperarla en el mismo servidor durante 15 segundos y, si no lo logra, cambia solo al siguiente servidor más rápido.
- Si **se corta internet** (cambio entre Wi-Fi y datos, router reiniciado), espera a que vuelva la red y reconecta sola.
- Mantiene viva la conexión con un ping cada 10 segundos, para que los routers no la cierren. Si no hay respuesta en 40 segundos, se reinicia.
- Ajusta el tamaño de los paquetes (`mssfix 1360`) para que funcione bien en redes móviles, PPPoE y TV boxes.
- Si la web de VPN Gate no responde, usa la última lista guardada (hasta 24 horas).

El tiempo de 1 a 60 segundos comienza después de abrir la aplicación destino. Permanente deja el túnel activo hasta desconectarlo desde BoxiLink o la notificación. VPN Gate registra conexiones.

## Compilar

GitHub Actions lo compila solo: `.github/workflows/boxilink-vpn.yml`, cada vez que cambia algo en `boxilink-vpn/`.

Para compilar a mano: JDK 17, Android SDK 35 y Build Tools 35.0.0.

```sh
./gradlew --no-daemon :boxilink-core:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease
```

El APK sin firmar queda en `app/build/outputs/apk/release/app-release-unsigned.apk`. Para instalarlo, fírmalo con `apksigner`. Para actualizar una instalación existente, usa la misma llave y un código de versión mayor. Si distribuyes la compilación, incluye el código correspondiente y las licencias del motor OpenVPN de acuerdo con sus términos. La revisión fijada se indica en NOTICE.

## Prueba en equipo

1. Automático, Permanente: debe conectar a un país cercano (no siempre Japón). Diagnóstico → "Mejor servidor medido".
2. Con la VPN conectada, apaga y prende el Wi-Fi: debe mostrar "Sin internet" y reconectar sola.
3. Cambia de Wi-Fi a datos móviles: debe recuperarse o cambiar de servidor sin desconectar.
4. Prueba 1 segundo y 60 segundos: la VPN se cierra al terminar el tiempo.
5. Elige un país sin servidores: debe avisar "Sin servidores disponibles".
6. Revisa el selector con el control remoto.
