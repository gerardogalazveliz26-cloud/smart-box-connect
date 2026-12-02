package com.smartboxconnect.sbctv

import org.json.JSONArray
import org.json.JSONObject

/** Direcciones de listas válidas: internet (http/https) o una lista incluida en la app («asset:archivo.m3u»). */
fun esFuenteValida(url: String) =
    url.startsWith("http", true) || url.startsWith("asset:", true) || url.startsWith("archivo:", true)

/** Canales que se transmiten por YouTube: se abren en la app de YouTube (el reproductor no puede). */
fun Canal.esYoutube(): Boolean {
    val u = url.lowercase()
    return "youtube.com/" in u || "youtu.be/" in u
}

data class Canal(
    val numero: Int,
    val nombre: String,
    val categoria: String,
    val logo: String,
    val url: String,
    val userAgent: String = "",
    val referer: String = "",
    /** Grupo original de la lista (group-title): se usa para saber el país del canal. */
    val grupo: String = "",
    /** 'v' en vivo, 'p' película, 'e' capítulo de serie, 's' serie de una cuenta Xtream (capítulos bajo pedido). */
    val tipo: Char = 'v',
    val anio: String = "",
    val rating: String = "",
    /** Fecha en que se agregó al servidor (segundos), para «Agregadas recientemente». */
    val agregado: Long = 0,
)

/** Películas y series (todo lo que no es un canal en vivo). */
fun Canal.esVod() = tipo != 'v'

/** Archivos de video (no transmisiones en vivo): .mp4, .mkv… */
private val VIDEO = Regex("\\.(mp4|mkv|avi|mov|m4v|webm|wmv|flv|mpe?g)(\\?|$)", RegexOption.IGNORE_CASE)

/** «Serie S01E02», «Serie 1x02», «Serie T1 E2», «Serie Temporada 1 Capítulo 2». */
val EPISODIO = Regex(
    "(?i)(?:\\bS(\\d{1,2})\\s*[ ._-]?\\s*E(\\d{1,4})\\b|\\b(\\d{1,2})x(\\d{1,3})\\b|\\bT(\\d{1,2})\\s*[ ._-]?\\s*(?:E|Ep|Cap)\\.?\\s*(\\d{1,4})\\b|Temporada\\s*(\\d{1,2})\\D{1,12}?(?:Cap[ií]tulo|Episodio|Ep)\\.?\\s*(\\d{1,4}))"
)

/** Tipo de una entrada sin marca propia: por la dirección (Xtream /movie/ y /series/, archivos de video). */
fun tipoPorDireccion(url: String, nombre: String): Char {
    val u = url.lowercase()
    val vod = when {
        "/series/" in u -> 'e'
        "/movie/" in u -> 'p'
        VIDEO.containsMatchIn(u) -> 'p'
        else -> return 'v'
    }
    return if (vod == 'p' && EPISODIO.containsMatchIn(nombre)) 'e' else vod
}

/** Lee listas M3U (#EXTM3U) o JSON ({"canales":[...]}, el mismo formato de la versión web). */
object Lista {

    fun parsear(texto: String): List<Canal> {
        val t = texto.trimStart('﻿', ' ', '\n', '\r', '\t')
        return if (t.startsWith("#EXTM3U") || t.contains("#EXTINF")) m3u(t) else json(t)
    }

