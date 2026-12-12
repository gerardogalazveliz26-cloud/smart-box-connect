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
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Reproductor de películas y capítulos: controles para adelantar y retroceder, retoma donde quedó
 * («Seguir viendo») y pasa solo al siguiente capítulo.
 */
@OptIn(UnstableApi::class)
class ReproductorActivity : AppCompatActivity() {

    companion object {
        private const val UA = "SBCTV/1.0 (Linux; Android) ExoPlayer"
        private const val ATASCO_MS = 12_000L
        private const val MAX_RECONEXIONES = 6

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
    private lateinit var voz: Voz
    private lateinit var explorador: ExploradorTactil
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

    /** Reconexiones automáticas seguidas (se reinicia cuando vuelve a reproducir bien). */
    private var reconexiones = 0
    /** Desde cuándo está detenido cargando (0 = no está cargando). */
    private var cargandoDesde = 0L

    /** Medición de la velocidad del servidor y del peso del video (para [carga]). */
    private val medidor = Medidor()
    private var carga: CargaInteligente? = null
    private val muestras = ArrayDeque<Pair<Long, Long>>()
    private var ultimoByte = 0L
    private var ultimoByteCuando = 0L
    private var tramoBytes = 0L
    private var tramoPos = 0L

    /** Empieza a medir de nuevo el peso del video (al abrir, adelantar o reconectar). */
    private fun nuevoTramo(pos: Long) {
        tramoBytes = medidor.bytes.get(); tramoPos = pos
        muestras.clear()
    }

    /**
     * Cada segundo: mide la velocidad real del servidor y cuánto pesa el video, actualiza
     * «Cargando… N %» y, si el servidor deja la conexión colgada (no llega ningún dato en [ATASCO_MS]),
     * reconecta en el mismo punto en vez de esperar indefinidamente.
     */
    private val vigilante = object : Runnable {
        override fun run() {
            if (::player.isInitialized) medir()
            handler.postDelayed(this, 1_000)
        }
    }

    /** Solo en versiones de prueba: velocidad del servidor, peso del video, colchón y cortes. */
    private var medidorVisible: TextView? = null
    private var cortes = 0
    private var ultimoSalto = 0L
    private var estabaCargando = false

    private fun mostrarMedidor(cargando: Boolean) {
        if (!BuildConfig.PRUEBA) return
        val tv = medidorVisible ?: TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt()); textSize = 13f
            setBackgroundColor(0xAA000000.toInt()); setPadding(16, 8, 16, 8)
            (vista.parent as android.view.ViewGroup).addView(this, android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM or android.view.Gravity.START).apply { setMargins(24, 0, 0, 120) })
            medidorVisible = this
        }
        // Solo cuenta los cortes de verdad (no la carga tras adelantar o retroceder).
        if (cargando && !estabaCargando && player.currentPosition > 0 && System.currentTimeMillis() - ultimoSalto > 3_000) cortes++
        estabaCargando = cargando
        val mbps = { v: Long -> if (v <= 0) "?" else "%.1f".format(v / 1_000_000.0) }
        val colchon = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0) / 1000
        val necesario = (carga?.necesarioUs(true) ?: 0) / 1_000_000
        tv.text = "Servidor ${mbps(carga?.velocidad ?: 0)} Mbps · Video ${mbps(carga?.tasaVideo ?: 0)} Mbps\n" +
            "Colchón ${colchon}s (pide ${necesario}s) · Cortes $cortes · Conexiones ${DescargaParalela.conexiones}" +
            (if (DescargaParalela.conexiones == 1 && DescargaParalela.motivo.isNotEmpty()) " (${DescargaParalela.motivo})" else "") +
            (player.videoFormat?.let { "\n${it.sampleMimeType?.substringAfter('/')} ${it.width}x${it.height}" } ?: "")
    }

    private var avisoLento = false

    /** Una vez por video: si el servidor entrega mucho menos de lo que pesa el video, se avisa con claridad. */
    private fun avisarSiServidorLento(cargando: Boolean, ahora: Long) {
        val c = carga ?: return
        if (avisoLento || !cargando || cargandoDesde == 0L || ahora - cargandoDesde < 8_000) return
        val v = c.velocidad
        val b = c.tasaVideo
        if (v <= 0 || b <= 0 || v * 10 >= b * 6) return
        avisoLento = true
        Toast.makeText(this, getString(R.string.vod_servidor_lento, v / 1_000_000.0, b / 1_000_000.0), Toast.LENGTH_LONG).show()
    }

    private fun medir() {
        val ahora = System.currentTimeMillis()
        val bytes = medidor.bytes.get()
        if (bytes != ultimoByte) { ultimoByte = bytes; ultimoByteCuando = ahora }
        // Velocidad: solo mientras está descargando (con el colchón lleno no llegan datos y no cuenta).
        if (player.isLoading) {
            muestras.addLast(ahora to bytes)
            while (muestras.size > 2 && ahora - muestras.first().first > 12_000) muestras.removeFirst()
            if (muestras.size >= 3) {
                val (t0, b0) = muestras.first()
                val dt = ahora - t0
                if (dt >= 2_000) carga?.velocidad = (bytes - b0) * 8_000 / dt
            }
        } else muestras.clear()
        // Peso del video: bytes descargados / segundos de video que representan.
        val tramo = player.bufferedPosition - tramoPos
        if (tramo >= 4_000 && bytes > tramoBytes) carga?.tasaVideo = (bytes - tramoBytes) * 8_000 / tramo

        val cargando = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady
        mostrarMedidor(cargando)
        avisarSiServidorLento(cargando, ahora)
        if (cargando) {
            if (cargandoDesde == 0L) cargandoDesde = ahora
            val sinDatos = ahora - max(ultimoByteCuando, cargandoDesde)
            if (sinDatos > ATASCO_MS) { reconectar(); return }
            if (ahora - cargandoDesde > 800 && reconexiones == 0) {
                val p = carga?.progreso ?: 0
                tvEstado.text = if (p in 1..99) getString(R.string.vod_cargando_pct, p) else getString(R.string.vod_cargando)
                tvEstado.visibility = View.VISIBLE
            }
        } else cargandoDesde = 0L
    }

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

        // Modo Voz: dice el título, pausa/reproduciendo, el minuto al adelantar y los errores.
        voz = Voz(this).apply {
            this.vista = window.decorView
            alHablar = { hablando -> if (::player.isInitialized) player.volume = if (hablando) 0.25f else 1f }
            activo = BuildConfig.VOZ && Prefs(this@ReproductorActivity).vozModo != null
            vigilar(window.decorView)
        }
        val vozCelular = BuildConfig.VOZ && Prefs(this).vozModo == VOZ_CELULAR
        explorador = ExploradorTactil(window.decorView, voz) { vozCelular && !voz.lectorActivo() }
        vista = findViewById(R.id.vodVideo)
        // Tocar el video: muestra los controles y dice qué se ve y en qué minuto va.
        explorador.describirEspecial = { v ->
            if (v === vista && !vista.isControllerFullyVisible) { vista.showController(); textoEstado() } else null
        }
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
            .connectTimeout(12, TimeUnit.SECONDS)
            // Si el servidor deja de mandar datos, se corta antes y se reintenta (en vez de quedar pegado 30 s).
            .readTimeout(if (enVivo) 30 else 15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val http = OkHttpDataSource.Factory(cliente).setUserAgent(userAgent).setTransferListener(medidor)
        if (referer.isNotBlank()) http.setDefaultRequestProperties(mapOf("Referer" to referer))
        // Películas y series: colchón grande (los servidores IPTV entregan a tirones) y, tras un corte,
        // se espera a juntar 8 s antes de seguir, para no pegarse cada pocos segundos.
        // Se guardan los últimos segundos vistos: retroceder un poco es instantáneo.
        // En vivo (deportes) se mantiene el colchón corto de antes.
        // Memoria para el colchón: un tercio de la que Android da a la app (con tope), para no quedarse sin memoria.
        val memoria = (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).largeMemoryClass * 1024L * 1024
        val bytesColchon = (memoria / 3).coerceIn(32L * 1024 * 1024, if (gamaBaja) 64L * 1024 * 1024 else 160L * 1024 * 1024)
        val control: androidx.media3.exoplayer.LoadControl = when {
            enVivo && gamaBaja -> DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 30_000, 2_000, 4_000)
                .setTargetBufferBytes(32 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build()
            enVivo -> DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 60_000, 2_500, 5_000).build()
            gamaBaja -> CargaInteligente(
                minBufferMs = 30_000, maxBufferMs = 120_000, backBufferMs = 15_000, maxBytes = bytesColchon,
                inicioUs = 2_000_000, reanudarUs = 6_000_000, maxEsperaUs = 40_000_000,
            ).also { this@ReproductorActivity.carga = it }
            else -> CargaInteligente(
                minBufferMs = 50_000, maxBufferMs = 240_000, backBufferMs = 30_000, maxBytes = bytesColchon,
                inicioUs = 2_000_000, reanudarUs = 6_000_000, maxEsperaUs = 60_000_000,
            ).also { this@ReproductorActivity.carga = it }
        }
        val selector = DefaultTrackSelector(this).apply {
            if (gamaBaja) setParameters(buildUponParameters().setMaxVideoSize(1280, 720))
            // Audio y subtítulos en español cuando el video los trae.
            setParameters(buildUponParameters().setPreferredAudioLanguage("es").setPreferredTextLanguage("es"))
        }
        player = ExoPlayer.Builder(this, RenderersConAudio(this))
            .setMediaSourceFactory(
                // Películas y series: varias conexiones a la vez (muchos servidores limitan cada conexión).
                DefaultMediaSourceFactory(DefaultDataSource.Factory(this,
                    if (enVivo) http else DescargaParalela.Factory(http, hilos = if (gamaBaja) 4 else 6, trozo = 2 * 1024 * 1024)))
                    // Cortes breves de red: se reintenta varias veces antes de dar error.
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(8))
            )
            .setLoadControl(control)
            .setTrackSelector(selector)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            // Mantiene el Wi-Fi despierto mientras se ve (muchos TV Box lo «duermen» y el video se pega).
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // Adelantar/retroceder salta al cuadro clave más cercano: más rápido y sin quedarse cargando.
        if (!enVivo) player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        vista.player = player
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) tvEstado.visibility = View.GONE
                if (state == Player.STATE_ENDED) {
                    guardar(terminado = true)
                    if (actual + 1 < urls.size) siguiente() else finish()
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                // Al adelantar o retroceder se mide de nuevo desde ese punto.
                if (reason == Player.DISCONTINUITY_REASON_SEEK) { nuevoTramo(newPosition.positionMs); ultimoSalto = System.currentTimeMillis() }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    voz.anunciar(getString(if (playWhenReady) R.string.voz_reproduciendo else R.string.voz_pausa))
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) { reconexiones = 0; tvEstado.visibility = View.GONE }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Corte de red o servidor que no responde: se reconecta solo en el mismo punto.
                if (error.errorCode in 2000..2999 && reconexiones < MAX_RECONEXIONES) { reconectar(); return }
                tvEstado.text = getString(R.string.vod_error)
                tvEstado.visibility = View.VISIBLE
                voz.tono(Voz.Tono.ERROR)
                voz.anunciar(getString(R.string.voz_vod_error))
                vista.showController()
            }
        })
        pantallaCompleta()
        reproducir(0)
        handler.postDelayed(vigilante, 1_000)
    }

    /** Vuelve a conectar el mismo video en el punto donde iba. */
    private fun reconectar() {
        if (reconexiones >= MAX_RECONEXIONES) return
        reconexiones++
        cargandoDesde = 0L
        val pos = player.currentPosition
        nuevoTramo(pos)
        tvEstado.text = getString(R.string.vod_reconectando)
        tvEstado.visibility = View.VISIBLE
        if (reconexiones == 1) voz.anunciar(getString(R.string.voz_reconectando))
        handler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            if (!enVivo && pos > 0) player.seekTo(pos)
            player.prepare()
            player.play()
        }, minOf(1_000L * reconexiones, 4_000L))
    }

    private fun reproducir(i: Int) {
        actual = i
        reconexiones = 0
        cargandoDesde = 0L
        avisoLento = false
        nuevoTramo(0)
        findViewById<TextView>(R.id.vodTitulo).text = titulo
        findViewById<TextView>(R.id.vodSubtitulo).text = nombres.getOrNull(i).orEmpty().takeIf { it != titulo }.orEmpty()
        btnSiguiente.visibility = if (i + 1 < urls.size) View.VISIBLE else View.GONE
        voz.anunciar(listOf(titulo, nombres.getOrNull(i).orEmpty()).filter { it.isNotBlank() }.distinct().joinToString(". "))
        tvEstado.visibility = View.GONE
        player.setMediaItem(MediaItem.Builder().setUri(urls[i]).apply {
            if (enVivo) setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
        }.build())
        // Retoma donde quedó (si no estaba casi al principio).
        val pos = if (enVivo) 0L else progreso.posicion(urls[i])
        if (pos > 15_000) {
            player.seekTo(pos)
            voz.avisar(this, getString(R.string.vod_continuando, tiempo(pos)))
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
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { player.seekBack(); vista.showController(); decirPosicion(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { player.seekForward(); vista.showController(); decirPosicion(); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    vista.showController(); return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Modo Voz celular: los toques pasan primero por el lector táctil propio. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (::explorador.isInitialized && explorador.tocar(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    /** «Título. Reproduciendo. Minuto 12 de 95». */
    private fun textoEstado(): String {
        val partes = mutableListOf(listOf(titulo, nombres.getOrNull(actual).orEmpty()).filter { it.isNotBlank() }.distinct().joinToString(". "))
        partes += getString(if (player.playWhenReady) R.string.voz_reproduciendo else R.string.voz_pausa)
        val dur = player.duration
        if (!enVivo && dur > 0) partes += getString(R.string.voz_posicion, (player.currentPosition / 60_000).toInt(), (dur / 60_000).toInt())
        return partes.filter { it.isNotBlank() }.joinToString(". ")
    }

    /** Modo Voz: al adelantar o retroceder se dice «Minuto 12 de 95». */
    private fun decirPosicion() {
        val dur = player.duration
        if (enVivo || dur <= 0) return
        voz.anunciar(getString(R.string.voz_posicion, (player.currentPosition / 60_000).toInt(), (dur / 60_000).toInt()))
    }

    override fun onStart() {
        super.onStart()
        if (::player.isInitialized) { handler.removeCallbacks(vigilante); handler.postDelayed(vigilante, 2_000) }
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
        handler.removeCallbacks(vigilante)
        if (::voz.isInitialized) voz.callar()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::voz.isInitialized) voz.apagar()
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
