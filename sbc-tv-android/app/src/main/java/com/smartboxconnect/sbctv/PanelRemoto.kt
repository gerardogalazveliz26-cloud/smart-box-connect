package com.smartboxconnect.sbctv

import android.util.Base64
import org.json.JSONObject
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Listas que se administran desde el panel (panel/sbc-tv.html). El panel guarda
 * updates/sbc-tv-listas.json cifrado con AES-256-GCM; la clave sale de la «clave del panel»
 * (PBKDF2-SHA256), que va cifrada dentro del APK (secreto SBCTV_CLAVE_PANEL).
 * Mismo formato que las activaciones de NexumID: {"v":1,"iter":…,"salt":…,"iv":…,"data":…}.
 */
object PanelRemoto {

    /** Clave del panel guardada en el APK (vacía si no se configuró el secreto). */
    fun clave(): String = Ofuscado.texto(BuildConfig.CLAVE_PANEL)

    fun descifrar(json: String, clave: String): List<Fuente> {
        val o = JSONObject(json)
        val salt = Base64.decode(o.getString("salt"), Base64.DEFAULT)
        val iv = Base64.decode(o.getString("iv"), Base64.DEFAULT)
        val data = Base64.decode(o.getString("data"), Base64.DEFAULT)
        val iter = o.optInt("iter", 60_000)
        val key = pbkdf2(clave.toByteArray(Charsets.UTF_8), salt, iter, 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val plano = JSONObject(String(cipher.doFinal(data), Charsets.UTF_8))
        val arr = plano.optJSONArray("listas") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val l = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = l.optString("url").trim()
            if (!l.optBoolean("activa", true) || !esFuenteValida(url)) null
            else Fuente(l.optString("nombre").ifBlank { "Lista" }, url)
        }
    }

    /** Lista subida al panel como archivo (updates/sbc-tv-archivos/<id>.json): devuelve el texto M3U. */
    fun descifrarArchivo(json: String, clave: String): String {
        val o = JSONObject(json)
        val salt = Base64.decode(o.getString("salt"), Base64.DEFAULT)
        val iv = Base64.decode(o.getString("iv"), Base64.DEFAULT)
        val data = Base64.decode(o.getString("data"), Base64.DEFAULT)
        val key = pbkdf2(clave.toByteArray(Charsets.UTF_8), salt, o.optInt("iter", 60_000), 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return JSONObject(String(cipher.doFinal(data), Charsets.UTF_8)).optString("m3u")
    }

    /** PBKDF2-HMAC-SHA256 propio: SecretKeyFactory solo lo trae desde Android 8. */
    private fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int, keyLen: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        val hLen = mac.macLength
        val out = ByteArray(keyLen)
        val blocks = (keyLen + hLen - 1) / hLen
        for (i in 1..blocks) {
            mac.update(salt)
            mac.update(byteArrayOf((i ushr 24).toByte(), (i ushr 16).toByte(), (i ushr 8).toByte(), i.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            for (n in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val off = (i - 1) * hLen
            System.arraycopy(t, 0, out, off, minOf(hLen, keyLen - off))
        }
        return out
    }
}
