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

    var actual: Int
        get() = sp.getInt("actual", 0)
        set(v) = sp.edit().putInt("actual", v).apply()

    val fuenteActual: Fuente?
        get() = fuentes.let { it.getOrNull(actual) ?: it.firstOrNull() }

    var ultimoCanal: Int
        get() = sp.getInt("canal", -1)
        set(v) = sp.edit().putInt("canal", v).apply()

    var ultimaCategoria: String?
        get() = sp.getString("categoria", null)
        set(v) = sp.edit().putString("categoria", v).apply()

    /** URL de la lista precargada (la que viene de la configuración). */
    var precargada: String?
        get() = sp.getString("precargada", null)
        set(v) = sp.edit().putString("precargada", v).apply()

    /** URL de la lista precargada que el usuario borró: no se vuelve a agregar. */
    var precargadaBorrada: String?
        get() = sp.getString("precargada_borrada", null)
        set(v) = sp.edit().putString("precargada_borrada", v).apply()

    /** Favoritos de cada lista: se guardan las URL de los canales. */
    fun favoritos(lista: String): Set<String> =
        sp.getStringSet("fav_${lista.hashCode()}", emptySet())?.toSet() ?: emptySet()

    fun guardarFavoritos(lista: String, urls: Set<String>) {
        sp.edit().putStringSet("fav_${lista.hashCode()}", HashSet(urls)).apply()
    }
}
