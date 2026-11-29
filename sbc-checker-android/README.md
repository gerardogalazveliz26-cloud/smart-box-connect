# SBC Checker

App aparte (Android, celular y TV) para revisar **qué canales de una lista dan señal** y quedarse solo con los que funcionan.

1. **Lista:** pega una URL M3U o una cuenta Xtream (`…/get.php?username=…&password=…` o el enlace de un canal `…/usuario/clave/123`). De Xtream se traen solo los canales en vivo.
2. **Grupos:** marca los grupos a revisar (con filtro por nombre). Revisar miles de canales toma horas; por grupos, minutos.
3. **Revisar:** elige cuántos canales probar a la vez (1–8) y cuánto esperar por cada uno. Muestra avance, ✓/✗ y tiempo restante. Se puede pausar, continuar y detener; lo ya probado no se repite.
4. **Resultado:** lista de los que funcionan y de los que fallan. **Guardar M3U** o **Compartir** la lista de los que funcionan (con sus nombres, logos y grupos originales).

**Sigue revisando en segundo plano** (con otra app abierta o la pantalla apagada): una notificación muestra el avance con botones Pausar/Continuar y Detener, y avisa al terminar.

Un canal «funciona» si al conectarse entrega video MPEG-TS o una lista HLS válida (si es de varias calidades, se revisa la primera). Usa la misma identificación que SBC TV, así el resultado vale para la app.

**Ojo con las cuentas Xtream:** muchas permiten 1 o 2 conexiones. Si la cuenta está en uso en otro equipo, o se prueban muchos canales a la vez, habrá fallas falsas.

Se compila con `.github/workflows/sbc-checker.yml` y se publica en *Releases* como `sbc-checker-v<versión>`.
