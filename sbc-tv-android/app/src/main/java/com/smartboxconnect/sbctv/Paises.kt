package com.smartboxconnect.sbctv

import android.content.Context
import java.text.Normalizer

/**
 * País de cada canal, para mostrar a Boxi con la bandera de lo que se está viendo.
 *
 * Se busca, en orden:
 *  1. prefijo en el nombre («CL: TVN», «AR | Telefe», «[MX] Azteca 7»);
 *  2. el país escrito en el nombre («ESPN Chile», «Canal 7 (Argentina)»);
 *  3. el grupo de su lista (group-title: «Chile», «AR | DEPORTES», «México»…);
 *  4. assets/paises.json: nombre de canal → país, desde la base pública de iptv-org
 *     (herramientas/generar_paises.py). Las marcas internacionales (HBO, ESPN…) no tienen país.
 */
object Paises {

    class Pais(val codigo: String, val nombre: String, val bandera: Int)

    private val todos = listOf(
        Pais("CL", "Chile", R.drawable.bandera_cl),
        Pais("AR", "Argentina", R.drawable.bandera_ar),
        Pais("MX", "México", R.drawable.bandera_mx),
        Pais("PE", "Perú", R.drawable.bandera_pe),
        Pais("CO", "Colombia", R.drawable.bandera_co),
        Pais("EC", "Ecuador", R.drawable.bandera_ec),
        Pais("VE", "Venezuela", R.drawable.bandera_ve),
        Pais("UY", "Uruguay", R.drawable.bandera_uy),
        Pais("PY", "Paraguay", R.drawable.bandera_py),
        Pais("BO", "Bolivia", R.drawable.bandera_bo),
        Pais("BR", "Brasil", R.drawable.bandera_br),
        Pais("CR", "Costa Rica", R.drawable.bandera_cr),
        Pais("DO", "Rep. Dominicana", R.drawable.bandera_do),
        Pais("GT", "Guatemala", R.drawable.bandera_gt),
        Pais("HN", "Honduras", R.drawable.bandera_hn),
        Pais("SV", "El Salvador", R.drawable.bandera_sv),
        Pais("NI", "Nicaragua", R.drawable.bandera_ni),
        Pais("PA", "Panamá", R.drawable.bandera_pa),
        Pais("PR", "Puerto Rico", R.drawable.bandera_pr),
        Pais("CU", "Cuba", R.drawable.bandera_cu),
        Pais("ES", "España", R.drawable.bandera_es),
        Pais("US", "Estados Unidos", R.drawable.bandera_us),
        Pais("PT", "Portugal", R.drawable.bandera_pt),
        Pais("CA", "Canadá", R.drawable.bandera_ca),
        Pais("GB", "Reino Unido", R.drawable.bandera_gb),
        Pais("IT", "Italia", R.drawable.bandera_it),
        Pais("FR", "Francia", R.drawable.bandera_fr),
        Pais("DE", "Alemania", R.drawable.bandera_de),
    )
    private val porCodigo = todos.associateBy { it.codigo }

    /** Siglas que usan las listas como prefijo («CL:», «ARG |», «USA -»). */
    private val SIGLAS = mapOf(
        "cl" to "CL", "chi" to "CL", "chl" to "CL", "ar" to "AR", "arg" to "AR", "mx" to "MX", "mex" to "MX",
        "pe" to "PE", "per" to "PE", "co" to "CO", "col" to "CO", "ec" to "EC", "ecu" to "EC", "ve" to "VE",
        "ven" to "VE", "uy" to "UY", "uru" to "UY", "py" to "PY", "par" to "PY", "bo" to "BO", "bol" to "BO",
        "br" to "BR", "bra" to "BR", "cr" to "CR", "do" to "DO", "rd" to "DO", "gt" to "GT", "gua" to "GT",
        "hn" to "HN", "hon" to "HN", "sv" to "SV", "ni" to "NI", "nic" to "NI", "pa" to "PA", "pan" to "PA",
        "pr" to "PR", "cu" to "CU", "cub" to "CU", "es" to "ES", "esp" to "ES", "spa" to "ES", "us" to "US",
        "usa" to "US", "pt" to "PT", "por" to "PT", "ca" to "CA", "can" to "CA", "uk" to "GB", "gb" to "GB",
        "it" to "IT", "ita" to "IT", "fr" to "FR", "fra" to "FR", "de" to "DE", "ger" to "DE", "deu" to "DE",
    )

    /** Nombres de país escritos en el nombre o grupo (sin tildes, en minúsculas). */
    private val NOMBRES: List<Pair<Regex, String>> = listOf(
        "chile|chilena?|chilenos?" to "CL", "argentina|argentinos?" to "AR", "mexico|mexicanos?|mexicana" to "MX",
        "peru|peruanos?" to "PE", "colombia|colombianos?" to "CO", "ecuador" to "EC", "venezuela" to "VE",
        "uruguay" to "UY", "paraguay" to "PY", "bolivia" to "BO", "brasil|brazil" to "BR", "costa rica" to "CR",
        "dominicana|republica dominicana" to "DO", "guatemala" to "GT", "honduras" to "HN", "el salvador" to "SV",
        "nicaragua" to "NI", "panama" to "PA", "puerto rico" to "PR", "cuba" to "CU", "espana|spain" to "ES",
        "estados unidos|united states|eeuu" to "US", "portugal" to "PT", "canada" to "CA",
        "reino unido|united kingdom" to "GB", "italia|italy" to "IT", "francia|france" to "FR",
        "alemania|germany|deutschland" to "DE",
    ).map { (p, c) -> Regex("\\b($p)\\b") to c }

    private val PREFIJO = Regex("^\\s*[\\[(|]?\\s*([a-z]{2,3})\\s*[\\])|]?\\s*[:|•\\-–]")
    private val NO_ALFANUM = Regex("[^a-z0-9]+")

    @Volatile private var indice: Map<String, String> = emptyMap()

    @Volatile private var cargado = false

    /** Se lee en flujo (JsonReader) para no duplicar el archivo en memoria. Si falla, solo no hay banderas. */
    @Synchronized
    fun cargarIndice(ctx: Context) {
        if (cargado) return
        cargado = true
        try {
            val m = HashMap<String, String>(16_000)
            android.util.JsonReader(ctx.assets.open("paises.json").bufferedReader()).use { r ->
                r.beginObject()
                while (r.hasNext()) m[r.nextName()] = r.nextString().intern()
                r.endObject()
            }
            indice = m
        } catch (_: Throwable) {
            indice = emptyMap()
        }
    }

    private fun sinTildes(t: String) =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun porPrefijo(t: String): String? =
        PREFIJO.find(sinTildes(Lista.limpiarNombre(t)))?.groupValues?.get(1)?.let { SIGLAS[it] }

    private fun porNombre(t: String): String? {
        val n = " " + NO_ALFANUM.replace(sinTildes(t), " ").trim() + " "
        return NOMBRES.firstOrNull { it.first.containsMatchIn(n) }?.second
    }

    /** País del canal, o null si no se sabe (o es una marca internacional). */
    fun de(c: Canal): Pais? {
        val grupo = c.grupo.ifBlank { c.categoria }
        val codigo = porPrefijo(c.nombre)
            ?: porNombre(c.nombre)
            ?: porPrefijo(grupo)
            ?: porNombre(grupo)
            ?: indice[Logos.clave(c.nombre)]
        return codigo?.let { porCodigo[it] }
    }
}
