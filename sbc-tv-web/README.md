# SBC TV Web (iPhone)

La versión web de SBC TV. Se instala como app en el **iPhone** desde Safari y lee **las mismas listas del panel** (`panel/sbc-tv.html`) que la app Android: lo que cambies en el panel aparece aquí solo.

**Dirección** (GitHub Pages):
`https://gerardogalazveliz26-cloud.github.io/smart-box-connect/sbc-tv-web/`

## Instalar en el iPhone

1. Abre la dirección en **Safari**.
2. Toca **Compartir** y luego **Agregar a pantalla de inicio**.
3. Queda el ícono de SBC TV como una app más.

## Qué trae

- Las listas activas del panel (también las subidas como archivo), con los canales excluidos de `updates/sbc-tv-config.json`.
- Búsqueda por nombre, categorías, favoritos y recientes.
- Apartado +18 con la misma clave que la app Android.
- Reproductor con canal anterior/siguiente y **AirPlay** al televisor.

## Qué canales se ven

- Se ven los canales `https` en HLS (`.m3u8`): la mayoría de tus listas.
- Los canales `http` (sobre todo los que van a una IP) los bloquea Safari. Para verlos hace falta un proxy: el mismo de NexumID Web (`nexumid-web/proxy`, versión Node si los servidores son IP). Su dirección `https://…` va en `config.json` → `"proxy"`.
- Los canales `.ts` sueltos no se pueden ver en el iPhone. Los de cuentas Xtream se piden en `.m3u8`.

## Seguridad

La clave del panel va dentro de la web (ofuscada, igual que en el APK). Cualquiera que revise el código de la página podría leer las listas.
