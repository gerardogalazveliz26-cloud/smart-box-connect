# SBC TV para Android

Reproductor de **listas de canales M3U o JSON** para Android TV, TV Box y celulares (Android 5.0 o superior). Funciona igual que en Roku: pegas la URL de tu lista y aparecen los canales.

## Cómo se usa

1. Abre la app. La primera vez pide **Agregar lista**: un nombre (opcional) y la **URL de la lista** (`http://…/lista.m3u`).
2. Aparecen los canales agrupados por categoría (`group-title` del M3U).
3. Para agregar, cambiar, actualizar o borrar listas: botón **Listas** arriba a la derecha, o tecla **MENÚ** del control.

La lista descargada se guarda en el equipo: si un día no carga, se usa la última copia.

### Buscador

Botón **Buscar** (o la tecla de búsqueda del control). Encuentra canales de toda la lista por nombre, sin importar tildes ni mayúsculas, o por número exacto. Con ▼ bajas a los resultados; con Atrás cierras el buscador.

### Favoritos

- **TV / TV Box**: mantén presionado **OK** sobre un canal, o presiona la **tecla amarilla** (también funciona mientras ves el canal en pantalla completa).
- **Celular**: mantén el dedo sobre el canal.

Los favoritos aparecen en la categoría **★ Favoritos** y con una estrella en la lista. Botón **★ Favoritos** arriba (o la categoría ★ Favoritos). Reúne los favoritos de **todas** las listas, y se pueden ver aunque la lista de donde salieron no esté cargada. Dentro de favoritos, CH+/CH− recorre solo los favoritos.

## Control remoto

| Tecla | Acción |
|---|---|
| ▲ ▼ | moverse por la lista |
| ◀ ▶ | cambiar de categoría |
| OK | ver el canal; si ya se está viendo, pantalla completa |
| CH+ / CH− | canal siguiente / anterior (también ▲▼ en pantalla completa) |
| 0-9 | ir a un número de canal |
| INFO | mostrar el canal actual |
| Mantener OK / tecla amarilla | agregar o quitar de favoritos |
| Tecla de audio / tecla verde | cambiar la pista de audio del canal |
| Buscar | abrir el buscador |
| Atrás | salir de pantalla completa / cerrar |

En el celular: toca un canal para verlo, y toca el video para ponerlo en pantalla completa (gira a horizontal).

## SBC TV Voz 1.0 (app aparte para personas no videntes o con baja visión)

Mismo código, compilado con `-Pvoz` por el workflow `.github/workflows/sbc-tv-voz.yml`: paquete `com.smartboxconnect.sbctv.voz` (se instala junto a SBC TV), nombre **SBC TV Voz**, versión propia (`VERSION_VOZ` en `app/build.gradle.kts`), mismas listas del panel, y su **propio panel**: `panel-sbc-tv-voz/index.html` (GitHub Pages: `https://gerardogalazveliz26-cloud.github.io/smart-box-connect/panel-sbc-tv-voz/`), que guarda en `updates/sbc-tv-voz-listas.json`, `updates/sbc-tv-voz-archivos/` y lee `updates/sbc-tv-voz-config.json` (misma clave del panel que SBC TV). Actualizaciones igual que SBC TV: cada compilación de `main` se anuncia en `updates/sbc-tv-voz.json` (novedades en `NOVEDADES-VOZ.txt`, cartel opcional `updates/sbc-tv-voz-cartel.jpg`); las ramas de trabajo salen como prueba. Enlace fijo: `releases/download/sbc-tv-voz-descarga/sbc-tv-voz.apk` (Downloader 1859286). SBC TV normal no muestra nada de esto (solo mejora los avisos para quien usa TalkBack).

En SBC TV Voz la voz está siempre encendida y el modo se elige solo según el equipo (se cambia en **Listas → Modo voz**; *Apagado* es solo para pruebas y vuelve al abrir). La interfaz es más simple (sin Comunidad, +18, Transmitir ni Eventos deportivos, letras grandes) y la ayuda **¿Cómo se usa SBC TV Voz?** es solo para personas no videntes. Nada cambia en el sistema: al salir de la app, el equipo queda igual.

- **TV Box (control remoto):** lee lo que tiene el foco al moverse con ▲▼◀▶.
- **Celular (pantalla táctil):** lector táctil propio, como TalkBack pero solo dentro de SBC TV. Tocar lee lo que hay debajo del dedo (con un recuadro azul) y arrastrar despacio explora; doble toque abre lo marcado; doble toque manteniendo el dedo = favorito; deslizar ◀▶ pasa al anterior/siguiente; deslizar ▲▼ cambia de canal en pantalla completa o recorre la lista de a un canal; **arrastrar con dos dedos** mueve la lista rápido y al soltar lee el primer canal visible.

