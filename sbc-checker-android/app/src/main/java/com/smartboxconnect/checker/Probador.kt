package com.smartboxconnect.checker

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Prueba si un canal da señal: se conecta, lee los primeros bytes y cierra enseguida.
 *  - MPEG-TS: el byte de sincronía 0x47 aparece cada 188 bytes.
 *  - HLS: lista válida con segmentos; si es una lista de calidades, se revisa la primera.
 */
object Probador {

    enum class Resultado { FUNCIONA, FALLA }

    fun probar(cliente: OkHttpClient, url: String, segundos: Long): Resultado =
        if (runCatching { prueba(cliente, url, segundos, 0) }.getOrDefault(false)) Resultado.FUNCIONA else Resultado.FALLA

    private fun prueba(cliente: OkHttpClient, url: String, segundos: Long, nivel: Int): Boolean {
        val llamada = cliente.newCall(Request.Builder().url(url).header("User-Agent", UA).build())
        llamada.timeout().timeout(segundos, TimeUnit.SECONDS)
        llamada.execute().use { r ->
            if (!r.isSuccessful) return false
            val fuente = r.body?.source() ?: return false
            fuente.request(4096)
            val n = minOf(fuente.buffer.size, 4096L).toInt()
            if (n == 0) return false
            val b = fuente.buffer.snapshot(n)
            val texto = b.utf8().trimStart('﻿', ' ', '\n', '\r')
            if (texto.startsWith("#EXTM3U")) {
                if ("#EXTINF" in texto) return true
                if ("#EXT-X-STREAM-INF" in texto && nivel == 0) {
                    // Lista de calidades: se prueba la primera variante.
                    val variante = texto.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return false
                    val absoluta = r.request.url.resolve(variante)?.toString() ?: variante.toHttpUrlOrNull()?.toString() ?: return false
                    return prueba(cliente, absoluta, segundos, 1)
                }
                return false
            }
            return b[0] == 0x47.toByte() || (n > 188 && b[188] == 0x47.toByte())
        }
    }
}
