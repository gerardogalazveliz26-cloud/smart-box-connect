package com.nexumid.iptv.ui

import android.widget.ImageView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.nexumid.iptv.BuildConfig
import com.nexumid.iptv.R
import com.nexumid.iptv.data.Prefs

/**
 * Cartel de novedades: se muestra una sola vez al abrir la app después de actualizar
 * (no en una instalación nueva). Para la próxima versión basta con cambiar la imagen
 * res/drawable-nodpi/whatsnew_cartel.jpg (se genera con herramientas/cartel).
 */
object WhatsNew {
    fun maybeShow(activity: AppCompatActivity) {
        val code = BuildConfig.VERSION_CODE
        if (Prefs.whatsNewSeen >= code) return
        Prefs.whatsNewSeen = code
        val updated = runCatching {
            val pi = activity.packageManager.getPackageInfo(activity.packageName, 0)
            pi.firstInstallTime != pi.lastUpdateTime
        }.getOrDefault(false)
        if (!updated || activity.isFinishing) return

        val image = ImageView(activity).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Novedades de NexumID IPTV ${BuildConfig.VERSION_NAME}"
            runCatching { setImageResource(R.drawable.whatsnew_cartel) }
        }
        AlertDialog.Builder(activity)
            .setView(image)
            .setPositiveButton("¡Genial!", null)
            .show()
    }
}