- La app habla en español: el canal que empieza («Canal 7, TVN»), lo que tiene el foco, «Cargando», «Sin señal, reintentando», favoritos, número marcado, pista de audio y los diálogos (opciones y botones). Mientras habla, el volumen del canal baja.
- Al abrir, va directo al último canal en **pantalla completa**: ▲▼ cambian de canal, **OK** dice qué se está viendo, la categoría, el país y la hora.
- **Atrás** abre la lista de canales (letras grandes); en la lista, Atrás dos veces para salir (la primera avisa).
- **Manejo por voz** (si el equipo tiene reconocimiento de voz): en TV Box, botón del micrófono del control (o Buscar, o mantener OK viendo un canal); en celular, tocar la pantalla con dos dedos. Entiende frases naturales: «pon el canal trece», «pon TVN», «cámbiale», «el anterior», «¿qué estoy viendo?», «¿qué hora es?», «súbele/bájale el volumen», «silencio», «guárdalo en favoritos», «mis favoritos», «la lista de canales», «pantalla completa», «ayuda». Si no es una orden, busca el canal por su nombre (con un solo resultado, lo pone de inmediato). La interpretación está en `Comandos.kt` (sin costo ni servidor).
- Películas y series: dice el título, pausa/reproduciendo y «Minuto 12 de 95» al adelantar o retroceder.
- Con TalkBack encendido, la app no usa su propia voz (no se escucha doble): manda los avisos a TalkBack.
- Si el equipo no tiene voz en español, avisa y abre los ajustes de voz: instalar **Servicios de voz de Google** y elegir Español.

## Formatos

- **M3U**: lee `tvg-logo`, `group-title`, `tvg-chno`, `tvg-name`, `#EXTGRP` y las opciones `#EXTVLCOPT:http-user-agent` / `http-referrer`.
- **JSON**: el mismo formato de la versión web (`../sbc-tv/canales.json`).
- Audio: incluye FFmpeg para AC-3/E-AC-3 (Dolby), DTS y MP2, que muchos TV Box no decodifican.
- Video: HLS (`.m3u8`), MPEG-TS (`.ts` y enlaces sin extensión) y MP4. Si la señal se cae, reconecta sola.

## Compilar

El workflow `.github/workflows/sbc-tv-android.yml` prueba y compila el APK en cada push que toque esta carpeta, y lo publica en *Releases* con el tag `sbc-tv-android-v<versión>`.

- Para una versión nueva, sube `versionCode` y `versionName` en `app/build.gradle.kts`.
- **Firma**: siempre con la clave fija `.github/firma/sbctv.jks`, así cada versión se instala encima de la anterior. No la borres ni la cambies. (Si cargas los secretos `SBCTV_KEYSTORE_*`, se usan esos.)

## Lista principal (listas precargadas)

Las listas precargadas se juntan en una sola **Lista principal**. El cliente ve los canales, pero no ve los nombres ni las direcciones de esas listas, y no puede editarlas ni borrarlas. Sus propias listas sí aparecen en el menú **Listas**.

Hay cuatro lugares para precargar listas (se juntan todas, sin repetir):

| Dónde | Para qué | ¿Hace falta reinstalar? |
|---|---|---|
| **Panel** `panel/sbc-tv.html` (recomendado) | Agregar, quitar o desactivar listas, con o sin contraseña. Se guardan **cifradas** en `updates/sbc-tv-listas.json`. | No. Llega sola a los equipos |
| Secreto de GitHub `SBCTV_LISTAS` | Listas fijas con credenciales. Una por línea: `Nombre|URL`. Van cifradas dentro del APK. | Sí |
| `gradle.properties` → `sbctv.listas` | Listas fijas públicas. | Sí |
| `updates/sbc-tv-config.json` | Listas públicas sin cifrar. | No |

### Panel

1. En GitHub → *Settings → Secrets and variables → Actions*, crea el secreto **`SBCTV_CLAVE_PANEL`** con una clave larga (mínimo 8 caracteres) y vuelve a compilar la app (cualquier push a `sbc-tv-android/` o *Run workflow*).
2. Abre el panel: `https://gerardogalazveliz26-cloud.github.io/smart-box-connect/panel/sbc-tv.html` (GitHub Pages) o el archivo descargado en Chrome.
3. Pega tu token de GitHub (Contents: Read and write) y **la misma clave** del secreto.
4. Agrega, quita o desactiva listas y pulsa **Guardar cambios**.

La app revisa el panel al abrir, al volver a ella y cada 15 minutos. Si algo cambió, actualiza los canales en segundo plano, sin mensajes y sin cortar el canal que se está viendo.

Si una URL abre una página web en lugar de una lista M3U, la app lo avisa en pantalla.
