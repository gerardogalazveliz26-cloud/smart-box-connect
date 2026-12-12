package com.smartboxconnect.sbctv

import org.junit.Assert.assertEquals
import org.junit.Test

class VozTest {

    @Test
    fun quitaLasOrdenesDeLaBusquedaHablada() {
        assertEquals("13", Voz.sinOrden("pon el canal 13"))
        assertEquals("Chilevisión", Voz.sinOrden("busca Chilevisión"))
        assertEquals("TVN", Voz.sinOrden("quiero ver TVN"))
        assertEquals("Mega", Voz.sinOrden("  Mega "))
        // «Canal 13» es el nombre de un canal: con una sola palabra no se borra nada de más.
        assertEquals("13", Voz.sinOrden("canal 13"))
    }

    @Test
    fun noLeeSimbolos() {
        assertEquals("Favoritos", Voz.paraDecir("★ Favoritos"))
        assertEquals("Noticias, Chile", Voz.paraDecir("Noticias · Chile"))
    }
}
