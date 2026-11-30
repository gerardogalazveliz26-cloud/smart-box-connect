# DJ Chany Panel

App Android para activar equipos de **DJ Chany IPTV** con su código `DJ-XXXXX-XXXXX`. Lleva dentro su propio panel (`web/index.html`), separado del panel de NexumID.

Las activaciones se guardan en el repositorio **`djchany-activaciones`**, no en `smart-box-connect`. El token del panel solo necesita acceso a ese repositorio (Contents: Read and write), así quien use el panel no puede tocar las apps, actualizaciones ni activaciones de NexumID.

- **Compartir desde WhatsApp:** mantén presionado el mensaje del cliente → Compartir → *DJ Chany Panel*. El código se completa solo y, si el equipo ya estaba activado, se cargan sus datos.
- **📋 Pegar:** toma el código copiado del portapapeles.
- Activar, editar y dar de baja equipos, ver «Mis clientes», guardar copias de seguridad y cambiar el servidor en todos los equipos.

El workflow `.github/workflows/djchany-panel.yml` compila el APK con la misma firma que DJ Chany IPTV y lo publica con el tag `djchany-panel-v<versión>`.
