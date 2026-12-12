package com.smartboxconnect.sbctv

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Descargador propio de películas y capítulos (en vez del gestor de Android, que solo decía
 * «Descarga incorrecta» sin motivo).
 *
 *  - Guarda en Download/SBC TV (Android 10+: MediaStore, sin permisos; Android 9 o menos: archivo).
 *  - Misma identificación (User-Agent/Referer) que el reproductor, sigue redirecciones http/https.
 *  - Si se corta, reintenta y CONTINÚA desde donde iba (Range), hasta 8 veces.
 *  - Una descarga a la vez (no ocupa más conexiones de la cuenta).
 *  - Notificación con avance, botón Cancelar y, si falla, el motivo (por ejemplo «HTTP 403»).
 */
class ServicioDescargas : Service() {

    data class Pedido(val nombre: String, val url: String, val ua: String, val referer: String)

    companion object {
        private const val CANAL = "descargas"
        private const val ID_AVANCE = 7101
        private const val CANCELAR = "com.smartboxconnect.sbctv.CANCELAR_DESCARGA"
        private const val CARPETA = "SBC TV"

        private val cola = LinkedBlockingQueue<Pedido>()
        @Volatile private var cancelarActual = false

        fun encolar(ctx: Context, pedidos: List<Pedido>) {
            cola.addAll(pedidos)
            ContextCompat.startForegroundService(ctx, Intent(ctx, ServicioDescargas::class.java))
        }
    }

