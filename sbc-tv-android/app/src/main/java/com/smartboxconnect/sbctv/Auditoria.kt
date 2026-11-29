package com.smartboxconnect.sbctv

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Comprueba si un canal da señal: se conecta, lee los primeros bytes y cierra enseguida.
 * Da señal si llega video MPEG-TS (byte de sincronía 0x47 cada 188 bytes) o una lista HLS válida.
 */
object Auditoria {

    fun probar(cliente: OkHttpClient, url: String, ua: String): Boolean = runCatching {
        val llamada = cliente.newCall(Request.Builder().url(url).header("User-Agent", ua).build())
        llamada.timeout().timeout(12, TimeUnit.SECONDS)
        llamada.execute().use { r ->
            if (!r.isSuccessful) return false
            val fuente = r.body?.source() ?: return false
            fuente.request(376)
            val n = minOf(fuente.buffer.size, 2048L).toInt()
            if (n == 0) return false
            val b = fuente.buffer.snapshot(n)
            val texto = b.utf8().trimStart('﻿', ' ', '\n', '\r')
            if (texto.startsWith("#EXTM3U")) return texto.contains("#EXTINF") || texto.contains("#EXT-X-STREAM-INF")
            b[0] == 0x47.toByte() || (n > 188 && b[188] == 0x47.toByte())
        }
    }.getOrDefault(false)

    fun host(url: String): String = url.substringAfter("://").substringBefore('/')
}
