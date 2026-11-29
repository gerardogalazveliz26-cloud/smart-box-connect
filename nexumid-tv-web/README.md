# NexumID IPTV para Samsung (Tizen)

Versión para televisores Samsung de la app NexumID IPTV. Usa **el mismo panel** (`../panel/`) y el mismo sistema de activación que la app Android: el televisor muestra su código `NX-XXXXX-XXXXX`, tú lo cargas en el panel y el televisor se activa solo.

## Funciones

- Activación remota con código y QR para enviar el código por WhatsApp. El código se saca del identificador del televisor (DUID), así que no cambia al reinstalar.
- Altas, cambios, bajas y fecha de vencimiento desde el panel. El televisor los revisa cada 3 minutos.
- Inicio de sesión manual con servidor, usuario y contraseña, o con un enlace M3U. Se pueden tener varias listas.
- **TV en vivo**: categorías, vista previa, guía actual y siguiente, pantalla completa, ▲▼ y CH+/CH− para cambiar de canal, números del control para ir a un canal, favoritos (botón rojo o menú OK), recientes y reconexión automática.
- **Películas y series**: grilla de pósters, orden por recientes, A-Z o puntuación, ficha con sinopsis y reparto, temporadas y episodios. Al terminar un episodio pasa solo al siguiente.
- **Seguir viendo**, búsqueda global, control parental con PIN (`0000` por defecto), audio y subtítulos, y formato de imagen.
- Reproductor **AVPlay** de Samsung: reproduce MPEG-TS, HLS, MP4 y MKV.
- Funciona solo con las flechas, OK y VOLVER, incluido el control Samsung sin botones de colores.

Requiere un televisor Samsung con Tizen 3.0 o superior (modelos 2017 en adelante).

## Compilar

```bash
cd nexumid-tv-web
npm install
npm run build        # crea dist/NexumID-IPTV-Samsung-<versión>.wgt
npm test             # prueba el cifrado contra WebCrypto
```

Para una versión nueva, sube `version` en `package.json`.

La prueba completa en navegador levanta un servidor Xtream y un panel de prueba:

```bash
node test/mock-server.mjs &
node test/e2e.mjs          # con <video> del navegador
node test/e2e.mjs avplay   # con un AVPlay simulado
```

## Instalar en el televisor

El `.wgt` sale **sin firmar**. Samsung solo instala apps firmadas con un certificado ligado a cada televisor, y la firma se agrega al instalar.

### Opción fácil: Apps2Samsung (Windows, Mac o Linux)

1. En el televisor abre **Apps**, presiona **1 2 3 4 5** con el control y activa **Developer mode**. En *Host PC IP* pon la IP de tu PC y reinicia el televisor.
2. En el PC instala [Apps2Samsung](https://github.com/Apps2Samsung/Apps2Samsung) (antes Jellyfin2Samsung).
3. Elige el televisor, la opción de **.wgt personalizado** y el archivo `NexumID-IPTV-Samsung-<versión>.wgt`. El programa crea el certificado y firma e instala la app.
4. Si aparece *"Invalid certificate chain"*, vuelve a crear el certificado en el programa e intenta de nuevo.

### Opción oficial: Tizen Studio

1. Instala Tizen Studio con *Samsung Certificate Extension* y *TV Extensions*.
2. En **Certificate Manager** crea un certificado **Samsung** (pide tu cuenta Samsung) y agrega el DUID del televisor.
3. En **Device Manager** conecta el televisor (en modo desarrollador, como en el paso 1 de arriba).
4. Firma e instala:
   ```bash
   tizen package -t wgt -s <perfil> -- NexumID-IPTV-Samsung-1.0.3.wgt
   tizen install -n NexumID-IPTV-Samsung-1.0.3.wgt -t <televisor>
   ```

Con un certificado de *distribuidor* que incluya varios DUID se puede instalar la misma app en varios televisores. Para muchos clientes conviene publicarla en la **Samsung Seller Office**: allí Samsung firma la app y los clientes la bajan de la tienda.