    private val cliente by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
    private var hilo: Thread? = null
    private var idAviso = 7200

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCELAR) { cancelarActual = true; return START_NOT_STICKY }
        crearCanal()
        val n = aviso(getString(R.string.desc_preparando), "", 0, 0, true)
        ServiceCompat.startForeground(this, ID_AVANCE, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if (hilo?.isAlive != true) hilo = Thread({ trabajar() }, "sbc-descargas").apply { start() }
        return START_NOT_STICKY
    }

    private fun trabajar() {
        while (true) {
            val p = cola.poll() ?: break
            cancelarActual = false
            val error = runCatching { bajar(p) }.exceptionOrNull()
            when {
                cancelarActual -> avisoFinal(p.nombre, getString(R.string.desc_cancelada))
                error == null -> avisoFinal(p.nombre, getString(R.string.desc_lista, CARPETA))
                else -> avisoFinal(p.nombre, getString(R.string.desc_fallo, motivo(error)))
            }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun motivo(e: Throwable): String = when (e) {
        is ErrorHttp -> when (e.codigo) {
            401, 403 -> getString(R.string.desc_motivo_403, e.codigo)
            404 -> getString(R.string.desc_motivo_404)
            else -> "HTTP ${e.codigo}"
        }
        is java.net.UnknownHostException -> getString(R.string.desc_motivo_red)
        is java.net.SocketTimeoutException -> getString(R.string.desc_motivo_lento)
        else -> e.message?.take(80) ?: e.javaClass.simpleName
    }

    private class ErrorHttp(val codigo: Int) : IOException("HTTP $codigo")

    /* ---------------- descarga con reanudación ---------------- */

    private fun bajar(p: Pedido) {
        val ext = extension(p.url)
        val archivo = "${limpiar(p.nombre)}.$ext"
        val destino = Destino.crear(this, archivo, mime(ext))
        var escrito = 0L
        var total = -1L
        var intentos = 0
        var ok = false
        try {
            while (!ok) {
                if (cancelarActual) throw IOException("cancelada")
                try {
                    val req = Request.Builder().url(p.url)
                        .header("User-Agent", p.ua.ifBlank { "SBCTV/1.0 (Linux; Android) ExoPlayer" })
                        .apply { if (p.referer.isNotBlank()) header("Referer", p.referer) }
                        .apply { if (escrito > 0) header("Range", "bytes=$escrito-") }
                        .build()
                    cliente.newCall(req).execute().use { r ->
                        if (r.code == 416 && total > 0 && escrito >= total) { ok = true; return@use }
                        if (!r.isSuccessful) throw ErrorHttp(r.code)
                        val reanuda = escrito > 0 && r.code == 206
                        if (escrito > 0 && !reanuda) escrito = 0 // el servidor no reanuda: desde el principio
                        val cuerpo = r.body ?: throw IOException("Respuesta vacía")
                        val largo = cuerpo.contentLength()
                        if (largo > 0) total = escrito + largo
                        destino.abrir(agregar = reanuda).use { out ->
                            val entrada = cuerpo.byteStream()
                            val buf = ByteArray(64 * 1024)
                            var ultimoAviso = 0L
                            while (true) {
                                if (cancelarActual) throw IOException("cancelada")
                                val n = entrada.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                escrito += n
                                val ahora = System.currentTimeMillis()
                                if (ahora - ultimoAviso > 1_000) {
                                    ultimoAviso = ahora
                                    actualizar(p.nombre, escrito, total)
                                }
                            }
                        }
                        if (total > 0 && escrito < total) throw IOException("Se cortó la conexión")
                        ok = true
                    }
                } catch (e: ErrorHttp) {
                    // 4xx: el servidor no lo permite; reintentar no sirve (salvo 408/429).
                    if (e.codigo in 400..499 && e.codigo != 408 && e.codigo != 429) throw e
                    if (++intentos > 8) throw e
                    Thread.sleep(minOf(30_000L, 2_000L * intentos))
                } catch (e: IOException) {
                    if (cancelarActual || ++intentos > 8) throw e
                    actualizar(p.nombre, escrito, total, reintento = intentos)
                    Thread.sleep(minOf(30_000L, 2_000L * intentos))
                }
            }
            destino.terminar()
        } catch (e: Throwable) {
            destino.borrar()
            throw e
        }
    }

    /** Dónde se escribe: MediaStore (Android 10+) o archivo en Download (Android 9 o menos). */
    private abstract class Destino {
        abstract fun abrir(agregar: Boolean): OutputStream
        abstract fun terminar()
        abstract fun borrar()

        companion object {
            fun crear(ctx: Context, archivo: String, mime: String): Destino =
                if (Build.VERSION.SDK_INT >= 29) EnMediaStore(ctx, archivo, mime) else EnArchivo(archivo)
        }
    }

    private class EnMediaStore(private val ctx: Context, archivo: String, mime: String) : Destino() {
        private val uri: Uri = ctx.contentResolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, archivo)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + CARPETA)
                put(MediaStore.Downloads.IS_PENDING, 1)
            },
        ) ?: throw IOException("No se pudo crear el archivo en Download")

        override fun abrir(agregar: Boolean): OutputStream =
            ctx.contentResolver.openOutputStream(uri, if (agregar) "wa" else "wt") ?: throw IOException("No se pudo escribir")

        override fun terminar() {
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        }

        override fun borrar() { runCatching { ctx.contentResolver.delete(uri, null, null) } }
    }

    private class EnArchivo(archivo: String) : Destino() {
        @Suppress("DEPRECATION")
        private val file = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), CARPETA).apply { mkdirs() }, archivo)
        override fun abrir(agregar: Boolean): OutputStream = FileOutputStream(file, agregar)
        override fun terminar() {}
        override fun borrar() { file.delete() }
    }

    /* ---------------- notificaciones ---------------- */

    private fun crearCanal() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CANAL) == null)
                nm.createNotificationChannel(NotificationChannel(CANAL, getString(R.string.desc_canal), NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun aviso(titulo: String, texto: String, avance: Int, max: Int, indeterminado: Boolean) =
        NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_descargar)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(max, avance, indeterminado)
            .addAction(0, getString(R.string.desc_cancelar), PendingIntent.getService(
                this, 1, Intent(this, ServicioDescargas::class.java).setAction(CANCELAR),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0),
            ))
            .build()

    private fun actualizar(nombre: String, escrito: Long, total: Long, reintento: Int = 0) {
        val mb = escrito / (1024 * 1024)
        val texto = when {
            reintento > 0 -> getString(R.string.desc_reintentando, reintento)
            total > 0 -> getString(R.string.desc_avance, mb, total / (1024 * 1024), cola.size)
            else -> getString(R.string.desc_avance_sin_total, mb, cola.size)
        }
        val pct = if (total > 0) (escrito * 100 / total).toInt() else 0
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(ID_AVANCE, aviso(nombre, texto, pct, 100, total <= 0))
        }
    }

    private fun avisoFinal(nombre: String, texto: String) {
        val n = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_descargar)
            .setContentTitle(nombre)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setAutoCancel(true)
            .build()
        runCatching { getSystemService(NotificationManager::class.java)?.notify(idAviso++, n) }
    }

    private fun limpiar(n: String) =
        n.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(90).ifBlank { "video" }

    private fun extension(url: String): String {
        val e = Uri.parse(url).lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
        return if (e in setOf("mp4", "mkv", "avi", "mov", "m4v", "webm", "ts", "mpg", "mpeg", "wmv", "flv")) e else "mp4"
    }

    private fun mime(ext: String) = when (ext) {
        "mkv" -> "video/x-matroska"
        "avi" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "ts" -> "video/mp2t"
        "mpg", "mpeg" -> "video/mpeg"
        "wmv" -> "video/x-ms-wmv"
        "flv" -> "video/x-flv"
        else -> "video/mp4"
    }
}
