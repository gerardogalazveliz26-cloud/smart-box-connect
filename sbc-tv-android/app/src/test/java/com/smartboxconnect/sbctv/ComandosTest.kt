package com.smartboxconnect.sbctv

import com.smartboxconnect.sbctv.Comandos.Orden
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComandosTest {

    private fun canal(dicho: String) = (Comandos.interpretar(dicho) as? Orden.Canal)?.numero

    @Test
    fun numerosHablados() {
        assertEquals(13, canal("pon el canal trece"))
        assertEquals(13, canal("13"))
        assertEquals(42, canal("cámbiate al canal cuarenta y dos"))
        assertEquals(120, canal("canal ciento veinte"))
        assertEquals(7, canal("siete"))
        assertEquals(5, canal("pon el 5"))
    }

    @Test
    fun ordenesComunes() {
        assertEquals(Orden.QueVeo, Comandos.interpretar("¿Qué estoy viendo?"))
        assertEquals(Orden.Siguiente, Comandos.interpretar("cámbiale"))
        assertEquals(Orden.Siguiente, Comandos.interpretar("siguiente canal"))
        assertEquals(Orden.Anterior, Comandos.interpretar("el canal anterior"))
        assertEquals(Orden.SubirVolumen, Comandos.interpretar("súbele el volumen"))
        assertEquals(Orden.BajarVolumen, Comandos.interpretar("bájale el volumen"))
        assertEquals(Orden.Favorito, Comandos.interpretar("guárdalo en favoritos"))
        assertEquals(Orden.AbrirFavoritos, Comandos.interpretar("mis favoritos"))
        assertEquals(Orden.Hora, Comandos.interpretar("qué hora es"))
        assertEquals(Orden.Ayuda, Comandos.interpretar("ayuda"))
        assertEquals(Orden.Pausa, Comandos.interpretar("pausa"))
        assertEquals(Orden.Lista, Comandos.interpretar("muéstrame los canales"))
    }

    @Test
    fun loDemasSeBuscaPorNombre() {
        val o = Comandos.interpretar("pon Chilevisión")
        assertTrue(o is Orden.Buscar)
        assertEquals("Chilevisión", (o as Orden.Buscar).texto)
        assertEquals(Orden.NoEntendi, Comandos.interpretar("   "))
    }
}
