package com.smartboxconnect.sbctv

import android.Manifest
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast

/**
 * Descarga de películas y capítulos a la carpeta pública «Download/SBC TV» del equipo.
 *
 * Usa el gestor de descargas de Android: sigue bajando aunque se cierre la app, muestra el avance en
 * las notificaciones, se reanuda si se corta la conexión y deja el archivo donde cualquier
 * reproductor o explorador de archivos lo encuentra.
 */
object GuardarVideos {

    const val CARPETA = "SBC TV"
    const val PEDIR_PERMISO = 4810

    /** Lo que se quería descargar mientras se pedía el permiso (Android 9 o anterior). */
    private var pendiente: List<Pair<String, String>> = emptyList()
    private var pendienteUa = ""
    private var pendienteRef = ""

    /** [videos]: pares (nombre del archivo sin extensión, dirección). */
    fun descargar(act: Activity, videos: List<Pair<String, String>>, userAgent: String, referer: String) {
        if (videos.isEmpty()) return
        // Hasta Android 9 hace falta permiso para escribir en la carpeta Download.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendiente = videos; pendienteUa = userAgent; pendienteRef = referer
            act.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), PEDIR_PERMISO)
            return
        }
        val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        if (dm == null) {
            Toast.makeText(act, R.string.desc_no_disponible, Toast.LENGTH_LONG).show()
            return
        }
        var ok = 0
        for ((nombre, url) in videos) {
            val u = runCatching { Uri.parse(url) }.getOrNull() ?: continue
            if (u.scheme?.startsWith("http") != true) continue
            val archivo = "${limpiar(nombre)}.${extension(u)}"
            runCatching {
                val r = DownloadManager.Request(u)
                    .setTitle(nombre)
                    .setDescription(act.getString(R.string.app_name))
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$CARPETA/$archivo")
                    .setAllowedOverMetered(true)
                    .setAllowedOverRoaming(true)
                    .addRequestHeader("User-Agent", userAgent.ifBlank { "SBCTV/1.0 (Linux; Android)" })
                if (referer.isNotBlank()) r.addRequestHeader("Referer", referer)
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) r.allowScanningByMediaScanner()
                dm.enqueue(r)
                ok++
            }
        }
        val msg = when {
            ok == 0 -> act.getString(R.string.desc_error)
            ok == 1 -> act.getString(R.string.desc_una, videos.first().first, CARPETA)
            else -> act.getString(R.string.desc_varias, ok, CARPETA)
        }
        Toast.makeText(act, msg, Toast.LENGTH_LONG).show()
    }

    /** Llamar desde onRequestPermissionsResult de la actividad. */
    fun alResponderPermiso(act: Activity, requestCode: Int, grantResults: IntArray) {
        if (requestCode != PEDIR_PERMISO) return
        val videos = pendiente
        pendiente = emptyList()
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) descargar(act, videos, pendienteUa, pendienteRef)
        else Toast.makeText(act, R.string.desc_sin_permiso, Toast.LENGTH_LONG).show()
    }

    private fun limpiar(n: String) =
        n.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(90).ifBlank { "video" }

    private fun extension(u: Uri): String {
        val e = u.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
        return if (e in setOf("mp4", "mkv", "avi", "mov", "m4v", "webm", "ts", "mpg", "mpeg", "wmv", "flv")) e else "mp4"
    }
}
