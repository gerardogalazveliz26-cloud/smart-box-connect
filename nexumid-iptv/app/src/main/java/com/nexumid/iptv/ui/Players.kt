package com.nexumid.iptv.ui

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaChunkExtractor
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.nexumid.iptv.data.Net
import com.nexumid.iptv.data.Prefs
import com.nexumid.iptv.data.Repo

/**
 * Renderizadores con audio FFmpeg incluido. Muchos canales IPTV usan AC-3/E-AC-3 (Dolby), MP2 o DTS,
 * que varios celulares y TV Box no decodifican: sin esto, esos canales se ven pero no se escuchan.
 * Solo se agrega audio: el video sigue usando el decodificador por hardware del equipo.
 */
@OptIn(UnstableApi::class)
private class NexumRenderersFactory(context: Context, private val ffmpegFirst: Boolean) : DefaultRenderersFactory(context) {
    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback,
            audioSink, eventHandler, eventListener, out,
        )
        if (!FfmpegLibrary.isAvailable()) return
        val ffmpeg = FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
        if (ffmpegFirst) out.add(0, ffmpeg) else out.add(ffmpeg)
    }
}

/**
 * 2.4.7: muchos servidores IPTV declaran mal CODECS en la lista .m3u8 (por ejemplo solo «mp4a.40.2»).
 * El extractor TS de HLS confía en ese dato y descarta el video H.264: el canal se escucha pero no se ve.
 * Aquí se ignora CODECS y el extractor detecta las pistas leyendo el propio video.
 */
@OptIn(UnstableApi::class)
private class LenientHlsExtractorFactory(private val inner: HlsExtractorFactory) : HlsExtractorFactory by inner {
    override fun createExtractor(
        uri: Uri,
        format: Format,
        muxedCaptionFormats: List<Format>?,
        timestampAdjuster: TimestampAdjuster,
        responseHeaders: Map<String, List<String>>,
        sniffingExtractorInput: ExtractorInput,
        playerId: PlayerId,
    ): HlsMediaChunkExtractor = inner.createExtractor(
        uri, format.buildUpon().setCodecs(null).build(), muxedCaptionFormats, timestampAdjuster,
        responseHeaders, sniffingExtractorInput, playerId,
    )
}

/** HLS con el extractor tolerante; el resto (TS, MP4, MKV…) sigue igual que antes. */
@OptIn(UnstableApi::class)
private class NexumMediaSourceFactory(
    private val base: DefaultMediaSourceFactory,
    private val hls: HlsMediaSource.Factory,
) : MediaSource.Factory by base {
    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val cfg = mediaItem.localConfiguration
        val isHls = cfg != null &&
            (cfg.mimeType == MimeTypes.APPLICATION_M3U8 || Util.inferContentType(cfg.uri) == C.CONTENT_TYPE_HLS)
        return if (isHls) hls.createMediaSource(mediaItem) else base.createMediaSource(mediaItem)
    }
}

object Players {
    @OptIn(UnstableApi::class)
    fun build(ctx: Context): ExoPlayer {
        val http = OkHttpDataSource.Factory(Net.client).setUserAgent(Prefs.userAgent)
        val dataSource = DefaultDataSource.Factory(ctx, http)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setConstantBitrateSeekingEnabled(true)
        val tsFlags = DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
            DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        // Sin preparación «rápida»: esa vía arma las pistas solo con CODECS y también perdería el video.
        val hls = HlsMediaSource.Factory(dataSource)
            .setExtractorFactory(LenientHlsExtractorFactory(DefaultHlsExtractorFactory(tsFlags, true)))
            .setAllowChunklessPreparation(false)
        val (minBuf, maxBuf) = when (Prefs.bufferMode) {
            1 -> 30_000 to 90_000
            2 -> 60_000 to 180_000
            else -> 15_000 to 50_000
        }
        val load = if (Repo.lowRam) {
            // Poca RAM: el búfer se limita por tamaño (32 MB). Con canales de alta calidad, 50 s de video
            // pueden pasar de 50 MB y Android cierra la app.
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 30_000, 2_500, 5_000)
                .setTargetBufferBytes(32 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        } else DefaultLoadControl.Builder()
            .setBufferDurationsMs(minBuf, maxBuf, 2_000, 4_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val renderers = NexumRenderersFactory(ctx, ffmpegFirst = Prefs.audioMode == 0)
            .setEnableDecoderFallback(true)
        return ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(NexumMediaSourceFactory(DefaultMediaSourceFactory(dataSource, extractors), hls))
            .setLoadControl(load)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply { playWhenReady = true }
    }
}
