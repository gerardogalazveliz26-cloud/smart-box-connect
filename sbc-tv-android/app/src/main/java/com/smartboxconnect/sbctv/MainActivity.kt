package com.smartboxconnect.sbctv

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.res.Configuration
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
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
        private const val TODAS = "Todos"
        private const val FAVORITOS = "★ Favoritos"
        private const val UA = "SBCTV/1.0 (Linux; Android) ExoPlayer"
        private const val REINTENTO_MS = 5_000L
        private const val CARGA_MAX_MS = 20_000L
    }

    private lateinit var prefs: Prefs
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
    private var marcado = ""
    private var busqueda = ""
    private var favoritos: Set<String> = emptySet()

    private val ocultarInfo = Runnable { info.visibility = View.GONE }
    private val reintentar = Runnable { sonando?.let { estado(getString(R.string.reconectando)); reproducir(it, true) } }
    private val vigilarCarga = Runnable {
        if (player.playbackState == Player.STATE_BUFFERING) reintentar.run()
    }
    private val irAMarcado = Runnable { confirmarMarcado() }
    private val reloj = object : Runnable {
        override fun run() {
            val c = Calendar.getInstance()
            tvReloj.text = String.format("%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
            handler.postDelayed(this, 15_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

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

        adCanales = CanalesAdapter(
            alElegir = { pos -> elegir(pos) },
            alEnfocar = { pos -> foco = pos },
            alMantener = { pos -> visibles.getOrNull(pos)?.let { alternarFavorito(it) } },
            esFavorito = { c -> c.url in favoritos },
        )
        lista.layoutManager = LinearLayoutManager(this)
        lista.adapter = adCanales
        lista.itemAnimator = null

        adCategorias = CategoriasAdapter { pos -> cambiarCategoria(pos) }
        rvCategorias.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvCategorias.adapter = adCategorias
        rvCategorias.itemAnimator = null

        findViewById<View>(R.id.btnListas).setOnClickListener { dialogoListas() }
        findViewById<View>(R.id.btnBuscar).setOnClickListener {
            if (etBuscar.visibility == View.VISIBLE) cerrarBuscador() else abrirBuscador()
        }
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

        crearPlayer()

        onBackPressedDispatcher.addCallback(this) {
            when {
                completa -> pantallaCompleta(false)
                etBuscar.visibility == View.VISIBLE -> cerrarBuscador()
                else -> finish()
            }
        }

        aplicarDisposicion()
        reloj.run()

        estado(getString(R.string.cargando_lista))
        lifecycleScope.launch {
            // Lista precargada: primero la del archivo de configuración del repo (se puede cambiar sin
            // reinstalar); si no se puede leer, la que viene dentro del APK.
            val remota = withContext(Dispatchers.IO) { leerConfig() }
            val precargada = remota ?: BuildConfig.LISTA_PREDETERMINADA.takeIf { it.isNotBlank() }
                ?.let { Fuente(BuildConfig.LISTA_NOMBRE.ifBlank { getString(R.string.mi_lista) }, it) }
            precargada?.let { aplicarPrecargada(it) }
            if (prefs.fuentes.isEmpty()) {
                estado(getString(R.string.sin_lista))
                dialogoAgregar(primeraVez = true)
            } else {
                cargarLista()
            }
        }
    }

    /** Lee updates/sbc-tv-config.json: {"enabled": true, "nombre": "...", "url": "..."}. */
    private fun leerConfig(): Fuente? = runCatching {
        val req = Request.Builder().url(BuildConfig.CONFIG_URL).header("Cache-Control", "no-cache").build()
        clienteRapido.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = org.json.JSONObject(r.body?.string().orEmpty())
            val url = o.optString("url").trim()
            if (!o.optBoolean("enabled", true) || !url.startsWith("http", ignoreCase = true)) return null
            Fuente(o.optString("nombre").ifBlank { getString(R.string.mi_lista) }, url)
        }
    }.getOrNull()

    /**
     * Agrega o actualiza la lista precargada sin tocar las listas que agregó el usuario.
     * Si el usuario la borró, no se vuelve a agregar (salvo que cambie la URL).
     */
    private fun aplicarPrecargada(f: Fuente) {
        val anterior = prefs.precargada
        val lista = prefs.fuentes.toMutableList()
        val i = lista.indexOfFirst { it.url == anterior }
        when {
            i >= 0 -> lista[i] = f
            lista.any { it.url == f.url } -> Unit
            f.url == prefs.precargadaBorrada -> Unit
            else -> {
                lista.add(0, f)
                if (lista.size > 1) prefs.actual = prefs.actual + 1
            }
        }
        prefs.fuentes = lista
        prefs.precargada = f.url
    }

    /* ---------------- Reproductor ---------------- */

    private fun crearPlayer() {
        http = OkHttpDataSource.Factory(cliente).setUserAgent(UA)
        val extractores = DefaultExtractorsFactory().setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        )
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http), extractores))
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.playWhenReady = true
        video.player = player
        video.useController = false
        video.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        video.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> {
                        estado(getString(R.string.cargando))
                        handler.removeCallbacks(vigilarCarga)
                        handler.postDelayed(vigilarCarga, CARGA_MAX_MS)
                    }
                    Player.STATE_READY -> {
                        handler.removeCallbacks(vigilarCarga)
                        handler.removeCallbacks(reintentar)
                        estado(null)
                    }
                    Player.STATE_ENDED -> programarReintento()
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                estado(getString(R.string.sin_senal))
                programarReintento()
            }
        })
    }

    private fun programarReintento() {
        handler.removeCallbacks(reintentar)
        handler.postDelayed(reintentar, REINTENTO_MS)
    }

    private fun reproducir(c: Canal, esReintento: Boolean = false) {
        handler.removeCallbacks(reintentar)
        handler.removeCallbacks(vigilarCarga)
        val anterior = sonando
        sonando = c
        adCanales.sonando = c
        if (!esReintento) {
            mostrarInfo(c)
            prefs.ultimoCanal = c.numero
        }
        estado(getString(R.string.cargando_canal, c.nombre))

        http.setUserAgent(c.userAgent.ifBlank { UA })
        http.setDefaultRequestProperties(
            if (c.referer.isNotBlank()) mapOf("Referer" to c.referer) else emptyMap()
        )
        val item = MediaItem.Builder().setUri(c.url).apply {
            if (c.url.contains("m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8)
        }.build()
        if (anterior !== c || esReintento) {
            player.stop()
            player.setMediaItem(item)
        }
        player.prepare()
        player.play()
    }

    /* ---------------- Lista ---------------- */

    private fun archivoCache(url: String) = File(filesDir, "lista_${url.hashCode()}.txt")

    private fun descargar(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        cliente.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
            return r.body?.string().orEmpty()
        }
    }

    private fun pareceHtml(t: String): Boolean {
        val inicio = t.trimStart().take(500).lowercase()
        return inicio.startsWith("<!doctype") || inicio.startsWith("<html") || inicio.contains("<head") || inicio.contains("<body")
    }

    private fun cargarLista() {
        val fuente = prefs.fuenteActual ?: return dialogoAgregar(primeraVez = true)
        tvFuente.text = fuente.nombre
        favoritos = prefs.favoritos(fuente.url)
        estado(getString(R.string.cargando_lista))
        lifecycleScope.launch {
            var error = R.string.error_lista
            val resultado = withContext(Dispatchers.IO) {
                val cache = archivoCache(fuente.url)
                val descargado = runCatching { descargar(fuente.url) }.getOrNull()
                // Solo se guarda en caché si de verdad es una lista con canales.
                val desdeRed = descargado?.let { t ->
                    runCatching { Lista.parsear(t) }.getOrNull()?.takeIf { it.isNotEmpty() }
                        ?.also { runCatching { cache.writeText(t) } }
                }
                desdeRed ?: run {
                    if (descargado != null) {
                        error = if (pareceHtml(descargado)) R.string.error_no_es_lista else R.string.error_formato
                    }
                    runCatching { Lista.parsear(cache.readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }
                }
            }
            if (resultado == null) {
                estado(getString(error))
                mostrarVacio(false)
                return@launch
            }
            canales = resultado
            categorias = listOf(TODAS, FAVORITOS) + canales.map { it.categoria }.distinct()
                .filter { it != TODAS && it != FAVORITOS }
            catActual = categorias.indexOf(prefs.ultimaCategoria).coerceAtLeast(0)
            adCategorias.categorias = categorias
            adCategorias.activa = catActual
            mostrarCategoria(enfocar = true)
            estado(if (canales.isEmpty()) getString(R.string.lista_vacia) else getString(R.string.elige_canal))

            canales.firstOrNull { it.numero == prefs.ultimoCanal }?.let { c ->
                visibles.indexOf(c).takeIf { it >= 0 }?.let { enfocar(it) }
                reproducir(c)
            }
        }
    }

    private fun mostrarVacio(si: Boolean) {
        tvVacio.visibility = if (si) View.VISIBLE else View.GONE
    }

    /** Minúsculas y sin tildes, para que «cancion» encuentre «Canción». */
    private fun normalizar(t: String): String =
        Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

    private fun mostrarCategoria(enfocar: Boolean) {
        val cat = categorias.getOrNull(catActual) ?: TODAS
        val q = normalizar(busqueda)
        visibles = when {
            q.isNotEmpty() -> canales.filter { normalizar(it.nombre).contains(q) || it.numero.toString() == q }
            cat == TODAS -> canales
            cat == FAVORITOS -> canales.filter { it.url in favoritos }
            else -> canales.filter { it.categoria == cat }
        }
        adCanales.canales = visibles
        tvVacio.text = when {
            q.isNotEmpty() -> getString(R.string.sin_resultados, busqueda.trim())
            cat == FAVORITOS -> getString(R.string.sin_favoritos)
            else -> getString(R.string.sin_canales)
        }
        mostrarVacio(visibles.isEmpty() && canales.isNotEmpty())
        foco = 0
        rvCategorias.scrollToPosition(catActual)
        if (enfocar && visibles.isNotEmpty()) {
            val i = sonando?.let { visibles.indexOf(it) }?.takeIf { it >= 0 } ?: 0
            enfocar(i)
        }
    }

    private fun cambiarCategoria(i: Int) {
        if (categorias.isEmpty()) return
        if (busqueda.isNotEmpty() || etBuscar.visibility == View.VISIBLE) cerrarBuscador(enfocarLista = false)
        catActual = (i + categorias.size) % categorias.size
        adCategorias.activa = catActual
        prefs.ultimaCategoria = categorias[catActual]
        mostrarCategoria(enfocar = lista.hasFocus() || !rvCategorias.hasFocus())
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
        if (canales.isEmpty()) return
        val i = sonando?.let { canales.indexOf(it) } ?: -1
        val c = canales[((i + paso) % canales.size + canales.size) % canales.size]
        reproducir(c)
        visibles.indexOf(c).takeIf { it >= 0 }?.let { if (!completa) enfocar(it) else foco = it }
    }

    private fun marcar(digito: Int) {
        marcado = (marcado + digito).takeLast(4)
        tvMarcado.text = marcado
        tvMarcado.visibility = View.VISIBLE
        handler.removeCallbacks(irAMarcado)
        handler.postDelayed(irAMarcado, 1_500)
    }

    private fun confirmarMarcado() {
        val n = marcado.toIntOrNull()
        marcado = ""
        tvMarcado.visibility = View.GONE
        val c = canales.firstOrNull { it.numero == n }
        if (c == null) {
            Toast.makeText(this, getString(R.string.no_existe, n ?: 0), Toast.LENGTH_SHORT).show()
            return
        }
        reproducir(c)
        visibles.indexOf(c).takeIf { it >= 0 }?.let { if (!completa) enfocar(it) }
    }

    /* ---------------- Favoritos ---------------- */

    private fun alternarFavorito(c: Canal) {
        val fuente = prefs.fuenteActual ?: return
        val agregar = c.url !in favoritos
        favoritos = if (agregar) favoritos + c.url else favoritos - c.url
        prefs.guardarFavoritos(fuente.url, favoritos)
        Toast.makeText(
            this,
            getString(if (agregar) R.string.fav_agregado else R.string.fav_quitado, c.nombre),
            Toast.LENGTH_SHORT,
        ).show()
        if (categorias.getOrNull(catActual) == FAVORITOS && busqueda.isEmpty()) {
            val f = foco
            mostrarCategoria(enfocar = false)
            if (visibles.isNotEmpty() && !completa) enfocar(f.coerceAtMost(visibles.size - 1))
        } else {
            adCanales.refrescar(c)
        }
        if (c == sonando && (completa || info.visibility == View.VISIBLE)) mostrarInfo(c)
    }

    /* ---------------- Buscador ---------------- */

    private fun abrirBuscador() {
        if (completa) pantallaCompleta(false)
        etBuscar.visibility = View.VISIBLE
        etBuscar.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .showSoftInput(etBuscar, InputMethodManager.SHOW_IMPLICIT)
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

    private fun estado(texto: String?) {
        tvEstado.text = texto.orEmpty()
        tvEstado.visibility = if (texto.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun mostrarInfo(c: Canal) {
        tvInfoNum.text = c.numero.toString()
        tvInfoNombre.text = if (c.url in favoritos) "★ ${c.nombre}" else c.nombre
        info.visibility = View.VISIBLE
        handler.removeCallbacks(ocultarInfo)
        handler.postDelayed(ocultarInfo, 4_000)
    }

    private fun esVertical() = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    private fun pantallaCompleta(si: Boolean) {
        completa = si
        if (si) {
            // En celular, el video completo se ve en horizontal.
            if (esVertical()) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            sonando?.let { mostrarInfo(it) }
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        aplicarDisposicion()
        if (!si) enfocar(foco.coerceIn(0, (visibles.size - 1).coerceAtLeast(0)))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        aplicarDisposicion()
    }

    /** TV/horizontal: lista a la izquierda y video a la derecha. Celular vertical: video arriba y lista abajo. */
    private fun aplicarDisposicion() {
        val vertical = esVertical()
        val dp = resources.displayMetrics.density
        val margen = if (completa || vertical) 0 else (16 * dp).toInt()

        barra.visibility = if (completa) View.GONE else View.VISIBLE
        tvReloj.visibility = if (vertical) View.GONE else View.VISIBLE
        listaWrap.visibility = if (completa) View.GONE else View.VISIBLE
        pantalla.setBackgroundResource(if (completa || vertical) R.color.negro else R.drawable.marco_video)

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
            listaWrap.layoutParams = LinearLayout.LayoutParams(MP, 0, 1f)
        } else {
            cuerpo.orientation = LinearLayout.HORIZONTAL
            listaWrap.layoutParams = LinearLayout.LayoutParams(0, MP, 0.34f)
            pantalla.layoutParams = LinearLayout.LayoutParams(0, MP, if (completa) 1f else 0.66f).apply {
                setMargins(margen, margen, margen, margen)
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

    /* ---------------- Listas (fuentes) ---------------- */

    private fun dialogoListas() {
        val fuentes = prefs.fuentes
        val opciones = fuentes.mapIndexed { i, f -> (if (i == prefs.actual) "✓ " else "    ") + f.nombre } +
            listOf(getString(R.string.agregar_lista)) +
            (if (fuentes.isNotEmpty()) listOf(getString(R.string.actualizar_lista), getString(R.string.borrar_lista)) else emptyList())
        AlertDialog.Builder(this)
            .setTitle(R.string.listas)
            .setItems(opciones.toTypedArray()) { _, i ->
                when {
                    i < fuentes.size -> { prefs.actual = i; cargarLista() }
                    i == fuentes.size -> dialogoAgregar(primeraVez = false)
                    i == fuentes.size + 1 -> cargarLista()
                    else -> confirmarBorrar()
                }
            }
            .show()
    }

    @SuppressLint("InflateParams")
    private fun dialogoAgregar(primeraVez: Boolean) {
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
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val url = etUrl.text.toString().trim()
                if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
                    etUrl.error = getString(R.string.url_invalida)
                    return@setOnClickListener
                }
                val nombre = etNombre.text.toString().trim().ifBlank { getString(R.string.mi_lista) }
                prefs.fuentes = prefs.fuentes + Fuente(nombre, url)
                prefs.actual = prefs.fuentes.size - 1
                prefs.ultimaCategoria = null
                d.dismiss()
                cargarLista()
            }
        }
        d.show()
    }

    private fun confirmarBorrar() {
        val f = prefs.fuenteActual ?: return
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.confirmar_borrar, f.nombre))
            .setPositiveButton(R.string.borrar) { _, _ ->
                runCatching { archivoCache(f.url).delete() }
                if (f.url == prefs.precargada) prefs.precargadaBorrada = f.url
                val todas = prefs.fuentes
                val borrar = prefs.actual.coerceIn(0, todas.size - 1)
                prefs.fuentes = todas.filterIndexed { i, _ -> i != borrar }
                prefs.actual = 0
                player.stop()
                sonando = null
                adCanales.sonando = null
                canales = emptyList()
                adCanales.canales = emptyList()
                if (prefs.fuentes.isEmpty()) {
                    tvFuente.text = ""
                    dialogoAgregar(primeraVez = true)
                } else cargarLista()
            }
            .setNegativeButton(R.string.cancelar, null)
            .show()
    }

    /* ---------------- Control remoto ---------------- */

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e)
        val k = e.keyCode
        // Escribiendo en el buscador: las teclas van al texto; ▼ baja a los resultados.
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
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE -> { sonando?.let { mostrarInfo(it) }; return true }
            KeyEvent.KEYCODE_MENU -> { dialogoListas(); return true }
            KeyEvent.KEYCODE_SEARCH -> { abrirBuscador(); return true }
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
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { sonando?.let { mostrarInfo(it) }; return true }
            }
        } else if (lista.hasFocus()) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { cambiarCategoria(catActual - 1); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { cambiarCategoria(catActual + 1); return true }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    /* ---------------- Ciclo de vida ---------------- */

    override fun onStart() {
        super.onStart()
        if (sonando != null) { player.prepare(); player.play() }
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(reintentar)
        handler.removeCallbacks(vigilarCarga)
        player.pause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player.release()
        super.onDestroy()
    }
}
