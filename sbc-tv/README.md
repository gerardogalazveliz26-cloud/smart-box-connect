# SBC TV

Mini app para reproducir **tus canales autorizados**. Funciona en:

- **Smart TV Samsung (Tizen)**, instalada como app (`.wgt`)
- Android TV, TV Box, celular y PC, desde el navegador

Reproduce HLS (`.m3u8`) con hls.js, o de forma nativa en Samsung y Safari, además de MP4. Si la señal se cae, se reconecta sola.

## Agregar tus canales

Edita `canales.json`:

```json
{
  "canales": [
    { "numero": 1, "nombre": "Mi Canal", "categoria": "Noticias",
      "logo": "https://.../logo.png", "url": "https://.../canal.m3u8" }
  ]
}
```

- `numero`, `logo` y `categoria` son opcionales. Si no pones número, se asigna uno automáticamente.
- También puedes usar una lista **M3U**: en `config.js` cambia `FUENTE` por la URL de la lista (`#EXTM3U`). Se leen `tvg-logo`, `group-title` y `tvg-chno`.
- Si `FUENTE` es una URL remota, puedes cambiar los canales sin reinstalar la app.

## Control remoto

| Tecla | Acción |
|---|---|
| ▲ ▼ | moverse por la lista (en pantalla completa: cambiar canal) |
| ◀ ▶ | cambiar de categoría |
| OK | ver el canal; si ya se está viendo, pantalla completa |
| CH+ / CH− | canal siguiente / anterior |
| 0-9 | ir a un número de canal |
| INFO | mostrar el canal actual |
| Atrás | salir de pantalla completa / cerrar la app |

Recuerda el último canal y la última categoría.

## Instalar en un TV Samsung (Tizen)

1. Instala **Tizen Studio** con la extensión *TV Extensions* y crea un **certificado Samsung** (Tools → Certificate Manager).
2. En el TV: **Apps** → con el control, marca `1 2 3 4 5` → activa **Developer mode** y pon la IP de tu PC. Reinicia el TV.
3. En Tizen Studio: *File → Import → Tizen → Tizen Project*, elige la carpeta `sbc-tv`, y luego *Run As → Tizen Web Application* con el TV conectado (Device Manager → IP del TV).

Por terminal:

```bash
tizen package -t wgt -s TU_PERFIL_DE_CERTIFICADO -- sbc-tv
sdb connect IP_DEL_TV
tizen install -n "SBC TV.wgt" -t NOMBRE_DEL_TV
```

El paquete `.wgt` queda firmado con tu certificado. Sirve para los TV que agregaste al certificado de distribuidor; para otros TV hay que agregar su DUID al certificado.

## Usar en navegador (Android, PC, celular)

Publícala en GitHub Pages (Settings → Pages → rama `main`) y abre
`https://gerardogalazveliz26-cloud.github.io/smart-box-connect/sbc-tv/`.

> En el navegador, los servidores de los canales deben permitir **CORS** (`Access-Control-Allow-Origin`) y usar **HTTPS** si la página está en HTTPS. Instalada en Tizen, la app no tiene esas restricciones.

## Archivos

| Archivo | Uso |
|---|---|
| `index.html`, `estilo.css`, `app.js` | la app |
| `config.js` | fuente de canales y opciones |
| `canales.json` | lista de canales |
| `config.xml`, `icon.png` | configuración del paquete Tizen |
| `lib/hls.min.js` | hls.js 1.5.20 (licencia Apache 2.0, ver `lib/hls.LICENSE`) |
