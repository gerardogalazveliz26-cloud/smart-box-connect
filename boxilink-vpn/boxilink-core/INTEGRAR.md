# Integrar BoxiLink en otra app

`boxilink-core` es el motor completo de BoxiLink **sin pantallas**. Hace lo mismo que la app BoxiLink:
- Solo usa OpenVPN UDP.
- Solo usa servidores de Canadá, Singapur, Emiratos Árabes Unidos, Japón, Indonesia, India y Tailandia.
- Mide desde el aparato cuál servidor responde más rápido y se conecta a ese.
- Si un servidor falla, cambia solo al siguiente. Si se corta internet, reconecta cuando vuelve la red.

Integrado en otra app (la "app anfitriona"), la VPN se conecta **al abrir esa app** y lleva **solo el tráfico de esa app**. El usuario no ve BoxiLink. Lo único visible:

1. **La primera vez**, Android pregunta si se permite la VPN. Es obligatorio y no se puede saltar. Después ya no vuelve a preguntar.
2. **Mientras la VPN está activa**, Android exige una notificación. La de BoxiLink lleva el nombre de la app y un botón "Desconectar".

## 1. Descargar y copiar el módulo

Descarga `boxilink-core-<versión>.zip` de la Release de BoxiLink en GitHub (etiqueta `boxilink-vpn-v<versión>`). Descomprímelo en la carpeta raíz del proyecto de la app anfitriona, junto a la carpeta `app/`. Queda así:

```
MiApp/
├── app/
├── boxilink-core/      ← lo que trae el zip
├── build.gradle
└── settings.gradle
```

Agrégalo en `settings.gradle`:

```groovy
include ':app', ':boxilink-core'
```

El motor OpenVPN se descarga de JitPack. En `settings.gradle`, dentro de `dependencyResolutionManagement { repositories { … } }`:

```groovy
maven { url = uri("https://jitpack.io"); content { includeGroup("com.github.nizwar") } }
```

Si el proyecto usa Kotlin DSL (`settings.gradle.kts`): `include(":boxilink-core")` y `maven("https://jitpack.io") { content { includeGroup("com.github.nizwar") } }`.

Si en el `build.gradle` raíz no está, agrega el plugin de librería, con la misma versión que el plugin de aplicación: `id 'com.android.library' version '8.7.3' apply false`.

## 2. Configurar la app anfitriona

En `app/build.gradle`:

```groovy
android {
    defaultConfig {
        minSdk 24   // o mayor
    }
    compileOptions {
        coreLibraryDesugaringEnabled true
    }
    // Obligatorio para el motor OpenVPN: su programa debe quedar descomprimido para ejecutarse.
    packaging {
        jniLibs {
            useLegacyPackaging true
            excludes += ['**/libovpn3.so', '**/libosslutil.so', '**/libosslspeedtest.so']
        }
    }
}
dependencies {
    implementation project(':boxilink-core')
    coreLibraryDesugaring 'com.android.tools:desugar_jdk_libs:2.1.5'
}
```

En `AndroidManifest.xml`, dentro de `<application …>`, agrega `android:extractNativeLibs="true"`.

No hace falta declarar permisos ni servicios: el módulo ya trae los suyos (internet, estado de red, notificaciones, servicio en primer plano y el servicio VPN).

## 3. Llamarlo al arrancar

En la **primera pantalla** de la app (la Activity que abre el ícono):

```java
import cl.smartboxconnect.boxilink.BoxiLink;

@Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    // … el contenido de la app …
    BoxiLink.start(this, new BoxiLink.Options());   // Automático, permanente
}

@Override protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    BoxiLink.onActivityResult(this, request, result);   // respuesta al permiso de VPN
}
```

Eso es todo. `start` no bloquea la app: la búsqueda y la conexión ocurren en segundo plano (normalmente 5 a 15 segundos).

En Kotlin es igual: `BoxiLink.start(this, BoxiLink.Options())` y `BoxiLink.onActivityResult(this, requestCode, resultCode)`.

## Opciones

```java
new BoxiLink.Options()
    .country("SG")    // "AUTO" (por defecto) o CA, SG, AE, JP, ID, IN, TH
    .seconds(0);      // 0 = permanente (por defecto); 1 a 60 = se cierra tras ese tiempo
```

## Otras funciones

| Llamada | Para qué |
|---|---|
| `BoxiLink.stop(context)` | Desconecta la VPN. |
| `BoxiLink.isActive()` | `true` mientras hay una sesión (conectando o conectada). |
| `BoxiLink.state(context)` | `IDLE`, `CONNECTING` o `CONNECTED`. |
| `BoxiLink.status(context)` | Último mensaje, por ejemplo "Conectado · Singapur · UDP · permanente". |
| `BoxiLink.listen(context, (state, message) -> …)` | Avisa cada cambio. Devuelve un `Closeable`; ciérralo en `onDestroy`. |
| `BoxiLink.measure(context, "AUTO")` | Descarga y mide los servidores (en un hilo aparte, tarda unos segundos). |
| `BoxiLink.diagnostic(context)` | Informe para soporte, sin claves ni IP de servidores. |
| `BoxiLink.countryCodes()` / `countryName(code)` | Países disponibles y sus nombres. |

Si quieres que la app **espere** a la VPN antes de cargar su contenido (por ejemplo, para que la primera petición ya salga protegida), usa `listen` y carga el contenido cuando llegue `CONNECTED`.

## Ejemplo completo

`ejemplo-anfitrion/` es una app mínima que hace exactamente esto: al abrirse conecta BoxiLink y muestra el estado en pantalla. GitHub Actions la compila junto con BoxiLink para comprobar que la integración funciona.

## Notas

- Todo el tráfico de la app anfitriona pasa por la VPN. La descarga de la lista de servidores y las mediciones salen por la red real (Wi-Fi o datos), para que BoxiLink pueda cambiar de servidor aunque el túnel esté caído.
- Si otra app VPN está activa, Android la reemplaza por esta al conectar (solo puede haber una VPN a la vez).
- En Android 13 o más nuevo, si el usuario no permite notificaciones, la VPN funciona igual, pero no se ve el aviso con "Desconectar".
- VPN Gate publica servidores de voluntarios. Su disponibilidad cambia y registran las conexiones.
