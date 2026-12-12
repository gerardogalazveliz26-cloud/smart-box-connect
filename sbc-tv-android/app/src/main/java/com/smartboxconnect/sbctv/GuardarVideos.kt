package com.smartboxconnect.sbctv

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Descarga de películas y capítulos a la carpeta pública «Download/SBC TV» del equipo.
 *
 * Pide permisos si hacen falta y deja el trabajo a [ServicioDescargas] (sigue bajando aunque se
 * cierre la app, muestra el avance y reanuda si se corta).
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
            ContextCompat.checkSelfPermission(act, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendiente = videos; pendienteUa = userAgent; pendienteRef = referer
            ActivityCompat.requestPermissions(act, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), PEDIR_PERMISO)
            return
        }
        // Android 13+: permiso para mostrar el avance en las notificaciones (si lo niega, baja igual).
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(act, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) ActivityCompat.requestPermissions(act, arrayOf(Manifest.permission.POST_NOTIFICATIONS), PEDIR_PERMISO + 1)
        val pedidos = videos.filter { it.second.startsWith("http", ignoreCase = true) }
            .map { (nombre, url) -> ServicioDescargas.Pedido(nombre, url, userAgent, referer) }
        if (pedidos.isEmpty()) {
            Toast.makeText(act, R.string.desc_error, Toast.LENGTH_LONG).show()
            return
        }
        runCatching { ServicioDescargas.encolar(act, pedidos) }.onFailure {
            Toast.makeText(act, R.string.desc_error, Toast.LENGTH_LONG).show()
            return
        }
        val msg = if (pedidos.size == 1) act.getString(R.string.desc_una, videos.first().first, CARPETA)
        else act.getString(R.string.desc_varias, pedidos.size, CARPETA)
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
}
