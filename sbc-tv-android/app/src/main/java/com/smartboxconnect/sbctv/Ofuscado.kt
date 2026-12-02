package com.smartboxconnect.sbctv

import android.util.Base64

/**
 * Textos guardados dentro del APK (la clave del panel), cifrados con XOR + Base64 para que no
 * aparezcan como texto legible. Las listas ya no van en el APK: todas se cargan desde el panel.
 */
object Ofuscado {
    private val CLAVE = "SBC-TV-2026".toByteArray()

    /** Descifra un texto guardado con ofuscar() de build.gradle.kts. */
    fun texto(cifrado: String): String {
        val datos = runCatching { Base64.decode(cifrado, Base64.DEFAULT) }.getOrNull() ?: return ""
        for (i in datos.indices) datos[i] = (datos[i].toInt() xor CLAVE[i % CLAVE.size].toInt()).toByte()
        return String(datos, Charsets.UTF_8).trim()
    }
}
