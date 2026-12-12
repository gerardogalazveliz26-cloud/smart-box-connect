package com.smartboxconnect.sbctv

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Collections
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.min

/**
 * Descarga de películas y capítulos por VARIAS conexiones a la vez.
 *
 * Muchos servidores IPTV limitan la velocidad de cada conexión (por ejemplo a 1 Mbps) aunque el video
 * pese 8 Mbps: con una sola conexión se pega siempre. Aquí el archivo se pide en trozos (Range) por
 * [hilos] conexiones en paralelo y se entrega en orden al reproductor:
 *  - el primer trozo llega en flujo (empieza tan rápido como antes);
 *  - los siguientes se bajan en paralelo, con un máximo de [hilos] trozos en memoria;
 *  - si el servidor no acepta trozos o rechaza conexiones extra (límite de conexiones de la cuenta),
 *    se vuelve a UNA conexión en el mismo punto y ese servidor queda en una sola conexión.
 */
@OptIn(UnstableApi::class)
class DescargaParalela private constructor(
    private val crear: () -> DataSource,
    private val hilos: Int,
    private val trozo: Int,
) : DataSource {

    class Factory(private val base: DataSource.Factory, private val hilos: Int, private val trozo: Int) : DataSource.Factory {
        override fun createDataSource(): DataSource = DescargaParalela({ base.createDataSource() }, hilos, trozo)
    }

    companion object {
        /** Servidores que no aceptan trozos o varias conexiones: con ellos se usa una sola. */
        private val soloUna: MutableSet<String> = Collections.synchronizedSet(HashSet())
        /** Respuestas típicas de «demasiadas conexiones» o «no permitido». */
        private val LIMITE = setOf(401, 403, 406, 429, 451, 456, 458, 503, 509)
        /** Conexiones en uso por la última descarga (para el medidor de prueba). */
        @Volatile var conexiones = 0
        /** Por qué quedó en una sola conexión (para el medidor de prueba). */
        @Volatile var motivo = ""
    }

    private val oyentes = ArrayList<TransferListener>()
    private var spec: DataSpec? = null
    private var uriOriginal: Uri? = null
    private var uriTrozos: Uri? = null
    private var host = ""

    // Modo de una sola conexión.
    private var simple: DataSource? = null

    // Modo en paralelo.
    private var primero: DataSource? = null
    private var largoPrimero = 0L
    private var leidoPrimero = 0L
    private var pool: ExecutorService? = null
    private val trozos = HashMap<Int, Future<ByteArray>>()
    private var pedidoHasta = 0
    private var inicio = 0L
    private var fin = 0L
    private var actual = 0
    private var buf: ByteArray? = null
    private var bufPos = 0

    override fun addTransferListener(transferListener: TransferListener) {
        oyentes += transferListener
    }

    private fun nuevo(): DataSource = crear().also { s -> oyentes.forEach { s.addTransferListener(it) } }

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        uriOriginal = dataSpec.uri
        host = dataSpec.uri.host.orEmpty()
        inicio = dataSpec.position
        val esHttp = dataSpec.uri.scheme?.startsWith("http", ignoreCase = true) == true
        if (!esHttp || hilos <= 1) { motivo = "no http"; return abrirSimple(dataSpec) }
        if (host in soloUna) { motivo = "servidor recordado"; return abrirSimple(dataSpec) }

        // Primer trozo: confirma que el servidor acepta trozos (206 + Content-Range) y da el tamaño total.
        val p = nuevo()
        val largo = try {
            p.open(dataSpec.buildUpon().setLength(if (dataSpec.length == C.LENGTH_UNSET.toLong()) trozo.toLong() else min(trozo.toLong(), dataSpec.length)).build())
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            runCatching { p.close() }
            if (e.responseCode == 416) throw e
            motivo = "HTTP ${e.responseCode} al pedir trozo"
            return abrirSimple(dataSpec)
        } catch (e: IOException) {
            runCatching { p.close() }
            throw e
        }
        val h = p.responseHeaders
        val rango = (h["content-range"] ?: h["Content-Range"])?.firstOrNull()
        val total = rango?.substringAfter('/', "")?.trim()?.toLongOrNull()
        if (total == null || largo <= 0) {
            // No acepta trozos: una sola conexión desde ya.
            runCatching { p.close() }
            soloUna += host
            motivo = if (rango == null) "sin Content-Range" else "tamaño desconocido"
            return abrirSimple(dataSpec)
        }
        fin = if (dataSpec.length != C.LENGTH_UNSET.toLong()) min(total, inicio + dataSpec.length) else total
        primero = p
        largoPrimero = largo
        leidoPrimero = 0
        uriTrozos = p.uri ?: dataSpec.uri
        actual = 0
        buf = null
        pedidoHasta = 0
        pool = Executors.newFixedThreadPool(hilos)
        conexiones = hilos
        completarVentana()
        return fin - inicio
    }

    private fun inicioDe(i: Int) = inicio + i.toLong() * trozo

    /** Mantiene pedidos los trozos actual+1 … actual+hilos. */
    private fun completarVentana() {
        val p = pool ?: return
        while (pedidoHasta < actual + hilos) {
            val i = pedidoHasta + 1
            val desde = inicioDe(i)
            if (desde >= fin) return
            val largo = min(trozo.toLong(), fin - desde).toInt()
            val base = spec!!
            trozos[i] = p.submit<ByteArray> { bajar(base, desde, largo) }
            pedidoHasta = i
        }
    }

    private fun bajar(base: DataSpec, desde: Long, largo: Int): ByteArray {
        var ultimo: IOException? = null
        for (intento in 0 until 3) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val u = if (intento == 0) uriTrozos ?: base.uri else uriOriginal ?: base.uri
            val s = nuevo()
            try {
                s.open(base.buildUpon().setUri(u).setPosition(desde).setLength(largo.toLong()).build())
                val out = ByteArray(largo)
                var n = 0
                while (n < largo) {
                    val r = s.read(out, n, largo - n)
                    if (r == C.RESULT_END_OF_INPUT) break
                    n += r
                }
                if (n < largo) throw EOFException("Trozo incompleto")
                return out
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if (e.responseCode in LIMITE) throw e
                ultimo = e
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                ultimo = e
            } finally {
                runCatching { s.close() }
            }
            try { Thread.sleep(400L * (intento + 1)) } catch (e: InterruptedException) { throw InterruptedIOException() }
        }
        throw ultimo ?: IOException("No se pudo bajar el trozo")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        simple?.let { return it.read(buffer, offset, length) }

        // Trozo 0: en flujo por la primera conexión.
        primero?.let { p ->
            if (leidoPrimero < largoPrimero) {
                val r = try {
                    p.read(buffer, offset, min(length.toLong(), largoPrimero - leidoPrimero).toInt())
                } catch (e: InterruptedIOException) {
                    throw e
                } catch (e: IOException) {
                    return pasarASimple(inicio + leidoPrimero, buffer, offset, length)
                }
                if (r != C.RESULT_END_OF_INPUT) { leidoPrimero += r; return r }
                if (leidoPrimero < largoPrimero) return pasarASimple(inicio + leidoPrimero, buffer, offset, length)
            }
            runCatching { p.close() }
            primero = null
            actual = 1
            completarVentana()
        }

        while (true) {
            if (inicioDe(actual) >= fin) return C.RESULT_END_OF_INPUT
            val b = buf ?: run {
                val f = trozos.remove(actual) ?: run { completarVentana(); trozos.remove(actual) }
                    ?: return pasarASimple(inicioDe(actual), buffer, offset, length)
                val datos = try {
                    f.get()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                } catch (e: ExecutionException) {
                    // Este servidor no aguanta varias conexiones: una sola desde aquí y en adelante.
                    soloUna += host
                    val c = e.cause
                    motivo = "trozo falló: " + (if (c is HttpDataSource.InvalidResponseCodeException) "HTTP ${c.responseCode}" else (c?.message ?: c?.javaClass?.simpleName).orEmpty().take(60))
                    return pasarASimple(inicioDe(actual), buffer, offset, length)
                }
                buf = datos
                bufPos = 0
                datos
            }
            if (bufPos < b.size) {
                val n = min(length, b.size - bufPos)
                System.arraycopy(b, bufPos, buffer, offset, n)
                bufPos += n
                return n
            }
            buf = null
            actual++
            completarVentana()
        }
    }

    private fun abrirSimple(dataSpec: DataSpec): Long {
        conexiones = 1
        val s = nuevo()
        simple = s
        return s.open(dataSpec)
    }

    private fun pasarASimple(desde: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        cerrarParalelo()
        conexiones = 1
        val s = nuevo()
        simple = s
        s.open(spec!!.buildUpon().setPosition(desde).setLength(fin - desde).build())
        return s.read(buffer, offset, length)
    }

    private fun cerrarParalelo() {
        trozos.values.forEach { it.cancel(true) }
        trozos.clear()
        pool?.shutdownNow()
        pool = null
        primero?.let { runCatching { it.close() } }
        primero = null
        buf = null
    }

    override fun getUri(): Uri? = simple?.uri ?: primero?.uri ?: uriOriginal

    override fun getResponseHeaders(): Map<String, List<String>> =
        (simple ?: primero)?.responseHeaders ?: emptyMap()

    override fun close() {
        cerrarParalelo()
        simple?.let { runCatching { it.close() } }
        simple = null
    }
}
