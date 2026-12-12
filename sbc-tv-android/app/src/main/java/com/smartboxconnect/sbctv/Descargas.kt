package com.smartboxconnect.sbctv

import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** La dirección no es una lista de canales (por ejemplo, es el video de un solo canal o una página web). */
class NoEsLista : IOException("no es una lista de canales")

/**
 * Descarga de listas a prueba de direcciones equivocadas:
 *  - antes de descargar todo, mira los primeros bytes: si no empieza como una lista M3U o JSON
 *    (por ejemplo, es el video de un canal, que nunca termina), se corta enseguida;
 *  - tiempo máximo y tamaño máximo por lista, para que una lista lenta no bloquee a las demás;
 *  - las listas de streams HLS de un solo canal (#EXT-X-TARGETDURATION…) no se toman como listas.
 */
object Descargas {

    private const val TAMANO_MAX = 40L * 1024 * 1024
    private const val TIEMPO_MAX_S = 90L

    fun texto(
        cliente: OkHttpClient, url: String, ua: String,
        tiempoMaxS: Long = TIEMPO_MAX_S, tamanoMax: Long = TAMANO_MAX,
    ): String {
        val req = Request.Builder().url(url).header("User-Agent", ua).build()
        val llamada = cliente.newCall(req)
        llamada.timeout().timeout(tiempoMaxS, TimeUnit.SECONDS)
        llamada.execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val fuente = r.body?.source() ?: return ""
            fuente.request(2048) // espera hasta 2 KB (o el fin, si la respuesta es más corta)
            val cabeza = fuente.buffer.snapshot(minOf(2048L, fuente.buffer.size).toInt()).utf8()
            if (!pareceLista(cabeza)) throw NoEsLista()
            val todo = Buffer()
            while (!fuente.exhausted()) {
                fuente.read(todo, 64 * 1024)
                if (todo.size > tamanoMax) throw IOException("lista demasiado grande")
            }
            val t = todo.readUtf8()
            if (esStreamHls(t)) throw NoEsLista()
            return t
        }
    }

    private fun pareceLista(cabeza: String): Boolean {
        val t = cabeza.trimStart('﻿', ' ', '\n', '\r', '\t')
        if (t.isEmpty()) return true
        return t.startsWith("#EXTM3U", true) || t.startsWith("#EXTINF", true) ||
            t.startsWith("{") || t.startsWith("[") ||
            t.startsWith("<", true) // página web: se descarta después con un mensaje claro
    }

    /** Lista de reproducción de UN canal (segmentos de video o variantes de calidad), no de canales. */
    fun esStreamHls(t: String): Boolean {
        val inicio = t.take(4096)
        return inicio.contains("#EXT-X-TARGETDURATION") || inicio.contains("#EXT-X-STREAM-INF") ||
            inicio.contains("#EXT-X-MEDIA-SEQUENCE")
    }
}

/**
 * Cuentas Xtream (direcciones «…/get.php?username=…&password=…»). En vez de la lista M3U completa
 * (canales + películas + series, enorme y lenta), se piden solo los canales en vivo a player_api.php
 * y se arma una lista M3U con ellos. Si el servidor no responde así, se usa la lista M3U sin películas
 * ni series.
 */
object Xtream {

    /**
     * [corto]: direcciones de canal sin «/live/» (http://servidor/usuario/clave/123), el formato del enlace
     * que pegó el usuario; algunos servidores solo aceptan uno de los dos formatos.
     */
    class Cuenta(
        val base: String, val usuario: String, val clave: String, val extension: String, val corto: Boolean = false,
    ) {
        fun urlCanal(id: String): String =
            if (corto) "$base/$usuario/$clave/$id" + (if (extension.isNotEmpty()) ".$extension" else "")
            else "$base/live/$usuario/$clave/$id.${extension.ifEmpty { "ts" }}"
    }

