package com.smartboxconnect.sbctv

import org.junit.Assert.assertEquals
import org.junit.Test

class ListaTest {

    @Test
    fun leeM3uConAtributos() {
        val txt = """
            #EXTM3U
            #EXTINF:-1 tvg-chno="7" tvg-logo="http://x/logo.png" group-title="Noticias, 24h",Canal Siete
            http://servidor/7.m3u8
            #EXTINF:-1,Sin datos
            #EXTVLCOPT:http-user-agent=MiReproductor/1.0
            #EXTVLCOPT:http-referrer=http://origen/
            http://servidor/a.ts
            #EXTINF:-1 group-title="Deportes" tvg-chno="7",Repetido
            http://servidor/b.m3u8
        """.trimIndent()

        val c = Lista.parsear(txt)
        assertEquals(3, c.size)

        val siete = c.first { it.nombre == "Canal Siete" }
        assertEquals(7, siete.numero)
        assertEquals("Noticias, 24h", siete.categoria)
        assertEquals("http://x/logo.png", siete.logo)

        val sinDatos = c.first { it.nombre == "Sin datos" }
        assertEquals("General", sinDatos.categoria)
        assertEquals("MiReproductor/1.0", sinDatos.userAgent)
        assertEquals("http://origen/", sinDatos.referer)

        // Los números repetidos o faltantes reciben uno libre y la lista queda ordenada.
        assertEquals(listOf(1, 2, 7), c.map { it.numero })
    }

    @Test
    fun urlSinExtinf() {
        val c = Lista.m3u("#EXTM3U\nhttp://a/1.m3u8\nhttp://a/2.m3u8\n")
        assertEquals(listOf("Canal 1", "Canal 2"), c.map { it.nombre })
    }

    @Test
    fun unirListasContinuaLaNumeracion() {
        val a = Lista.m3u("#EXTM3U\n#EXTINF:-1 tvg-chno=\"5\",A\nhttp://a/1\n#EXTINF:-1,B\nhttp://a/2\n")
        val b = Lista.m3u("#EXTM3U\n#EXTINF:-1,C\nhttp://b/1\n")
        val u = Lista.unir(listOf(a, emptyList(), b))
        assertEquals(listOf("B" to 1, "A" to 5, "C" to 6), u.map { it.nombre to it.numero })
    }

    @Test
    fun limpiaMarcasYDetectaYoutube() {
        val c = Lista.m3u(
            "#EXTM3U\n#EXTINF:-1 group-title=\"Argentina\",Encuentro Ⓨ Ⓖ\nhttps://www.youtube.com/user/encuentro/live\n" +
                "#EXTINF:-1,Telefe\nhttps://x.com/telefe.m3u8\n"
        )
        assertEquals(listOf("Encuentro", "Telefe"), c.map { it.nombre })
        assertEquals(listOf(true, false), c.map { it.esYoutube() })
    }

    @Test
    fun claveDeNombre() {
        assertEquals("cinear", Lista.clave("Cine.AR"))
        assertEquals("tectv", Lista.clave("Tec TV"))
        assertEquals("encuentro", Lista.clave("Encuentro Ⓨ Ⓖ"))
        assertEquals("television", Lista.clave("Televisión"))
    }

    @Test
    fun claveDeLogo() {
        assertEquals("canal13", Logos.clave("CL | CANAL 13 HD"))
        assertEquals("telefe", Logos.clave("[AR] Telefe (Backup)"))
        assertEquals("chilevision", Logos.clave("Chilevisión FHD"))
    }

    @Test
    fun ordenAlfabeticoYNumeracion() {
        val c = Lista.ordenar(Lista.m3u("#EXTM3U\n#EXTINF:-1,telefe\nhttp://a/1\n#EXTINF:-1,Ámerica\nhttp://a/2\n#EXTINF:-1,Canal 26\nhttp://a/3\n"))
        assertEquals(listOf("Ámerica" to 1, "Canal 26" to 2, "telefe" to 3), c.map { it.nombre to it.numero })
    }

    @Test
    fun exclusionPorNombreExacto() {
        val excluir = listOf("Canal Caracol", "Canal Uno", "Capital").map { Lista.clave(it) }.toSet()
        val nombres = listOf("Canal Caracol", "CANAL CARACOL", "CARACOL HD 2", "Canal Uno", "Capital", "Canal Capital HD")
        assertEquals(listOf("CARACOL HD 2", "Canal Capital HD"), nombres.filter { Lista.clave(it) !in excluir })
    }

    @Test
    fun extinfSinComa() {
        val c = Lista.m3u("#EXTM3U\n#EXTINF:-1 TYC SPORTS\nhttp://a/1.m3u8\n#EXTINF:-1, CLARO SPORTS\nhttp://a/2.m3u8\n")
        assertEquals(listOf("TYC SPORTS", "CLARO SPORTS"), c.map { it.nombre })
    }

