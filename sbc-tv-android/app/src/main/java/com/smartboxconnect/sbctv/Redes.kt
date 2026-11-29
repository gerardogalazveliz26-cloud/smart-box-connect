package com.smartboxconnect.sbctv

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Redes de Smart Box Connect (botón «Comunidad»). */
object Redes {

    class Red(
        val titulo: Int, val descripcion: Int, val boton: Int,
        val icono: Int, val insignia: Int, val fondoBoton: Int, val linea: Int,
        val url: String,
    )

    val todas = listOf(
        Red(R.string.red_telegram, R.string.red_telegram_desc, R.string.red_telegram_boton,
            R.drawable.ic_telegram, R.drawable.insignia_telegram, R.drawable.boton_telegram, R.drawable.linea_telegram,
            "https://t.me/+txi_nQ-pSd1jNzJh"),
        Red(R.string.red_instagram, R.string.red_instagram_desc, R.string.red_instagram_boton,
            R.drawable.ic_instagram, R.drawable.insignia_instagram, R.drawable.boton_instagram, R.drawable.linea_instagram,
            "https://www.instagram.com/smartboxconnect2.0"),
        Red(R.string.red_paypal, R.string.red_paypal_desc, R.string.red_paypal_boton,
            R.drawable.ic_donar, R.drawable.insignia_paypal, R.drawable.boton_paypal, R.drawable.linea_paypal,
            "https://www.paypal.com/donate/?hosted_button_id=EYW383UKZE9WJ"),
    )

    /** Código QR en negro sobre blanco, con margen mínimo (la tarjeta ya tiene borde blanco). */
    fun qr(texto: String, lado: Int): Bitmap {
        val m = QRCodeWriter().encode(
            texto, BarcodeFormat.QR_CODE, lado, lado,
            mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
        val px = IntArray(lado * lado)
        for (y in 0 until lado) for (x in 0 until lado) {
            px[y * lado + x] = if (m[x, y]) 0xFF050B16.toInt() else 0xFFFFFFFF.toInt()
        }
        return Bitmap.createBitmap(px, lado, lado, Bitmap.Config.RGB_565)
    }
}
