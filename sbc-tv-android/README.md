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

Los favoritos aparecen en la categoría **★ Favoritos** y con una estrella en la lista. Se guardan por cada lista y se mantienen aunque la lista se actualice.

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
| Buscar | abrir el buscador |
| Atrás | salir de pantalla completa / cerrar |

En el celular: toca un canal para verlo, y toca el video para ponerlo en pantalla completa (gira a horizontal).

## Formatos

- **M3U**: lee `tvg-logo`, `group-title`, `tvg-chno`, `tvg-name`, `#EXTGRP` y las opciones `#EXTVLCOPT:http-user-agent` / `http-referrer`.
- **JSON**: el mismo formato de la versión web (`../sbc-tv/canales.json`).
- Video: HLS (`.m3u8`), MPEG-TS (`.ts` y enlaces sin extensión) y MP4. Si la señal se cae, reconecta sola.

## Compilar

El workflow `.github/workflows/sbc-tv-android.yml` prueba y compila el APK en cada push que toque esta carpeta, y lo publica en *Releases* con el tag `sbc-tv-android-v<versión>`.

- Para una versión nueva, sube `versionCode` y `versionName` en `app/build.gradle.kts`.
- **Firma**: agrega en *Settings → Secrets and variables → Actions* los secretos `SBCTV_KEYSTORE_B64`, `SBCTV_KEYSTORE_PASSWORD`, `SBCTV_KEY_ALIAS` y `SBCTV_KEY_PASSWORD` (si no están, usa los `NEXUMID_*`). Sin secretos, el APK se firma con una clave temporal y cada versión hay que desinstalar la anterior antes de instalarla.

## Lista precargada

Al abrir, la app lee **`updates/sbc-tv-config.json`** (rama `main`) y agrega esa lista automáticamente:

```json
{ "enabled": true, "nombre": "Android Latinos TV", "url": "https://android-latinos.com/tv/tv.php" }
```

- Para cambiar la lista de todos los equipos, edita ese archivo: no hace falta reinstalar. La app reemplaza la lista precargada anterior y no toca las listas que agregó cada cliente.
- Si el cliente borra la lista precargada, no se vuelve a agregar (a menos que cambies la URL).
- Si el archivo no se puede leer, usa la de respaldo que va dentro del APK (`sbctv.listaPredeterminada` y `sbctv.listaNombre` en `gradle.properties`).
- Si la URL abre una página web en lugar de una lista M3U, la app lo avisa en pantalla.