    @Test
    fun categoriasPorPalabrasClave() {
        assertEquals('d', Categorias.codigo("PLUTO TV SPORTS", ""))
        assertEquals('d', Categorias.codigo("TYC SPORTS", ""))
        assertEquals('n', Categorias.codigo("CNN en Español", ""))
        assertEquals('i', Categorias.codigo("Discovery Kids", ""))
        assertEquals('s', Categorias.codigo("Tlnovelas", ""))
        assertEquals('p', Categorias.codigo("HBO 2", ""))
        assertEquals('o', Categorias.codigo("History HD", ""))
        assertEquals('p', Categorias.codigo("Canal 45", "PELICULAS"))
        assertEquals('v', Categorias.codigo("UCV Televisión", "Chile"))
    }

    @Test
    fun detectaStreamDeUnCanal() {
        assertEquals(true, Descargas.esStreamHls("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nseg1.ts\n"))
        assertEquals(true, Descargas.esStreamHls("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow.m3u8\n"))
        assertEquals(false, Descargas.esStreamHls("#EXTM3U\n#EXTINF:-1,Canal\nhttp://a/1.m3u8\n"))
    }

    @Test
    fun excluyePeliculasYSeriesDeXtream() {
        assertEquals(true, Xtream.esVod("http://s:8080/movie/u/p/1.mkv"))
        assertEquals(true, Xtream.esVod("http://s:8080/series/u/p/2.mp4"))
        assertEquals(false, Xtream.esVod("http://s:8080/live/u/p/3.ts"))
    }

    @Test
    fun canalXtreamSuelto() {
        val m3u = "#EXTM3U\n#EXTINF:-1 tvg-logo=\"http://l/1.png\" group-title=\"CL\",Canal Uno\nhttp://s:8080/live/u/p/37.ts\n" +
            "#EXTINF:-1 group-title=\"AR\",Canal Dos\nhttp://s:8080/live/u/p/283775.ts\n"
        val solo = Lista.m3u(Xtream.soloCanal(m3u, "283775", "http://s:8080/u/p/283775"))
        assertEquals(listOf("Canal Dos"), solo.map { it.nombre })
        val falta = Lista.m3u(Xtream.soloCanal(m3u, "999", "http://s:8080/u/p/999"))
        assertEquals(listOf("http://s:8080/u/p/999"), falta.map { it.url })
    }

    @Test
    fun adultosAparte() {
        assertEquals('x', Categorias.codigo("Venus HD", ""))
        assertEquals('x', Categorias.codigo("Canal 1", "ADULTOS +18"))
        assertEquals('x', Categorias.codigo("Canal 2", "XXX"))
        assertEquals('d', Categorias.codigo("ESPN", "DEPORTES"))
        val m3u = "#EXTM3U\n#EXTINF:-1 group-title=\"DEPORTES\",ESPN\nhttp://s/live/u/p/37.ts\n" +
            "#EXTINF:-1 group-title=\"ADULTOS +18\",Canal X\nhttp://s/live/u/p/500.ts\n" +
            "#EXTINF:-1 group-title=\"NOTICIAS\",CNN\nhttp://s/live/u/p/600.ts\n"
        val c = Lista.m3u(Xtream.soloCanal(m3u, "37", "http://s/u/p/37", conAdultos = true))
        assertEquals(listOf("ESPN", "Canal X"), c.map { it.nombre })
    }

    @Test
    fun incluirTvnDeChile() {
        val r = Xtream.Incluir("TVN|chile")
        assertEquals(true, r.coincide("CL | TVN HD", "CANALES"))
        assertEquals(true, r.coincide("TVN 24 Horas", "CHILE"))
        assertEquals(true, r.coincide("TVN", "Chile Nacionales"))
        assertEquals(false, r.coincide("TVN Panamá", "PANAMA"))
        assertEquals(false, r.coincide("TVNOVELAS", "CHILE"))
    }

    @Test
    fun formatosDeDireccionXtream() {
        assertEquals("http://s:8080/u/p/37", Xtream.alternativa("http://s:8080/live/u/p/37.ts"))
        assertEquals("http://s:8080/live/u/p/37.ts", Xtream.alternativa("http://s:8080/u/p/37"))
        assertEquals(null, Xtream.alternativa("http://s:8080/movie/u/p/37.mkv"))
        assertEquals("http://s:8080/u/p/500", Xtream.Cuenta("http://s:8080", "u", "p", "", corto = true).urlCanal("500"))
        assertEquals("http://s:8080/live/u/p/500.ts", Xtream.Cuenta("http://s:8080", "u", "p", "ts").urlCanal("500"))
    }
}
