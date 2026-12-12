package com.smartboxconnect.sbctv

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnPreDraw
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.text.Normalizer
import java.util.Calendar
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TODAS = "Todos los canales"
        private const val FAVORITOS = "★ Favoritos"
        private const val PRINCIPAL = "principal"
        private const val ADULTOS = Categorias.ADULTOS
        private const val CLAVE_ADULTOS = "1234"
        private const val UA = "SBCTV/1.0 (Linux; Android) ExoPlayer"
        private const val REINTENTO_MS = 5_000L
        private const val CARGA_MAX_MS = 20_000L
        private const val VIGILAR_VIDEO_MS = 6_000L
        private const val REVISAR_PANEL_MS = 15 * 60_000L
        private const val REVISAR_ACTUALIZACION_MS = 3 * 60 * 60_000L
        private const val MODO_TV = "tv"
        private const val MODO_CELULAR = "celular"
    }

    private lateinit var prefs: Prefs
    /** Modo Voz (personas no videntes o con baja visión) y avisos para TalkBack. */
    private lateinit var voz: Voz
    /** Modo Voz elegido: VOZ_TV, VOZ_CELULAR o null (apagado). */
    private var vozModo: String? = null
    /** Lector táctil propio (Modo Voz celular): como TalkBack, pero solo dentro de SBC TV. */
    private lateinit var explorador: ExploradorTactil
    /** Modo Voz: Atrás dos veces para salir (se avisa la primera vez). */
    private var ultimoAtras = 0L
    /** El primer canal al abrir se dice después de la bienvenida (no la interrumpe). */
    private var primerCanal = true
    /** Ya se dijo «sin señal» para este canal (no se repite en cada reintento). */
    private var avisadoSinSenal = false
    private val avisoCargando = Runnable {
        if (::player.isInitialized && player.playbackState == Player.STATE_BUFFERING) voz.anunciar(getString(R.string.voz_cargando))
    }
    /** Buscar hablando (Modo Voz): «Chilevisión», «TVN»… */
    private val buscarHablando = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val dicho = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        // Si se canceló (Atrás) no se hace nada: la persona sigue donde estaba.
        if (r.resultCode == RESULT_OK && !dicho.isNullOrBlank()) ejecutarOrden(dicho)
    }
    private lateinit var player: ExoPlayer
    private lateinit var http: OkHttpDataSource.Factory
    private val clienteRapido = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
    private val cliente = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val handler = Handler(Looper.getMainLooper())

    // Vistas
    private lateinit var barra: View
    private lateinit var cuerpo: LinearLayout
    private lateinit var listaWrap: View
    private lateinit var pantalla: FrameLayout
    private lateinit var video: PlayerView
    private lateinit var lista: RecyclerView
    private lateinit var rvCategorias: RecyclerView
    private lateinit var tvEstado: TextView
    private lateinit var tvVacio: TextView
    private lateinit var info: View
    private lateinit var tvInfoNum: TextView
    private lateinit var tvInfoNombre: TextView
    private lateinit var tvMarcado: TextView
    private lateinit var tvReloj: TextView
    private lateinit var tvFuente: TextView
    private lateinit var etBuscar: EditText
    private lateinit var vacioCaja: View
    private lateinit var btnFavoritos: View
    private lateinit var btnTodos: View
    private lateinit var panelSocial: View
    private lateinit var panelCategorias: View
    private lateinit var panelAyuda: View
    private lateinit var tvTituloLista: TextView
    private lateinit var adTiles: TilesAdapter
    private lateinit var splash: View
    private lateinit var marcaAgua: View
    private lateinit var bienvenida: View
    private lateinit var pbCargando: ProgressBar
    private lateinit var ivInfoLogo: ImageView
    private lateinit var ivInfoBandera: ImageView
    private lateinit var tvInfoCategoria: TextView
    private var gamaBaja = false
    private var splashDesde = 0L

    private lateinit var adCanales: CanalesAdapter
    private lateinit var adCategorias: CategoriasAdapter

    // Estado
    private var canales: List<Canal> = emptyList()
    private var visibles: List<Canal> = emptyList()
    private var categorias: List<String> = listOf(TODAS)
    private var catActual = 0
    private var foco = 0
    private var sonando: Canal? = null
    private var completa = false
    /** Modo TV / TV Box (horizontal, control remoto) o Celular / Tablet (táctil, gira y desliza). */
    private var modoTv = false
    private var eraVertical = false
    private var marcado = ""
    private var busqueda = ""
    private var enfocarTrasBusqueda = false
    private var favoritos: List<Canal> = emptyList()
    private var favUrls: Set<String> = emptySet()
    /** Listas precargadas: se muestran juntas como «lista principal» y el cliente no las ve ni las edita. */
    private var principal: List<Fuente> = emptyList()
    /** Ajustes de la lista principal (updates/sbc-tv-config.json o, sin conexión, los del APK). */
    @Volatile private var excluir: Set<String> = emptySet()
    /** Canales que se suman de las cuentas Xtream por nombre (ej. «TVN|chile»). */
    @Volatile private var incluir: List<String> = emptyList()
    @Volatile private var conCategorias = true

    /** Lo que se está viendo: la lista principal o una lista del usuario. */
    private class Origen(val clave: String, val nombre: String, val fuentes: List<Fuente>)

    private val ocultarInfo = Runnable { info.visibility = View.GONE }
    private val reintentar = Runnable { sonando?.let { estado(getString(R.string.reconectando)); reproducir(it, true) } }
    private val vigilarCarga = Runnable {
        if (player.playbackState == Player.STATE_BUFFERING) {
            reintentar.run()
        }
    }
    private val irAMarcado = Runnable { confirmarMarcado() }
    private val vigilarVideo = Runnable { revisarVideo() }
    /** Ya se mostró al menos un cuadro de video del canal actual. */
    private var primerCuadro = false
    /** Canales que se ven con el decodificador de video de software (se recuerdan entre sesiones). */
    private var videoSoftware: Set<String> = emptySet()
    @Volatile private var usarVideoSoftware = false
    private var actualizandoDesdeCache = false
    /** Canales Xtream que abren con la otra forma de su dirección (se recuerda durante la sesión). */
    private val urlAlternativa = HashMap<String, String>()
    private val probadasAlternativa = HashSet<String>()
    /** Se ingresó la clave del apartado +18 (se vuelve a pedir al salir de él). */
    private var adultosDesbloqueado = false
    private fun esAdulto(c: Canal) = c.categoria == ADULTOS

    /* ---- Canales +18 sin señal: se ocultan solos al fallar (24 h) ---- */
    private val senal = HashMap<String, Pair<Boolean, Long>>()

    /** false si el canal falló hace menos de 24 h; true si funcionó; null si no se sabe. */
    private fun senalVigente(url: String): Boolean? {
        val (ok, cuando) = senal[url] ?: return null
        return if (System.currentTimeMillis() - cuando < 24 * 3_600_000L) ok else null
    }

    /** Canales +18: se muestran todos (su disponibilidad depende del servidor; se avisa al entrar). */
    private fun adultosConSenal() = canales.filter { esAdulto(it) }

    private fun marcarSenal(c: Canal, ok: Boolean) {
        if (!esAdulto(c) || senal[c.url]?.first == ok && senalVigente(c.url) != null) return
        senal[c.url] = ok to System.currentTimeMillis()
        prefs.senal = senal
    }

    private var decodificadorVideo = ""
    private val revisarPanel = object : Runnable {
        override fun run() {
            actualizarPrincipalEnSilencio()
            handler.postDelayed(this, REVISAR_PANEL_MS)
        }
    }
    /** Revisa si hay una versión nueva (al abrir y cada 3 horas). */
    private val revisarActualizacionAuto = Runnable {
        // No interrumpe mientras se elige el modo o se ve un canal en pantalla completa.
        if (prefs.modo == null || completa) programarRevisionActualizacion(60_000)
        else if (alAbrir || trasError || System.currentTimeMillis() - prefs.ultimaRevisionActualizacion >= REVISAR_ACTUALIZACION_MS) {
            alAbrir = false
            trasError = false
            revisarActualizacion(manual = false)
        }
    }
    /** La app se cerró la última vez: se busca actualización de inmediato (puede traer el arreglo). */
    private var trasError = false
    /** Cada vez que se abre (o se vuelve a) la app se busca actualización, sin esperar las 3 horas. */
    private var alAbrir = false
    /** «Más tarde» solo oculta el aviso hasta la próxima vez que se abra la app. */
    private var pospuestaEnSesion = 0
    private var apkPendiente: File? = null
    /** Películas y Series (solo si las listas las traen). */
    private lateinit var pantallaCatalogo: PantallaCatalogo
    /** Chromecast / duplicar pantalla (modo celular). */
    private lateinit var transmision: Transmision
    private var dialogoActualizacion: AlertDialog? = null
    private var dialogoInicial: AlertDialog? = null
    private var iniciado = false
    private val reloj = object : Runnable {
        override fun run() {
            val c = Calendar.getInstance()
            tvReloj.text = String.format("%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
            handler.postDelayed(this, 15_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // La pantalla nunca se apaga ni entra el protector de pantalla mientras la app está abierta.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        voz = Voz(this)
        // SBC TV Voz (app aparte para personas no videntes): siempre con voz; el modo (TV Box o celular) se elige
        // solo según el equipo y se puede cambiar en Listas. SBC TV normal: sin modo voz.
        vozModo = if (BuildConfig.VOZ) {
            prefs.vozModo ?: (if (Equipo.pareceTv(this)) VOZ_TV else VOZ_CELULAR).also { prefs.vozModo = it }
        } else null
        // Sin la pregunta «¿Dónde vas a usar SBC TV?» (no se puede contestar sin ver la pantalla).
        if (BuildConfig.VOZ && prefs.modo == null) prefs.modo = if (vozModo == VOZ_TV) MODO_TV else MODO_CELULAR
        voz.vista = window.decorView
        voz.alHablar = { hablando -> if (::player.isInitialized) player.volume = if (hablando) 0.25f else 1f }
        voz.alFaltarVoz = { mostrarFaltaVoz() }
        voz.activo = vozModo != null
        voz.vigilar(window.decorView)
        // Con TalkBack del sistema encendido, el lector táctil propio se aparta (TalkBack ya maneja los toques).
        explorador = ExploradorTactil(window.decorView, voz) { vozModo == VOZ_CELULAR && !voz.lectorActivo() }
        // SBC TV Voz: al abrir se presenta (app en desarrollo, pedimos ayuda para mejorarla). El primer canal
        // se dice después, sin cortar la bienvenida (el canal suena bajito mientras tanto).
        voz.anunciar(when {
            !voz.activo -> null
            BuildConfig.VOZ -> getString(R.string.voz_bienvenida)
            else -> getString(R.string.voz_inicio)
        })
        videoSoftware = prefs.videoSoftware
        senal.putAll(prefs.senal)
        gamaBaja = Equipo.gamaBaja(this)
        modoTv = prefs.modo?.let { it == MODO_TV } ?: Equipo.pareceTv(this)
        aplicarOrientacion()

        barra = findViewById(R.id.barra)
        cuerpo = findViewById(R.id.cuerpo)
        listaWrap = findViewById(R.id.listaWrap)
        pantalla = findViewById(R.id.pantalla)
        video = findViewById(R.id.video)
        lista = findViewById(R.id.lista)
        rvCategorias = findViewById(R.id.categorias)
        tvEstado = findViewById(R.id.estado)
        tvVacio = findViewById(R.id.vacio)
        info = findViewById(R.id.info)
        tvInfoNum = findViewById(R.id.infoNum)
        tvInfoNombre = findViewById(R.id.infoNombre)
        tvMarcado = findViewById(R.id.marcado)
        tvReloj = findViewById(R.id.reloj)
        tvFuente = findViewById(R.id.fuente)
        etBuscar = findViewById(R.id.etBuscar)
        vacioCaja = findViewById(R.id.vacioCaja)
        btnFavoritos = findViewById(R.id.btnFavoritos)
        btnTodos = findViewById(R.id.btnTodos)
        panelSocial = findViewById(R.id.panelSocial)
        panelCategorias = findViewById(R.id.panelCategorias)
        panelAyuda = findViewById(R.id.panelAyuda)
        tvTituloLista = findViewById(R.id.tituloLista)
        splash = findViewById(R.id.splash)
        marcaAgua = findViewById(R.id.marcaAgua)
        bienvenida = findViewById(R.id.bienvenida)
        pbCargando = findViewById(R.id.cargando)
        ivInfoLogo = findViewById(R.id.infoLogo)
        ivInfoBandera = findViewById(R.id.infoBandera)
        tvInfoCategoria = findViewById(R.id.infoCategoria)
        // Gama baja: sin la imagen de fondo (queda el degradado) para ahorrar memoria.
        if (gamaBaja) findViewById<View>(R.id.fondoImagen).visibility = View.GONE
        prepararSplash()

        adCanales = CanalesAdapter(
            alElegir = { pos -> elegir(pos) },
            alEnfocar = { pos -> foco = pos },
            alMantener = { pos -> visibles.getOrNull(pos)?.let { alternarFavorito(it) } },
            esFavorito = { c -> c.url in favUrls },
            animar = !gamaBaja,
        )
        adCanales.grande = voz.activo
        lista.layoutManager = LinearLayoutManager(this)
        lista.adapter = adCanales
        lista.itemAnimator = null
        lista.setHasFixedSize(true)
        lista.setItemViewCacheSize(if (gamaBaja) 6 else 20)

        // Favoritos no va en la fila de categorías: tiene su propio botón arriba.
        adCategorias = CategoriasAdapter { pos ->
            adCategorias.categorias.getOrNull(pos)?.let { nombre -> cambiarCategoria(categorias.indexOf(nombre)) }
        }
        rvCategorias.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvCategorias.adapter = adCategorias
        rvCategorias.itemAnimator = null

        findViewById<View>(R.id.btnListas).setOnClickListener { dialogoListas() }
        findViewById<View>(R.id.btnFavoritos).setOnClickListener { abrirFavoritos() }
        btnTodos.setOnClickListener { abrirTodos() }
        findViewById<View>(R.id.btnComunidad).setOnClickListener { abrirComunidad() }
        findViewById<View>(R.id.btnAdultos).setOnClickListener { abrirAdultos() }
        findViewById<View>(R.id.btnCategorias).setOnClickListener { abrirCategorias() }
        findViewById<View>(R.id.btnAyuda).setOnClickListener { abrirAyuda() }
        findViewById<View>(R.id.btnCerrarCategorias).setOnClickListener { cerrarCategorias() }
        findViewById<View>(R.id.btnCerrarAyuda).setOnClickListener { cerrarAyuda() }
        adTiles = TilesAdapter { cat ->
            if (cat === Categorias.eventos) {
                startActivity(Intent(this, DeportesActivity::class.java))
                return@TilesAdapter
            }
            cerrarCategorias()
            cambiarCategoria(categorias.indexOf(cat.nombre).coerceAtLeast(0))
            if (visibles.isNotEmpty()) enfocar(0)
        }
        findViewById<RecyclerView>(R.id.gridCategorias).apply {
            adapter = adTiles
            itemAnimator = null
        }
        findViewById<View>(R.id.btnCerrarRedes).setOnClickListener { cerrarComunidad() }
        pantallaCatalogo = PantallaCatalogo(this, cliente, gamaBaja) { eraAdultos ->
            // Al salir del catálogo +18 se vuelve a pedir la clave (salvo que se esté en los canales +18).
            if (eraAdultos && categorias.getOrNull(catActual) != ADULTOS) adultosDesbloqueado = false
        }
        // SBC TV Voz: al entrar a Películas o Series se deja la TV (silencio total, sin avisos del canal)
        // y solo se dice dónde se está; al salir, vuelve el canal que se estaba viendo.
        pantallaCatalogo.alAbrir = { series ->
            ultimaFilaDicha = null
            if (BuildConfig.VOZ) dejarTv()
            voz.anunciar(getString(when {
                vozModo == VOZ_CELULAR && series -> R.string.voz_dentro_series_cel
                vozModo == VOZ_CELULAR -> R.string.voz_dentro_peliculas_cel
                series -> R.string.voz_dentro_series
                else -> R.string.voz_dentro_peliculas
            }))
        }
        pantallaCatalogo.alSalir = {
            if (BuildConfig.VOZ) volverATv()
        }
        pantallaCatalogo.alAbrirFicha = { t ->
            val datos = listOf(t.nombre, t.anio, t.categoria).filter { it.isNotBlank() }.joinToString(", ")
            voz.anunciar(getString(R.string.voz_ficha, datos))
        }
        findViewById<View>(R.id.secPeliculas).setOnClickListener { pantallaCatalogo.abrir(series = false) }
        transmision = Transmision(
            this, findViewById(R.id.botonCast),
            actual = {
                sonando?.let { c ->
                    Transmision.Medio(c.nombre, urlAlternativa[c.url] ?: c.url, c.logo, enVivo = true,
                        userAgent = c.userAgent.ifBlank { UA }, referer = c.referer)
                }
            },
            alConectar = { player.pause(); findViewById<View>(R.id.enTv).visibility = View.VISIBLE },
            alDesconectar = {
                findViewById<View>(R.id.enTv).visibility = View.GONE
                if (sonando != null) { player.prepare(); player.play() }
            },
        )
        findViewById<View>(R.id.btnTransmitir).setOnClickListener { transmision.elegir() }
        findViewById<View>(R.id.secSeries).setOnClickListener { pantallaCatalogo.abrir(series = true) }
        findViewById<View>(R.id.btnBuscar).setOnClickListener {
            if (!modoTv && etBuscar.visibility == View.VISIBLE) cerrarBuscador() else abrirBuscador()
        }
        findViewById<View>(R.id.secEventos).setOnClickListener { startActivity(Intent(this, DeportesActivity::class.java)) }
        etBuscar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                busqueda = s?.toString().orEmpty()
                mostrarCategoria(enfocar = false)
            }
        })
        etBuscar.setOnEditorActionListener { _, accion, _ ->
            if (accion == EditorInfo.IME_ACTION_SEARCH || accion == EditorInfo.IME_ACTION_DONE) {
                ocultarTeclado()
                if (visibles.isNotEmpty()) enfocar(0)
                true
            } else false
        }
        pantalla.setOnClickListener { if (sonando != null) pantallaCompleta(!completa) }
        video.contentDescription = getString(R.string.voz_video)
        prepararGestos()
        explorador.alDeslizarVertical = { paso -> deslizarConVoz(paso) }
        explorador.alDeslizarHorizontal = { paso -> deslizarEnCatalogo(horizontal = true, paso = paso) }
        explorador.alDosDedos = { escucharOrden() }
        explorador.describirEspecial = { v ->
            // Viendo un canal en pantalla completa, tocar el video dice qué se está viendo.
            val c = sonando
            if (completa && c != null && (v === pantalla || v === video)) textoQueSeVe(c) else null
        }

        crearPlayer()

        onBackPressedDispatcher.addCallback(this) {
            when {
                pantallaCatalogo.atras() -> Unit
                panelSocial.visibility == View.VISIBLE -> cerrarComunidad()
                panelCategorias.visibility == View.VISIBLE -> cerrarCategorias()
                panelAyuda.visibility == View.VISIBLE -> cerrarAyuda()
                completa -> pantallaCompleta(false)
                etBuscar.visibility == View.VISIBLE -> cerrarBuscador()
                // Modo Voz: salir por accidente deja a la persona sin saber dónde está; se confirma con otro Atrás.
                voz.activo && System.currentTimeMillis() - ultimoAtras > 3_000 -> {
                    ultimoAtras = System.currentTimeMillis()
                    voz.anunciar(getString(R.string.voz_salir))
                }
                else -> finish()
            }
        }

        eraVertical = esVertical()
        aplicarDisposicion()
        reloj.run()

        favoritos = prefs.favoritos
        favUrls = favoritos.map { it.url }.toSet()

        Errores.pendiente(this)?.let { error ->
            trasError = true
            handler.postDelayed({ mostrarError(error) }, 1_500)
        }

        estado(getString(R.string.cargando_lista))
        lifecycleScope.launch {
            // Lista principal = listas del APK (cifradas) + las de updates/sbc-tv-config.json (se pueden
            // cambiar sin reinstalar). El cliente solo ve «Lista principal», nunca sus nombres ni URL.
            // Apertura rápida: si ya hay una copia del panel, se arma la lista con ella al instante (sin esperar
            // la red) y el panel se revisa enseguida en segundo plano.
            val rapido = prefs.panelRemoto != null
            principal = withContext(Dispatchers.IO) { obtenerPrincipal(red = !rapido) }
            migrarVersionAnterior()
            iniciado = true
            // Primera vez: se pregunta dónde se usará (la lista se carga mientras tanto).
            if (prefs.modo == null) elegirModo(primeraVez = true)
            if (seleccionActual() == null) {
                estado(getString(R.string.sin_lista))
                dialogoAgregar(primeraVez = true)
            } else {
                cargarLista()
            }
            if (rapido) actualizarPrincipalEnSilencio()
        }
    }

    /** Listas del APK + las del panel (cifradas) + las públicas de updates/sbc-tv-config.json. */
    /**
     * Lista principal = SOLO lo que se carga desde el panel (panel/sbc-tv.html). La config remota
     * (updates/sbc-tv-config.json) ya no agrega listas: solo ajusta canales excluidos y categorías.
     */
    private fun obtenerPrincipal(red: Boolean = true): List<Fuente> {
        leerConfig(red)
        val panel = leerPanel(red).distinctBy { it.url }
        if (red) limpiarCopias(panel)
        return panel
    }

    /** Borra las copias guardadas de listas que ya no se usan (las precargadas de antes): libera espacio. */
    private fun limpiarCopias(panel: List<Fuente>) {
        val usadas = (panel + prefs.fuentes).map { archivoCache(it.url).name }.toSet()
        filesDir.listFiles { f -> f.name.startsWith("lista_v3_") && f.name !in usadas }?.forEach { it.delete() }
    }

    /** Cambió algo de la lista principal (listas, canales excluidos o categorías). */
    private fun firmaPrincipal() = principal.joinToString("|") { it.url } + "#" + excluir.sorted() + "#" + conCategorias + "#" + incluir

    /**
     * Lista principal: sin canales de YouTube, sin los canales excluidos y, si así se configuró,
     * todo junto sin categorías.
     */
    private fun depurar(origen: Origen, lista: List<Canal>): List<Canal> {
        if (origen.clave != PRINCIPAL) return lista
        return lista.filter { !it.esYoutube() && Lista.clave(it.nombre) !in excluir }
    }

    /** Lee updates/sbc-tv-listas.json (lo escribe el panel). Si no hay internet, usa la última copia. */
    private fun leerPanel(red: Boolean = true): List<Fuente> {
        val clave = PanelRemoto.clave()
        if (clave.isBlank()) return emptyList()
        val texto = if (!red) null else runCatching {
            val req = Request.Builder().url(BuildConfig.PANEL_URL).header("Cache-Control", "no-cache").build()
            clienteRapido.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull()
        val listas = texto?.let { runCatching { PanelRemoto.descifrar(it, clave) }.getOrNull() }
        if (listas != null) {
            prefs.panelRemoto = texto
            return listas
        }
        return prefs.panelRemoto?.let { runCatching { PanelRemoto.descifrar(it, clave) }.getOrNull() } ?: emptyList()
    }

    /**
     * Revisa el panel en segundo plano. Si cambiaron las listas, recarga la lista principal sin avisar
     * y sin cortar el canal que se está viendo.
     */
    private fun actualizarPrincipalEnSilencio() {
        if (!iniciado) return
        lifecycleScope.launch {
            val firmaAntes = firmaPrincipal()
            val nuevas = withContext(Dispatchers.IO) { obtenerPrincipal() }
            val antes = principal
            principal = nuevas
            if (firmaPrincipal() == firmaAntes) return@launch
            migrarVersionAnterior()
            val viendoPrincipal = seleccionActual()?.clave == PRINCIPAL
            when {
                // Primera lista cargada desde el panel mientras se pedía agregar una a mano.
                dialogoInicial?.isShowing == true && nuevas.isNotEmpty() -> {
                    dialogoInicial?.dismiss()
                    prefs.seleccion = PRINCIPAL
                    cargarLista()
                }
                viendoPrincipal -> cargarLista(silencioso = true)
                // Se quitaron todas las listas del panel y el cliente estaba en la principal.
                antes.isNotEmpty() && nuevas.isEmpty() && prefs.seleccion == PRINCIPAL -> cargarLista()
            }
        }
    }

    /** Ajustes de updates/sbc-tv-config.json: canales excluidos, canales sumados por nombre y categorías. */
    private fun leerConfig(red: Boolean = true) {
        val texto = (if (!red) null else runCatching {
            val req = Request.Builder().url(BuildConfig.CONFIG_URL).header("Cache-Control", "no-cache").build()
            clienteRapido.newCall(req).execute().use { r ->
                if (r.isSuccessful) r.body?.string() else null
            }
        }.getOrNull()?.also { prefs.configRemota = it }) ?: prefs.configRemota
        // Valores del APK por si el archivo no se puede leer.
        excluir = BuildConfig.EXCLUIR.split("|").map { Lista.clave(it) }.filter { it.isNotEmpty() }.toSet()
        incluir = BuildConfig.INCLUIR.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        conCategorias = BuildConfig.CATEGORIAS
        if (texto == null) return
        runCatching {
            val o = org.json.JSONObject(texto)
            o.optJSONArray("excluir")?.let { arr ->
                excluir = (0 until arr.length()).map { Lista.clave(arr.optString(it)) }.filter { it.isNotEmpty() }.toSet()
            }
            if (o.has("categorias")) conCategorias = o.optBoolean("categorias", true)
            o.optJSONArray("incluir")?.let { arr ->
                incluir = (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() }
            }
        }
    }

    /** Versión 1.x: la lista precargada se guardaba como lista del usuario y la selección era un índice. */
    private fun migrarVersionAnterior() {
        // Primero la selección (el índice se refiere a la lista antigua, antes de quitar la precargada).
        if (prefs.seleccion == null && prefs.actualAntiguo >= 0) {
            prefs.seleccion = prefs.fuentes.getOrNull(prefs.actualAntiguo)?.url
            prefs.actualAntiguo = -1
        }
        prefs.precargadaAntigua?.let { vieja ->
            prefs.fuentes = prefs.fuentes.filter { it.url != vieja }
            prefs.precargadaAntigua = null
        }
        val principales = principal.map { it.url }.toSet()
        if (prefs.fuentes.any { it.url in principales }) prefs.fuentes = prefs.fuentes.filter { it.url !in principales }
    }

    private fun seleccionActual(): Origen? {
        val sel = prefs.seleccion
        val delUsuario = prefs.fuentes
        if (sel != null && sel != PRINCIPAL) {
            delUsuario.firstOrNull { it.url == sel }?.let { return Origen(it.url, it.nombre, listOf(it)) }
        }
        if (principal.isNotEmpty()) return Origen(PRINCIPAL, getString(R.string.lista_principal), principal)
        return delUsuario.firstOrNull()?.let { Origen(it.url, it.nombre, listOf(it)) }
    }

    /* ---------------- Reproductor ---------------- */

    private fun crearPlayer() {
        http = OkHttpDataSource.Factory(cliente).setUserAgent(UA)
        val extractores = DefaultExtractorsFactory().setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        )
        // Decodificadores de video: los del equipo primero. Para los canales marcados en «videoSoftware»
        // (se escuchan pero no se ven) el equipo no ofrece ninguno y el video lo decodifica FFmpeg.
        val selectorCodecs = MediaCodecSelector { mime, seguro, tunel ->
            if (MimeTypes.isVideo(mime) && usarVideoSoftware) emptyList()
            else MediaCodecUtil.getDecoderInfos(mime, seguro, tunel)
        }
        val renderers = RenderersConAudio(this).setMediaCodecSelector(selectorCodecs)
        // Gama baja: búfer limitado por tamaño y video hasta 720p, para que no se trabe ni se cierre por memoria.
        val carga = if (gamaBaja) DefaultLoadControl.Builder()
            .setBufferDurationsMs(12_000, 25_000, 1_500, 3_000)
            .setTargetBufferBytes(24 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        else DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 2_000, 4_000)
            .build()
        val selector = DefaultTrackSelector(this).apply {
            // Gama baja: se prefiere hasta 720p, pero si el canal solo trae una calidad mayor se reproduce igual.
            if (gamaBaja) setParameters(buildUponParameters().setMaxVideoSize(1280, 720))
        }
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http), extractores))
            .setLoadControl(carga)
            .setTrackSelector(selector)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.playWhenReady = true
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
            ) { decodificadorVideo = decoderName }
        })
        video.player = player
        video.useController = false
        video.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        video.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> {
                        pbCargando.visibility = View.VISIBLE
                        estado(null)
                        handler.removeCallbacks(vigilarCarga)
                        handler.postDelayed(vigilarCarga, CARGA_MAX_MS)
                        // Modo Voz: si tarda, se dice «Cargando» (así no queda en silencio sin saber qué pasa).
                        handler.removeCallbacks(avisoCargando)
                        handler.postDelayed(avisoCargando, 3_500)
                    }
                    Player.STATE_READY -> {
                        handler.removeCallbacks(avisoCargando)
                        if (avisadoSinSenal) voz.anunciar(getString(R.string.voz_reproduciendo))
                        avisadoSinSenal = false
                        handler.removeCallbacks(vigilarCarga)
                        handler.removeCallbacks(reintentar)
                        if (!primerCuadro) {
                            handler.removeCallbacks(vigilarVideo)
                            handler.postDelayed(vigilarVideo, VIGILAR_VIDEO_MS)
                        }
                        pbCargando.visibility = View.GONE
                        marcaAgua.visibility = View.GONE
                        estado(null)
                    }
                    Player.STATE_ENDED -> programarReintento()
                    else -> Unit
                }
            }

            override fun onRenderedFirstFrame() {
                if (!primerCuadro) voz.tono(Voz.Tono.LISTO)
                primerCuadro = true
                sonando?.let { marcarSenal(it, true) }
                handler.removeCallbacks(vigilarVideo)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                // Canal Xtream que no abre: se prueba la otra forma de su dirección (con o sin «/live/»).
                val c = sonando
                if (c != null && error.errorCode in 2000..2999 && c.url !in probadasAlternativa) {
                    Xtream.alternativa(c.url)?.let { alt ->
                        probadasAlternativa += c.url
                        urlAlternativa[c.url] = alt
                        reproducir(c, esReintento = true)
                        return
                    }
                }
                // El decodificador del equipo falló: se prueba con el de software.
                if (c != null && error.errorCode in 4001..4005 && c.url !in videoSoftware) {
                    activarVideoSoftware(c)
                    return
                }
                pbCargando.visibility = View.GONE
                marcaAgua.visibility = View.VISIBLE
                estado(getString(R.string.sin_senal))
                handler.removeCallbacks(avisoCargando)
                if (!avisadoSinSenal) {
                    avisadoSinSenal = true
                    voz.tono(Voz.Tono.ERROR)
                    voz.anunciar(getString(R.string.voz_sin_senal), interrumpir = false)
                }
                programarReintento()
            }
        })
    }

    /**
     * Se escucha pero no se ve: el canal tiene video y no se mostró ningún cuadro. Primero se reintenta
     * con el decodificador de software; si tampoco, se avisa que el formato no es compatible.
     */
    private fun revisarVideo() {
        val c = sonando ?: return
        if (primerCuadro || !player.isPlaying) return
        val hayVideo = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
        if (!hayVideo) return // radio o canal solo de audio
        if (c.url !in videoSoftware) activarVideoSoftware(c)
        else estado(getString(R.string.video_no_compatible) + "\n" + infoTecnica())
    }

    /** Formato de video del canal y decodificador en uso (tecla INFO, para diagnosticar). */
    private fun infoTecnica(): String {
        val f = player.videoFormat
        val formato = f?.let {
            val codec = (it.codecs ?: it.sampleMimeType ?: "?").substringBefore('.')
            "$codec ${it.width}×${it.height}"
        } ?: player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }?.getTrackFormat(0)?.let {
            "${it.sampleMimeType ?: "?"} ${it.width}×${it.height} (${getString(R.string.sin_decodificador)})"
        } ?: getString(R.string.sin_video)
        val dec = decodificadorVideo.ifBlank { "—" }
        return getString(R.string.info_tecnica, formato, if (usarVideoSoftware) "FFmpeg" else dec)
    }

    private fun activarVideoSoftware(c: Canal) {
        videoSoftware = videoSoftware + c.url
        prefs.videoSoftware = videoSoftware
        reproducir(c, esReintento = true)
    }

    private fun programarReintento() {
        handler.removeCallbacks(reintentar)
        handler.postDelayed(reintentar, REINTENTO_MS)
    }

    /** Los canales de YouTube se abren en la app de YouTube del equipo. */
    private fun abrirYoutube(c: Canal) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            voz.avisar(this, getString(R.string.abriendo_youtube, c.nombre))
        } catch (e: ActivityNotFoundException) {
            voz.avisar(this, getString(R.string.sin_youtube), largo = true)
        }
    }

    private fun reproducir(c: Canal, esReintento: Boolean = false) {
        if (c.esYoutube()) {
            if (!esReintento) abrirYoutube(c)
            return
        }
        bienvenida.visibility = View.GONE
        handler.removeCallbacks(reintentar)
        handler.removeCallbacks(vigilarCarga)
        handler.removeCallbacks(vigilarVideo)
        primerCuadro = false
        decodificadorVideo = ""
        usarVideoSoftware = c.url in videoSoftware
        val anterior = sonando
        sonando = c
        adCanales.sonando = c
        if (!esReintento) {
            mostrarInfo(c)
            prefs.ultimoCanal = c.numero
            avisadoSinSenal = false
            voz.anunciar(getString(R.string.voz_canal, c.numero, c.nombre), interrumpir = !primerCanal)
            primerCanal = false
        }
        estado(null)
        pbCargando.visibility = View.VISIBLE
        if (!esReintento && anterior?.url != c.url) marcaAgua.visibility = View.VISIBLE

        // Cada canal empieza con la pista de audio predeterminada.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
        http.setUserAgent(c.userAgent.ifBlank { UA })
        http.setDefaultRequestProperties(
            if (c.referer.isNotBlank()) mapOf("Referer" to c.referer) else emptyMap()
        )
        val urlReal = urlAlternativa[c.url] ?: c.url
        val item = MediaItem.Builder().setUri(urlReal).apply {
            if (urlReal.contains("m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8)
        }.build()
        if (anterior !== c || esReintento) {
            player.stop()
            player.setMediaItem(item)
        }
        if (::transmision.isInitialized && transmision.transmitiendo) {
            transmision.enviar()
            pbCargando.visibility = View.GONE
            return
        }
        player.prepare()
        player.play()
    }

    /* ---------------- Lista ---------------- */

    // «v2»: las copias de la versión 2.2.1 (cuenta Xtream completa por cada enlace de canal) se descartan.
    private fun archivoCache(url: String) = File(filesDir, "lista_v3_${url.hashCode()}.txt")

    private fun descargar(url: String): String {
        // Listas incluidas en la app (por ejemplo «asset:deportes.m3u»).
        if (url.startsWith("asset:", true)) return assets.open(url.substringAfter(':')).bufferedReader().use { it.readText() }
        // Lista subida al panel como archivo: se descarga cifrada del repositorio y se descifra con la clave del panel.
        if (url.startsWith("archivo:", true)) {
            val id = url.substringAfter(':').filter { it.isLetterOrDigit() }
            val json = Descargas.texto(cliente, BuildConfig.ARCHIVOS_URL + id + ".json", UA)
            return PanelRemoto.descifrarArchivo(json, PanelRemoto.clave())
        }
        // Enlace de UN canal de una cuenta Xtream: se agrega solo ese canal (con su nombre y logo de la cuenta).
        Xtream.idDeCanal(url)?.let { id ->
            val cuenta = Xtream.cuenta(url)
            val m3u = cuenta?.let { c -> runCatching { m3uDeCuenta(c) }.getOrNull() }
                ?: Xtream.cuentaDeCanal(url)?.let { runCatching { Descargas.texto(cliente, it, UA) }.getOrNull() }
                ?: ""
            return Xtream.soloCanal(m3u, id, url.trim(), conAdultos = true, incluir = incluir.map { Xtream.Incluir(it) })
        }
        // Cuenta Xtream completa (get.php): canales en vivo + películas y series (si la cuenta las tiene).
        Xtream.cuenta(url)?.let { c ->
            runCatching {
                val vivo = m3uDeCuenta(c)
                val vod = runCatching { Xtream.m3uVod(cliente, c, UA, if (gamaBaja) 2_500 else 12_000) }.getOrDefault("")
                return vivo + vod
            }
        }
        return Descargas.texto(cliente, url, UA)
    }

    /** Canales en vivo de una cuenta Xtream; se recuerda unos minutos para no pedirla una vez por canal. */
    private val cuentasRecientes = HashMap<String, Pair<Long, String>>()

    @Synchronized
    private fun m3uDeCuenta(c: Xtream.Cuenta): String {
        val clave = c.base + "|" + c.usuario
        cuentasRecientes[clave]?.let { (cuando, texto) ->
            if (System.currentTimeMillis() - cuando < 10 * 60_000L) return texto
        }
        return Xtream.m3uEnVivo(cliente, c, UA).also { cuentasRecientes[clave] = System.currentTimeMillis() to it }
    }

    private fun pareceHtml(t: String): Boolean {
        val inicio = t.trimStart().take(500).lowercase()
        return inicio.startsWith("<!doctype") || inicio.startsWith("<html") || inicio.contains("<head") || inicio.contains("<body")
    }

    /** Descarga una lista; si falla, usa la última copia buena. Devuelve los canales o el motivo del error. */
    /** Entradas de una lista (canales, películas y series), sin las que no son direcciones. */
    private fun parsearLista(t: String): List<Canal> =
        Lista.parsear(t).filter { it.url.contains("://") || it.url.startsWith("xtserie:") }

    /** Última copia guardada de una lista (para mostrar los canales al instante al abrir la app). */
    private fun leerCache(url: String): List<Canal>? =
        runCatching { parsearLista(archivoCache(url).readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun descargarLista(url: String): Pair<List<Canal>?, Int> {
        val cache = archivoCache(url)
        var noEsLista = false
        val descargado = runCatching { descargar(url) }.onFailure { if (it is NoEsLista) noEsLista = true }.getOrNull()
        // Solo se guarda en caché si de verdad es una lista con canales.
        val desdeRed = descargado?.let { t ->
            runCatching { parsearLista(t) }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?.also { runCatching { cache.writeText(t) } }
        }
        if (desdeRed != null) return desdeRed to 0
        val error = when {
            noEsLista -> R.string.error_es_canal
            descargado == null -> R.string.error_lista
            pareceHtml(descargado) -> R.string.error_no_es_lista
            else -> R.string.error_formato
        }
        return leerCache(url) to error
    }

    /**
     * Carga la lista seleccionada. En modo [silencioso] (cambios hechos desde el panel) no muestra
     * mensajes, conserva la categoría y la posición, y no interrumpe el canal que se está viendo.
     */
    private fun cargarLista(silencioso: Boolean = false) {
        val origen = seleccionActual() ?: return dialogoAgregar(primeraVez = true)
        prefs.seleccion = origen.clave
        tvFuente.text = origen.nombre
        if (!silencioso) estado(getString(R.string.cargando_lista))
        lifecycleScope.launch {
            // Apertura rápida: si hay copias guardadas, se muestran al instante y la lista se actualiza
            // en segundo plano (sin «Cargando lista…» cada vez que se abre la app).
            if (!silencioso && !actualizandoDesdeCache) {
                val guardadas = withContext(Dispatchers.IO) {
                    // Índices y copias se leen a la vez (antes uno tras otro).
                    val indices = listOf(
                        async { Logos.cargarIndice(this@MainActivity) },
                        async { Categorias.cargarIndice(this@MainActivity) },
                        async { Paises.cargarIndice(this@MainActivity) },
                    )
                    val copias = origen.fuentes.map { f -> async { leerCache(f.url) } }.awaitAll()
                    indices.awaitAll()
                    copias
                }
                // Con que haya copia de UNA lista ya se muestran los canales; las que falten llegan solas
                // con la actualización en segundo plano (antes se esperaba la red si faltaba cualquiera).
                if (guardadas.any { it != null }) {
                    // Clasificar y ordenar miles de canales va fuera del hilo de la pantalla (gama baja: evita «no responde»).
                    val p = withContext(Dispatchers.Default) { preparar(origen, guardadas.filterNotNull()) }
                    aplicarCatalogo(p.catalogo, p.adultos)
                    mostrarListas(origen, p.listas, p.todos, emptyList())
                    actualizandoDesdeCache = true
                    cargarLista(silencioso = true)
                    actualizandoDesdeCache = false
                    return@launch
                }
            }
            val resultados = withContext(Dispatchers.IO) {
                Logos.cargarIndice(this@MainActivity) // para buscar logos por nombre
                Categorias.cargarIndice(this@MainActivity) // categorías reales de los canales
                Paises.cargarIndice(this@MainActivity) // país de cada canal (Boxi con su bandera)
                origen.fuentes.map { f -> async { descargarLista(f.url) } }.awaitAll()
            }
            val p = withContext(Dispatchers.Default) { preparar(origen, resultados.mapNotNull { it.first }) }
            val listas = p.listas
            val todos = p.todos
            if (silencioso) {
                if (resultados.any { it.first != null } && seleccionActual()?.clave == origen.clave) {
                    aplicarCatalogo(p.catalogo, p.adultos)
                    if (listas.isNotEmpty()) aplicarEnSilencio(todos)
                }
                return@launch
            }
            aplicarCatalogo(p.catalogo, p.adultos)
            mostrarListas(origen, listas, todos, resultados.map { it.second })
        }
    }

    /** Muestra los canales cargados (desde la red o desde las copias guardadas). */
    /** Depura, clasifica y ordena (en segundo plano): las listas por separado y todos los canales juntos. */
    private class Preparado(val listas: List<List<Canal>>, val todos: List<Canal>, val catalogo: Catalogo, val adultos: Catalogo)

    /** Separa películas/series (catálogo) de los canales en vivo, que se depuran, clasifican y ordenan. */
    private fun preparar(origen: Origen, crudas: List<List<Canal>>): Preparado {
        val vod = ArrayList<Canal>()
        val vivos = crudas.map { l -> l.filter { c -> if (c.esVod()) { vod += c; false } else true } }
        val listas = vivos.map { Categorias.asignar(depurar(origen, it)) }
        // Películas y videos para adultos: fuera del catálogo público, solo en +18 (con clave).
        val (vodAdultos, vodPublico) = vod.distinctBy { it.url }.partition { Categorias.esAdulto(it.nombre, it.grupo) }
        val catalogo = runCatching { Catalogo.armar(vodPublico) }.getOrDefault(Catalogo.VACIO)
        val adultos = runCatching { Catalogo.armar(vodAdultos) }.getOrDefault(Catalogo.VACIO)
        // Logos de relleno (la misma imagen en decenas de canales distintos) fuera: se busca el correcto por nombre.
        val todos = Logos.sinRelleno(Lista.ordenar(Lista.unir(listas).distinctBy { it.url }))
        return Preparado(listas, todos, catalogo, adultos)
    }

    /** Muestra u oculta los botones Películas y Series según lo que traigan las listas. */
    private fun aplicarCatalogo(c: Catalogo, adultos: Catalogo) {
        pantallaCatalogo.catalogo = c
        pantallaCatalogo.adultos = adultos
        acomodarBarra(esVertical())
    }

    /** TV/horizontal: Películas y Series en la barra. Celular vertical: en su propia fila. */
    private fun botonesCatalogo(vertical: Boolean) {
        val dp = resources.displayMetrics.density
        findViewById<View>(R.id.btnTransmitir).visibility = if (modoTv) View.GONE else View.VISIBLE
        findViewById<View>(R.id.filaSecciones).visibility = if (completa) View.GONE else View.VISIBLE
        for (id in listOf(R.id.secPeliculas, R.id.secSeries, R.id.secEventos)) {
            val boton = findViewById<TextView>(id)
            val icono = when (id) {
                R.id.secPeliculas -> R.drawable.ic_peliculas
                R.id.secSeries -> R.drawable.ic_series
                else -> R.drawable.ic_cat_deportes
            }
            boton.setCompoundDrawablesRelativeWithIntrinsicBounds(if (vertical) 0 else icono, if (vertical) icono else 0, 0, 0)
            // Celular: placa metalizada y texto corto para que «Eventos deportivos» no se corte.
            if (id == R.id.secEventos) boton.setText(if (vertical) R.string.deportes_corto else R.string.eventos_deportivos)
            boton.setBackgroundResource(if (vertical) R.drawable.fondo_seccion else R.drawable.fondo_categoria)
            (boton.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.marginEnd = ((if (vertical) 8 else 8) * dp).toInt(); boton.layoutParams = lp
            }
        }
    }

    private fun mostrarListas(origen: Origen, listas: List<List<Canal>>, todos: List<Canal>, errores: List<Int>) {
        run {
            migrarFavoritos(origen, listas.flatten())
            // Los favoritos guardados también pasan a su categoría real.
            Categorias.asignar(favoritos).let { if (it != favoritos) { favoritos = it; prefs.favoritos = it } }
            canales = todos
            categorias = categoriasDe(canales)
            catActual = categorias.indexOf(prefs.ultimaCategoria).coerceAtLeast(0)
            pintarChips()
            mostrarCategoria(enfocar = true)
            if (listas.isEmpty()) {
                // Ninguna lista cargó: se avisa, pero los favoritos siguen disponibles.
                estado(getString(errores.firstOrNull { it != 0 } ?: R.string.error_lista))
                ocultarSplash()
                return
            }
            estado(getString(R.string.elige_canal))
            ocultarSplash()

            val ultimo = canales.firstOrNull { it.numero == prefs.ultimoCanal && !it.esYoutube() && !esAdulto(it) }
            ultimo?.let { c ->
                visibles.indexOf(c).takeIf { it >= 0 }?.let { enfocar(it) }
                reproducir(c)
                // Modo Voz: directo a pantalla completa, donde arriba/abajo cambian de canal (sin menús).
                if (voz.activo && !completa) pantallaCompleta(true)
            }
            if (ultimo == null) voz.anunciar(getString(R.string.voz_lista_lista, visibles.size))
        }
    }

    private fun aplicarEnSilencio(nuevos: List<Canal>) {
        val catNombre = categorias.getOrNull(catActual)
        val enfocado = visibles.getOrNull(foco)
        val listaConFoco = lista.hasFocus()
        canales = nuevos
        categorias = categoriasDe(canales)
        catActual = categorias.indexOf(catNombre).coerceAtLeast(0)
        pintarChips()
        mostrarCategoria(enfocar = false)
        // El canal que suena sigue sonando; si sigue en la lista, se marca con sus datos nuevos.
        sonando?.let { s -> canales.firstOrNull { it.url == s.url }?.let { sonando = it; adCanales.sonando = it } }
        val i = enfocado?.let { e -> visibles.indexOfFirst { it.url == e.url } }?.takeIf { it >= 0 } ?: 0
        if (visibles.isNotEmpty()) {
            if (listaConFoco && !completa) enfocar(i) else { foco = i; lista.scrollToPosition(i) }
        }
    }

    /** Favoritos de la versión 1.1 (guardados por lista) pasan al apartado común de favoritos. */
    private fun migrarFavoritos(origen: Origen, todos: List<Canal>) {
        var cambio = false
        for (f in origen.fuentes) {
            val antiguos = prefs.favoritosAntiguos(f.url)
            if (antiguos.isEmpty()) continue
            val nuevos = todos.filter { it.url in antiguos && it.url !in favUrls }
            if (nuevos.isNotEmpty()) { favoritos = favoritos + nuevos; cambio = true }
            prefs.borrarFavoritosAntiguos(f.url)
        }
        if (cambio) {
            favUrls = favoritos.map { it.url }.toSet()
            prefs.favoritos = favoritos
        }
    }

    private fun mostrarVacio(si: Boolean) {
        vacioCaja.visibility = if (si) View.VISIBLE else View.GONE
    }

    /** Minúsculas y sin tildes, para que «cancion» encuentre «Canción». */
    private val MARCAS = Regex("\\p{Mn}+")

    private fun normalizar(t: String): String =
        Normalizer.normalize(t, Normalizer.Form.NFD).replace(MARCAS, "").lowercase().trim()

    private fun mostrarCategoria(enfocar: Boolean) {
        val cat = categorias.getOrNull(catActual) ?: TODAS
        val q = normalizar(busqueda)
        visibles = when {
            // Los canales +18 solo aparecen dentro de su apartado, con la clave ingresada.
            q.isNotEmpty() -> canales.filter {
                (normalizar(it.nombre).contains(q) || it.numero.toString() == q) &&
                    (!esAdulto(it) || (cat == ADULTOS && adultosDesbloqueado))
            }
            cat == TODAS -> canales.filter { !esAdulto(it) }
            cat == FAVORITOS -> favoritos.filter { !esAdulto(it) }
            cat == ADULTOS -> if (adultosDesbloqueado) adultosConSenal() else emptyList()
            else -> canales.filter { it.categoria == cat }
        }
        adCanales.canales = visibles
        tvTituloLista.text = when {
            q.isNotEmpty() -> getString(R.string.titulo_resultados, visibles.size)
            else -> "$cat · ${visibles.size}"
        }
        tvVacio.text = when {
            q.isNotEmpty() -> getString(R.string.sin_resultados, busqueda.trim())
            cat == FAVORITOS -> getString(R.string.sin_favoritos)
            cat == ADULTOS -> getString(R.string.sin_adultos)
            else -> getString(R.string.sin_canales)
        }
        mostrarVacio(visibles.isEmpty() && (canales.isNotEmpty() || cat == FAVORITOS || cat == ADULTOS))
        foco = 0
        adCategorias.activa.takeIf { it >= 0 }?.let { rvCategorias.scrollToPosition(it) }
        if (enfocar && visibles.isNotEmpty()) {
            val i = sonando?.let { visibles.indexOf(it) }?.takeIf { it >= 0 } ?: 0
            enfocar(i)
        }
    }

    private fun pintarChips() {
        val chips = categorias.filter { it != FAVORITOS }
        if (adCategorias.categorias != chips) adCategorias.categorias = chips
        adCategorias.activa = chips.indexOf(categorias.getOrNull(catActual))
        btnFavoritos.isActivated = categorias.getOrNull(catActual) == FAVORITOS
        findViewById<View>(R.id.btnAdultos).isActivated = categorias.getOrNull(catActual) == ADULTOS
        btnTodos.isActivated = categorias.getOrNull(catActual) == TODAS
        // Sin categorías (todo en una lista): no se muestra la fila de chips.
        // Las categorías se eligen en el panel «Categorías»; la fila de chips ya no se muestra.
        val hayChips = false
        findViewById<View>(R.id.btnCategorias).isActivated = Categorias.de(categorias.getOrNull(catActual).orEmpty()) != null
        rvCategorias.visibility = if (hayChips) View.VISIBLE else View.INVISIBLE
        findViewById<View>(R.id.filaCategorias).visibility =
            if (hayChips && rvCategorias.parent === findViewById<View>(R.id.filaCategorias)) View.VISIBLE else View.GONE
    }

    private fun cambiarCategoria(i: Int) {
        if (categorias.isEmpty()) return
        val destino = categorias[(i + categorias.size) % categorias.size]
        if (destino == ADULTOS && !adultosDesbloqueado) {
            pedirClaveAdultos { adultosDesbloqueado = true; cambiarCategoria(i); avisoAdultos() }
            return
        }
        if (destino != ADULTOS) adultosDesbloqueado = false
        if (busqueda.isNotEmpty() || etBuscar.visibility == View.VISIBLE) cerrarBuscador(enfocarLista = false)
        catActual = (i + categorias.size) % categorias.size
        pintarChips()
        prefs.ultimaCategoria = categorias[catActual]
        mostrarCategoria(enfocar = false)
        voz.anunciar(getString(R.string.voz_categoria, categorias[catActual], visibles.size))
        if ((lista.hasFocus() || !rvCategorias.hasFocus()) && visibles.isNotEmpty()) {
            enfocar(sonando?.let { visibles.indexOf(it) }?.takeIf { it >= 0 } ?: 0)
        }
    }

    private fun enfocar(pos: Int) {
        foco = pos
        lista.scrollToPosition(pos)
        lista.post { lista.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus() }
    }

    private fun elegir(pos: Int) {
        val c = visibles.getOrNull(pos) ?: return
        foco = pos
        if (c == sonando) pantallaCompleta(true) else reproducir(c)
    }

    private fun zapping(paso: Int) {
        // En el apartado de favoritos, CH+/CH− recorre solo los favoritos.
        val catAhora = categorias.getOrNull(catActual)
        val base = when {
            catAhora == ADULTOS && adultosDesbloqueado -> adultosConSenal()
            catAhora == FAVORITOS && busqueda.isEmpty() && favoritos.isNotEmpty() -> favoritos.filter { !esAdulto(it) }
            else -> canales.filter { !esAdulto(it) }
        }
        if (base.isEmpty()) return
        var i = sonando?.let { base.indexOf(it) } ?: -1
        // CH+/CH− salta los canales de YouTube (abrirían otra app).
        var c: Canal
        var vueltas = 0
        do {
            i = ((i + paso) % base.size + base.size) % base.size
            c = base[i]
            vueltas++
        } while (c.esYoutube() && vueltas < base.size)
        if (c.esYoutube()) return
        reproducir(c)
        visibles.indexOf(c).takeIf { it >= 0 }?.let { if (!completa) enfocar(it) else foco = it }
    }

    private fun marcar(digito: Int) {
        marcado = (marcado + digito).takeLast(4)
        voz.anunciar(digito.toString())
        tvMarcado.text = marcado
        tvMarcado.visibility = View.VISIBLE
        handler.removeCallbacks(irAMarcado)
        handler.postDelayed(irAMarcado, 1_500)
    }

    private fun confirmarMarcado() {
        val n = marcado.toIntOrNull()
        marcado = ""
        tvMarcado.visibility = View.GONE
        val enFavoritos = categorias.getOrNull(catActual) == FAVORITOS
        val enAdultos = categorias.getOrNull(catActual) == ADULTOS && adultosDesbloqueado
        val c = (if (enFavoritos) favoritos.firstOrNull { it.numero == n && !esAdulto(it) } else null)
            ?: (if (enAdultos) adultosConSenal() else canales.filter { !esAdulto(it) }).firstOrNull { it.numero == n }
        if (c == null) {
            voz.avisar(this, getString(R.string.no_existe, n ?: 0))
            return
        }
        reproducir(c)
        visibles.indexOf(c).takeIf { it >= 0 }?.let { if (!completa) enfocar(it) }
    }

    /* ---------------- Favoritos ---------------- */

    private fun alternarFavorito(c: Canal) {
        if (esAdulto(c)) {
            voz.avisar(this, getString(R.string.adultos_no_favoritos))
            return
        }
        val agregar = c.url !in favUrls
        favoritos = if (agregar) favoritos + c else favoritos.filter { it.url != c.url }
        favUrls = favoritos.map { it.url }.toSet()
        prefs.favoritos = favoritos
        voz.avisar(this, getString(if (agregar) R.string.fav_agregado else R.string.fav_quitado, c.nombre))
        if (categorias.getOrNull(catActual) == FAVORITOS && busqueda.isEmpty()) {
            val f = foco
            mostrarCategoria(enfocar = false)
            if (visibles.isNotEmpty() && !completa) enfocar(f.coerceAtMost(visibles.size - 1))
        } else {
            adCanales.refrescar(c)
        }
        if (c == sonando && (completa || info.visibility == View.VISIBLE)) mostrarInfo(c)
    }

    /** Apartado «Todos los canales»: botón de arriba (vuelve a la lista completa desde favoritos o el buscador). */
    private fun abrirTodos() {
        if (completa) pantallaCompleta(false)
        if (busqueda.isNotEmpty() || etBuscar.visibility == View.VISIBLE) cerrarBuscador(enfocarLista = false)
        cambiarCategoria(0)
        if (visibles.isNotEmpty()) enfocar(0)
    }

    /** Apartado +18: pide la clave y muestra solo los canales para adultos. */
    private fun abrirAdultos() {
        val i = categorias.indexOf(ADULTOS)
        val hayCatalogo = !pantallaCatalogo.adultos.vacio
        if (i < 0 && !hayCatalogo) {
            voz.avisar(this, getString(R.string.sin_adultos))
            return
        }
        // Con catálogo +18: primero la clave, luego elegir canales o películas y videos.
        if (hayCatalogo) {
            val elegir: () -> Unit = {
                if (i < 0) pantallaCatalogo.abrir(series = false, adultos = true)
                else AlertDialog.Builder(this)
                    .setTitle(R.string.adultos_titulo)
                    .setItems(arrayOf(getString(R.string.adultos_canales), getString(R.string.adultos_catalogo))) { _, cual ->
                        if (cual == 0) abrirCanalesAdultos(i) else pantallaCatalogo.abrir(series = false, adultos = true)
                    }
                    .show().marcarOpcion(0)
            }
            if (adultosDesbloqueado) elegir() else pedirClaveAdultos { adultosDesbloqueado = true; avisoAdultos(elegir) }
            return
        }
        abrirCanalesAdultos(i)
    }

    /** Modo Voz / TalkBack: el diálogo se lee al abrirse y se lee cada opción o botón que recibe el foco. */
    private fun AlertDialog.conVoz(): AlertDialog = also { d ->
        voz.vigilar(d)
        d.window?.let { w -> ExploradorTactil.instalar(w, voz) { vozModo == VOZ_CELULAR && !voz.lectorActivo() } }
    }

    private fun AlertDialog.marcarOpcion(indice: Int) {
        conVoz()
        listView.setSelector(R.drawable.foco_dialogo)
        if (modoTv) {
            listView.requestFocus()
            listView.setSelection(indice)
        }
    }

    private fun abrirCanalesAdultos(i: Int) {
        if (completa) pantallaCompleta(false)
        cambiarCategoria(i)
        if (adultosDesbloqueado && visibles.isNotEmpty()) enfocar(0)
    }

    /** Aviso al entrar a +18: la señal depende del servidor y la app es gratuita. */
    private fun avisoAdultos(alEntender: () -> Unit = {}) {
        AlertDialog.Builder(this)
            .setTitle(R.string.aviso_adultos_titulo)
            .setMessage(R.string.aviso_adultos)
            .setPositiveButton(R.string.entendido) { _, _ -> alEntender() }
            .setNeutralButton(R.string.apoyar_donacion) { _, _ ->
                Redes.todas.lastOrNull()?.let { abrirEnlace(it.url) }
            }
            .show().apply {
                if (modoTv) getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
                conVoz()
            }
    }

    @SuppressLint("InflateParams")
    private fun pedirClaveAdultos(alAcertar: () -> Unit) {
        val campo = EditText(this).apply {
            setBackgroundResource(R.drawable.fondo_buscador)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(android.text.InputFilter.LengthFilter(8))
            hint = getString(R.string.clave)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9DB2CC.toInt())
        }
        val caja = FrameLayout(this).apply {
            val m = (24 * resources.displayMetrics.density).toInt()
            setPadding(m, m / 3, m, 0)
            addView(campo)
        }
        val d = AlertDialog.Builder(this)
            .setTitle(R.string.adultos_titulo)
            .setMessage(R.string.adultos_mensaje)
            .setView(caja)
            .setPositiveButton(R.string.entrar, null)
            .setNegativeButton(R.string.cancelar, null)
            .create()
        d.setOnShowListener {
            campo.requestFocus()
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (campo.text.toString() == CLAVE_ADULTOS) { d.dismiss(); alAcertar() }
                else { campo.text.clear(); campo.error = getString(R.string.clave_incorrecta); voz.anunciar(getString(R.string.clave_incorrecta)) }
            }
        }
        d.show()
        d.conVoz()
    }

    /** Apartado de favoritos: botón ★ de arriba. */
    private fun abrirFavoritos() {
        val i = categorias.indexOf(FAVORITOS)
        if (i < 0) return
        if (completa) pantallaCompleta(false)
        cambiarCategoria(i)
        if (visibles.isNotEmpty()) enfocar(0)
    }

    /* ---------------- Audio ---------------- */

    /** Pasa a la siguiente pista de audio del canal (idiomas o pistas alternativas). */
    private fun cambiarAudio() {
        val pistas = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g to it } }
        if (pistas.size < 2) {
            voz.avisar(this, getString(R.string.una_pista_audio))
            return
        }
        val actual = pistas.indexOfFirst { (g, i) -> g.isTrackSelected(i) }
        val n = (actual + 1) % pistas.size
        val (g, i) = pistas[n]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
        val f = g.getTrackFormat(i)
        val nombre = f.label ?: f.language?.let { java.util.Locale(it).displayLanguage.replaceFirstChar { c -> c.uppercase() } }
            ?: getString(R.string.pista_n, n + 1)
        voz.avisar(this, getString(R.string.audio_pista, nombre, n + 1, pistas.size))
    }

    /* ---------------- Categorías ---------------- */

    /** Todos, Favoritos y luego las categorías reales que tienen canales, en el orden de Categorias.todas. */
    private fun categoriasDe(lista: List<Canal>): List<String> {
        val presentes = lista.map { it.categoria }.toSet()
        return listOf(TODAS, FAVORITOS) + Categorias.todas.map { it.nombre }.filter { it in presentes }
    }

    private fun abrirCategorias() {
        if (completa) pantallaCompleta(false)
        val conteo = canales.groupingBy { it.categoria }.eachCount()
        adTiles.activa = categorias.getOrNull(catActual)
        adTiles.items = (if (BuildConfig.VOZ) emptyList() else listOf(Categorias.eventos to null)) + Categorias.todas.filter { it.nombre != ADULTOS }.mapNotNull { c -> conteo[c.nombre]?.let { c to it } }
        val vertical = esVertical()
        val grid = findViewById<RecyclerView>(R.id.gridCategorias)
        grid.layoutManager = androidx.recyclerview.widget.GridLayoutManager(this, if (vertical) 1 else 3)
        val pad = ((if (vertical) 14 else 40) * resources.displayMetrics.density).toInt()
        (grid.parent as View).setPadding(pad, (if (vertical) 64 else 18).let { (it * resources.displayMetrics.density).toInt() }, pad, 0)
        panelCategorias.visibility = View.VISIBLE
        if (!gamaBaja) { panelCategorias.alpha = 0f; panelCategorias.animate().alpha(1f).setDuration(200).start() }
        val i = adTiles.items.indexOfFirst { it.first.nombre == adTiles.activa }.coerceAtLeast(0)
        grid.scrollToPosition(i)
        grid.post { grid.findViewHolderForAdapterPosition(i)?.itemView?.requestFocus() }
    }

    private fun cerrarCategorias() {
        panelCategorias.visibility = View.GONE
        findViewById<View>(R.id.btnCategorias).requestFocus()
    }

    /* ---------------- Ayuda ---------------- */

    private fun abrirAyuda() {
        if (completa) pantallaCompleta(false)
        val cont = findViewById<LinearLayout>(R.id.tarjetasAyuda)
        val vertical = esVertical()
        cont.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        if (cont.childCount == 0) {
            findViewById<ImageView>(R.id.ayudaMascota).load(R.drawable.mascota) { crossfade(false) }
            // SBC TV Voz: la ayuda es solo para personas no videntes (control remoto, dedo y voz).
            if (BuildConfig.VOZ) {
                findViewById<TextView>(R.id.ayudaPanelTitulo).setText(R.string.voz_ayuda_panel_titulo)
                findViewById<TextView>(R.id.ayudaPanelSub).setText(R.string.voz_ayuda_panel_sub)
            }
            val tarjetas = if (BuildConfig.VOZ) listOf(
                Triple(R.string.voz_ayuda_tv_titulo, R.array.voz_ayuda_tv, Triple(R.drawable.ic_cat_series, 0xFF2FA8FF.toInt(), 0xFF1565D8.toInt())),
                Triple(R.string.voz_ayuda_cel_titulo, R.array.voz_ayuda_cel, Triple(R.drawable.ic_celular, 0xFFEC4899.toInt(), 0xFF9D174D.toInt())),
                Triple(R.string.voz_ayuda_hablar_titulo, R.array.voz_ayuda_hablar, Triple(R.drawable.ic_cat_entretenimiento, 0xFF22C55E.toInt(), 0xFF15803D.toInt())),
            ) else listOf(
                Triple(R.string.ayuda_tv_titulo, R.array.ayuda_tv, Triple(R.drawable.ic_cat_series, 0xFF2FA8FF.toInt(), 0xFF1565D8.toInt())),
                Triple(R.string.ayuda_celular_titulo, R.array.ayuda_celular, Triple(R.drawable.ic_celular, 0xFFEC4899.toInt(), 0xFF9D174D.toInt())),
                Triple(R.string.ayuda_trucos_titulo, R.array.ayuda_trucos, Triple(R.drawable.ic_cat_entretenimiento, 0xFF22C55E.toInt(), 0xFF15803D.toInt())),
            )
            tarjetas.forEach { (titulo, pasos, estilo) ->
                val t = LayoutInflater.from(this).inflate(R.layout.tarjeta_ayuda, cont, false)
                val (icono, c1, c2) = estilo
                t.findViewById<ImageView>(R.id.ayudaIcono).apply {
                    setImageResource(icono)
                    background = android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2),
                    ).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
                }
                t.findViewById<TextView>(R.id.ayudaTitulo).setText(titulo)
                t.findViewById<View>(R.id.ayudaLinea).background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(c1, c2),
                )
                val lista = t.findViewById<LinearLayout>(R.id.ayudaPasos)
                resources.getStringArray(pasos).forEachIndexed { i, texto ->
                    val p = LayoutInflater.from(this).inflate(R.layout.item_paso, lista, false)
                    p.findViewById<TextView>(R.id.pasoNumero).text = (i + 1).toString()
                    p.findViewById<TextView>(R.id.pasoTexto).text = texto
                    lista.addView(p)
                }
                cont.addView(t)
            }
        }
        for (i in 0 until cont.childCount) {
            cont.getChildAt(i).layoutParams = LinearLayout.LayoutParams(
                if (vertical) LinearLayout.LayoutParams.MATCH_PARENT else 0,
                LinearLayout.LayoutParams.WRAP_CONTENT, if (vertical) 0f else 1f,
            ).apply { val m = (8 * resources.displayMetrics.density).toInt(); setMargins(m, m, m, m) }
        }
        val pad = ((if (vertical) 14 else 40) * resources.displayMetrics.density).toInt()
        (cont.parent as View).setPadding(pad, ((if (vertical) 64 else 16) * resources.displayMetrics.density).toInt(), pad, pad)
        panelAyuda.visibility = View.VISIBLE
        if (!gamaBaja) { panelAyuda.alpha = 0f; panelAyuda.animate().alpha(1f).setDuration(200).start() }
        // Con voz: se lee la ayuda completa del modo en uso (Atrás la cierra).
        if (voz.activo) voz.anunciar(ayudaVoz())
        findViewById<View>(R.id.scrollAyuda).requestFocus()
    }

    private fun cerrarAyuda() {
        panelAyuda.visibility = View.GONE
        findViewById<View>(R.id.btnAyuda).requestFocus()
    }

    /* ---------------- Comunidad ---------------- */

    private fun abrirComunidad() {
        if (completa) pantallaCompleta(false)
        val cont = findViewById<LinearLayout>(R.id.tarjetasRedes)
        cont.orientation = if (esVertical()) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        if (cont.childCount == 0) {
            val lado = (124 * resources.displayMetrics.density).toInt()
            Redes.todas.forEach { red ->
                val t = LayoutInflater.from(this).inflate(R.layout.tarjeta_red, cont, false)
                t.findViewById<ImageView>(R.id.redIcono).apply {
                    setImageResource(red.icono); setBackgroundResource(red.insignia)
                }
                t.findViewById<TextView>(R.id.redTitulo).setText(red.titulo)
                t.findViewById<TextView>(R.id.redDescripcion).setText(red.descripcion)
                t.findViewById<View>(R.id.redLinea).setBackgroundResource(red.linea)
                t.findViewById<ImageView>(R.id.redQr).setImageBitmap(Redes.qr(red.url, lado))
                t.findViewById<TextView>(R.id.redBoton).apply {
                    setText(red.boton)
                    setBackgroundResource(red.fondoBoton)
                    setOnClickListener { abrirEnlace(red.url) }
                }
                cont.addView(t)
            }
        }
        panelSocial.visibility = View.VISIBLE
        if (!gamaBaja) { panelSocial.alpha = 0f; panelSocial.animate().alpha(1f).setDuration(220).start() }
        cont.getChildAt(0)?.findViewById<View>(R.id.redBoton)?.requestFocus()
    }

    private fun cerrarComunidad() {
        panelSocial.visibility = View.GONE
        findViewById<View>(R.id.btnComunidad).requestFocus()
    }

    /** Abre el enlace en la app correspondiente (Telegram, Instagram) o en el navegador. */
    private fun abrirEnlace(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.sin_navegador, Toast.LENGTH_LONG).show()
        }
    }

    /* ---------------- Buscador ---------------- */

    private fun abrirBuscador() {
        // Modo Voz: en vez de escribir, se le habla a la app (si el equipo reconoce voz).
        if (voz.activo && escucharOrden()) return
        abrirBuscadorTexto()
    }

    /**
     * Modo Voz: escucha una orden hablada («pon el canal trece», «siguiente», «¿qué estoy viendo?»).
     * TV Box: botón del micrófono del control o mantener OK. Celular: tocar con dos dedos.
     * false si el equipo no tiene reconocimiento de voz.
     */
    private fun escucharOrden(): Boolean {
        val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "es-CL")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, getString(R.string.voz_buscar_hablando))
        if (i.resolveActivity(packageManager) != null) {
            voz.callar()
            try { buscarHablando.launch(i); return true } catch (_: Exception) { }
        }
        voz.anunciar(getString(R.string.voz_sin_reconocimiento))
        return false
    }

    /** Cumple la orden hablada; si no es una orden conocida, busca el canal por su nombre. */
    private fun ejecutarOrden(dicho: String) {
        when (val o = Comandos.interpretar(dicho)) {
            is Comandos.Orden.Canal -> {
                val c = canales.firstOrNull { it.numero == o.numero && !esAdulto(it) }
                if (c == null) { buscarDicho(o.dicho); return } // «Canal 13» también es un nombre
                reproducir(c)
                visibles.indexOf(c).takeIf { it >= 0 }?.let { foco = it }
                if (voz.activo && !completa) pantallaCompleta(true)
            }
            is Comandos.Orden.Buscar -> buscarDicho(o.texto)
            Comandos.Orden.Siguiente -> zapping(1)
            Comandos.Orden.Anterior -> zapping(-1)
            Comandos.Orden.QueVeo -> sonando?.let { decirQueSeVe(it) } ?: voz.anunciar(getString(R.string.voz_nada_sonando))
            Comandos.Orden.Hora -> Calendar.getInstance().let {
                voz.anunciar(getString(R.string.voz_hora, it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE)))
            }
            Comandos.Orden.Favorito -> sonando?.let { alternarFavorito(it) } ?: voz.anunciar(getString(R.string.voz_nada_sonando))
            Comandos.Orden.AbrirFavoritos -> {
                abrirFavoritos()
                voz.anunciar(getString(R.string.voz_categoria, FAVORITOS, visibles.size))
            }
            Comandos.Orden.SubirVolumen -> volumen(android.media.AudioManager.ADJUST_RAISE)
            Comandos.Orden.BajarVolumen -> volumen(android.media.AudioManager.ADJUST_LOWER)
            Comandos.Orden.Silencio -> volumen(android.media.AudioManager.ADJUST_TOGGLE_MUTE)
            Comandos.Orden.Pausa -> player.pause()
            Comandos.Orden.Seguir -> { if (sonando != null) { player.prepare(); player.play() } }
            Comandos.Orden.Lista -> if (completa) pantallaCompleta(false) else abrirTodos()
            Comandos.Orden.PantallaCompleta -> if (sonando != null && !completa) pantallaCompleta(true)
            Comandos.Orden.Ayuda -> voz.anunciar(getString(R.string.voz_ordenes))
            Comandos.Orden.NoEntendi -> voz.anunciar(getString(R.string.voz_no_entendi, dicho))
        }
    }

    /** Volumen del equipo (tres pasos por orden, para que se note). */
    private fun volumen(direccion: Int) {
        val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val veces = if (direccion == android.media.AudioManager.ADJUST_TOGGLE_MUTE) 1 else 3
        repeat(veces) {
            runCatching {
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, direccion, android.media.AudioManager.FLAG_SHOW_UI)
            }
        }
    }

    /** Lo dicho en voz alta: «pon Chilevisión» busca «Chilevisión»; si hay un solo canal, se pone de inmediato. */
    private fun buscarDicho(dicho: String) {
        val q = Voz.sinOrden(dicho)
        if (completa) pantallaCompleta(false)
        etBuscar.setText(q)
        etBuscar.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
        val solo = visibles.singleOrNull()
        if (solo != null && !solo.esYoutube()) {
            reproducir(solo)
            if (voz.activo) pantallaCompleta(true)
            return
        }
        voz.anunciar(getString(R.string.voz_resultados, visibles.size, q))
        if (visibles.isNotEmpty()) enfocar(0)
    }

    private fun abrirBuscadorTexto() {
        if (modoTv) {
            if (completa) pantallaCompleta(false)
            val campo = EditText(this).apply {
                setSingleLine()
                hint = getString(R.string.buscar_hint)
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                setText(etBuscar.text)
                setSelection(length())
                setBackgroundResource(R.drawable.fondo_buscador)
            }
            val dialogo = AlertDialog.Builder(this).setTitle(R.string.buscar).setView(campo)
                .setPositiveButton(R.string.buscar) { _, _ ->
                    etBuscar.setText(campo.text)
                    etBuscar.visibility = if (campo.length() == 0) View.GONE else View.VISIBLE
                    enfocarTrasBusqueda = true
                }.setNegativeButton(R.string.cancelar, null).create()
            dialogo.setOnDismissListener { enfocarResultadoPendiente() }
            dialogo.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            dialogo.setOnShowListener {
                campo.requestFocus()
                // En muchos TV Box el teclado no sale solo: se pide de varias formas y se reintenta.
                for (ms in longArrayOf(120, 450, 900)) campo.postDelayed({ mostrarTeclado(campo, dialogo.window) }, ms)
            }
            // Si aun así no sale, OK sobre el campo lo abre.
            campo.setOnClickListener { mostrarTeclado(campo, dialogo.window) }
            campo.setOnFocusChangeListener { v, foco -> if (foco) v.post { mostrarTeclado(campo, dialogo.window) } }
            campo.setOnKeyListener { _, tecla, evento ->
                if (tecla != KeyEvent.KEYCODE_ENTER && tecla != KeyEvent.KEYCODE_NUMPAD_ENTER) false
                else {
                    if (evento.action == KeyEvent.ACTION_UP) dialogo.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                    true
                }
            }
            campo.setOnEditorActionListener { _, accion, evento ->
                val enviar = accion == EditorInfo.IME_ACTION_SEARCH || accion == EditorInfo.IME_ACTION_DONE ||
                    (evento?.keyCode == KeyEvent.KEYCODE_ENTER && evento.action == KeyEvent.ACTION_UP)
                if (enviar) dialogo.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                enviar
            }
            dialogo.show()
            dialogo.conVoz()
            return
        }
        if (completa) pantallaCompleta(false)
        etBuscar.visibility = View.VISIBLE
        etBuscar.requestFocus()
        for (ms in longArrayOf(0, 300)) etBuscar.postDelayed({ mostrarTeclado(etBuscar, window) }, ms)
    }

    /** Muestra el teclado en pantalla de la forma más compatible posible (celulares y TV Box). */
    private fun mostrarTeclado(campo: EditText, ventana: android.view.Window?) = Teclado.mostrar(campo, ventana)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enfocarResultadoPendiente()
    }

    private fun enfocarResultadoPendiente() {
        if (!enfocarTrasBusqueda || !hasWindowFocus()) return
        lista.scrollToPosition(0)
        lista.doOnPreDraw {
            if (enfocarTrasBusqueda && hasWindowFocus()) {
                enfocarTrasBusqueda = false
                val destino = lista.findViewHolderForAdapterPosition(0)?.itemView ?: findViewById<View>(R.id.btnBuscar)
                destino.requestFocusFromTouch()
            }
        }
        lista.invalidate()
    }

    private fun cerrarBuscador(enfocarLista: Boolean = true) {
        ocultarTeclado()
        etBuscar.visibility = View.GONE
        if (etBuscar.text.isNotEmpty()) etBuscar.setText("") // dispara mostrarCategoria
        busqueda = ""
        mostrarCategoria(enfocar = enfocarLista)
    }

    private fun ocultarTeclado() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(etBuscar.windowToken, 0)
    }

    /* ---------------- Interfaz ---------------- */

    private fun prepararSplash() {
        splashDesde = System.currentTimeMillis()
        // Las imágenes se decodifican al tamaño de la vista (poca memoria en equipos de gama baja).
        findViewById<ImageView>(R.id.vacioMascota).load(R.drawable.mascota) { crossfade(false) }
        findViewById<ImageView>(R.id.bienvenidaMascota).load(R.drawable.mascota) { crossfade(false) }
        findViewById<ImageView>(R.id.infoMascota).load(R.drawable.mascota) { crossfade(false); size(80, 120) }
        val arte = findViewById<ImageView>(R.id.splashArte)
        // Pantalla vertical: arte propio en 9:16 a pantalla completa (sin franjas). Horizontal/TV: el 16:9.
        // Se decodifica al tamaño de la pantalla (poca memoria en equipos de gama baja).
        val vertical = esVertical()
        arte.scaleType = ImageView.ScaleType.CENTER_CROP
        findViewById<View>(R.id.splashFondo).visibility = View.GONE
        arte.load(if (vertical) R.drawable.splash_vertical else R.drawable.splash_arte) { crossfade(false) }
        if (!gamaBaja) {
            arte.alpha = 0f; arte.scaleX = 1.06f; arte.scaleY = 1.06f
            arte.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(900).start()
        }
        // Por si la carga tarda demasiado, la pantalla de inicio no se queda para siempre.
        handler.postDelayed({ ocultarSplash() }, 15_000)
    }

    private fun ocultarSplash() {
        if (splash.visibility != View.VISIBLE) return
        val espera = (1_200L - (System.currentTimeMillis() - splashDesde)).coerceAtLeast(0)
        handler.postDelayed({
            if (splash.visibility != View.VISIBLE) return@postDelayed
            if (gamaBaja) {
                splash.visibility = View.GONE
            } else {
                splash.animate().alpha(0f).setDuration(350).withEndAction { splash.visibility = View.GONE }.start()
            }
            if (visibles.isNotEmpty() && !completa) enfocar(foco.coerceIn(0, visibles.size - 1))
        }, espera)
    }

    private fun estado(texto: String?) {
        tvEstado.text = texto.orEmpty()
        tvEstado.visibility = if (texto.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun mostrarInfo(c: Canal) {
        tvInfoNum.text = c.numero.toString()
        tvInfoNombre.text = if (c.url in favUrls) "★ ${c.nombre}" else c.nombre
        // Boxi en el país del canal: con su bandera, y el país junto a la categoría.
        val pais = Paises.de(c)
        if (pais != null) {
            ivInfoBandera.setImageResource(pais.bandera)
            ivInfoBandera.visibility = View.VISIBLE
            tvInfoCategoria.text = getString(R.string.pais_categoria, pais.nombre, c.categoria)
        } else {
            ivInfoBandera.visibility = View.GONE
            tvInfoCategoria.text = c.categoria
        }
        if (Logos.candidatos(c, 192, 128).isNotEmpty()) {
            Logos.cargar(ivInfoLogo, ivInfoLogo.parent as View, View(this), c, 192, 128)
        } else {
            (ivInfoLogo.parent as View).setBackgroundResource(R.drawable.fondo_logo)
            ivInfoLogo.setImageResource(R.drawable.logo_canal)
        }
        info.visibility = View.VISIBLE
        handler.removeCallbacks(ocultarInfo)
        handler.postDelayed(ocultarInfo, 4_000)
    }

    /** En modo TV siempre se usa la disposición horizontal, aunque el equipo diga otra cosa. */
    private fun esVertical() = !modoTv && resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    /** TV: siempre horizontal. Celular: libre (vertical para elegir, horizontal para ver en grande). */
    private fun aplicarOrientacion() {
        requestedOrientation = when {
            modoTv -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            completa -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /** Diálogo «¿Dónde vas a usar SBC TV?»: la primera vez y desde Listas. */
    @SuppressLint("InflateParams")
    private fun elegirModo(primeraVez: Boolean) {
        val v = LayoutInflater.from(this).inflate(R.layout.dialogo_modo, null)
        val sugeridoTv = Equipo.pareceTv(this)
        v.findViewById<TextView>(R.id.modoSugerido).text = getString(
            R.string.modo_sugerido, getString(if (sugeridoTv) R.string.modo_tv else R.string.modo_celular),
        )
        // En celular vertical angosto, las dos opciones una debajo de la otra.
        if (resources.configuration.screenWidthDp < 360) {
            v.findViewById<LinearLayout>(R.id.opcionesModo).orientation = LinearLayout.VERTICAL
            listOf(R.id.modoTv, R.id.modoCelular).forEach { id ->
                v.findViewById<View>(id).layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    val m = (6 * resources.displayMetrics.density).toInt(); setMargins(0, m, 0, m)
                }
            }
        }
        val d = AlertDialog.Builder(this).setView(v).setCancelable(!primeraVez).create()
        fun elegido(tv: Boolean) {
            d.dismiss()
            prefs.modo = if (tv) MODO_TV else MODO_CELULAR
            if (tv != modoTv || primeraVez) {
                modoTv = tv
                if (completa && !tv) pantallaCompleta(false)
                aplicarOrientacion()
                eraVertical = esVertical()
                aplicarDisposicion()
                Toast.makeText(this, getString(R.string.modo_cambiado, getString(if (tv) R.string.modo_tv else R.string.modo_celular)), Toast.LENGTH_SHORT).show()
            }
        }
        v.findViewById<View>(R.id.modoTv).setOnClickListener { elegido(true) }
        v.findViewById<View>(R.id.modoCelular).setOnClickListener { elegido(false) }
        d.setOnShowListener {
            // Con el control remoto, el foco parte en la opción recomendada (o en la actual).
            val inicial = if (primeraVez) sugeridoTv else modoTv
            v.findViewById<View>(if (inicial) R.id.modoTv else R.id.modoCelular).requestFocus()
        }
        d.show()
        d.conVoz()
    }

    /** Celular: en pantalla completa, deslizar hacia arriba/abajo cambia de canal; un toque sale/entra. */
    @SuppressLint("ClickableViewAccessibility")
    private fun prepararGestos() {
        val gestos = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent) = true
            override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                pantalla.performClick(); return true
            }
            override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float): Boolean {
                val inicio = e1 ?: return false
                val dy = e2.y - inicio.y
                val dx = e2.x - inicio.x
                if (sonando == null || !completa || kotlin.math.abs(dy) < 120 || kotlin.math.abs(dy) < kotlin.math.abs(dx) * 1.5f) return false
                zapping(if (dy < 0) 1 else -1)
                return true
            }
        })
        pantalla.setOnTouchListener { _, e -> gestos.onTouchEvent(e) }
    }

    private fun pantallaCompleta(si: Boolean) {
        completa = si
        if (si) {
            // En celular, el video completo se ve en horizontal.
            if (esVertical()) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            sonando?.let { mostrarInfo(it) }
        } else {
            aplicarOrientacion()
        }
        aplicarDisposicion()
        if (!si) {
            voz.anunciar(getString(R.string.voz_lista, categorias.getOrNull(catActual) ?: TODAS, visibles.size))
            enfocar(foco.coerceIn(0, (visibles.size - 1).coerceAtLeast(0)))
        }
    }

    /** SBC TV Voz: deja la TV en vivo (Películas y Series): sin sonido del canal ni avisos de carga o señal. */
    private fun dejarTv() {
        handler.removeCallbacks(reintentar)
        handler.removeCallbacks(vigilarCarga)
        handler.removeCallbacks(vigilarVideo)
        handler.removeCallbacks(avisoCargando)
        avisadoSinSenal = false
        player.stop()
        pbCargando.visibility = View.GONE
    }

    /** Al salir de Películas o Series vuelve el canal que se estaba viendo. */
    private fun volverATv() {
        val c = sonando
        if (c == null) { voz.anunciar(getString(R.string.voz_volviste_tv)); return }
        voz.anunciar(getString(R.string.voz_volviste_tv) + " " + getString(R.string.voz_canal, c.numero, c.nombre))
        reproducir(c, esReintento = true)
    }

    /** «¿Qué estoy viendo?»: canal, categoría, país, si es favorito y la hora. */
    private fun decirQueSeVe(c: Canal) = voz.anunciar(textoQueSeVe(c))

    private fun textoQueSeVe(c: Canal): String {
        val pais = Paises.de(c)
        val hora = Calendar.getInstance()
        val partes = listOfNotNull(
            getString(R.string.voz_viendo, c.numero, c.nombre),
            c.categoria.takeIf { it.isNotBlank() }?.let { cat ->
                if (pais != null) getString(R.string.voz_de_pais, cat, pais.nombre) else getString(R.string.voz_de_categoria, cat)
            },
            if (c.url in favUrls) getString(R.string.voz_es_favorito) else null,
            getString(R.string.voz_hora, hora.get(Calendar.HOUR_OF_DAY), hora.get(Calendar.MINUTE)),
        )
        return partes.joinToString(" ")
    }

    private fun ayudaVoz() = getString(if (vozModo == VOZ_CELULAR) R.string.voz_ayuda_celular else R.string.voz_ayuda)

    /** Modo voz: Apagado, TV Box (control remoto) o Celular (pantalla táctil). */
    private fun elegirModoVoz() {
        val modos = listOf(VOZ_TV, VOZ_CELULAR, null)
        val nombres = arrayOf(getString(R.string.voz_modo_tv), getString(R.string.voz_modo_celular), getString(R.string.voz_opcion_apagado))
        val actual = modos.indexOf(vozModo).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.voz_titulo)
            .setItems(nombres.mapIndexed { i, n -> if (i == actual) "✓ $n" else "    $n" }.toTypedArray()) { _, i ->
                cambiarModoVoz(modos[i])
            }
            .show().marcarOpcion(actual)
    }

    private fun cambiarModoVoz(modo: String?) {
        vozModo = modo
        // «Apagado» es solo para probar: SBC TV Voz vuelve a encenderse al abrirla de nuevo.
        if (modo != null) prefs.vozModo = modo
        voz.activo = modo != null
        adCanales.grande = modo != null
        if (modo == null) explorador.ocultarMarco()
        if (modo != null) {
            voz.anunciar(getString(R.string.voz_activado) + " " + ayudaVoz())
        } else {
            Toast.makeText(this, R.string.voz_desactivado, Toast.LENGTH_SHORT).show()
        }
    }

    /** El equipo no tiene voz en español: se explica cómo instalarla (lo hace un familiar una sola vez). */
    private fun mostrarFaltaVoz() {
        if (isFinishing || !voz.activo || voz.lectorActivo()) return
        AlertDialog.Builder(this)
            .setTitle(R.string.voz_falta_titulo)
            .setMessage(R.string.voz_falta)
            .setPositiveButton(R.string.voz_falta_ajustes) { _, _ ->
                val intentos = listOf(
                    Intent("com.android.settings.TTS_SETTINGS"),
                    Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
                    Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),
                )
                for (i in intentos) {
                    try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); break } catch (_: Exception) { }
                }
            }
            .setNegativeButton(R.string.cerrar_aviso, null)
            .show()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val vertical = esVertical()
        // Celular: al girar a horizontal con un canal sonando, se ve en pantalla completa (como YouTube).
        if (!modoTv && eraVertical && !vertical && sonando != null && !completa) {
            eraVertical = false
            pantallaCompleta(true)
            return
        }
        eraVertical = vertical
        aplicarDisposicion()
    }

    /** TV/horizontal: lista a la izquierda y video a la derecha. Celular vertical: video arriba y lista abajo. */
    private fun aplicarDisposicion() {
        val vertical = esVertical()
        val dp = resources.displayMetrics.density

        barra.visibility = if (completa) View.GONE else View.VISIBLE
        acomodarBarra(vertical)
        tvReloj.visibility = if (vertical) View.GONE else View.VISIBLE
        findViewById<View>(R.id.bienvenidaMascota).layoutParams = FrameLayout.LayoutParams(
            ((if (vertical) 84 else 150) * dp).toInt(), ((if (vertical) 126 else 225) * dp).toInt(),
        )
        listaWrap.visibility = if (completa) View.GONE else View.VISIBLE
        // Marco plateado con luces solo en TV/horizontal; en pantalla completa o vertical, video de borde a borde.
        val conMarco = !completa && !vertical
        pantalla.setBackgroundResource(if (conMarco) R.drawable.marco_video else R.color.negro)
        val pad = if (conMarco) (8 * dp).toInt() else 0
        pantalla.setPadding(pad, pad, pad, pad)
        findViewById<View>(R.id.luzArriba).visibility = if (conMarco) View.VISIBLE else View.GONE
        findViewById<View>(R.id.luzAbajo).visibility = if (conMarco) View.VISIBLE else View.GONE

        // Solo se reordenan las vistas si cambia la orientación, para no recrear la superficie del video.
        val orden = if (vertical) listOf(pantalla, listaWrap) else listOf(listaWrap, pantalla)
        if (cuerpo.getChildAt(0) !== orden[0]) {
            cuerpo.removeAllViews()
            orden.forEach { cuerpo.addView(it) }
        }
        val MP = LinearLayout.LayoutParams.MATCH_PARENT
        if (vertical) {
            cuerpo.orientation = LinearLayout.VERTICAL
            val alto = if (completa) MP else resources.displayMetrics.widthPixels * 9 / 16
            pantalla.layoutParams = LinearLayout.LayoutParams(MP, alto)
            listaWrap.layoutParams = LinearLayout.LayoutParams(MP, 0, 1f).apply {
                val m = (10 * dp).toInt(); setMargins(m, m, m, m)
            }
        } else {
            cuerpo.orientation = LinearLayout.HORIZONTAL
            listaWrap.layoutParams = LinearLayout.LayoutParams(0, MP, 0.32f).apply {
                setMargins((16 * dp).toInt(), (8 * dp).toInt(), 0, (16 * dp).toInt())
            }
            pantalla.layoutParams = LinearLayout.LayoutParams(0, MP, if (completa) 1f else 0.68f).apply {
                if (completa) setMargins(0, 0, 0, 0)
                else setMargins((18 * dp).toInt(), (8 * dp).toInt(), (18 * dp).toInt(), (16 * dp).toInt())
            }
        }

        val ventana = WindowCompat.getInsetsController(window, window.decorView)
        if (completa) {
            ventana.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ventana.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            ventana.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** Celular vertical: logo + botones arriba y categorías en una segunda fila. TV: todo en una fila. */
    private fun acomodarBarra(vertical: Boolean) {
        botonesCatalogo(vertical)
        val fila = findViewById<LinearLayout>(R.id.filaBarra)
        val segunda = findViewById<FrameLayout>(R.id.filaCategorias)
        val logo = findViewById<ImageView>(R.id.logoBarra)
        val dp = resources.displayMetrics.density
        val padre = rvCategorias.parent as ViewGroup
        if (vertical && padre !== segunda) {
            padre.removeView(rvCategorias)
            segunda.addView(rvCategorias, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else if (!vertical && padre !== fila) {
            padre.removeView(rvCategorias)
            fila.addView(rvCategorias, 2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (18 * dp).toInt(); marginEnd = (12 * dp).toInt()
            })
        }
        segunda.visibility = if (vertical) View.VISIBLE else View.GONE
        // El nombre «SBC TV» ya está en el ícono: se oculta para que quepan todos los botones.
        findViewById<View>(R.id.marcaTexto).visibility = View.GONE
        // Celular vertical: botones solo con ícono para que quepa el logo.
        listOf(
            R.id.btnTodos to R.string.todos_los_canales,
            R.id.btnCategorias to R.string.categorias,
            R.id.btnFavoritos to R.string.favoritos_boton,
            R.id.btnAdultos to R.string.adultos_boton,
            R.id.btnAyuda to R.string.ayuda,
            R.id.btnBuscar to R.string.buscar,
            R.id.btnComunidad to R.string.comunidad,
            R.id.btnListas to R.string.listas,
        ).forEach { (id, texto) ->
            // En TV, Buscar y Listas van solo con ícono para que quepan todos los botones (y, si hay
            // Películas/Series, también Categorías y Favoritos).
            val hayCatalogo = ::pantallaCatalogo.isInitialized && !pantallaCatalogo.catalogo.vacio
            val soloIcono = vertical || resources.configuration.screenWidthDp < 900 || id == R.id.btnBuscar || id == R.id.btnListas || id == R.id.btnAyuda ||
                id == R.id.btnComunidad || id == R.id.btnAdultos ||
                (hayCatalogo && (id == R.id.btnCategorias || id == R.id.btnFavoritos))
            findViewById<TextView>(id).apply {
                text = if (soloIcono) "" else getString(texto)
                contentDescription = getString(texto)
                compoundDrawablePadding = if (soloIcono) 0 else (8 * dp).toInt()
                // Solo ícono: círculo perfecto (mismo relleno a los cuatro lados). En celular, más compacto.
                val v = ((if (vertical) 7 else 9) * dp).toInt()
                val h = if (soloIcono) v else (16 * dp).toInt()
                setPadding(h, v, if (soloIcono) v else (18 * dp).toInt(), v)
                (layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.marginEnd = ((if (vertical) 5 else 8) * dp).toInt(); layoutParams = lp
                }
            }
        }
        // En vertical el logo ocupa el espacio libre (alineado a la izquierda) y empuja los botones a la derecha.
        logo.scaleType = if (vertical) ImageView.ScaleType.FIT_START else ImageView.ScaleType.FIT_CENTER
        logo.layoutParams = LinearLayout.LayoutParams(
            if (vertical) 0 else (58 * dp).toInt(), ((if (vertical) 48 else 58) * dp).toInt(), if (vertical) 1f else 0f,
        )
        findViewById<View>(R.id.divisorReloj).visibility = if (vertical) View.GONE else View.VISIBLE
        // SBC TV Voz: solo lo que se puede usar sin ver (fuera Comunidad, +18, Transmitir y Eventos deportivos,
        // que es una página web).
        if (BuildConfig.VOZ) {
            listOf(R.id.btnComunidad, R.id.btnAdultos, R.id.btnTransmitir, R.id.secEventos)
                .forEach { findViewById<View>(it).visibility = View.GONE }
        }
    }

    /* ---------------- Listas (fuentes) ---------------- */

    private fun dialogoListas() {
        val actual = seleccionActual()
        val opciones = ArrayList<Pair<String, () -> Unit>>()
        fun marca(clave: String) = if (actual?.clave == clave) "✓ " else "    "
        if (principal.isNotEmpty()) {
            opciones += (marca(PRINCIPAL) + getString(R.string.lista_principal)) to {
                prefs.seleccion = PRINCIPAL; prefs.ultimaCategoria = null; cargarLista()
            }
        }
        prefs.fuentes.forEach { f ->
            opciones += (marca(f.url) + f.nombre) to {
                prefs.seleccion = f.url; prefs.ultimaCategoria = null; cargarLista()
            }
        }
        opciones += getString(R.string.agregar_lista) to { dialogoAgregar(primeraVez = false) }
        opciones += getString(R.string.modo_actual, getString(if (modoTv) R.string.modo_tv else R.string.modo_celular)) to {
            elegirModo(primeraVez = false)
        }
        // Modo Voz: lo enciende un familiar (o se enciende solo si el equipo usa TalkBack).
        if (BuildConfig.VOZ) opciones += getString(R.string.voz_menu, getString(when (vozModo) {
            VOZ_TV -> R.string.voz_modo_tv
            VOZ_CELULAR -> R.string.voz_modo_celular
            else -> R.string.voz_apagado
        })) to { elegirModoVoz() }
        if (voz.activo) opciones += getString(R.string.voz_menu_ayuda) to { voz.anunciar(ayudaVoz()) }
        opciones += getString(R.string.act_buscar, BuildConfig.VERSION_NAME) to { revisarActualizacion(manual = true) }
        if (actual != null) opciones += getString(R.string.actualizar_lista) to { cargarLista() }
        // La lista principal no se puede borrar.
        if (actual != null && actual.clave != PRINCIPAL) opciones += getString(R.string.borrar_lista) to { confirmarBorrar() }
        AlertDialog.Builder(this)
            .setTitle(R.string.listas)
            .setItems(opciones.map { it.first }.toTypedArray()) { _, i -> opciones[i].second() }
            .show().marcarOpcion(opciones.indexOfFirst { it.first.startsWith("✓") }.coerceAtLeast(0))
    }

    @SuppressLint("InflateParams")
    private fun dialogoAgregar(primeraVez: Boolean) {
        ocultarSplash()
        val v = LayoutInflater.from(this).inflate(R.layout.dialogo_lista, null)
        val etNombre = v.findViewById<EditText>(R.id.etNombre)
        val etUrl = v.findViewById<EditText>(R.id.etUrl)
        val d = AlertDialog.Builder(this)
            .setTitle(R.string.agregar_lista)
            .setView(v)
            .setPositiveButton(R.string.guardar, null)
            .setNegativeButton(if (primeraVez) R.string.salir else R.string.cancelar) { _, _ -> if (primeraVez) finish() }
            .setCancelable(!primeraVez)
            .create()
        if (primeraVez) dialogoInicial = d
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val url = etUrl.text.toString().trim()
                if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
                    etUrl.error = getString(R.string.url_invalida)
                    return@setOnClickListener
                }
                val nombre = etNombre.text.toString().trim().ifBlank { getString(R.string.mi_lista) }
                prefs.fuentes = prefs.fuentes.filter { it.url != url } + Fuente(nombre, url)
                prefs.seleccion = url
                prefs.ultimaCategoria = null
                d.dismiss()
                cargarLista()
            }
        }
        d.show()
        d.conVoz()
    }

    private fun confirmarBorrar() {
        val actual = seleccionActual() ?: return
        if (actual.clave == PRINCIPAL) return
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.confirmar_borrar, actual.nombre))
            .setPositiveButton(R.string.borrar) { _, _ ->
                runCatching { archivoCache(actual.clave).delete() }
                prefs.fuentes = prefs.fuentes.filter { it.url != actual.clave }
                prefs.seleccion = null
                player.stop()
                sonando = null
                adCanales.sonando = null
                bienvenida.visibility = View.VISIBLE
                canales = emptyList()
                adCanales.canales = emptyList()
                if (seleccionActual() == null) {
                    tvFuente.text = ""
                    dialogoAgregar(primeraVez = true)
                } else cargarLista()
            }
            .setNegativeButton(R.string.cancelar, null)
            .show().conVoz()
    }

    /* ---------------- Control remoto ---------------- */

    /** Modo Voz celular: los toques pasan primero por el lector táctil propio. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (::explorador.isInitialized && explorador.tocar(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    /**
     * Modo Voz celular, deslizar arriba (+1) o abajo (−1): en pantalla completa cambia de canal; en la lista
     * pasa al canal siguiente o anterior (con desplazamiento). false = el lector pasa al siguiente elemento.
     */
    private fun deslizarConVoz(paso: Int): Boolean {
        if (pantallaCatalogo.visible) return deslizarEnCatalogo(horizontal = false, paso = paso)
        if (panelCategorias.visibility == View.VISIBLE ||
            panelAyuda.visibility == View.VISIBLE || panelSocial.visibility == View.VISIBLE) return false
        if (completa) {
            if (sonando == null) return false
            zapping(paso)
            return true
        }
        if (visibles.isEmpty() || listaWrap.visibility != View.VISIBLE) return false
        val actual = explorador.elegidoVista()?.takeIf { it.parent === lista }?.let { lista.getChildAdapterPosition(it) }
            ?.takeIf { it >= 0 } ?: foco
        // Deslizar hacia arriba = canal siguiente (más abajo en la lista), igual que en pantalla completa.
        val destino = actual + paso
        if (destino !in visibles.indices) { voz.tono(Voz.Tono.ERROR); return true }
        foco = destino
        lista.scrollToPosition(destino)
        lista.post { lista.findViewHolderForAdapterPosition(destino)?.itemView?.let { explorador.elegir(it) } }
        return true
    }

    /**
     * Modo Voz celular en Películas y Series, como con las flechas del control: a los lados recorre la fila
     * (aunque la película no se vea todavía) y arriba/abajo cambia de fila, diciendo el nombre de la fila.
     */
    private fun deslizarEnCatalogo(horizontal: Boolean, paso: Int): Boolean {
        if (!pantallaCatalogo.visible || findViewById<View>(R.id.panelDetalle).visibility == View.VISIBLE) return false
        val filas = findViewById<RecyclerView>(R.id.catFilas)
        val tarjeta = explorador.elegidoVista()?.takeIf { filaDe(it, filas) != null && it !== filas }
        if (tarjeta == null) {
            primeraTarjeta(filas)?.let { explorador.elegir(it, conFila(it, filas)) }
            return true
        }
        val rv = tarjeta.parent as? RecyclerView ?: return false
        if (rv === filas) {
            // Resultados de búsqueda (grilla): a los lados de a uno, arriba/abajo de a una fila de portadas.
            val columnas = (filas.layoutManager as? androidx.recyclerview.widget.GridLayoutManager)?.spanCount ?: 1
            irATarjeta(filas, filas.getChildAdapterPosition(tarjeta) + if (horizontal) paso else paso * columnas) { it }
            return true
        }
        if (horizontal) {
            irATarjeta(rv, rv.getChildAdapterPosition(tarjeta) + paso) { it }
            return true
        }
        val fila = filaDe(tarjeta, filas) ?: return false
        irATarjeta(filas, filas.getChildAdapterPosition(fila) + paso) { f -> primeraTarjeta(f) }
        return true
    }

    /** Lleva la lista a [pos] (la desplaza si hace falta) y elige lo que [elegir] devuelva de esa posición. */
    private fun irATarjeta(rv: RecyclerView, pos: Int, elegir: (View) -> View?) {
        val n = rv.adapter?.itemCount ?: 0
        if (pos < 0 || pos >= n) { voz.tono(Voz.Tono.ERROR); return }
        rv.scrollToPosition(pos)
        var intentos = 0
        val buscar = object : Runnable {
            override fun run() {
                val v = rv.findViewHolderForAdapterPosition(pos)?.itemView
                val destino = v?.let(elegir)
                if (destino != null && destino.isShown) {
                    explorador.elegir(destino, conFila(destino, findViewById(R.id.catFilas)))
                } else if (intentos++ < 8) rv.postDelayed(this, 40)
            }
        }
        rv.post(buscar)
    }

    /** La fila (hijo directo de la lista de filas) que contiene a [v]. */
    private fun filaDe(v: View, filas: RecyclerView): View? {
        var x: View? = v
        while (x != null && x.parent !== filas) x = x.parent as? View
        return x
    }

    /** La primera portada que se puede elegir dentro de [raiz]. */
    private fun primeraTarjeta(raiz: View): View? {
        if (raiz !== findViewById<View>(R.id.catFilas) && raiz.isClickable && raiz.isShown) return raiz
        if (raiz is ViewGroup) for (i in 0 until raiz.childCount) primeraTarjeta(raiz.getChildAt(i))?.let { return it }
        return null
    }

    /** «Agregadas recientemente. Una pareja más tonta, 2014». */
    private fun conFila(tarjeta: View, filas: RecyclerView): String {
        val fila = filaDe(tarjeta, filas)
        val nombreFila = fila?.findViewById<TextView>(R.id.filaTitulo)?.text?.toString()?.takeIf { it.isNotBlank() }
            ?: if (fila is RecyclerView && fila !== tarjeta.parent?.parent) getString(R.string.voz_destacados) else null
        val titulo = Voz.describir(tarjeta)
        // El nombre de la fila solo se dice al cambiar de fila.
        val dicho = if (nombreFila != null && nombreFila != ultimaFilaDicha) "$nombreFila. $titulo" else titulo
        ultimaFilaDicha = nombreFila
        return dicho
    }
    private var ultimaFilaDicha: String? = null

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e)
        val k = e.keyCode
        // En el panel de Comunidad el control remoto solo navega entre sus botones.
        if (panelSocial.visibility == View.VISIBLE || panelCategorias.visibility == View.VISIBLE ||
            panelAyuda.visibility == View.VISIBLE || pantallaCatalogo.visible
        ) return super.dispatchKeyEvent(e)
        // Escribiendo en el buscador: las teclas van al texto; ▼ baja a los resultados.
        if (k == KeyEvent.KEYCODE_MENU) { dialogoListas(); return true }
        if (etBuscar.hasFocus()) {
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && visibles.isNotEmpty()) {
                ocultarTeclado(); enfocar(0); return true
            }
            return super.dispatchKeyEvent(e)
        }
        when (k) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { marcar(k - KeyEvent.KEYCODE_0); return true }
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> { marcar(k - KeyEvent.KEYCODE_NUMPAD_0); return true }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { zapping(1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { zapping(-1); return true }
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE -> {
                sonando?.let {
                    mostrarInfo(it)
                    if (voz.activo) decirQueSeVe(it)
                    else Toast.makeText(this, infoTecnica(), Toast.LENGTH_LONG).show()
                }
                return true
            }
            KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_VOICE_ASSIST -> { abrirBuscador(); return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, KeyEvent.KEYCODE_PROG_GREEN -> { cambiarAudio(); return true }
            KeyEvent.KEYCODE_PROG_YELLOW, KeyEvent.KEYCODE_BOOKMARK -> {
                val c = if (completa) sonando else visibles.getOrNull(foco) ?: sonando
                c?.let { alternarFavorito(it) }
                return true
            }
        }
        if (completa) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP -> { zapping(1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { zapping(-1); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    // Mantener la tecla no repite el aviso. Modo Voz: mantener OK = hablarle a la app.
                    val ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
                    if (e.repeatCount == 0) sonando?.let { mostrarInfo(it); decirQueSeVe(it) }
                    else if (e.repeatCount == 1 && ok && voz.activo) escucharOrden()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    /* ---------------- Ciclo de vida ---------------- */

    /** «SBC TV se cerró la última vez»: muestra el detalle y permite enviarlo para arreglarlo. */
    private fun mostrarError(error: String) {
        if (isFinishing) return
        val dp = resources.displayMetrics.density
        val texto = TextView(this).apply {
            text = error
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(0xFFCFE3F7.toInt())
            setTextIsSelectable(true)
            val p = (16 * dp).toInt(); setPadding(p, p / 2, p, p / 2)
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(texto)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (220 * dp).toInt())
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.error_titulo)
            .setMessage(R.string.error_mensaje)
            .setView(scroll)
            .setPositiveButton(R.string.error_compartir) { _, _ ->
                val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "SBC TV: error")
                    .putExtra(Intent.EXTRA_TEXT, error)
                try { startActivity(Intent.createChooser(i, getString(R.string.error_compartir))) } catch (_: Exception) { }
            }
            .setNegativeButton(R.string.cerrar_aviso, null)
            .show().conVoz()
    }

    private fun programarRevisionActualizacion(espera: Long) {
        handler.removeCallbacks(revisarActualizacionAuto)
        handler.postDelayed(revisarActualizacionAuto, espera)
    }

    private fun revisarActualizacion(manual: Boolean) {
        if (dialogoActualizacion?.isShowing == true) return
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Actualizador.buscar(cliente) } }
            if (r.isSuccess) prefs.ultimaRevisionActualizacion = System.currentTimeMillis()
            val v = r.getOrNull()
            when {
                isFinishing -> Unit
                v == null && manual -> voz.avisar(
                    this@MainActivity,
                    if (r.isSuccess) getString(R.string.act_al_dia, BuildConfig.VERSION_NAME) else getString(R.string.act_sin_conexion),
                    largo = true,
                )
                v == null -> Unit
                !manual && pospuestaEnSesion == v.codigo -> Unit
                else -> mostrarActualizacion(v)
            }
            if (!manual) programarRevisionActualizacion(REVISAR_ACTUALIZACION_MS)
        }
    }

    /** Aviso con el cartel de Boxi: «Actualizar ahora» descarga con avance y abre el instalador. */
    @SuppressLint("InflateParams")
    private fun mostrarActualizacion(v: Actualizador.Version) {
        val vista = LayoutInflater.from(this).inflate(R.layout.dialogo_actualizacion, null)
        val cartel = vista.findViewById<ImageView>(R.id.cartel)
        val avance = vista.findViewById<ProgressBar>(R.id.actAvance)
        val estadoAct = vista.findViewById<TextView>(R.id.actEstado)
        val botones = vista.findViewById<View>(R.id.actBotones)
        val ahora = vista.findViewById<TextView>(R.id.actAhora)
        vista.findViewById<TextView>(R.id.actTitulo).text = getString(R.string.act_titulo, v.nombre)
        vista.findViewById<TextView>(R.id.actNotas).text = v.notas.ifBlank { getString(R.string.act_notas_defecto) }
        val dp = resources.displayMetrics.density
        cartel.layoutParams.height = ((if (esVertical()) 170 else 210) * dp).toInt()
        // Cartel liviano: se decodifica chico (en gama baja, aún más) y sin imágenes de respaldo pesadas.
        if (v.cartel.startsWith("https://")) {
            cartel.load(v.cartel) {
                crossfade(false)
                if (gamaBaja) size(480, 270) else size(960, 540)
            }
        } else {
            cartel.visibility = View.GONE
        }
        val d = AlertDialog.Builder(this).setView(vista).create()
        dialogoActualizacion = d
        vista.findViewById<View>(R.id.actLuego).setOnClickListener {
            pospuestaEnSesion = v.codigo
            d.dismiss()
        }
        ahora.setOnClickListener {
            botones.visibility = View.GONE
            avance.visibility = View.VISIBLE
            avance.progress = 0
            estadoAct.visibility = View.VISIBLE
            estadoAct.text = getString(R.string.act_descargando, 0)
            d.setCancelable(false)
            lifecycleScope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        Actualizador.descargar(this@MainActivity, cliente, v) { p ->
                            runOnUiThread {
                                // Modo Voz: el avance se dice cada 25 %.
                                if (p / 25 != avance.progress / 25) voz.anunciar(getString(R.string.act_descargando, p))
                                avance.progress = p; estadoAct.text = getString(R.string.act_descargando, p)
                            }
                        }
                    }
                }
                d.setCancelable(true)
                r.onSuccess { apk ->
                    estadoAct.text = getString(R.string.act_instalando)
                    voz.anunciar(estadoAct.text.toString())
                    instalar(apk)
                    botones.visibility = View.VISIBLE
                    avance.visibility = View.GONE
                    ahora.setText(R.string.act_ahora)
                    ahora.requestFocus()
                }.onFailure { e ->
                    estadoAct.text = getString(R.string.act_error, e.message ?: e.javaClass.simpleName)
                    voz.anunciar(estadoAct.text.toString())
                    avance.visibility = View.GONE
                    botones.visibility = View.VISIBLE
                    ahora.setText(R.string.act_reintentar)
                    ahora.requestFocus()
                }
            }
        }
        d.setOnShowListener { ahora.requestFocus() }
        d.show()
        d.conVoz()
        voz.anunciar(listOf(getString(R.string.act_titulo, v.nombre), v.notas).filter { it.isNotBlank() }.joinToString(". "), interrumpir = false)
    }

    private fun instalar(apk: File) {
        if (!Actualizador.puedeInstalar(this)) {
            // Android 8+: primero hay que permitir que SBC TV instale apps (una sola vez).
            apkPendiente = apk
            voz.avisar(this, getString(R.string.act_permiso), largo = true)
            try { startActivity(Actualizador.intentPermiso(this)); return } catch (_: Exception) { }
        }
        apkPendiente = null
        try {
            startActivity(Actualizador.intentInstalar(this, apk))
        } catch (e: Exception) {
            voz.avisar(this, getString(R.string.act_error, e.message ?: ""), largo = true)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::transmision.isInitialized) transmision.alReanudar()
        if (::pantallaCatalogo.isInitialized) pantallaCatalogo.refrescar()
        // Volvió de la pantalla de permisos: si ya se puede, se instala la actualización descargada.
        apkPendiente?.let { apk -> if (Actualizador.puedeInstalar(this) && apk.exists()) instalar(apk) }
    }

    override fun onStart() {
        super.onStart()
        alAbrir = true
        programarRevisionActualizacion(2_500)
        // Mientras se transmite a la TV, el celular no reproduce.
        // SBC TV Voz: al volver de una película a Películas/Series, la TV sigue en silencio hasta salir.
        val enCatalogo = BuildConfig.VOZ && ::pantallaCatalogo.isInitialized && pantallaCatalogo.visible
        if (sonando != null && !enCatalogo && !(::transmision.isInitialized && transmision.transmitiendo)) { player.prepare(); player.play() }
        // Al volver a la app se revisa el panel; luego cada 15 minutos.
        handler.removeCallbacks(revisarPanel)
        if (iniciado) revisarPanel.run() else handler.postDelayed(revisarPanel, REVISAR_PANEL_MS)
    }

    override fun onPause() {
        super.onPause()
        if (::transmision.isInitialized) transmision.alPausar()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(reintentar)
        handler.removeCallbacks(vigilarCarga)
        handler.removeCallbacks(vigilarVideo)
        handler.removeCallbacks(revisarPanel)
        handler.removeCallbacks(revisarActualizacionAuto)
        handler.removeCallbacks(avisoCargando)
        voz.callar()
        // stop (no solo pausa): libera el búfer del canal en vivo mientras se ve una película.
        player.stop()
    }

    @Deprecated("Se usa para el permiso de guardar descargas en Android 9 o anterior")
    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        GuardarVideos.alResponderPermiso(this, requestCode, grantResults)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        voz.apagar()
        player.release()
        super.onDestroy()
    }
}
