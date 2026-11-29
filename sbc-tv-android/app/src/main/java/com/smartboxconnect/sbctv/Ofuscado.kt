package com.smartboxconnect.sbctv

import android.util.Base64

/**
 * Listas precargadas que vienen dentro del APK (secreto SBCTV_LISTAS y gradle.properties).
 * Van cifradas con XOR + Base64 para que la URL no aparezca como texto legible dentro del APK.
 * Formato del texto original: una lista por línea, "Nombre|URL".
 */
object Ofuscado {
    private val CLAVE = "SBC-TV-2026".toByteArray()

    /** Descifra un texto guardado con ofuscar() de build.gradle.kts. */
    fun texto(cifrado: String): String {
        val datos = runCatching { Base64.decode(cifrado, Base64.DEFAULT) }.getOrNull() ?: return ""
        for (i in datos.indices) datos[i] = (datos[i].toInt() xor CLAVE[i % CLAVE.size].toInt()).toByte()
        return String(datos, Charsets.UTF_8).trim()
    }

    fun listas(): List<Fuente> {
        return texto(BuildConfig.LISTAS).lines().mapNotNull { linea ->
            val partes = linea.split("|", limit = 2).map { it.trim() }
            when {
                partes.size == 2 && partes[1].startsWith("http", true) -> Fuente(partes[0].ifBlank { "Lista" }, partes[1])
                partes.size == 1 && partes[0].startsWith("http", true) -> Fuente("Lista", partes[0])
                else -> null
            }
        }
    }
}
