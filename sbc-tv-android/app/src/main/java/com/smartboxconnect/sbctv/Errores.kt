package com.smartboxconnect.sbctv

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de cierres inesperados: si la app se cae, guarda el error (versión, equipo, memoria y
 * detalle) y la próxima vez que se abre lo muestra para poder enviarlo y arreglarlo.
 */
object Errores {

    private fun archivo(ctx: Context) = File(ctx.filesDir, "ultimo_error.txt")

    fun instalar(ctx: Context) {
        val app = ctx.applicationContext
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, e ->
            try {
                archivo(app).writeText(informe(app, hilo, e))
            } catch (_: Throwable) {
            }
            anterior?.uncaughtException(hilo, e)
        }
    }

    private fun informe(ctx: Context, hilo: Thread, e: Throwable): String {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val rt = Runtime.getRuntime()
        return buildString {
            appendLine("SBC TV ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
            appendLine("Equipo: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Memoria: RAM ${mem.totalMem shr 20} MB · app ${am?.memoryClass}/${am?.largeMemoryClass} MB · usada ${(rt.totalMemory() - rt.freeMemory()) shr 20} MB de ${rt.maxMemory() shr 20} MB")
            appendLine("Gama baja: ${Equipo.gamaBaja(ctx)} · Hilo: ${hilo.name}")
            appendLine()
            append(sw.toString().take(6_000))
        }
    }

    /** El error de la última vez (y se borra), o null si la app no se cayó. */
    fun pendiente(ctx: Context): String? {
        val f = archivo(ctx)
        if (!f.exists()) return null
        val t = runCatching { f.readText() }.getOrNull()
        f.delete()
        return t?.takeIf { it.isNotBlank() }
    }
}
