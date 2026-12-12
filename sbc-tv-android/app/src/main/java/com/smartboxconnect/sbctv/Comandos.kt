package com.smartboxconnect.sbctv

import java.text.Normalizer

/**
 * Órdenes habladas del Modo Voz: se entiende lenguaje natural en español («pon el canal trece»,
 * «cámbiale», «súbele el volumen», «¿qué estoy viendo?»). Funciona sin internet extra y sin costo:
 * el reconocimiento de voz lo hace el equipo y aquí solo se interpreta el texto.
 */
object Comandos {

    sealed class Orden {
        data class Canal(val numero: Int, val dicho: String) : Orden()
        data class Buscar(val texto: String) : Orden()
        object Siguiente : Orden()
        object Anterior : Orden()
        object QueVeo : Orden()
        object Hora : Orden()
        object Favorito : Orden()
        object AbrirFavoritos : Orden()
        object SubirVolumen : Orden()
        object BajarVolumen : Orden()
        object Silencio : Orden()
        object Pausa : Orden()
        object Seguir : Orden()
        object Lista : Orden()
        object PantallaCompleta : Orden()
        object Ayuda : Orden()
        object NoEntendi : Orden()
    }

    private val MARCAS = Regex("\\p{Mn}+")

    fun normalizar(t: String): String =
        Normalizer.normalize(t, Normalizer.Form.NFD).replace(MARCAS, "").lowercase()
            .replace(Regex("[¿?¡!.,;:]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun r(p: String) = Regex("(^| )($p)( |$)")

    private val AYUDA = r("ayuda|ayudame|que puedo decir|como (se usa|funciona)")
    private val QUE_VEO = r("que estoy viendo|que (canal|programa) es|que canal (estoy|tengo)|que veo|en que canal")
    private val HORA = r("que hora es|la hora|dime la hora")
    private val SUBIR = r("sube(le)? (el )?volumen|subele|sube el sonido|mas (fuerte|volumen|alto)|aumenta(r)? (el )?volumen")
    private val BAJAR = r("baja(le)? (el )?volumen|bajale|baja el sonido|mas (bajo|despacio|suave)|menos volumen|disminu(ye|ir) (el )?volumen")
    private val SILENCIO = r("silencio|silencia(r)?|mute|quita(r)? el sonido|sin sonido")
    private val QUITAR_FAV = r("(quita(r|lo)?|saca(r|lo)?|borra(r|lo)?|elimina(r|lo)?) (de|el) favorito(s)?")
    private val AGREGAR_FAV = r("(agrega(r|lo)?|guarda(r|lo)?|anade|marca(r|lo)?|pon(lo|er)?) (a|en|como|de) favorito(s)?|me gusta( este canal)?|guarda este canal")
    private val FAVORITOS = r("(mis )?favoritos|abre (los )?favoritos")
    private val SIGUIENTE = r("siguiente|proximo|otro canal|cambia(le|r)?( de canal| el canal)?|cambialo|sube (el )?canal|adelante")
    private val ANTERIOR = r("anterior|canal de antes|baja (el )?canal|vuelve al canal|el de antes|atras")
    private val PAUSA = r("pausa|pausar|pausalo|deten(lo|er)?|detente|paralo")
    private val SEGUIR = r("sigue|seguir|continua(r)?|reanuda(r)?|play|reproduce|dale")
    private val LISTA = r("lista( de canales)?|todos los canales|ver (los )?canales|menu|muestra(me)? los canales")
    private val COMPLETA = r("pantalla completa|agranda(r)?|grande")
    /** Palabras de orden que pueden ir antes del número: «cámbiate al canal número trece». */
    private val ANTES_DEL_NUMERO = setOf(
        "pon", "ponme", "poner", "pone", "quiero", "ver", "el", "canal", "numero", "al", "a", "la", "cambia", "cambiale",
        "cambiate", "cambiar", "ir", "anda", "vamos", "vete", "dame", "sintoniza", "sintonizar",
    )

    fun interpretar(dicho: String): Orden {
        val t = normalizar(dicho)
        if (t.isEmpty()) return Orden.NoEntendi
        // Un número solo («trece», «13») o «canal 13» / «pon el 13».
        val palabras = t.split(" ")
        val inicio = palabras.indexOfFirst { it !in ANTES_DEL_NUMERO }
        if (inicio >= 0) {
            numero(palabras.drop(inicio).joinToString(" "))?.let { return Orden.Canal(it, dicho.trim()) }
        }
        return when {
            AYUDA.containsMatchIn(t) -> Orden.Ayuda
            QUE_VEO.containsMatchIn(t) -> Orden.QueVeo
            HORA.containsMatchIn(t) -> Orden.Hora
            SUBIR.containsMatchIn(t) -> Orden.SubirVolumen
            BAJAR.containsMatchIn(t) -> Orden.BajarVolumen
            SILENCIO.containsMatchIn(t) -> Orden.Silencio
            QUITAR_FAV.containsMatchIn(t) || AGREGAR_FAV.containsMatchIn(t) -> Orden.Favorito
            FAVORITOS.containsMatchIn(t) -> Orden.AbrirFavoritos
            COMPLETA.containsMatchIn(t) -> Orden.PantallaCompleta
            LISTA.containsMatchIn(t) -> Orden.Lista
            ANTERIOR.containsMatchIn(t) -> Orden.Anterior
            SIGUIENTE.containsMatchIn(t) -> Orden.Siguiente
            PAUSA.containsMatchIn(t) -> Orden.Pausa
            SEGUIR.containsMatchIn(t) -> Orden.Seguir
            else -> Voz.sinOrden(dicho).takeIf { it.isNotBlank() }?.let { Orden.Buscar(it) } ?: Orden.NoEntendi
        }
    }

    private val UNIDADES = mapOf(
        "cero" to 0, "un" to 1, "uno" to 1, "una" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5,
        "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11, "doce" to 12,
        "trece" to 13, "catorce" to 14, "quince" to 15, "dieciseis" to 16, "diecisiete" to 17, "dieciocho" to 18,
        "diecinueve" to 19, "veinte" to 20, "veintiuno" to 21, "veintiun" to 21, "veintidos" to 22, "veintitres" to 23,
        "veinticuatro" to 24, "veinticinco" to 25, "veintiseis" to 26, "veintisiete" to 27, "veintiocho" to 28,
        "veintinueve" to 29,
    )
    private val DECENAS = mapOf(
        "treinta" to 30, "cuarenta" to 40, "cincuenta" to 50, "sesenta" to 60, "setenta" to 70,
        "ochenta" to 80, "noventa" to 90,
    )
    private val CENTENAS = mapOf(
        "cien" to 100, "ciento" to 100, "doscientos" to 200, "trescientos" to 300, "cuatrocientos" to 400,
        "quinientos" to 500, "seiscientos" to 600, "setecientos" to 700, "ochocientos" to 800, "novecientos" to 900,
    )

    /** «13», «trece», «ciento veinte», «cuarenta y dos» → número (o null si no es un número). */
    fun numero(t: String): Int? {
        val limpio = normalizar(t).removePrefix("el ").removePrefix("numero ").trim()
        if (limpio.isEmpty()) return null
        limpio.replace(" ", "").toIntOrNull()?.let { return it.takeIf { n -> n in 0..9999 } }
        val palabras = limpio.split(" ").filter { it != "y" }
        if (palabras.isEmpty()) return null
        var total = 0
        var digitos = ""
        for (p in palabras) {
            when {
                p in CENTENAS -> total += CENTENAS.getValue(p)
                p in DECENAS -> total += DECENAS.getValue(p)
                p in UNIDADES -> total += UNIDADES.getValue(p)
                p.toIntOrNull() != null -> digitos += p
                else -> return null
            }
        }
        if (digitos.isNotEmpty()) return digitos.toIntOrNull()?.let { total + it }
        return total.takeIf { it > 0 || palabras == listOf("cero") }
    }
}
