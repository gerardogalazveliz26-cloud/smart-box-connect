package com.smartboxconnect.sbctv

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Renderizadores con audio FFmpeg. Muchos canales IPTV transmiten el audio en AC-3/E-AC-3 (Dolby),
 * MP2 o DTS, que varios TV Box y celulares no decodifican: el canal se ve pero no se escucha.
 * FFmpeg va primero y decodifica el audio por software a PCM (también evita el «passthrough» por HDMI,
 * que en algunos TV deja el audio en silencio). El video sigue usando el decodificador del equipo.
 */
@OptIn(UnstableApi::class)
class RenderersConAudio(context: Context) : DefaultRenderersFactory(context) {

    init {
        setEnableDecoderFallback(true)
    }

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
        if (FfmpegLibrary.isAvailable()) out.add(0, FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
    }
}