    /** Otro formato de la misma dirección de canal Xtream (con o sin «/live/»), para reintentar si falla. */
    fun alternativa(url: String): String? {
        val m = Regex("^(https?://[^/]+)/(live/)?([^/]+)/([^/]+)/(\\d+)(\\.\\w+)?$", RegexOption.IGNORE_CASE).find(url.trim())
            ?: return null
        val (base, live, usuario, clave, id, ext) = m.destructured
        if (usuario.equals("movie", true) || usuario.equals("series", true)) return null
        return if (live.isNotEmpty()) "$base/$usuario/$clave/$id" else "$base/live/$usuario/$clave/$id${ext.ifEmpty { ".ts" }}"
    }

    /**
     * El mismo canal Xtream en HLS («/live/usuario/clave/123.m3u8»): llega en trozos, así el reproductor
     * puede tener colchón y bajar varios a la vez. Null si no es un canal Xtream en .ts o sin extensión.
     */
    fun hls(url: String): String? {
        val m = Regex("^(https?://[^/]+)/(live/)?([^/]+)/([^/]+)/(\\d+)(\\.ts)?$", RegexOption.IGNORE_CASE).find(url.trim())
            ?: return null
        val (base, _, usuario, clave, id) = m.destructured
        if (usuario.equals("movie", true) || usuario.equals("series", true) || usuario.equals("hls", true)) return null
        return "$base/live/$usuario/$clave/$id.m3u8"
    }

    /** Enlace de UN canal de una cuenta Xtream: http://servidor:puerto/[live/]usuario/clave/123[.ts] */
    private val CANAL = Regex("^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/\\d+(?:\\.\\w+)?$", RegexOption.IGNORE_CASE)

    /** Si es el enlace de un canal de una cuenta Xtream, la dirección de la cuenta completa (get.php). */
    fun cuentaDeCanal(url: String): String? {
        val m = CANAL.find(url.trim()) ?: return null
        val (base, usuario, clave) = m.destructured
        if (usuario.equals("hls", true) || usuario.equals("movie", true) || usuario.equals("series", true)) return null
        return "$base/get.php?username=${Uri.encode(usuario)}&password=${Uri.encode(clave)}&type=m3u_plus&output=ts"
    }

    /** Número del canal en un enlace de canal Xtream («…/usuario/clave/283775.ts» → «283775»). */
    fun idDeCanal(url: String): String? =
        CANAL.find(url.trim())?.let { Regex("/(\\d+)(?:\\.\\w+)?$").find(it.value)?.groupValues?.get(1) }

    /**
     * Deja en la lista M3U de la cuenta solo el canal [id] (su nombre, logo y grupo reales).
     * Si la cuenta no lo trae, arma el canal con el enlace original.
     */
    /**
     * Regla para sumar canales de la cuenta por nombre: «TVN|chile» = nombre con la palabra «tvn» y de Chile
     * (grupo «CHILE…» o nombre que empieza con «CL»). Sin «|país» basta el nombre.
     */
    class Incluir(texto: String) {
        private val palabra: Regex
        private val pais: String
        init {
            val partes = texto.split("|", limit = 2)
            palabra = Regex("\\b" + Regex.escape(normal(partes[0])) + "\\b")
            pais = normal(partes.getOrElse(1) { "" })
        }
        fun coincide(nombre: String, grupo: String): Boolean {
            val n = " " + normal(nombre) + " "
            if (!palabra.containsMatchIn(n)) return false
            if (pais.isEmpty()) return true
            val g = " " + normal(grupo) + " "
            val codigo = when (pais) { "chile" -> "cl"; "argentina" -> "ar"; "mexico" -> "mx"; "colombia" -> "co"; "peru" -> "pe"; else -> pais.take(2) }
            return g.contains(pais) || g.trimStart().startsWith("$codigo ") || n.trimStart().startsWith("$codigo ")
        }
        companion object {
            fun normal(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
        }
    }

