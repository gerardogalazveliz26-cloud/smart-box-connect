package com.smartboxconnect.sbctv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import coil.dispose
import coil.load
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Logos de canales.
 *
 * Orden de intentos para cada canal:
 *  0. la dirección que ya funcionó antes para ese canal (memoria);
 *  1. el logo que trae la lista (tvg-logo) por el proxy de imágenes wsrv.nl (achicado, en caché y rápido;
 *     también sirve con servidores que bloquean a las apps), y luego directo;
 *  2. el logo que corresponde a su nombre en assets/logos.json (base pública de iptv-org), igual.
 * Las direcciones que fallan se recuerdan y no se vuelven a esperar.
 * Si nada carga, se muestra un ícono generado: el nombre corto del canal sobre un color propio.
 *
 * Además, los logos oscuros (negro o azul oscuro sobre transparente) se ponen sobre una placa clara.
 */
object Logos {

    @Volatile private var indice: Map<String, String> = emptyMap()

    /** Carga el índice de logos por nombre (en segundo plano al abrir la app). */
    @Synchronized
    fun cargarIndice(ctx: Context) {
        if (indice.isNotEmpty()) return
        // En flujo (JsonReader): no se arma una copia completa del archivo en memoria (equipos de gama baja).
        indice = runCatching {
            val m = HashMap<String, String>(24_000)
            android.util.JsonReader(ctx.assets.open("logos.json").bufferedReader()).use { r ->
                r.beginObject()
                while (r.hasNext()) m[r.nextName()] = r.nextString()
                r.endObject()
            }
            m as Map<String, String>
        }.getOrDefault(emptyMap())
    }

    private val PREFIJO = Regex("^\\s*[\\[(]?[a-z]{2,3}[\\])]?\\s*[:|\\-]\\s*")
    private val PARENTESIS = Regex("\\(.*?\\)|\\[.*?\\]")
    private val CALIDAD = Regex("\\b(hd|fhd|uhd|sd|4k|hevc|h265|h264|1080p?|720p?|480p?|backup|alt|latino|latam)\\b")
    private val NO_ALFANUM = Regex("[^a-z0-9]")

    /** Igual que clave() en herramientas/generar_logos.py: «CL | Canal 13 HD» → «canal13». */
    fun clave(nombre: String): String {
        var s = Lista.limpiarNombre(nombre).lowercase()
        s = PREFIJO.replace(s, "")
        s = PARENTESIS.replace(s, "")
        s = CALIDAD.replace(s, "")
        s = Normalizer.normalize(s, Normalizer.Form.NFD)
        return NO_ALFANUM.replace(s, "")
    }

    /** Logo por nombre, probando variantes comunes («Canal 13» / «13», «Universal TV» / «Universal Channel»). */
    fun porNombre(nombre: String): String? {
        val k = clave(nombre)
        if (k.length < 2) return null
        val variantes = linkedSetOf(
            k,
            k.removeSuffix("channel"), k.removeSuffix("tv"), k.removeSuffix("television"),
            k + "tv", k + "channel",
            k.removePrefix("canal"), "canal$k",
            k.trimEnd { it.isDigit() },
        )
        return variantes.firstNotNullOfOrNull { v -> if (v.length >= 2) indice[v] else null }
    }

    private fun proxy(url: String, ancho: Int, alto: Int): String =
        "https://wsrv.nl/?url=" + URLEncoder.encode(url, "UTF-8") +
            "&w=$ancho&h=$alto&fit=contain&output=png&default=1"

    /** Direcciones que ya fallaron (no se vuelven a esperar) y la que funcionó para cada canal. */
    private val fallidas: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private val buenas = android.util.LruCache<String, String>(4000)

    /** Lista ordenada de direcciones a probar para un canal. */
    fun candidatos(c: Canal, ancho: Int, alto: Int): List<String> {
        val propia = c.logo.trim().replace(" ", "%20").takeIf { it.startsWith("http", true) }
        val porNombre = porNombre(c.nombre)
        val todas = listOfNotNull(propia, porNombre).distinct()
            .flatMap { listOf(proxy(it, ancho, alto), it) }
        return (listOfNotNull(buenas[c.url]) + todas).distinct().filter { it !in fallidas }
    }

    private val PALETA = listOf(
        0xFF1565D8 to 0xFF0B2E6B, 0xFF7C3AED to 0xFF3B0D7A, 0xFF0F9F8F to 0xFF06463F, 0xFFE11D48 to 0xFF6B0A22,
        0xFFEA580C to 0xFF6B2606, 0xFF16A34A to 0xFF0A4A22, 0xFFDB2777 to 0xFF661136, 0xFF4F46E5 to 0xFF1E1A6B,
        0xFF0891B2 to 0xFF073E4D, 0xFFCA8A04 to 0xFF5A3D02, 0xFF64748B to 0xFF1E293B, 0xFF9333EA to 0xFF46106E,
    ).map { (a, b) -> a.toInt() to b.toInt() }

    private val RELLENO = setOf(
        "canal", "tv", "hd", "fhd", "uhd", "sd", "4k", "el", "la", "los", "las", "de", "del", "the", "channel",
        "television", "televisión", "señal", "senal", "network", "live", "en", "vivo", "y", "&",
    )

