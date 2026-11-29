package com.smartboxconnect.checker

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Canal de una lista. [extinf] es la línea #EXTINF original (se conserva al exportar). */
data class Canal(val nombre: String, val grupo: String, val url: String, val extinf: String)

/** Misma identificación que SBC TV: lo que funciona aquí, funciona en la app. */
const val UA = "SBCTV/1.0 (Linux; Android) ExoPlayer"

class NoEsLista : IOException("La dirección no es una lista de canales (parece el video de un solo canal).")

object Listas {

    private val ATRIBUTO = Regex("""([\w-]+)="([^"]*)"""")
    private val SIN_COMA = Regex("^#EXTINF:\\s*-?\\d+(\\.\\d+)?\\s*", RegexOption.IGNORE_CASE)

    /** Lee una lista M3U. Omite películas y series de Xtream (/movie/, /series/). */
    fun m3u(texto: String): List<Canal> {
        val salida = ArrayList<Canal>()
        var extinf = ""
        var info: Map<String, String> = emptyMap()
        var nombre: String? = null
        for (linea in texto.lineSequence()) {
            val l = linea.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("#EXTINF", true) -> {
                    extinf = l
                    val attrs = ATRIBUTO.findAll(l).toList()
                    info = attrs.associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    val coma = l.indexOf(',', attrs.lastOrNull()?.range?.last ?: 0)
                    nombre = if (coma >= 0) l.substring(coma + 1).trim()
                    else ATRIBUTO.replace(l.replace(SIN_COMA, ""), "").trim()
                }
                l.startsWith("#") -> Unit
                else -> {
                    if ("://" in l && "/movie/" !in l && "/series/" !in l) {
                        val n = nombre?.takeIf { it.isNotBlank() } ?: info["tvg-name"] ?: "Canal ${salida.size + 1}"
                        val g = info["group-title"]?.takeIf { it.isNotBlank() } ?: "Sin grupo"
                        salida += Canal(n, g, l, extinf.ifBlank { "#EXTINF:-1 group-title=\"$g\",$n" })
                    }
                    extinf = ""; info = emptyMap(); nombre = null
                }
            }
        }
        return salida
    }

    /** Exporta canales como lista M3U, con sus líneas #EXTINF originales. */
    fun exportar(canales: List<Canal>): String {
        val sb = StringBuilder("#EXTM3U\n")
        canales.forEach { sb.append(it.extinf).append('\n').append(it.url).append('\n') }
        return sb.toString()
    }

    // ---------------- Descarga ----------------

    fun descargar(cliente: OkHttpClient, url: String): List<Canal> {
        Xtream.cuenta(url)?.let { c ->
            runCatching { return Xtream.enVivo(cliente, c) }
        }
        val t = texto(cliente, Xtream.cuentaM3u(url) ?: url)
        if (t.trimStart().startsWith("<")) throw IOException("La dirección abre una página web, no una lista.")
        val canales = m3u(t)
        if (canales.isEmpty()) throw IOException("La lista no tiene canales.")
        return canales
    }

    fun texto(cliente: OkHttpClient, url: String): String {
        val llamada = cliente.newCall(Request.Builder().url(url).header("User-Agent", UA).build())
        llamada.timeout().timeout(120, TimeUnit.SECONDS)
        llamada.execute().use { r ->
            if (!r.isSuccessful) throw IOException("El servidor respondió ${r.code}")
            val fuente = r.body?.source() ?: return ""
            fuente.request(2048)
            val cabeza = fuente.buffer.snapshot(minOf(2048L, fuente.buffer.size).toInt()).utf8().trimStart('﻿', ' ', '\n', '\r')
            if (cabeza.isNotEmpty() && !(cabeza.startsWith("#EXT") || cabeza.startsWith("[") || cabeza.startsWith("{") || cabeza.startsWith("<"))) {
                throw NoEsLista()
            }
            val todo = Buffer()
            while (!fuente.exhausted()) {
                fuente.read(todo, 64 * 1024)
                if (todo.size > 60L * 1024 * 1024) throw IOException("La lista es demasiado grande.")
            }
            val t = todo.readUtf8()
            if (t.take(4096).let { "#EXT-X-TARGETDURATION" in it || "#EXT-X-MEDIA-SEQUENCE" in it }) throw NoEsLista()
            return t
        }
    }
}

/** Cuentas Xtream: get.php?username=…&password=… o el enlace de un canal (…/usuario/clave/123). */
object Xtream {

    class Cuenta(val base: String, val usuario: String, val clave: String, val corto: Boolean) {
        fun urlCanal(id: String) = if (corto) "$base/$usuario/$clave/$id" else "$base/live/$usuario/$clave/$id.ts"
    }

    private val CANAL = Regex("^(https?://[^/]+)/(live/)?([^/]+)/([^/]+)/\\d+(\\.\\w+)?$", RegexOption.IGNORE_CASE)

    fun cuenta(url: String): Cuenta? {
        val limpio = url.trim()
        CANAL.find(limpio)?.let { m ->
            val (base, live, usuario, clave) = m.destructured
            if (!usuario.equals("movie", true) && !usuario.equals("series", true)) return Cuenta(base, usuario, clave, live.isEmpty())
        }
        val u = limpio.toHttpUrlOrNull() ?: return null
        if (!u.encodedPath.endsWith("get.php", true)) return null
        val usuario = u.queryParameter("username") ?: return null
        val clave = u.queryParameter("password") ?: return null
        val puerto = if (u.port != 80 && u.port != 443) ":${u.port}" else ""
        return Cuenta("${u.scheme}://${u.host}$puerto", usuario, clave, corto = false)
    }

    /** Dirección M3U de la cuenta (para servidores sin player_api). */
    fun cuentaM3u(url: String): String? = cuenta(url)?.let {
        "${it.base}/get.php?username=${it.usuario}&password=${it.clave}&type=m3u_plus&output=ts"
    }?.takeIf { CANAL.containsMatchIn(url.trim()) }

    /** Solo canales en vivo, desde player_api.php (mucho más liviano que la lista M3U completa). */
    fun enVivo(cliente: OkHttpClient, c: Cuenta): List<Canal> {
        val api = "${c.base}/player_api.php?username=${c.usuario}&password=${c.clave}"
        val grupos = runCatching {
            val arr = JSONArray(Listas.texto(cliente, "$api&action=get_live_categories"))
            (0 until arr.length()).associate { i -> arr.getJSONObject(i).let { it.optString("category_id") to it.optString("category_name") } }
        }.getOrDefault(emptyMap())
        val arr = JSONArray(Listas.texto(cliente, "$api&action=get_live_streams"))
        val salida = ArrayList<Canal>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("stream_id")
            if (id.isBlank()) continue
            val nombre = o.optString("name").replace('\n', ' ').trim()
            val logo = o.optString("stream_icon").replace("\"", "")
            val grupo = (grupos[o.optString("category_id")] ?: "Sin grupo").ifBlank { "Sin grupo" }.replace("\"", "")
            val extinf = "#EXTINF:-1 tvg-logo=\"$logo\" group-title=\"$grupo\",${nombre.replace(",", " ")}"
            salida += Canal(nombre, grupo, c.urlCanal(id), extinf)
        }
        if (salida.isEmpty()) throw IOException("La cuenta no tiene canales en vivo.")
        return salida
    }
}
