package com.smartboxconnect.sbctv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import coil.dispose
import coil.load

/**
 * Logos de canales. Muchos son negros o azul oscuro sobre fondo transparente y no se ven sobre
 * el azul marino: se mide el brillo del logo y, si es oscuro, se pone sobre una placa clara.
 */
object Logos {

    fun cargar(iv: ImageView, caja: View, iniciales: View, url: String, ancho: Int, alto: Int) {
        caja.setBackgroundResource(R.drawable.fondo_logo)
        iniciales.visibility = View.VISIBLE
        if (url.isBlank()) {
            iv.dispose()
            iv.setImageDrawable(null)
            return
        }
        iv.load(url.trim()) {
            size(ancho, alto)
            allowHardware(false) // hace falta leer los píxeles para medir el brillo
            listener(
                onSuccess = { _, r ->
                    iniciales.visibility = View.INVISIBLE
                    if (esOscuro(r.drawable)) caja.setBackgroundResource(R.drawable.fondo_logo_claro)
                },
                onError = { _, _ -> iv.setImageDrawable(null) },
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
