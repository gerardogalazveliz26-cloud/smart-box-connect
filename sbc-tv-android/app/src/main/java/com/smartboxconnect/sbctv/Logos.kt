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
 * Si el canal no tiene logo o no carga ninguno, se muestra el logo de SBC TV.
 * Los «logos de relleno» (la misma imagen puesta a decenas de canales distintos) se descartan antes
 * (Logos.sinRelleno) para buscar el logo correcto por nombre.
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

    /**
     * Logos de relleno: una misma imagen usada por [MINIMO_RELLENO] o más canales de nombre distinto
     * (por ejemplo, 1.917 canales con el mismo logo genérico). Se quitan para buscar el logo por nombre.
     */
    private const val MINIMO_RELLENO = 25

    fun sinRelleno(canales: List<Canal>): List<Canal> {
        val nombresPorLogo = HashMap<String, MutableSet<String>>()
        for (c in canales) if (c.logo.isNotBlank()) nombresPorLogo.getOrPut(c.logo) { HashSet() } += clave(c.nombre)
        val relleno = nombresPorLogo.filterValues { it.size >= MINIMO_RELLENO }.keys
        if (relleno.isEmpty()) return canales
        return canales.map { if (it.logo in relleno) it.copy(logo = "") else it }
    }

    /** Logo de SBC TV: para canales sin logo o cuyo logo no cargó. */
    private fun propio(iv: ImageView) {
        iv.dispose()
        iv.setImageResource(R.drawable.logo_canal)
    }

    fun cargar(iv: ImageView, caja: View, iniciales: View, c: Canal, ancho: Int, alto: Int) {
        caja.setBackgroundResource(R.drawable.fondo_logo)
        iniciales.visibility = View.INVISIBLE
        val urls = candidatos(c, ancho, alto)
        iv.tag = c.url
        if (urls.isEmpty()) {
            propio(iv)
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
            // Mientras carga se ve el logo de SBC TV (no un cuadro vacío).
            if (i == 0) placeholder(R.drawable.logo_canal)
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
                    else propio(iv)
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
