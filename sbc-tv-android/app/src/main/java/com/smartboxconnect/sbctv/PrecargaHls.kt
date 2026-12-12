package com.smartboxconnect.sbctv

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Collections
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.min

/**
 * Precarga en paralelo de los trozos de los canales en vivo (HLS).
 *
 * El reproductor pide los trozos de a uno. Si el servidor limita la velocidad de cada conexión, un trozo de
 * 6 s puede tardar más de 6 s en llegar y el canal se pega aunque haya colchón. Aquí, cada vez que llega la
 * lista del canal (.m3u8), los trozos que vienen se bajan ya, varios a la vez por conexiones distintas, y se
 * guardan en memoria: cuando el reproductor los pide, se entregan al instante.
 *
 *  - Máximo [hilos] descargas a la vez y [maxBytes] en memoria (se descartan los más viejos).
 *  - Si un servidor rechaza las conexiones extra (límite de la cuenta), con ese servidor se deja de precargar.
 *  - Todo lo demás (listas, canales .ts directos, claves) pasa igual que siempre.
 */
@OptIn(UnstableApi::class)
class PrecargaHls private constructor(
    private val base: DataSource.Factory,
    private val compartido: Compartido,
) : DataSource {

    /** Memoria y descargas compartidas por todas las fuentes del reproductor. */
    class Compartido(val hilos: Int, val maxBytes: Long) {
        val pool: ExecutorService = Executors.newFixedThreadPool(hilos)
        private val guardados = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {}
        private var bytes = 0L
        val enCurso: MutableMap<String, Future<ByteArray?>> = Collections.synchronizedMap(HashMap())
        val sinPrecarga: MutableSet<String> = Collections.synchronizedSet(HashSet())

        @Synchronized fun tomar(k: String): ByteArray? = guardados.remove(k)?.also { bytes -= it.size }
        @Synchronized fun tiene(k: String) = guardados.containsKey(k)
        @Synchronized fun guardar(k: String, datos: ByteArray) {
            guardados.remove(k)?.let { bytes -= it.size }
            guardados[k] = datos
            bytes += datos.size
            val it = guardados.entries.iterator()
            while (bytes > maxBytes && it.hasNext()) { val e = it.next(); bytes -= e.value.size; it.remove() }
        }
        @Synchronized fun vaciar() { guardados.clear(); bytes = 0; enCurso.values.forEach { it.cancel(true) }; enCurso.clear() }
    }

    class Factory(private val base: DataSource.Factory, val compartido: Compartido) : DataSource.Factory {
        override fun createDataSource(): DataSource = PrecargaHls(base, compartido)
    }

    companion object {
        private val LIMITE = setOf(401, 403, 406, 429, 451, 456, 458, 503, 509)
        /** Trozos a precargar desde el final de la lista (los más nuevos). */
        private const val TROZOS = 5
        private const val MAX_TROZO = 12L * 1024 * 1024
        private const val MAX_LISTA = 2 * 1024 * 1024
        /** Bytes recibidos de la red por el reproductor de canales (medidor de prueba). */
        val recibidos = java.util.concurrent.atomic.AtomicLong()
    }

    private val oyentes = ArrayList<TransferListener>()
    private var arriba: DataSource? = null
    private var enMemoria: ByteArray? = null
    private var pos = 0
    private var uri: Uri? = null
    private var spec: DataSpec? = null
    private var copiaLista: ByteArrayOutputStream? = null

    override fun addTransferListener(transferListener: TransferListener) { oyentes += transferListener }

    private fun nuevo(): DataSource = base.createDataSource().also { s -> oyentes.forEach { s.addTransferListener(it) } }

    private fun esLista(u: Uri) = u.path.orEmpty().contains(".m3u8", true) || u.toString().contains("m3u8", true)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        uri = dataSpec.uri
        val clave = dataSpec.uri.toString()
        val entero = dataSpec.position == 0L && dataSpec.length == C.LENGTH_UNSET.toLong()
        if (entero && !esLista(dataSpec.uri)) {
            // ¿Ya está en memoria o bajándose? Se entrega desde ahí.
            val listo = compartido.tomar(clave) ?: compartido.enCurso[clave]?.let { f -> esperar(f); compartido.tomar(clave) }
            if (listo != null) { enMemoria = listo; pos = 0; return listo.size.toLong() }
        }
        val s = nuevo()
        arriba = s
        val largo = s.open(dataSpec)
        copiaLista = if (esLista(dataSpec.uri) && dataSpec.position == 0L) ByteArrayOutputStream() else null
        return largo
    }

    /** Espera (hasta 20 s) a que termine de bajarse un trozo que ya se estaba precargando. */
    private fun esperar(f: Future<ByteArray?>) {
        try {
            f.get(20, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        } catch (e: ExecutionException) {
        } catch (e: TimeoutException) {
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        enMemoria?.let { b ->
            if (pos >= b.size) return C.RESULT_END_OF_INPUT
            val n = min(length, b.size - pos)
            System.arraycopy(b, pos, buffer, offset, n)
            pos += n
            return n
        }
        val n = arriba?.read(buffer, offset, length) ?: return C.RESULT_END_OF_INPUT
        if (n > 0) recibidos.addAndGet(n.toLong())
        copiaLista?.let { c -> if (n > 0 && c.size() < MAX_LISTA) c.write(buffer, offset, n) }
        return n
    }

    override fun getUri(): Uri? = arriba?.uri ?: uri

    override fun getResponseHeaders(): Map<String, List<String>> = arriba?.responseHeaders ?: emptyMap()

    override fun close() {
        val lista = copiaLista
        copiaLista = null
        val base = arriba?.uri ?: uri
        arriba?.let { runCatching { it.close() } }
        arriba = null
        enMemoria = null
        if (lista != null && base != null) runCatching { precargar(base, lista.toString("UTF-8")) }
    }

    /** Lee la lista del canal y manda a bajar en paralelo los trozos más nuevos que aún no están. */
    private fun precargar(lista: Uri, texto: String) {
        val host = lista.host.orEmpty()
        if (host in compartido.sinPrecarga) return
        // Lista maestra (elige calidades) o trozos por rangos: no se precarga.
        if ("#EXT-X-STREAM-INF" in texto || "#EXT-X-BYTERANGE" in texto || "#EXT-X-MAP" in texto) return
        val trozos = texto.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
        if (trozos.isEmpty()) return
        val plantilla = spec ?: return
        for (t in trozos.takeLast(TROZOS)) {
            val u = runCatching { Uri.parse(java.net.URI(lista.toString()).resolve(t).toString()) }.getOrNull() ?: continue
            val k = u.toString()
            if (compartido.tiene(k) || compartido.enCurso.containsKey(k)) continue
            compartido.enCurso[k] = compartido.pool.submit<ByteArray?> {
                try {
                    bajar(plantilla, u)?.also { compartido.guardar(k, it) }
                } finally {
                    compartido.enCurso.remove(k)
                }
            }
        }
    }

    private fun bajar(plantilla: DataSpec, u: Uri): ByteArray? {
        val s = nuevo()
        try {
            s.open(plantilla.buildUpon().setUri(u).setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build())
            val out = ByteArrayOutputStream(1 shl 20)
            val buf = ByteArray(64 * 1024)
            while (true) {
                if (Thread.currentThread().isInterrupted) return null
                val n = s.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buf, 0, n)
                recibidos.addAndGet(n.toLong())
                if (out.size() > MAX_TROZO) return null
            }
            return out.toByteArray()
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            // El servidor no acepta más conexiones: con él, sin precarga.
            if (e.responseCode in LIMITE) compartido.sinPrecarga += u.host.orEmpty()
            return null
        } catch (e: IOException) {
            return null
        } finally {
            runCatching { s.close() }
        }
    }
}
