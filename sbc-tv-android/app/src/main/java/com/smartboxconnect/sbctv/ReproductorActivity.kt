package com.smartboxconnect.sbctv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Reproductor de películas y capítulos: controles para adelantar y retroceder, retoma donde quedó
 * («Seguir viendo») y pasa solo al siguiente capítulo.
 */
@OptIn(UnstableApi::class)
class ReproductorActivity : AppCompatActivity() {

    companion object {
        private const val UA = "SBCTV/1.0 (Linux; Android) ExoPlayer"

        /** [cola]: este video y los que siguen (capítulos), como pares nombre → dirección. */
        fun abrir(ctx: Context, tituloId: String, titulo: String, cola: List<Pair<String, String>>, ua: String = "", referer: String = "", enVivo: Boolean = false) {
            ctx.startActivity(
                Intent(ctx, ReproductorActivity::class.java)
                    .putExtra("id", tituloId).putExtra("titulo", titulo)
                    .putStringArrayListExtra("nombres", ArrayList(cola.map { it.first }))
                    .putStringArrayListExtra("urls", ArrayList(cola.map { it.second }))
                    .putExtra("enVivo", enVivo).putExtra("ua", ua).putExtra("referer", referer)
            )
        }
    }

    private val enVivo by lazy { intent.getBooleanExtra("enVivo", false) }
    private lateinit var player: ExoPlayer
    private lateinit var vista: PlayerView
    private lateinit var progreso: Progreso
    private lateinit var tvEstado: TextView
    private lateinit var btnSiguiente: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var tituloId = ""
    private var titulo = ""
    private var nombres: List<String> = emptyList()
    private var urls: List<String> = emptyList()
    private var actual = 0
    private lateinit var transmision: Transmision

    private val guardarCada = object : Runnable {
        override fun run() {
            guardar()
            handler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_reproductor)
        progreso = Progreso(this)
        tituloId = intent.getStringExtra("id").orEmpty()
        titulo = intent.getStringExtra("titulo").orEmpty()
        nombres = intent.getStringArrayListExtra("nombres").orEmpty()
        urls = intent.getStringArrayListExtra("urls").orEmpty()
        if (urls.isEmpty()) { finish(); return }

        vista = findViewById(R.id.vodVideo)
        tvEstado = findViewById(R.id.vodEstado)
        btnSiguiente = findViewById(R.id.vodSiguiente)
        val arriba = findViewById<View>(R.id.vodArriba)
        vista.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> arriba.visibility = v })
        btnSiguiente.setOnClickListener { siguiente() }
        val userAgent = intent.getStringExtra("ua").orEmpty().ifBlank { UA }
        val referer = intent.getStringExtra("referer").orEmpty()
        transmision = Transmision(
            this, findViewById(R.id.vodBotonCast),
            actual = {
                urls.getOrNull(actual)?.let { url ->
                    val nombre = listOf(titulo, nombres.getOrNull(actual).orEmpty())
                        .filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    Transmision.Medio(nombre, url, "", enVivo, if (enVivo) 0L else player.currentPosition,
                        userAgent = userAgent, referer = referer)
                }
            },
            alConectar = {
                guardar(); player.pause()
                tvEstado.text = getString(R.string.cast_en_tv); tvEstado.visibility = View.VISIBLE
            },
            alDesconectar = { tvEstado.visibility = View.GONE },
        )
        findViewById<View>(R.id.vodTransmitir).apply {
            // En TV no hace falta transmitir.
            visibility = if (Equipo.pareceTv(this@ReproductorActivity)) View.GONE else View.VISIBLE
            setOnClickListener { transmision.elegir() }
        }

        val gamaBaja = Equipo.gamaBaja(this)
        val cliente = OkHttpClient.Builder()
            .apply { if (enVivo) dns(DnsDeportes.google) }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        val http = OkHttpDataSource.Factory(cliente).setUserAgent(userAgent)
        if (referer.isNotBlank()) http.setDefaultRequestProperties(mapOf("Referer" to referer))
        val carga = if (gamaBaja) DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 30_000, 2_000, 4_000)
            .setTargetBufferBytes(32 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build()
        else DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 60_000, 2_500, 5_000).build()
        val selector = DefaultTrackSelector(this).apply {
            if (gamaBaja) setParameters(buildUponParameters().setMaxVideoSize(1280, 720))
            // Audio y subtítulos en español cuando el video los trae.
            setParameters(buildUponParameters().setPreferredAudioLanguage("es").setPreferredTextLanguage("es"))
        }
        player = ExoPlayer.Builder(this, RenderersConAudio(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setLoadControl(carga)
            .setTrackSelector(selector)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        vista.player = player
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) tvEstado.visibility = View.GONE
                if (state == Player.STATE_ENDED) {
                    guardar(terminado = true)
                    if (actual + 1 < urls.size) siguiente() else finish()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                tvEstado.text = getString(R.string.vod_error)
                tvEstado.visibility = View.VISIBLE
                vista.showController()
            }
        })
        pantallaCompleta()
        reproducir(0)
    }

    private fun reproducir(i: Int) {
        actual = i
        findViewById<TextView>(R.id.vodTitulo).text = titulo
        findViewById<TextView>(R.id.vodSubtitulo).text = nombres.getOrNull(i).orEmpty().takeIf { it != titulo }.orEmpty()
        btnSiguiente.visibility = if (i + 1 < urls.size) View.VISIBLE else View.GONE
        tvEstado.visibility = View.GONE
        player.setMediaItem(MediaItem.Builder().setUri(urls[i]).apply {
            if (enVivo) setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
        }.build())
        // Retoma donde quedó (si no estaba casi al principio).
        val pos = if (enVivo) 0L else progreso.posicion(urls[i])
        if (pos > 15_000) {
            player.seekTo(pos)
            Toast.makeText(this, getString(R.string.vod_continuando, tiempo(pos)), Toast.LENGTH_SHORT).show()
        }
        player.prepare()
        player.play()
        handler.removeCallbacks(guardarCada)
        if (!enVivo) handler.postDelayed(guardarCada, 10_000)
    }

    private fun siguiente() {
        guardar(terminado = true)
        if (actual + 1 < urls.size) reproducir(actual + 1)
    }

    private fun guardar(terminado: Boolean = false) {
        if (enVivo) return
        val url = urls.getOrNull(actual) ?: return
        val dur = player.duration.takeIf { it > 0 } ?: 0
        val pos = if (terminado) dur else player.currentPosition
        if (dur <= 0 && !terminado) return
        progreso.guardar(tituloId, url, nombres.getOrNull(actual).orEmpty(), pos, dur)
    }

    private fun tiempo(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format("%d:%02d", s / 60, s % 60)
    }

    private fun pantallaCompleta() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Control remoto: cualquier tecla muestra los controles; izquierda/derecha adelantan o retroceden.
        if (event.action == KeyEvent.ACTION_DOWN && !vista.isControllerFullyVisible) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { player.seekBack(); vista.showController(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { player.seekForward(); vista.showController(); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    vista.showController(); return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        if (::player.isInitialized && !(::transmision.isInitialized && transmision.transmitiendo)) player.play()
    }

    override fun onResume() {
        super.onResume()
        if (::transmision.isInitialized) transmision.alReanudar()
    }

    override fun onPause() {
        super.onPause()
        if (::transmision.isInitialized) transmision.alPausar()
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) { guardar(); player.pause() }
        handler.removeCallbacks(guardarCada)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
