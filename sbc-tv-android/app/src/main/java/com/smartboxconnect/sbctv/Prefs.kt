package com.smartboxconnect.sbctv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Fuente(val nombre: String, val url: String)

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("sbctv", Context.MODE_PRIVATE)

    var fuentes: List<Fuente>
        get() {
            val arr = runCatching { JSONArray(sp.getString("fuentes", "[]")) }.getOrElse { JSONArray() }
            return (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { Fuente(it.optString("nombre"), it.optString("url")) }
            }.filter { it.url.isNotBlank() }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(JSONObject().put("nombre", it.nombre).put("url", it.url)) }
            sp.edit().putString("fuentes", arr.toString()).apply()
        }

    /** Índice de la versión 1.x (se migra a [seleccion]). */
    var actualAntiguo: Int
        get() = sp.getInt("actual", -1)
        set(v) = sp.edit().putInt("actual", v).apply()

    /** Dónde se usa la app: "tv" (TV / TV Box) o "celular" (celular / tablet). null = aún no se elige. */
    var modo: String?
        get() = sp.getString("modo", null)
        set(v) = sp.edit().putString("modo", v).apply()

    /** Actualizaciones: versión que el usuario dejó «para más tarde», hasta cuándo, y última revisión. */
    var actualizacionPospuesta: Int
        get() = sp.getInt("act_pospuesta", 0)
        set(v) = sp.edit().putInt("act_pospuesta", v).apply()
    var pospuestaHasta: Long
        get() = sp.getLong("act_hasta", 0L)
        set(v) = sp.edit().putLong("act_hasta", v).apply()
    var ultimaRevisionActualizacion: Long
        get() = sp.getLong("act_revision", 0L)
        set(v) = sp.edit().putLong("act_revision", v).apply()

    /** "principal" o la URL de una lista del usuario. */
    var seleccion: String?
        get() = sp.getString("seleccion", null)
        set(v) = sp.edit().putString("seleccion", v).apply()

    /** Última copia de updates/sbc-tv-config.json (por si no hay internet al abrir). */
    var configRemota: String?
        get() = sp.getString("config_remota", null)
        set(v) = sp.edit().putString("config_remota", v).apply()

    /** Última copia de updates/sbc-tv-listas.json (listas del panel, cifradas). */
    var panelRemoto: String?
        get() = sp.getString("panel_remoto", null)
        set(v) = sp.edit().putString("panel_remoto", v).apply()

    /** Canales que necesitan el decodificador de video de software. */
    var videoSoftware: Set<String>
        get() = sp.getStringSet("video_software", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("video_software", HashSet(v)).apply()

    /** Servidores Xtream que no entregan HLS: con ellos los canales se piden en .ts directamente. */
    var sinHls: Set<String>
        get() = sp.getStringSet("sin_hls", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("sin_hls", HashSet(v)).apply()

    /** Canales que se ven dibujando el video en TextureView (equipos donde la pantalla normal queda negra). */
    var videoTextura: Set<String>
        get() = sp.getStringSet("video_textura", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("video_textura", HashSet(v)).apply()

    /** Resultado de la auditoría de señal: URL → (da señal, cuándo se probó). */
    var senal: Map<String, Pair<Boolean, Long>>
        get() = runCatching {
            val o = JSONObject(sp.getString("senal", "{}") ?: "{}")
            o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { (it.getInt(0) == 1) to it.getLong(1) } }
        }.getOrDefault(emptyMap())
        set(v) {
            val o = JSONObject()
            v.forEach { (k, p) -> o.put(k, JSONArray().put(if (p.first) 1 else 0).put(p.second)) }
            sp.edit().putString("senal", o.toString()).apply()
        }

    var ultimoCanal: Int
        get() = sp.getInt("canal", -1)
        set(v) = sp.edit().putInt("canal", v).apply()

    var ultimaCategoria: String?
        get() = sp.getString("categoria", null)
        set(v) = sp.edit().putString("categoria", v).apply()

    /** Lista precargada de la versión 1.2, que se guardaba como lista del usuario (se migra). */
    var precargadaAntigua: String?
        get() = sp.getString("precargada", null)
        set(v) = sp.edit().putString("precargada", v).apply()

    /** Favoritos de la versión 1.1 (URL por lista). Se migran a [favoritos]. */
    fun favoritosAntiguos(lista: String): Set<String> =
        sp.getStringSet("fav_${lista.hashCode()}", emptySet())?.toSet() ?: emptySet()

    fun borrarFavoritosAntiguos(lista: String) {
        sp.edit().remove("fav_${lista.hashCode()}").apply()
    }

    /** Favoritos de todas las listas, con los datos completos del canal para poder verlos sin cargar su lista. */
    var favoritos: List<Canal>
        get() {
            val arr = runCatching { JSONArray(sp.getString("favoritos", "[]")) }.getOrElse { JSONArray() }
            return (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let {
                    Canal(
                        numero = it.optInt("numero"),
                        nombre = it.optString("nombre"),
                        categoria = it.optString("categoria"),
                        logo = it.optString("logo"),
                        url = it.optString("url"),
                        userAgent = it.optString("userAgent"),
                        referer = it.optString("referer"),
                        grupo = it.optString("grupo"),
                    )
                }
            }.filter { it.url.isNotBlank() }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach {
                arr.put(
                    JSONObject().put("numero", it.numero).put("nombre", it.nombre).put("categoria", it.categoria)
                        .put("logo", it.logo).put("url", it.url).put("userAgent", it.userAgent).put("referer", it.referer)
                        .put("grupo", it.grupo)
                )
            }
            sp.edit().putString("favoritos", arr.toString()).apply()
        }
}
