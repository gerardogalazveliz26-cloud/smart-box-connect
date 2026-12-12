package com.smartboxconnect.sbctv

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.common.C
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/** Cuenta los bytes que llegan del servidor (para medir su velocidad real). */
@OptIn(UnstableApi::class)
class Medidor : TransferListener {
    val bytes = AtomicLong()
    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (isNetwork) bytes.addAndGet(bytesTransferred.toLong())
    }
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
}

/**
 * Carga «inteligente» para películas y series.
 *
 * Mide cuánto entrega el servidor ([velocidad], bits/s) y cuánto pesa el video ([tasaVideo], bits/s):
 *  - si el servidor es más rápido que el video, empieza casi al instante (2,5 s) como siempre;
 *  - si es más lento o justo, junta antes el colchón necesario para ver ~10 minutos de corrido, en vez
 *    de reproducir 3 segundos y quedar «Cargando» una y otra vez.
 * El resto (cuánto cargar por adelantado, memoria) lo hace DefaultLoadControl, del que hereda.
 */
@OptIn(UnstableApi::class)
class CargaInteligente(
    minBufferMs: Int,
    maxBufferMs: Int,
    backBufferMs: Int,
    /** Bytes que caben en el colchón. */
    private val maxBytes: Long,
    private val inicioUs: Long,
    private val reanudarUs: Long,
    /** Lo máximo que se hace esperar (debe caber en el colchón). */
    private val maxEsperaUs: Long,
) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    minBufferMs, maxBufferMs, (inicioUs / 1000).toInt(), (reanudarUs / 1000).toInt(),
    maxBytes.toInt(), false, backBufferMs, true,
) {

    @Volatile var velocidad = 0L
    @Volatile var tasaVideo = 0L
    /** 0-100: cuánto falta para seguir (para mostrar «Cargando… 45 %»). */
    @Volatile var progreso = 0

    /** Colchón necesario para no cortarse, en microsegundos. */
    fun necesarioUs(rebuffering: Boolean): Long {
        val minimo = if (rebuffering) reanudarUs else inicioUs
        val v = velocidad
        val b = tasaVideo
        if (v <= 0 || b <= 0) return minimo
        val razon = v.toDouble() / b
        if (razon >= 1.2) return minimo
        // Falta (1,2 - razón) de velocidad: se adelanta lo que se gastaría en los próximos 10 minutos.
        val deficitUs = (600_000_000.0 * (1.2 - razon)).toLong()
        // Nunca más de lo que cabe en memoria (si no, no empezaría nunca).
        val cabeUs = (maxBytes * 8.0 / b * 1_000_000 * 0.8).toLong()
        return max(minimo, min(deficitUs, min(maxEsperaUs, cabeUs)))
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val velocidadReproduccion = parameters.playbackSpeed.coerceAtLeast(0.1f)
        val cargadoUs = (parameters.bufferedDurationUs / velocidadReproduccion).toLong()
        val necesario = necesarioUs(parameters.rebuffering)
        progreso = (cargadoUs * 100 / necesario.coerceAtLeast(1)).toInt().coerceIn(0, 100)
        if (cargadoUs >= necesario) return true
        // Si el colchón se llenó y la carga se detuvo, se empieza igual (nunca se queda esperando para siempre).
        return necesario > inicioUs && super.shouldStartPlayback(parameters) &&
            parameters.bufferedDurationUs >= min(necesario, maxEsperaUs) * 9 / 10
    }
}
