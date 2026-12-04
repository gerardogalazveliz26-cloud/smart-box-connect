package com.smartboxconnect.sbctv

import android.content.Context
import org.json.JSONObject
import java.text.Normalizer

/**
 * Categorías reales de los canales (Deportes, Noticias, Infantil…), sin importar de qué lista vienen.
 *
 * Para cada canal se usa, en orden:
 *  1. assets/categorias.json: nombre de canal → categoría, generado desde la base pública de iptv-org
 *     (herramientas/generar_logos.py);
 *  2. palabras clave en el nombre («sports», «noticias», «kids», «cine»…);
 *  3. palabras clave en el grupo de su lista (group-title: «DEPORTES», «PELICULAS»…);
 *  4. si nada coincide: «Variados».
 */
object Categorias {

    /** Categoría protegida con clave: no se muestra en «Todos los canales» ni en el buscador. */
    const val ADULTOS = "Adultos"

    private val ADULTO = Regex("\\b(adult\\w*|xxx|porn\\w*|erotic\\w*|erotik\\w*|playboy|venus|brazzers|hustler|penthouse|dorcel|redlight|sextreme|sexy|sex|hot ?xxx|18 ?plus)\\b")

    /** Canal para adultos según su nombre o el grupo de su lista («ADULTOS», «XXX», «+18»…). */
    fun esAdulto(nombre: String, grupo: String): Boolean =
        ADULTO.containsMatchIn(normal(nombre)) || ADULTO.containsMatchIn(normal(grupo)) ||
            grupo.contains("+18") || grupo.contains("18+")

    class Cat(val codigo: Char, val nombre: String, val icono: Int, val color1: Int, val color2: Int)

    val eventos = Cat('f', "Eventos deportivos", R.drawable.ic_cat_deportes, 0xFF109FCB.toInt(), 0xFF135B96.toInt())

    /** En el orden en que se muestran. */
    val todas = listOf(
        Cat('d', "Deportes", R.drawable.ic_cat_deportes, 0xFF22C55E.toInt(), 0xFF15803D.toInt()),
        Cat('n', "Noticias", R.drawable.ic_cat_noticias, 0xFFEF4444.toInt(), 0xFF991B1B.toInt()),
        Cat('g', "TV abierta", R.drawable.ic_cat_abierta, 0xFF2FA8FF.toInt(), 0xFF1565D8.toInt()),
        Cat('p', "Películas", R.drawable.ic_cat_peliculas, 0xFF8B5CF6.toInt(), 0xFF5B21B6.toInt()),
        Cat('s', "Series y novelas", R.drawable.ic_cat_series, 0xFFEC4899.toInt(), 0xFF9D174D.toInt()),
        Cat('i', "Infantil", R.drawable.ic_cat_infantil, 0xFFF59E0B.toInt(), 0xFFEA580C.toInt()),
        Cat('o', "Documentales", R.drawable.ic_cat_documentales, 0xFF84CC16.toInt(), 0xFF3F6212.toInt()),
        Cat('m', "Música", R.drawable.ic_cat_musica, 0xFF06B6D4.toInt(), 0xFF0E7490.toInt()),
        Cat('t', "Entretenimiento", R.drawable.ic_cat_entretenimiento, 0xFFF97316.toInt(), 0xFFC2410C.toInt()),
        Cat('e', "Estilo de vida", R.drawable.ic_cat_estilo, 0xFF14B8A6.toInt(), 0xFF0F766E.toInt()),
        Cat('r', "Religión", R.drawable.ic_cat_religion, 0xFFA78BFA.toInt(), 0xFF6D28D9.toInt()),
        Cat('v', "Variados", R.drawable.ic_cat_variados, 0xFF64748B.toInt(), 0xFF334155.toInt()),
        Cat('x', ADULTOS, R.drawable.ic_candado, 0xFFE11D48.toInt(), 0xFF881337.toInt()),
    )
    private val porCodigo = todas.associateBy { it.codigo }
    private val porNombre = todas.associateBy { it.nombre }

    fun de(nombre: String): Cat? = porNombre[nombre]

    @Volatile private var indice: Map<String, Char> = emptyMap()

