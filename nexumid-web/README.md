# NexumID Web

La versión web de NexumID IPTV. Se instala como app (PWA) en el **iPhone**, y también funciona en Android, PC y el navegador de los Smart TV. Usa el **mismo panel** (`../panel/`) y las mismas activaciones que la app Android.

**Dirección** (GitHub Pages, rama `main`, carpeta raíz):
`https://gerardogalazveliz26-cloud.github.io/smart-box-connect/nexumid-web/`

## Qué trae la versión 1.0

- Activación con código `NX-XXXXX-XXXXX`: se carga desde el panel, igual que en Android. La web revisa cada 3 minutos si el proveedor dio de baja el equipo, cambió las listas o si el servicio venció.
- Ingreso manual con servidor, usuario y contraseña, o pegando el enlace M3U. Se pueden tener varias listas.
- TV en vivo: categorías, búsqueda, favoritos, recientes, guía actual y siguiente, cambio de canal (◀ ▶, también con RePág/AvPág) y reconexión automática.
- El WhatsApp sale del mismo `updates/nexumid-config.json` que usa la app Android.

Películas y series todavía no están en esta versión.

## 1. Crear el proxy (una sola vez)

El navegador no puede hablar directo con un servidor Xtream: el servidor no permite llamadas desde páginas web (CORS) y, si es `http://`, el iPhone lo bloquea dentro de una página `https://`. El proxy resuelve las dos cosas. El código está en `proxy/worker.js`.

**Cloudflare Workers (gratis, se puede hacer desde el celular):**

1. Entra a dash.cloudflare.com → *Workers & Pages* → *Create* → *Create Worker*. Ponle de nombre `nexumid-proxy` → *Deploy*.
2. *Edit code*: borra todo, pega el contenido de `proxy/worker.js` y toca *Deploy*.
3. *Settings → Variables*: agrega `ALLOWED_ORIGINS` = `https://gerardogalazveliz26-cloud.github.io`.
4. Copia la dirección del worker, por ejemplo `https://nexumid-proxy.tu-cuenta.workers.dev`.

Abre esa dirección en el navegador. Si ves `{"ok":true,...}`, está funcionando.

> **Si tu servidor Xtream es una IP** (por ejemplo `http://45.12.3.4:8080`), Cloudflare Workers no puede conectarse a él. En ese caso usa la versión Node, `proxy/server.mjs`, en un VPS o PC:
> ```
> ALLOWED_ORIGINS=https://gerardogalazveliz26-cloud.github.io node server.mjs
> cloudflared tunnel --url http://localhost:8787
> ```
> Luego reinícialo agregando `PUBLIC_URL=<la dirección https que te dio cloudflared>`.

## 2. Configurar la web

En `nexumid-web/config.json`, pega la dirección del proxy:

```json
{ "proxy": "https://nexumid-proxy.tu-cuenta.workers.dev" }
```

Sube el cambio. Para probar otro proxy sin tocar el repo: *Ajustes → Avanzado → Proxy*.

## 3. Instalar en el iPhone

1. Abre la dirección en **Safari**.
2. Toca *Compartir* → **Agregar a inicio**.
3. Abre NexumID desde el ícono nuevo y recién ahí mira el código.

**Importante:** la app que queda en la pantalla de inicio guarda sus datos aparte de Safari, así que tiene **su propio código**. Activa el código que muestra la app instalada, no el que viste en Safari. Si un cliente pierde su código porque borró los datos, entra en *Ya tengo un código* y escribe el anterior.

## Cómo funciona por dentro

| Archivo | Qué hace |
|---|---|
| `js/activation.js` | Código del equipo, lectura y descifrado de `activaciones/<id>.json` (AES-256-GCM + PBKDF2, igual que el panel y `Activation.kt`) |
| `js/xtream.js` | API `player_api.php` (login, categorías, canales, guía corta) |
| `js/player.js` | HLS nativo en Safari, hls.js (`lib/`) en el resto y mpegts.js si el servidor no entrega `.m3u8` |
| `js/app.js` | Pantallas, lista de canales y revisión periódica de la activación |
| `sw.js` | Guarda la app para que abra rápido; siempre busca primero la versión nueva |
| `proxy/` | Proxy para Cloudflare Workers o Node |

- En el iPhone los canales se piden en HLS (`.m3u8`). Si el servidor no lo tiene habilitado (`allowed_output_formats`), el iPhone no puede reproducirlo.
- El vencimiento se calcula con la hora del proxy, no con la del teléfono, igual que la app Android usa la hora de GitHub.
- El proxy solo deja pasar rutas de Xtream (`player_api.php`, `/live/`, `/movie/`, `/series/`, HLS) y bloquea direcciones de redes privadas.
- Cada actualización se publica subiendo los cambios al repo: los clientes la reciben la próxima vez que abren la app.
