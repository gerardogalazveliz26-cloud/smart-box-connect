package com.smartboxconnect.sbctv

import android.content.ActivityNotFoundException
import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.images.WebImage

/** Configuración de Google Cast: el receptor estándar de Google (sin app propia en el televisor). */
class OpcionesCast : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/**
 * «Transmitir a la TV»:
 *  1. Chromecast / Google TV (Google Cast): el televisor reproduce el canal o la película directamente.
 *  2. Duplicar pantalla (Smart View, Miracast…): abre la opción del sistema para proyectar el celular.
 *  3. Web Video Caster: entrega la señal seleccionada a la aplicación del celular.
 */
class Transmision(
    private val act: AppCompatActivity,
    private val botonCast: MediaRouteButton,
    /** Lo que se está viendo: título, dirección, imagen y si es en vivo. */
    private val actual: () -> Medio?,
    private val alConectar: () -> Unit,
    private val alDesconectar: () -> Unit,
) {
    class Medio(
        val titulo: String, val url: String, val imagen: String, val enVivo: Boolean,
        val posicion: Long = 0, val userAgent: String = "", val referer: String = "",
    )

    private val cast: CastContext? = try {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(act) == ConnectionResult.SUCCESS) {
            @Suppress("DEPRECATION")
            CastContext.getSharedInstance(act)
        } else null
    } catch (_: Throwable) { null }

    private val oyente = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(s: CastSession, id: String) { alConectar(); enviar() }
        override fun onSessionResumed(s: CastSession, resumida: Boolean) { alConectar() }
        override fun onSessionEnded(s: CastSession, error: Int) = alDesconectar()
        override fun onSessionStarting(s: CastSession) = Unit
        override fun onSessionStartFailed(s: CastSession, error: Int) {
            Toast.makeText(act, R.string.cast_error, Toast.LENGTH_LONG).show()
        }
        override fun onSessionEnding(s: CastSession) = Unit
        override fun onSessionResuming(s: CastSession, id: String) = Unit
        override fun onSessionResumeFailed(s: CastSession, error: Int) = Unit
        override fun onSessionSuspended(s: CastSession, razon: Int) = Unit
    }

    init {
        if (cast != null) runCatching { CastButtonFactory.setUpMediaRouteButton(act, botonCast) }
    }

    val transmitiendo: Boolean get() = cast?.sessionManager?.currentCastSession?.isConnected == true

    fun alReanudar() { cast?.sessionManager?.addSessionManagerListener(oyente, CastSession::class.java) }
    fun alPausar() { cast?.sessionManager?.removeSessionManagerListener(oyente, CastSession::class.java) }

    /** Menú del botón: Chromecast (si hay) o duplicar pantalla. */
    fun elegir() {
        val opciones = ArrayList<Pair<String, () -> Unit>>()
        if (cast != null) {
            opciones += act.getString(if (transmitiendo) R.string.cast_controlar else R.string.cast_chromecast) to {
                runCatching { botonCast.performClick() }.onFailure { duplicarPantalla() }
            }
        }
        opciones += act.getString(R.string.cast_web_video) to { enviarWebVideo() }
        opciones += act.getString(R.string.cast_duplicar) to { duplicarPantalla() }
        AlertDialog.Builder(act)
            .setTitle(R.string.cast_titulo)
            .setItems(opciones.map { it.first }.toTypedArray()) { _, i -> opciones[i].second() }
            .show()
    }

    private fun enviarWebVideo() {
        val medio = actual()
        if (medio == null) {
            Toast.makeText(act, R.string.cast_elegir_canal, Toast.LENGTH_LONG).show()
            return
        }
        val uri = Uri.parse(medio.url)
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank()) {
            Toast.makeText(act, R.string.cast_url_incompatible, Toast.LENGTH_LONG).show()
            return
        }
        val paquete = "com.instantbits.cast.webvideo"
        val cabeceras = Bundle().apply {
            if (medio.userAgent.isNotBlank()) putString("User-Agent", medio.userAgent)
            if (medio.referer.isNotBlank()) putString("Referer", medio.referer)
        }
        val envio = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            setPackage(paquete)
            putExtra("title", medio.titulo)
            if (medio.imagen.startsWith("https://") || medio.imagen.startsWith("http://")) {
                putExtra("poster", medio.imagen)
            }
            putExtra("android.media.intent.extra.HTTP_HEADERS", cabeceras)
            putExtra("secure_uri", true)
        }
        try {
            act.startActivity(envio)
        } catch (_: ActivityNotFoundException) {
            AlertDialog.Builder(act)
                .setTitle(R.string.cast_web_video)
                .setMessage(R.string.cast_instalar_ayuda)
                .setNegativeButton(R.string.cancelar, null)
                .setPositiveButton(R.string.cast_instalar) { _, _ ->
                    val tienda = Uri.parse("https://play.google.com/store/apps/details?id=$paquete")
                    try {
                        act.startActivity(Intent(Intent.ACTION_VIEW, tienda))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(act, R.string.cast_tienda_no_disponible, Toast.LENGTH_LONG).show()
                    }
                }.show()
        }
    }

    /** Envía al televisor lo que se está viendo (también al cambiar de canal mientras se transmite). */
    fun enviar() {
        val s = cast?.sessionManager?.currentCastSession ?: return
        val m = actual() ?: return
        val cliente = s.remoteMediaClient ?: return
        val url = paraCast(m.url)
        val datos = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, m.titulo)
            putString(MediaMetadata.KEY_SUBTITLE, "SBC TV")
            if (m.imagen.startsWith("http")) addImage(WebImage(Uri.parse(m.imagen)))
        }
        val info = MediaInfo.Builder(url)
            .setStreamType(if (m.enVivo) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(tipo(url))
            .setMetadata(datos)
            .build()
        cliente.load(MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).setCurrentTime(m.posicion).build())
        Toast.makeText(act, act.getString(R.string.cast_enviado, m.titulo), Toast.LENGTH_SHORT).show()
    }

    /** Los canales Xtream «.ts» se piden en HLS (.m3u8), que es lo que reproduce Chromecast. */
    private fun paraCast(url: String): String {
        val xt = Regex("^(https?://[^/]+/(?:live/)?[^/]+/[^/]+/\\d+)\\.ts$", RegexOption.IGNORE_CASE).find(url)
        return if (xt != null) xt.groupValues[1] + ".m3u8" else url
    }

    private fun tipo(url: String): String {
        val u = url.lowercase().substringBefore('?')
        return when {
            u.endsWith(".m3u8") || "m3u8" in u -> "application/x-mpegURL"
            u.endsWith(".mpd") -> "application/dash+xml"
            u.endsWith(".mkv") -> "video/x-matroska"
            u.endsWith(".webm") -> "video/webm"
            u.endsWith(".ts") -> "video/mp2t"
            else -> "video/mp4"
        }
    }

    /** Proyección del sistema (Smart View, Transmitir pantalla, Miracast…). */
    private fun duplicarPantalla() {
        val intentos = listOf(
            Intent(Settings.ACTION_CAST_SETTINGS),
            Intent("android.settings.WIFI_DISPLAY_SETTINGS"),
            Intent().setClassName("com.samsung.android.smartmirroring", "com.samsung.android.smartmirroring.CaptureActivity"),
        )
        for (i in intentos) {
            try { act.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) { }
        }
        AlertDialog.Builder(act)
            .setTitle(R.string.cast_duplicar)
            .setMessage(R.string.cast_duplicar_ayuda)
            .setPositiveButton(R.string.entendido, null)
            .show()
    }
}