    @Synchronized
    fun cargarIndice(ctx: Context) {
        if (indice.isNotEmpty()) return
        indice = runCatching {
            val o = JSONObject(ctx.assets.open("categorias.json").bufferedReader().use { it.readText() })
            val m = HashMap<String, Char>(o.length() * 4 / 3 + 1)
            o.keys().forEach { k -> o.getString(k).firstOrNull()?.let { m[k] = it } }
            m
        }.getOrDefault(emptyMap())
    }

    /** Palabras clave (sobre el nombre en minúsculas, sin tildes y con espacios en vez de signos). */
    private val reglas: List<Pair<Char, Regex>> = listOf(
        'i' to "kids|infantil\\w*|ninos|cartoon\\w*|disney junior|disney channel|disney|nick\\w*|junior|baby|toon\\w*|boomerang|pakapaka|dreamworks|zoomoo|discovery kids|pequen\\w*",
        'd' to "sport\\w*|deport\\w*|futbol|soccer|espn|tyc|gol|goltv|win sports?|dazn|bein|f1|formula 1|nba|nfl|mlb|nhl|liga|golf|tenis|tennis|ufc|wwe|boxeo|calcio|olympic\\w*|racing|motorsport|fanatiz|tudn|directv sports|claro sports|fox sports|tnt sports|vix deportes|cdf|estadio",
        'n' to "noticia\\w*|news|cnn|24 horas|24h|ntn24|informativo|telenoticias|c5n|tn|a24|euronews|dw|france 24|rt|canal 26|cronica|telesur|infobae|meganoticias|chv noticias|t13|cooperativa",
        'r' to "religi\\w*|enlace|ewtn|catolic\\w*|cristian\\w*|iglesia|maria|tbn|dios|gospel|adventist\\w*|esperanza|evangeli\\w*|biblia|jesus",
        'm' to "music\\w*|musica\\w*|mtv|hits?|radio|vh1|htv|telehit|kpop|concert\\w*|rock|reggaeton|cumbia|salsa|tropical|karaoke|clubbing",
        's' to "novela\\w*|telenovela\\w*|tlnovelas|serie\\w*|warner|sony|axn|universal|fx|lifetime|studio\\w*|drama",
        'p' to "cine\\w*|cinema\\w*|movie\\w*|film\\w*|pelicula\\w*|hbo|cinemax|tnt|amc|paramount|golden|space|multipremier|star channel|tcm|de pelicula|cine latino",
        'o' to "discovery|history|h2|nat geo|natgeo|national geographic|animal\\w*|documental\\w*|natura\\w*|ciencia|science|investigation|smithsonian|curiosity|planeta|historia|a e",
        'e' to "gourmet|food|cocina|chef|home|hgtv|travel|viaje\\w*|tlc|moda|fashion|agro|campo|auto\\w*|motor|garden|fit\\w*|salud|shop\\w*|compras|turismo|lifestyle",
        't' to "comedy|comedia|entreten\\w*|e entertainment|telemundo|univision|las estrellas|reality|show|humor|game\\w*|pluto|xumo|variedad\\w*",
    ).map { (c, p) -> c to Regex("\\b($p)\\b") }

    private val NO_ALFANUM = Regex("[^a-z0-9]+")

    private fun normal(t: String): String =
        " " + NO_ALFANUM.replace(
            Normalizer.normalize(Lista.limpiarNombre(t).lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), ""), " "
        ).trim() + " "

    /** Categoría del canal. [grupo] es el group-title de su lista (puede venir vacío). */
    fun codigo(nombre: String, grupo: String): Char {
        if (esAdulto(nombre, grupo)) return 'x'
        indice[Logos.clave(nombre)]?.let { return it }
        val n = normal(nombre)
        reglas.firstOrNull { it.second.containsMatchIn(n) }?.let { return it.first }
        if (grupo.isNotBlank()) {
            val g = normal(grupo)
            reglas.firstOrNull { it.second.containsMatchIn(g) }?.let { return it.first }
        }
        return 'v'
    }

    /** Reemplaza el grupo de la lista por la categoría real. */
    fun asignar(lista: List<Canal>): List<Canal> = lista.map { c ->
        val nombre = porCodigo[codigo(c.nombre, c.categoria)]?.nombre ?: "Variados"
        if (c.categoria == nombre) c else c.copy(categoria = nombre)
    }
}
