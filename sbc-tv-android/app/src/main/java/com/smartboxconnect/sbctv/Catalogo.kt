package com.smartboxconnect.sbctv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Películas y series de las listas cargadas (desde el panel o las del usuario).
 *  - Películas: entradas con archivo de video (.mp4, .mkv…) o «/movie/» de Xtream.
 *  - Series: capítulos («Serie S01E02», «/series/» de Xtream) agrupados por nombre, o series de cuentas
 *    Xtream completas, cuyos capítulos se piden al abrirlas.
 * Si las listas no traen nada de esto, el catálogo queda vacío y la app se ve como siempre (solo En vivo).
 */
class Titulo(
    /** Clave estable (para «Mi lista» y «Seguir viendo»). */
    val id: String,
    val esSerie: Boolean,
    val nombre: String,
    val poster: String,
    val categoria: String,
    /** Película: su dirección. Serie de Xtream: «xtserie:…» (capítulos bajo pedido). Serie de M3U: vacía. */
    val url: String,
    val anio: String,
    val rating: String,
    val agregado: Long,
    val userAgent: String,
    val referer: String,
    /** Capítulos ya conocidos (series armadas desde la lista M3U). */
    val capitulos: List<Capitulo> = emptyList(),
)

class Capitulo(
    val temporada: Int,
    val numero: Int,
    val nombre: String,
    val url: String,
    val imagen: String = "",
    val argumento: String = "",
)

class Catalogo(val peliculas: List<Titulo>, val series: List<Titulo>) {

    val vacio get() = peliculas.isEmpty() && series.isEmpty()
    private val porId: Map<String, Titulo> by lazy { (peliculas + series).associateBy { it.id } }
    fun titulo(id: String) = porId[id]

    companion object {
        val VACIO = Catalogo(emptyList(), emptyList())

        /** Nombre de serie y temporada/capítulo de «Serie S01E02 Título» (null si no es un capítulo). */
        fun capituloDe(nombre: String): Triple<String, Int, Int>? {
            val m = EPISODIO.find(nombre) ?: return null
            val g = m.groupValues
            val (t, e) = when {
                g[1].isNotEmpty() -> g[1] to g[2]
                g[3].isNotEmpty() -> g[3] to g[4]
                g[5].isNotEmpty() -> g[5] to g[6]
                else -> g[7] to g[8]
            }
            val serie = nombre.substring(0, m.range.first).trim().trimEnd('-', '|', ':', '.', '(', '[', '–').trim()
            return Triple(serie.ifBlank { nombre }, t.toIntOrNull() ?: 1, e.toIntOrNull() ?: 1)
        }

        /** Arma el catálogo con las entradas que no son canales en vivo (se llama en segundo plano). */
        fun armar(vod: List<Canal>): Catalogo {
            if (vod.isEmpty()) return VACIO
            val peliculas = ArrayList<Titulo>()
            val series = ArrayList<Titulo>()
            val capitulos = LinkedHashMap<String, MutableList<Pair<Canal, Triple<String, Int, Int>>>>()
            for (c in vod) {
                when (c.tipo) {
                    'p' -> peliculas += Titulo(
                        "p:" + c.url.hashCode().toString(36), false, Lista.limpiarNombre(c.nombre), c.logo,
                        c.grupo.ifBlank { "Películas" }, c.url, c.anio, c.rating, c.agregado, c.userAgent, c.referer,
                    )
                    's' -> series += Titulo(
                        "s:" + c.url.hashCode().toString(36), true, Lista.limpiarNombre(c.nombre), c.logo,
                        c.grupo.ifBlank { "Series" }, c.url, c.anio, c.rating, c.agregado, c.userAgent, c.referer,
                    )
                    'e' -> {
                        val info = capituloDe(c.nombre) ?: Triple(c.grupo.ifBlank { c.nombre }, 1, 0)
                        capitulos.getOrPut(Lista.clave(info.first)) { ArrayList() } += c to info
                    }
                }
            }
            for ((clave, lista) in capitulos) {
                val (primero, info) = lista.first()
                val caps = lista.mapIndexed { i, (c, inf) ->
                    Capitulo(inf.second, if (inf.third > 0) inf.third else i + 1,
                        Lista.limpiarNombre(c.nombre), c.url, c.logo)
                }.sortedWith(compareBy({ it.temporada }, { it.numero }))
                series += Titulo(
                    "m:$clave", true, Lista.limpiarNombre(info.first), lista.firstOrNull { it.first.logo.isNotBlank() }?.first?.logo.orEmpty(),
                    primero.grupo.ifBlank { "Series" }, "", primero.anio, primero.rating,
                    lista.maxOf { it.first.agregado }, primero.userAgent, primero.referer, caps,
                )
            }
            return Catalogo(peliculas.distinctBy { it.id }, series.distinctBy { it.id })
        }
    }
}

/** «Mi lista» y «Seguir viendo» (posición de cada película o capítulo), guardados en el equipo. */
class Progreso(ctx: Context) {
    private val sp = ctx.getSharedPreferences("sbctv_catalogo", Context.MODE_PRIVATE)

    var miLista: List<String>
        get() = runCatching { JSONArray(sp.getString("mi_lista", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }
            .getOrDefault(emptyList())
        set(v) = sp.edit().putString("mi_lista", JSONArray(v).toString()).apply()

    fun alternarMiLista(id: String): Boolean {
        val actual = miLista
        val esta = id in actual
        miLista = if (esta) actual - id else listOf(id) + actual
        return !esta
    }

    /** Un video a medio ver: de qué título es, cuál capítulo (si es serie), posición y duración. */
    class Visto(val tituloId: String, val url: String, val nombre: String, val posicion: Long, val duracion: Long, val cuando: Long)

    fun vistos(): List<Visto> = runCatching {
        val a = JSONArray(sp.getString("vistos", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Visto(o.optString("t"), o.optString("u"), o.optString("n"), o.optLong("p"), o.optLong("d"), o.optLong("c"))
        }
    }.getOrDefault(emptyList())

    fun posicion(url: String): Long = vistos().firstOrNull { it.url == url }?.posicion ?: 0

    /** Guarda la posición; si terminó (>95 %), lo saca de «Seguir viendo». Máximo 40 recuerdos. */
    fun guardar(tituloId: String, url: String, nombre: String, posicion: Long, duracion: Long) {
        val resto = vistos().filter { it.url != url && it.tituloId != tituloId }
        val terminado = duracion > 0 && posicion > duracion * 95 / 100
        val lista = if (terminado || posicion < 15_000) resto
        else listOf(Visto(tituloId, url, nombre, posicion, duracion, System.currentTimeMillis())) + resto
        val a = JSONArray()
        lista.take(40).forEach {
            a.put(JSONObject().put("t", it.tituloId).put("u", it.url).put("n", it.nombre).put("p", it.posicion).put("d", it.duracion).put("c", it.cuando))
        }
        sp.edit().putString("vistos", a.toString()).apply()
    }
}