    /** Nombre corto para el ícono generado: «TVN», «ESPN 2», «Discovery\nKids», «13». */
    fun sigla(nombre: String): String {
        val limpio = Lista.limpiarNombre(nombre)
            .replace(Regex("[\\[(].*?[\\])]"), " ")
            .replace(Regex("^\\s*[A-Za-z]{2,3}\\s*[:|•\\-–]\\s*"), "")
        val palabras = limpio.split(Regex("[^\\p{L}\\p{N}+!]+")).filter { it.isNotBlank() }
        val utiles = palabras.filter { it.lowercase() !in RELLENO }.ifEmpty { palabras }
        val numero = utiles.firstOrNull { p -> p.all { it.isDigit() } }
        val texto = utiles.filter { p -> !p.all { it.isDigit() } }
        if (texto.isEmpty()) return numero ?: "TV"
        val dos = texto.take(2)
        val base = when {
            dos.size == 2 && dos.sumOf { it.length } <= 14 && dos.all { it.length <= 9 } -> dos.joinToString("\n")
            // Una palabra: completa (hasta 13 letras, con letra más chica) para que se reconozca.
            texto[0].length <= 13 -> texto[0]
            texto.size >= 2 -> texto.take(3).joinToString("") { it.first().uppercase() }
            else -> texto[0].take(11) + "…"
        }
        val conMayus = if (base == base.lowercase()) base.replaceFirstChar { it.uppercase() } else base
        return if (numero != null && conMayus.length + numero.length <= 10) "$conMayus $numero" else conMayus
    }

    /** Ícono generado para un canal sin logo (o si su logo no cargó). */
    fun generado(tv: android.widget.TextView, nombre: String) {
        val s = sigla(nombre)
        tv.text = s
        val linea = s.lines().maxOf { it.length }
        tv.textSize = when { linea <= 3 -> 17f; linea <= 5 -> 13f; linea <= 7 -> 11f; linea <= 10 -> 9.5f; else -> 8.5f }
        tv.maxLines = 2
        tv.setTextColor(0xFFFFFFFF.toInt())
        tv.setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        val (a, b) = PALETA[(Lista.clave(nombre).hashCode() and 0x7fffffff) % PALETA.size]
        val dp = tv.resources.displayMetrics.density
        tv.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(a, b),
        ).apply { cornerRadius = 7 * dp; setStroke((1 * dp).toInt(), 0x66FFFFFF) }
    }

    fun cargar(iv: ImageView, caja: View, iniciales: View, c: Canal, ancho: Int, alto: Int) {
        caja.setBackgroundResource(R.drawable.fondo_logo)
        iniciales.visibility = View.VISIBLE
        val urls = candidatos(c, ancho, alto)
        iv.tag = c.url
        if (urls.isEmpty()) {
            iv.dispose()
            iv.setImageDrawable(null)
            return
        }
        intentar(iv, caja, iniciales, c.url, urls, 0, ancho, alto)
    }

    private fun intentar(
        iv: ImageView, caja: View, iniciales: View, dueño: String,
        urls: List<String>, i: Int, ancho: Int, alto: Int,
    ) {
        iv.load(urls[i]) {
            size(ancho, alto)
            allowHardware(false) // hace falta leer los píxeles para medir el brillo
            listener(
                onSuccess = { _, r ->
                    buenas.put(dueño, urls[i])
                    if (iv.tag != dueño) return@listener // la fila ya muestra otro canal
                    iniciales.visibility = View.INVISIBLE
                    if (esOscuro(r.drawable)) caja.setBackgroundResource(R.drawable.fondo_logo_claro)
                },
                onError = { _, _ ->
                    fallidas += urls[i]
                    if (buenas[dueño] == urls[i]) buenas.remove(dueño)
                    if (iv.tag != dueño) return@listener
                    if (i + 1 < urls.size) intentar(iv, caja, iniciales, dueño, urls, i + 1, ancho, alto)
                    else iv.setImageDrawable(null)
                },
            )
        }
    }

    /** Brillo medio de los píxeles visibles (0 = negro, 1 = blanco), muestreado en 16×16. */
    fun esOscuro(d: Drawable): Boolean = runCatching {
        val chico = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val src = (d as? BitmapDrawable)?.bitmap
        if (src != null) {
            Canvas(chico).drawBitmap(Bitmap.createScaledBitmap(src, 16, 16, true), 0f, 0f, null)
        } else {
            d.setBounds(0, 0, 16, 16); d.draw(Canvas(chico))
        }
        var suma = 0.0; var peso = 0.0
        for (x in 0 until 16) for (y in 0 until 16) {
            val p = chico.getPixel(x, y)
            val a = (p ushr 24) / 255.0
            if (a < 0.2) continue
            val r = (p shr 16 and 0xFF) / 255.0; val g = (p shr 8 and 0xFF) / 255.0; val b = (p and 0xFF) / 255.0
            suma += (0.299 * r + 0.587 * g + 0.114 * b) * a; peso += a
        }
        chico.recycle()
        peso > 0 && suma / peso < 0.36
    }.getOrDefault(false)
}