    private val SIN_COMA = Regex("^#EXTINF:\\s*-?\\d+(\\.\\d+)?\\s*", RegexOption.IGNORE_CASE)
    private val ATRIBUTO = Regex("""([\w-]+)="([^"]*)"""")

    fun m3u(texto: String): List<Canal> {
        val crudos = ArrayList<Canal>()
        var info: Map<String, String> = emptyMap()
        var nombre: String? = null
        var ua = ""
        var ref = ""
        for (linea in texto.lineSequence()) {
            val l = linea.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = ATRIBUTO.findAll(l).toList()
                    info = attrs.associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    // El nombre va después de la coma que sigue al último atributo (los atributos pueden tener comas).
                    val coma = l.indexOf(',', attrs.lastOrNull()?.range?.last ?: 0)
                    nombre = if (coma >= 0) l.substring(coma + 1).trim()
                    // Sin coma («#EXTINF:-1 TYC SPORTS»): el nombre es lo que sigue a la duración y los atributos.
                    else ATRIBUTO.replace(l.replace(SIN_COMA, ""), "").trim().takeIf { it.isNotEmpty() }
                }
                l.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true) -> ua = l.substringAfter('=').trim()
                l.startsWith("#EXTVLCOPT:http-referrer=", ignoreCase = true) -> ref = l.substringAfter('=').trim()
                l.startsWith("#EXTGRP:", ignoreCase = true) ->
                    if (info["group-title"].isNullOrBlank()) info = info + ("group-title" to l.substringAfter(':').trim())
                l.startsWith("#") -> Unit
                else -> {
                    crudos += Canal(
                        numero = info["tvg-chno"]?.toIntOrNull() ?: 0,
                        nombre = limpiarNombre(nombre?.takeIf { it.isNotBlank() } ?: info["tvg-name"] ?: "")
                            .ifBlank { "Canal ${crudos.size + 1}" },
                        categoria = info["group-title"]?.takeIf { it.isNotBlank() } ?: "General",
                        logo = (info["tvg-logo"] ?: info["logo"] ?: info["tvg-logo-small"]).orEmpty().trim(),
                        url = l,
                        userAgent = ua.ifBlank { info["user-agent"].orEmpty() },
                        referer = ref,
                        grupo = info["group-title"].orEmpty().trim(),
                        tipo = info["sbc-tipo"]?.firstOrNull() ?: 'v',
                        anio = info["sbc-anio"].orEmpty(),
                        rating = info["sbc-rating"].orEmpty(),
                        agregado = info["sbc-agregado"]?.toLongOrNull() ?: 0,
                    ).let { c -> if (info["sbc-tipo"] == null) c.copy(tipo = tipoPorDireccion(c.url, c.nombre)) else c }
                    info = emptyMap(); nombre = null; ua = ""; ref = ""
                }
            }
        }
        return numerar(crudos)
    }

    fun json(texto: String): List<Canal> {
        val arr: JSONArray = if (texto.trimStart().startsWith("[")) JSONArray(texto)
        else JSONObject(texto).getJSONArray("canales")
        val crudos = ArrayList<Canal>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url")
            if (url.isBlank()) continue
            crudos += Canal(
                numero = o.optInt("numero", 0),
                nombre = o.optString("nombre").ifBlank { "Canal ${crudos.size + 1}" },
                categoria = o.optString("categoria").ifBlank { "General" },
                logo = o.optString("logo"),
                url = url,
                userAgent = o.optString("userAgent"),
                referer = o.optString("referer"),
                grupo = o.optString("grupo").ifBlank { o.optString("categoria") },
                tipo = o.optString("tipo").firstOrNull() ?: tipoPorDireccion(url, o.optString("nombre")),
            )
        }
        return numerar(crudos)
    }

    /** Nombre comparable: minúsculas, sin tildes ni signos («Cine.AR» → «cinear»). */
    fun clave(n: String): String =
        java.text.Normalizer.normalize(limpiarNombre(n), java.text.Normalizer.Form.NFD)
            .replace(Regex("[^A-Za-z0-9]"), "").lowercase()

    /** Quita marcas como Ⓨ (YouTube) o Ⓖ (bloqueo geográfico) que usan algunas listas. */
    fun limpiarNombre(n: String): String =
        n.replace(Regex("[\\u24B6-\\u24E9]"), "").replace(Regex("\\s+"), " ").trim()

    /** Orden alfabético (sin distinguir tildes ni mayúsculas) y numeración 1, 2, 3… en ese orden. */
    fun ordenar(lista: List<Canal>): List<Canal> {
        val col = java.text.Collator.getInstance(java.util.Locale("es")).apply { strength = java.text.Collator.PRIMARY }
        return lista.sortedWith { a, b -> col.compare(a.nombre.trim(), b.nombre.trim()) }
            .mapIndexed { i, c -> if (c.numero == i + 1) c else c.copy(numero = i + 1) }
    }

    /** Junta varias listas en una: la primera conserva sus números y las siguientes continúan después. */
    fun unir(listas: List<List<Canal>>): List<Canal> {
        var desplazamiento = 0
        val salida = ArrayList<Canal>()
        for (l in listas) {
            if (l.isEmpty()) continue
            l.forEach { salida += if (desplazamiento == 0) it else it.copy(numero = it.numero + desplazamiento) }
            desplazamiento = salida.maxOf { it.numero }
        }
        return salida
    }

    /** Respeta los números de la lista y asigna uno libre a los que no tienen o están repetidos. */
    private fun numerar(crudos: List<Canal>): List<Canal> {
        val usados = HashSet<Int>()
        var siguiente = 1
        val salida = crudos.map { c ->
            var n = c.numero
            if (n <= 0 || n in usados) {
                while (siguiente in usados) siguiente++
                n = siguiente
            }
            usados += n
            if (n == c.numero) c else c.copy(numero = n)
        }
        return salida.sortedBy { it.numero }
    }
}
