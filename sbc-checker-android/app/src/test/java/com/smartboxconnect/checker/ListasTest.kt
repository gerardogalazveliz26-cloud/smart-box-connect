package com.smartboxconnect.checker

import org.junit.Assert.assertEquals
import org.junit.Test

class ListasTest {

    @Test
    fun leeM3uSinPeliculasNiSeries() {
        val c = Listas.m3u(
            "#EXTM3U\n#EXTINF:-1 tvg-logo=\"l\" group-title=\"CHILE\",TVN HD\nhttp://s/live/u/p/1.ts\n" +
                "#EXTINF:-1 group-title=\"VOD\",Pelicula\nhttp://s/movie/u/p/2.mkv\n" +
                "#EXTINF:-1 TYC SPORTS\nhttp://s/live/u/p/3.ts\n"
        )
        assertEquals(listOf("TVN HD", "TYC SPORTS"), c.map { it.nombre })
        assertEquals(listOf("CHILE", "Sin grupo"), c.map { it.grupo })
    }

    @Test
    fun exportaConLineaOriginal() {
        val c = Listas.m3u("#EXTM3U\n#EXTINF:-1 tvg-logo=\"l\" group-title=\"CHILE\",TVN HD\nhttp://s/1.ts\n")
        assertEquals("#EXTM3U\n#EXTINF:-1 tvg-logo=\"l\" group-title=\"CHILE\",TVN HD\nhttp://s/1.ts\n", Listas.exportar(c))
    }

    @Test
    fun cuentasXtream() {
        val corta = Xtream.cuenta("http://1.2.3.4:8080/user/pass/283775")!!
        assertEquals("http://1.2.3.4:8080/user/pass/9", corta.urlCanal("9"))
        val api = Xtream.cuenta("http://1.2.3.4:8080/get.php?username=user&password=pass&type=m3u_plus")!!
        assertEquals("http://1.2.3.4:8080/live/user/pass/9.ts", api.urlCanal("9"))
        assertEquals(null, Xtream.cuenta("https://ejemplo.com/lista.m3u"))
    }
}
