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
 *  1. el logo que trae la lista (tvg-logo);
 *  2. el mismo logo a través del proxy de imágenes wsrv.nl (para servidores que bloquean a la app);
 *  3. si la lista no trae logo, o no cargó, el logo que corresponde a su nombre en assets/logos.json
 *     (generado desde la base pública de iptv-org con herramientas/generar_logos.py), directo y por proxy.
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

    /** Lista ordenada de direcciones a probar para un canal. */
    fun candidatos(c: Canal, ancho: Int, alto: Int): List<String> {
        val propia = c.logo.trim().takeIf { it.startsWith("http", true) }
        val porNombre = porNombre(c.nombre)
        return listOfNotNull(propia, porNombre).distinct()
            .flatMap { listOf(it, proxy(it, ancho, alto)) }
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
                    if (iv.tag != dueño) return@listener // la fila ya muestra otro canal
                    iniciales.visibility = View.INVISIBLE
                    if (esOscuro(r.drawable)) caja.setBackgroundResource(R.drawable.fondo_logo_claro)
                },
                onError = { _, _ ->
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
