# NexumID IPTV para Roku v1.1.0

Canal de Roku (BrightScript + SceneGraph) conectado a la **misma activación que NexumID IPTV para Android**. No se modificó el panel, los endpoints ni los registros de clientes.

## Cómo se activa (igual que en Android)

1. El Roku muestra su propio código `NX-XXXXX-XXXXX`.
2. Ese código se escribe en el panel (`panel/index.html`) y ahí se cargan la lista Xtream, el vencimiento y el nombre del cliente, como con cualquier equipo.
3. El panel guarda `activaciones/<id>.json` cifrado, y el Roku lo detecta solo:
   - cada 15 segundos durante los primeros 10 minutos;
   - después, cada 60 segundos.

Detalles técnicos:

- El cifrado es idéntico al de `Activation.kt`: el id del archivo es `SHA-256("nexumid-activacion:" + código)`, la clave sale de PBKDF2-SHA256 con 60.000 iteraciones y el contenido va en AES-256-GCM.
- Esas 60.000 iteraciones son pesadas para un Roku. La primera lectura puede tardar hasta un minuto en equipos antiguos. Después la clave queda guardada en el equipo y no se vuelve a calcular mientras el panel no cambie la activación.
- El código del Roku se deriva del identificador del equipo para este canal, así que se mantiene aunque se reinstale.

## Con la app en uso (igual que ActivationGuard)

El Roku revisa la activación cada 3 minutos:

| Situación | Qué hace el Roku |
|---|---|
| Baja en el panel (archivo borrado) | Corta, borra la lista del equipo y vuelve a mostrar el código con el aviso de baja |
| Servicio vencido | Muestra "Tu servicio venció. Escríbenos para renovarlo." |
| Cambios en el panel | Aplica la lista nueva. Si se estaba viendo un canal, la aplica al salir del reproductor |
| Sin internet | Sigue funcionando, pero respeta la fecha de vencimiento guardada |

En la pantalla de activación aparece el WhatsApp de `updates/nexumid-config.json`.

## Funciones

- **TV en vivo Xtream** con las mismas llamadas que `XtreamApi.kt`. Usa **HLS (.m3u8)** por defecto, igual que la versión 2.4.6.
- **Varias listas por cliente:** el botón `*` sobre las categorías cambia a la siguiente lista.
- **Navegación:** categorías y canales con logo y número, más Favoritos (botón `*` sobre un canal).
- **Reproductor:**
  - Arriba/Abajo o CH+/CH− cambia de canal.
  - OK muestra la información del canal.
  - Si un canal falla, reintenta 2 veces automáticamente.
- **Equipos antiguos:** pantalla FHD que se adapta a HD y solo componentes clásicos de SceneGraph. Se limita a 8000 canales para no agotar la memoria.

## Instalar (modo desarrollador)

1. Con el control del Roku, en la pantalla de inicio pulsa: **Inicio ×3, Arriba ×2, Derecha, Izquierda, Derecha, Izquierda, Derecha**.
2. Activa el modo desarrollador, define una contraseña y anota la IP que aparece.
3. Abre `http://IP-DEL-ROKU` en un navegador de la misma red. El usuario es `rokudev`.
4. Sube `NexumID-IPTV-Roku-1.1.0.zip` y pulsa **Install**.
5. Anota el código NX que aparece y actívalo en el panel.

Cada Roku solo admite un canal instalado de esta forma. Para clientes se usa un **canal beta** de developer.roku.com, que tiene límite de testers y vence. La tienda de Roku rechaza los canales IPTV que entregan contenido sin licencia.

## Archivos

```
manifest, source/main.brs
components/Config.brs            repositorio, tiempos, formato (no hace falta editarlo)
components/Utils.brs             código NX, SHA-256, PBKDF2, AES-GCM, HTTP, Xtream
components/ActivationTask.*      lee activaciones/<id>.json (API de GitHub, con el CDN de respaldo)
components/PlaylistTask.*        categorías y canales en vivo
components/MainScene.*           flujo: activación, vigilancia, canales y reproductor
components/ActivationScreen.*    pantalla con el código NX
components/HomeScreen.*, ChannelItem.*, PlayerScreen.*
images/, fonts/                  ícono, splash, logo y tipografía Poppins (licencia OFL)
```

Para generar el zip de nuevo: `zip -r NexumID-IPTV-Roku.zip manifest source components images fonts`. El `manifest` tiene que quedar en la raíz del zip.