    fun soloCanal(
        m3u: String, id: String, enlace: String, conAdultos: Boolean = false, incluir: List<Incluir> = emptyList(),
    ): String {
        val lineas = m3u.lines()
        val patron = Regex("/$id(\\.\\w+)?$")
        val sb = StringBuilder("#EXTM3U\n")
        var encontrado = false
        for (i in lineas.indices) {
            val l = lineas[i].trim()
            if (l.isEmpty() || l.startsWith("#") || i == 0 || !lineas[i - 1].startsWith("#EXTINF", true)) continue
            val extinf = lineas[i - 1]
            when {
                !encontrado && patron.containsMatchIn(l) -> { sb.append(extinf).append('\n').append(l).append('\n'); encontrado = true }
                conAdultos && esAdulto(extinf) -> sb.append(extinf).append('\n').append(l).append('\n')
                incluir.isNotEmpty() && incluye(extinf, incluir) -> sb.append(extinf).append('\n').append(l).append('\n')
            }
        }
        if (!encontrado) sb.append("#EXTINF:-1,Canal ").append(id).append('\n').append(enlace).append('\n')
        return sb.toString()
    }

    private fun incluye(extinf: String, reglas: List<Incluir>): Boolean {
        val grupo = Regex("group-title=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(extinf)?.groupValues?.get(1).orEmpty()
        val nombre = extinf.substringAfterLast(',')
        return reglas.any { it.coincide(nombre, grupo) }
    }

    /** Línea #EXTINF de un canal para adultos (por su grupo o su nombre). */
    private fun esAdulto(extinf: String): Boolean {
        val grupo = Regex("group-title=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(extinf)?.groupValues?.get(1).orEmpty()
        val nombre = extinf.substringAfterLast(',')
        return Categorias.esAdulto(nombre, grupo)
    }

    fun cuenta(url: String): Cuenta? {
        // Enlace de un canal: se conserva su formato (con o sin «/live/», con o sin extensión).
        CANAL.find(url.trim())?.let { m ->
            val (base, usuario, clave) = m.destructured
            if (!usuario.equals("movie", true) && !usuario.equals("series", true)) {
                val conLive = Regex("^https?://[^/]+/live/", RegexOption.IGNORE_CASE).containsMatchIn(url.trim())
                val ext = Regex("/\\d+\\.(\\w+)$").find(url.trim())?.groupValues?.get(1).orEmpty()
                return Cuenta(base, usuario, clave, ext, corto = !conLive)
            }
        }
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        if (u.path?.endsWith("get.php", true) != true) return null
        val usuario = u.getQueryParameter("username") ?: return null
        val clave = u.getQueryParameter("password") ?: return null
        val salida = u.getQueryParameter("output")?.lowercase()
        val ext = if (salida == "m3u8" || salida == "hls") "m3u8" else "ts"
        val puerto = if (u.port > 0) ":${u.port}" else ""
        return Cuenta("${u.scheme}://${u.host}$puerto", usuario, clave, ext)
    }

    /** Canales en vivo de la cuenta, como texto M3U (para guardarlo en caché igual que cualquier lista). */
    fun m3uEnVivo(cliente: OkHttpClient, c: Cuenta, ua: String): String {
        val api = "${c.base}/player_api.php?username=${Uri.encode(c.usuario)}&password=${Uri.encode(c.clave)}"
        val categorias = runCatching {
            val arr = JSONArray(Descargas.texto(cliente, "$api&action=get_live_categories", ua))
            (0 until arr.length()).associate { i ->
                arr.getJSONObject(i).let { it.optString("category_id") to it.optString("category_name") }
            }
        }.getOrDefault(emptyMap())
        val arr = JSONArray(Descargas.texto(cliente, "$api&action=get_live_streams", ua))
        val sb = StringBuilder(arr.length() * 160).append("#EXTM3U\n")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("stream_id")
            if (id.isBlank()) continue
            val nombre = o.optString("name").replace('\n', ' ').replace(",", " ").trim()
            val logo = o.optString("stream_icon").replace("\"", "")
            val grupo = (categorias[o.optString("category_id")] ?: "").replace("\"", "")
            sb.append("#EXTINF:-1 tvg-logo=\"").append(logo).append("\" group-title=\"").append(grupo).append("\",")
                .append(nombre).append('\n')
                .append(c.urlCanal(id)).append('\n')
        }
        return sb.toString()
    }

    /** En listas M3U de Xtream, las películas y series van en /movie/ y /series/: no son canales en vivo. */
    fun esVod(url: String): Boolean = "/movie/" in url || "/series/" in url

    private fun limpio(t: String) = t.replace('\n', ' ').replace("\"", "").replace(",", " ").trim()

    private fun categoriasDe(cliente: OkHttpClient, api: String, accion: String, ua: String): Map<String, String> =
        runCatching {
            val arr = JSONArray(Descargas.texto(cliente, "$api&action=$accion", ua))
            (0 until arr.length()).associate { i -> arr.getJSONObject(i).let { it.optString("category_id") to it.optString("category_name") } }
        }.getOrDefault(emptyMap())

    /**
     * Todas las películas (o series) de una cuenta. Primero de una vez, con más tiempo y tamaño (en
     * servidores lentos el catálogo completo pesa decenas de MB); si no llega, categoría por categoría
     * (pedidos chicos que sí llegan), hasta [max]. Null si no se pudo nada.
     */
    private fun todos(cliente: OkHttpClient, api: String, accion: String, categorias: Collection<String>, ua: String, max: Int): List<JSONObject>? {
        fun lista(texto: String) = JSONArray(texto).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
        runCatching { return lista(Descargas.texto(cliente, "$api&action=$accion", ua, tiempoMaxS = 240, tamanoMax = 120L * 1024 * 1024)) }
        if (categorias.isEmpty()) return null
        val out = ArrayList<JSONObject>()
        for (id in categorias) {
            if (out.size >= max * 2) break
            runCatching { out += lista(Descargas.texto(cliente, "$api&action=$accion&category_id=${Uri.encode(id)}", ua, tiempoMaxS = 60)) }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /**
     * Películas y series de la cuenta, como M3U marcado para la app (sbc-tipo="p" película, "s" serie).
     * Las más recientes primero y hasta [max] de cada una (menos en equipos de gama baja). Los capítulos
     * de cada serie se piden recién al abrirla (Xtream.capitulos).
     */
    fun m3uVod(cliente: OkHttpClient, c: Cuenta, ua: String, max: Int): String {
        val api = "${c.base}/player_api.php?username=${Uri.encode(c.usuario)}&password=${Uri.encode(c.clave)}"
        val sb = StringBuilder()
        runCatching {
            val cats = categoriasDe(cliente, api, "get_vod_categories", ua)
            val items = (todos(cliente, api, "get_vod_streams", cats.keys, ua, max) ?: return@runCatching)
                .sortedByDescending { it.optString("added").toLongOrNull() ?: 0 }.take(max)
            for (o in items) {
                val id = o.optString("stream_id")
                if (id.isBlank()) continue
                val ext = o.optString("container_extension").ifBlank { "mp4" }
                sb.append("#EXTINF:-1 sbc-tipo=\"p\" tvg-logo=\"").append(o.optString("stream_icon").replace("\"", ""))
                    .append("\" group-title=\"").append(limpio(cats[o.optString("category_id")] ?: "Películas"))
                    .append("\" sbc-anio=\"").append(limpio(o.optString("year")))
                    .append("\" sbc-rating=\"").append(limpio(o.optString("rating")))
                    .append("\" sbc-agregado=\"").append(o.optString("added").filter { it.isDigit() })
                    .append("\",").append(limpio(o.optString("name"))).append('\n')
                    .append("${c.base}/movie/${c.usuario}/${c.clave}/$id.$ext").append('\n')
            }
        }
        runCatching {
            val cats = categoriasDe(cliente, api, "get_series_categories", ua)
            val items = (todos(cliente, api, "get_series", cats.keys, ua, max) ?: return@runCatching)
                .sortedByDescending { it.optString("last_modified").toLongOrNull() ?: 0 }.take(max / 2)
            for (o in items) {
                val id = o.optString("series_id")
                if (id.isBlank()) continue
                sb.append("#EXTINF:-1 sbc-tipo=\"s\" tvg-logo=\"").append(o.optString("cover").replace("\"", ""))
                    .append("\" group-title=\"").append(limpio(cats[o.optString("category_id")] ?: "Series"))
                    .append("\" sbc-anio=\"").append(limpio(o.optString("releaseDate").take(4)))
                    .append("\" sbc-rating=\"").append(limpio(o.optString("rating")))
                    .append("\" sbc-agregado=\"").append(o.optString("last_modified").filter { it.isDigit() })
                    .append("\",").append(limpio(o.optString("name"))).append('\n')
                    .append(urlSerie(c, id)).append('\n')
            }
        }
        return sb.toString()
    }

    /** Serie de una cuenta: «xtserie:» + cuenta codificada + «#» + id (los capítulos se piden al abrirla). */
    fun urlSerie(c: Cuenta, id: String): String =
        "xtserie:" + android.util.Base64.encodeToString(
            listOf(c.base, c.usuario, c.clave).joinToString("\u0001").toByteArray(), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE,
        ) + "#" + id

    private fun deSerie(url: String): Pair<Cuenta, String>? = runCatching {
        val (cod, id) = url.removePrefix("xtserie:").split("#", limit = 2)
        val p = String(android.util.Base64.decode(cod, android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE)).split("\u0001")
        Cuenta(p[0], p[1], p[2], "") to id
    }.getOrNull()

    /** Ficha de una película o serie de Xtream: argumento, fondo, género, reparto. */
    class Ficha(val argumento: String, val fondo: String, val genero: String, val reparto: String, val duracion: String)

    fun fichaPelicula(cliente: OkHttpClient, url: String, ua: String): Ficha? = runCatching {
        val m = Regex("^(https?://[^/]+)/movie/([^/]+)/([^/]+)/(\\d+)").find(url) ?: return null
        val (base, u, p, id) = m.destructured
        val o = JSONObject(Descargas.texto(cliente, "$base/player_api.php?username=${Uri.encode(u)}&password=${Uri.encode(p)}&action=get_vod_info&vod_id=$id", ua))
            .optJSONObject("info") ?: return null
        Ficha(o.optString("plot").ifBlank { o.optString("description") }, primerFondo(o), o.optString("genre"),
            o.optString("cast").ifBlank { o.optString("actors") }, o.optString("duration"))
    }.getOrNull()

    private fun primerFondo(o: JSONObject): String =
        o.optJSONArray("backdrop_path")?.optString(0).orEmpty().ifBlank { o.optString("backdrop_path") }
            .ifBlank { o.optString("cover_big").ifBlank { o.optString("movie_image") } }

    /** Capítulos de una serie Xtream (con su ficha), ordenados por temporada y número. */
    fun capitulos(cliente: OkHttpClient, url: String, ua: String): Pair<Ficha?, List<Capitulo>> {
        val (c, id) = deSerie(url) ?: return null to emptyList()
        val o = JSONObject(Descargas.texto(cliente, "${c.base}/player_api.php?username=${Uri.encode(c.usuario)}&password=${Uri.encode(c.clave)}&action=get_series_info&series_id=$id", ua))
        val info = o.optJSONObject("info")
        val ficha = info?.let { Ficha(it.optString("plot"), primerFondo(it), it.optString("genre"), it.optString("cast"), "") }
        val salida = ArrayList<Capitulo>()
        val eps = o.optJSONObject("episodes")
        eps?.keys()?.forEach { temp ->
            val arr = eps.optJSONArray(temp) ?: return@forEach
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val ext = e.optString("container_extension").ifBlank { "mp4" }
                val inf = e.optJSONObject("info")
                salida += Capitulo(
                    temporada = e.optInt("season", temp.toIntOrNull() ?: 1),
                    numero = e.optInt("episode_num", i + 1),
                    nombre = e.optString("title"),
                    url = "${c.base}/series/${c.usuario}/${c.clave}/${e.optString("id")}.$ext",
                    imagen = inf?.optString("movie_image").orEmpty(),
                    argumento = inf?.optString("plot").orEmpty(),
                )
            }
        }
        return ficha to salida.sortedWith(compareBy({ it.temporada }, { it.numero }))
    }
}
