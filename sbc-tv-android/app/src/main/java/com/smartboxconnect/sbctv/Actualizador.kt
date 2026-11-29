package com.smartboxconnect.sbctv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Actualizaciones dentro de la app. Cada vez que se publica un cambio en main, el workflow compila
 * el APK, lo sube a Releases y escribe updates/sbc-tv.json:
 *   {"enabled":true,"versionCode":1061,"versionName":"2.7.0","url":"…apk","sha256":"…","notes":"…","cartel":"…"}
 * La app lo revisa al abrir (y cada pocas horas), avisa con el cartel, descarga e instala encima.
 */
object Actualizador {

    class Version(
        val codigo: Int,
        val nombre: String,
        val url: String,
        val sha256: String,
        val notas: String,
        val cartel: String,
    )

    /** La versión publicada, si es más nueva que la instalada. */
    fun buscar(cliente: OkHttpClient): Version? {
        val req = Request.Builder()
            .url(BuildConfig.ACTUALIZACION_URL + "?t=" + System.currentTimeMillis() / 60_000)
            .header("Cache-Control", "no-cache")
            .build()
        val texto = cliente.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null } ?: return null
        val o = JSONObject(texto)
        if (!o.optBoolean("enabled", true)) return null
        val v = Version(
            codigo = o.optInt("versionCode"),
            nombre = o.optString("versionName"),
            url = o.optString("url"),
            sha256 = o.optString("sha256").lowercase(),
            notas = o.optString("notes"),
            cartel = o.optString("cartel"),
        )
        return v.takeIf { it.codigo > BuildConfig.VERSION_CODE && it.url.startsWith("https://") }
    }

    /** Carpeta que el instalador del sistema puede leer (Android 5-6 no acepta content://). */
    private fun carpeta(ctx: Context): File {
        val base = if (Build.VERSION.SDK_INT < 24) ctx.externalCacheDir ?: ctx.cacheDir else ctx.cacheDir
        return File(base, "actualizacion").apply { mkdirs() }
    }

    /** Descarga el APK (con avance 0-100) y comprueba que llegó completo y sin cambios (SHA-256). */
    fun descargar(ctx: Context, cliente: OkHttpClient, v: Version, avance: (Int) -> Unit): File {
        val dir = carpeta(ctx)
        dir.listFiles()?.forEach { it.delete() } // versiones anteriores
        val destino = File(dir, "sbc-tv-${v.codigo}.apk")
        val parcial = File(dir, destino.name + ".parte")
        val req = Request.Builder().url(v.url).build()
        cliente.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
            val cuerpo = r.body ?: throw IllegalStateException("Sin datos")
            val total = cuerpo.contentLength()
            val md = MessageDigest.getInstance("SHA-256")
            var leidos = 0L
            var ultimo = -1
            cuerpo.byteStream().use { ent ->
                parcial.outputStream().use { sal ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ent.read(buf)
                        if (n < 0) break
                        sal.write(buf, 0, n)
                        md.update(buf, 0, n)
                        leidos += n
                        if (total > 0) {
                            val p = (leidos * 100 / total).toInt()
                            if (p != ultimo) { ultimo = p; avance(p) }
                        }
                    }
                }
            }
            val hash = md.digest().joinToString("") { "%02x".format(it) }
            if (v.sha256.isNotBlank() && hash != v.sha256) {
                parcial.delete()
                throw IllegalStateException("El archivo llegó dañado, intenta de nuevo")
            }
        }
        if (!parcial.renameTo(destino)) throw IllegalStateException("No se pudo guardar")
        if (Build.VERSION.SDK_INT < 24) {
            // El instalador de Android 5-6 lee el archivo directamente.
            destino.setReadable(true, false)
            dir.setExecutable(true, false)
        }
        return destino
    }

    /** Android 8+: hace falta permitir «instalar apps desconocidas» para SBC TV (una sola vez). */
    fun puedeInstalar(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun intentPermiso(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))

    /** Abre el instalador del sistema: la versión nueva se instala encima (misma firma, datos intactos). */
    fun intentInstalar(ctx: Context, apk: File): Intent {
        val uri = if (Build.VERSION.SDK_INT >= 24) {
            FileProvider.getUriForFile(ctx, ctx.packageName + ".archivos", apk)
        } else {
            Uri.fromFile(apk)
        }
        @Suppress("DEPRECATION")
        return Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
