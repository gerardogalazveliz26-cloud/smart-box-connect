' ============================================================
'  CONFIGURACION NEXUMID IPTV (ROKU)
'  Usa la MISMA activacion que la app Android 2.4.x:
'  el equipo muestra su codigo NX-XXXXX-XXXXX, el proveedor lo
'  carga en el panel (panel/index.html) y el panel guarda
'  activaciones/<id>.json cifrado (AES-256-GCM + PBKDF2-SHA256).
'  No hace falta cambiar nada para que funcione.
' ============================================================
function NxConfig() as Object
    return {
        ' --- Repositorio de activaciones (igual que Activation.kt) ---
        owner: "gerardogalazveliz26-cloud"
        repo: "smart-box-connect"
        branch: "main"
        configUrl: "https://raw.githubusercontent.com/gerardogalazveliz26-cloud/smart-box-connect/main/updates/nexumid-config.json"

        ' --- Identidad ---
        appId: "nexumid-iptv-roku"
        appVersion: "1.1.0"

        ' --- Tiempos (iguales a la app Android) ---
        pollFastSec: 15          ' esperando activacion: cada 15 s los primeros 10 minutos
        pollSlowSec: 60          ' luego cada 60 s
        guardSec: 180            ' con la app en uso: revisa baja/cambios cada 3 minutos
        timeoutMs: 15000
        playlistTimeoutMs: 45000

        ' --- Canales ---
        liveExt: "m3u8"          ' HLS por defecto (igual que Android 2.4.5)
        maxChannels: 8000        ' limite de seguridad para Roku antiguos
    }
end function
