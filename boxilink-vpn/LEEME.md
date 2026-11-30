# BoxiLink VPN 0.6.3 LAB

BoxiLink usa OpenVPN UDP con servidores públicos de VPN Gate. Automático busca entre Japón, Canadá, Venezuela, Costa Rica, Singapur e India. Al elegir un país, los intentos se limitan a ese país. La disponibilidad depende de VPN Gate.

El APK LAB incluye el motor OpenVPN 2 para ARM y x86, de 32 y 64 bits.

Al conectar, la app consulta el listado oficial si la copia local tiene más de 10 minutos. En Ajustes se puede solicitar una actualización manual. Si VPN Gate falla, se puede usar una copia de hasta una hora. La selección admite perfiles UDP publicados en el CSV y perfiles UDP oficiales de servidores identificados en el CSV que publican un puerto UDP en su ficha web.

El tiempo de 1 a 60 segundos comienza después de abrir la aplicación destino. Permanente deja el túnel activo mientras dure esa sesión y permite desconectarlo desde BoxiLink o la notificación. El túnel cubre la aplicación seleccionada. VPN Gate registra conexiones.

## Compilar

Usa JDK 17, Android SDK 35, Build Tools 35.0.0 y acceso a los repositorios declarados en Gradle.

```sh
./gradlew --no-daemon :app:testDebugUnitTest :app:assembleRelease
```

El APK optimizado sin firmar se genera en `app/build/outputs/apk/release/app-release-unsigned.apk`. Para instalarlo, fírmalo con `apksigner`. Para actualizar una instalación existente, usa la misma llave y un código de versión superior al instalado. Si distribuyes la compilación, incluye el código correspondiente y las licencias del motor OpenVPN de acuerdo con sus términos. La revisión fijada se indica en NOTICE.

Para la prueba en equipo, selecciona la app destino y prueba 1 segundo, 60 segundos y Permanente. Comprueba que Android solicite permiso la primera vez, que la app destino se abra después de que OpenVPN confirme el túnel y que los modos temporizados lo cierren. Prueba un país con servidores y uno sin servidores y revisa el selector con control remoto.
