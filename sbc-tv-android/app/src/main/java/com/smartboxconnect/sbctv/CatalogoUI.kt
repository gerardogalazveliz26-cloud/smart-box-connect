package com.smartboxconnect.sbctv

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.text.Normalizer

/** Portadas (2:3) de películas o series. [ancho] en píxeles; [avance] 0-100 o -1 sin barra. */
class TarjetasAdapter(
    private val ancho: Int,
    private val animar: Boolean,
    private val avance: (Titulo) -> Int,
    private val alElegir: (Titulo) -> Unit,
) : RecyclerView.Adapter<TarjetasAdapter.VH>() {

    var items: List<Titulo> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val marco: View = v.findViewById(R.id.tarMarco)
        val poster: ImageView = v.findViewById(R.id.tarPoster)
        val sinImagen: TextView = v.findViewById(R.id.tarSinImagen)
        val nota: TextView = v.findViewById(R.id.tarNota)
        val barra: ProgressBar = v.findViewById(R.id.tarProgreso)
        val nombre: TextView = v.findViewById(R.id.tarNombre)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_tarjeta, parent, false))
        vh.marco.layoutParams = vh.marco.layoutParams.apply { width = ancho; height = ancho * 3 / 2 }
        vh.nombre.layoutParams = vh.nombre.layoutParams.apply { width = ancho }
        vh.itemView.setOnClickListener { items.getOrNull(vh.bindingAdapterPosition)?.let(alElegir) }
        if (animar) vh.itemView.setOnFocusChangeListener { v, f ->
            v.animate().scaleX(if (f) 1.07f else 1f).scaleY(if (f) 1.07f else 1f).setDuration(120).start()
        }
        return vh
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val t = items[pos]
        h.nombre.text = t.nombre
        h.sinImagen.text = t.nombre
        if (t.poster.isNotBlank()) {
            h.poster.load(t.poster) { size(ancho, ancho * 3 / 2); crossfade(animar) }
        } else {
            h.poster.dispose(); h.poster.setImageDrawable(null)
        }
        val nota = t.rating.toDoubleOrNull()?.takeIf { it > 0 }
        h.nota.visibility = if (nota != null) View.VISIBLE else View.GONE
        if (nota != null) h.nota.text = "★ " + (if (nota > 10) "%.0f".format(nota / 10) else "%.1f".format(nota)).replace(".0", "")
        val p = avance(t)
        h.barra.visibility = if (p >= 0) View.VISIBLE else View.GONE
        if (p >= 0) h.barra.progress = p
    }
}

/** Filas del catálogo: carrusel de destacados arriba y luego filas horizontales de portadas. */
class FilasAdapter(
    private val anchoTarjeta: Int,
    private val anchoHero: Int,
    private val altoHero: Int,
    private val animar: Boolean,
    private val avance: (Titulo) -> Int,
    private val alElegir: (Titulo) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    class Fila(val titulo: String, val items: List<Titulo>, val destacados: Boolean = false)

    var filas: List<Fila> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    private val pool = RecyclerView.RecycledViewPool().apply { setMaxRecycledViews(0, 40) }

    class FilaVH(v: View) : RecyclerView.ViewHolder(v) {
        val titulo: TextView = v.findViewById(R.id.filaTitulo)
        val cuenta: TextView = v.findViewById(R.id.filaCuenta)
        val lista: RecyclerView = v.findViewById(R.id.filaLista)
    }

    class HeroVH(val lista: RecyclerView) : RecyclerView.ViewHolder(lista)

    override fun getItemViewType(position: Int) = if (filas[position].destacados) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 1) {
            val rv = RecyclerView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                layoutManager = LinearLayoutManager(parent.context, LinearLayoutManager.HORIZONTAL, false)
                clipToPadding = false
                setPadding(6, 8, 40, 8)
                itemAnimator = null
                adapter = HeroAdapter()
            }
            LinearSnapHelper().attachToRecyclerView(rv)
            return HeroVH(rv)
        }
        val vh = FilaVH(LayoutInflater.from(parent.context).inflate(R.layout.item_fila, parent, false))
        vh.lista.layoutManager = LinearLayoutManager(parent.context, LinearLayoutManager.HORIZONTAL, false).apply {
            initialPrefetchItemCount = 6
        }
        vh.lista.setRecycledViewPool(pool)
        vh.lista.itemAnimator = null
        vh.lista.adapter = TarjetasAdapter(anchoTarjeta, animar, avance, alElegir)
        return vh
    }

    override fun getItemCount() = filas.size

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
        val f = filas[pos]
        when (h) {
            is HeroVH -> (h.lista.adapter as HeroAdapter).items = f.items
            is FilaVH -> {
                h.titulo.text = f.titulo
                h.cuenta.text = if (f.items.size > 1) f.items.size.toString() else ""
                (h.lista.adapter as TarjetasAdapter).items = f.items
                h.lista.scrollToPosition(0)
            }
        }
    }

    private inner class HeroAdapter : RecyclerView.Adapter<HeroAdapter.VH>() {
        var items: List<Titulo> = emptyList()
            set(v) { field = v; notifyDataSetChanged() }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val imagen: ImageView = v.findViewById(R.id.heroImagen)
            val nombre: TextView = v.findViewById(R.id.heroNombre)
            val meta: TextView = v.findViewById(R.id.heroMeta)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_hero, parent, false)
            v.layoutParams = v.layoutParams.apply { width = anchoHero; height = altoHero }
            val vh = VH(v)
            v.setOnClickListener { items.getOrNull(vh.bindingAdapterPosition)?.let(alElegir) }
            if (animar) v.setOnFocusChangeListener { x, f -> x.animate().scaleX(if (f) 1.04f else 1f).scaleY(if (f) 1.04f else 1f).setDuration(140).start() }
            return vh
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val t = items[pos]
            h.nombre.text = t.nombre
            h.meta.text = listOf(t.anio, t.categoria).filter { it.isNotBlank() }.joinToString(" · ")
            if (t.poster.isNotBlank()) h.imagen.load(t.poster) { size(anchoHero, altoHero); crossfade(animar) }
            else { h.imagen.dispose(); h.imagen.setImageDrawable(null) }
        }
    }
}

/**
 * Pantallas de Películas y Series (catálogo + ficha). Solo existen si las listas traen películas o series.
 */
class PantallaCatalogo(
    private val act: AppCompatActivity,
    private val cliente: OkHttpClient,
    private val gamaBaja: Boolean,
    /** Se llama al cerrar el catálogo; el parámetro dice si era el de +18. */
    private val alCerrar: (Boolean) -> Unit = {},
) {
    private val panel: View = act.findViewById(R.id.panelCatalogo)
    private val detalle: View = act.findViewById(R.id.panelDetalle)
    private val filas: RecyclerView = act.findViewById(R.id.catFilas)
    private val vacio: TextView = act.findViewById(R.id.catVacio)
    private val buscar: EditText = act.findViewById(R.id.catBuscar)
    private val progreso = Progreso(act)
    private val dp = act.resources.displayMetrics.density

    var catalogo: Catalogo = Catalogo.VACIO
        set(v) { field = v; if (panel.visibility == View.VISIBLE && !modoAdultos) pintar() }
    /** Películas y videos +18: solo se ven desde el apartado +18, con clave. */
    var adultos: Catalogo = Catalogo.VACIO
        set(v) { field = v; if (panel.visibility == View.VISIBLE && modoAdultos) pintar() }
    private var modoAdultos = false
    private val fuente get() = if (modoAdultos) adultos else catalogo
    private var series = false
    private var abierto: Titulo? = null
    private var tarjetaOrigen: View? = null
    private var vistos: List<Progreso.Visto> = emptyList()

    private lateinit var adFilas: FilasAdapter
    private lateinit var adResultados: TarjetasAdapter

    init {
        act.findViewById<View>(R.id.btnCerrarCatalogo).setOnClickListener { cerrar() }
        act.findViewById<View>(R.id.btnCerrarDetalle).setOnClickListener { cerrarDetalle() }
        buscar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) { if (panel.visibility == View.VISIBLE) pintar() }
        })
        buscar.setOnEditorActionListener { _, accion, _ ->
            if (accion == EditorInfo.IME_ACTION_SEARCH || accion == EditorInfo.IME_ACTION_DONE) {
                (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(buscar.windowToken, 0)
                filas.requestFocus(); true
            } else false
        }
        // TV Box: OK con el control sobre el buscador abre el teclado (muchos equipos no lo abren solos).
        Teclado.alPulsarOk(buscar, act)
        filas.itemAnimator = null
    }

    val visible get() = panel.visibility == View.VISIBLE

    /** Avisos para el Modo Voz: al entrar (true = series), al salir y al abrir la ficha de un título. */
    var alAbrir: ((series: Boolean) -> Unit)? = null
    var alSalir: (() -> Unit)? = null
    var alAbrirFicha: ((Titulo) -> Unit)? = null

    /** Tamaños según la pantalla: celular vertical (3 portadas a lo ancho) o TV/horizontal. */
    private fun medidas(): Triple<Int, Int, Int> {
        val ancho = act.resources.displayMetrics.widthPixels
        val vertical = act.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        val tarjeta = if (vertical) ((ancho - 60 * dp) / 3.3f).toInt() else (128 * dp).toInt()
        val heroAncho = if (vertical) (ancho * 0.62f).toInt() else (230 * dp).toInt()
        return Triple(tarjeta, heroAncho, heroAncho * 3 / 2)
    }

    private fun avanceDe(t: Titulo): Int {
        val v = vistos.firstOrNull { it.tituloId == t.id } ?: return -1
        return if (v.duracion > 0) (v.posicion * 100 / v.duracion).toInt().coerceIn(1, 99) else -1
    }

    fun abrir(series: Boolean, adultos: Boolean = false) {
        this.series = series
        modoAdultos = adultos
        val (tarjeta, heroAncho, heroAlto) = medidas()
        adFilas = FilasAdapter(tarjeta, heroAncho, heroAlto, !gamaBaja, ::avanceDe, ::abrirDetalle)
        adResultados = TarjetasAdapter(tarjeta, !gamaBaja, ::avanceDe, ::abrirDetalle)
        val vertical = act.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        act.findViewById<TextView>(R.id.catTitulo).apply {
            if (adultos) setText(R.string.adultos_catalogo_titulo) else setText(if (series) R.string.series else R.string.peliculas)
            textSize = if (vertical) 19f else 24f
        }
        act.findViewById<ImageView>(R.id.catIcono).apply {
            setImageResource(if (adultos) R.drawable.ic_candado else if (series) R.drawable.ic_cat_series else R.drawable.ic_cat_peliculas)
            // Celular vertical: sin el ícono, para que el buscador tenga espacio.
            visibility = if (vertical) View.GONE else View.VISIBLE
        }
        buscar.hint = act.getString(if (vertical) R.string.buscar else R.string.cat_buscar)
        act.findViewById<View>(R.id.catCabecera).setPadding(((if (vertical) 16 else 28) * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
        filas.setPadding(((if (vertical) 12 else 22) * dp).toInt(), 0, 0, (28 * dp).toInt())
        buscar.setText("")
        val yaAbierto = panel.visibility == View.VISIBLE
        panel.visibility = View.VISIBLE
        pintar()
        if (!yaAbierto) alAbrir?.invoke(series)
        filas.post { filas.requestFocus() }
    }

    fun cerrar() {
        val estabaAbierto = panel.visibility == View.VISIBLE
        val eraAdultos = modoAdultos && estabaAbierto
        detalle.visibility = View.GONE
        panel.visibility = View.GONE
        abierto = null
        if (eraAdultos) { modoAdultos = false; alCerrar(true) }
        if (estabaAbierto) alSalir?.invoke()
    }

    /** Atrás: primero cierra la ficha, luego el catálogo. Devuelve false si no había nada abierto. */
    fun atras(): Boolean = when {
        detalle.visibility == View.VISIBLE -> { cerrarDetalle(); true }
        panel.visibility == View.VISIBLE -> { cerrar(); true }
        else -> false
    }

    /** Al volver del reproductor: «Seguir viendo» y la barra de avance al día. */
    fun refrescar() {
        if (panel.visibility != View.VISIBLE) return
        if (detalle.visibility == View.VISIBLE) abierto?.let { mostrarDetalle(it, recargar = false) } else pintar()
    }

    private fun normal(t: String) = Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").trim()

    private fun pintar() {
        vistos = progreso.vistos()
        val todos = when {
            modoAdultos -> fuente.peliculas + fuente.series
            series -> catalogo.series
            else -> catalogo.peliculas
        }
        val q = normal(buscar.text?.toString().orEmpty())
        if (q.isNotEmpty()) {
            val res = todos.filter { normal(it.nombre).contains(q) }.take(300)
            val (tarjeta, _, _) = medidas()
            val columnas = ((filas.width.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels) / (tarjeta + 14 * dp)).toInt().coerceAtLeast(2)
            filas.layoutManager = GridLayoutManager(act, columnas)
            filas.adapter = adResultados
            adResultados.items = res
            vacio.visibility = if (res.isEmpty()) View.VISIBLE else View.GONE
            vacio.text = act.getString(R.string.cat_sin_resultados, buscar.text.toString().trim())
            return
        }
        vacio.visibility = View.GONE
        val salida = ArrayList<FilasAdapter.Fila>()
        val recientes = todos.filter { it.agregado > 0 }.sortedByDescending { it.agregado }
        val destacados = (recientes.ifEmpty { todos }).filter { it.poster.isNotBlank() }.take(10)
        if (destacados.size >= 3) salida += FilasAdapter.Fila("", destacados, destacados = true)
        val enCurso = vistos.mapNotNull { v -> fuente.titulo(v.tituloId)?.takeIf { modoAdultos || it.esSerie == series } }.distinctBy { it.id }
        if (enCurso.isNotEmpty()) salida += FilasAdapter.Fila(act.getString(R.string.cat_seguir_viendo), enCurso)
        val mios = progreso.miLista.mapNotNull { fuente.titulo(it)?.takeIf { t -> modoAdultos || t.esSerie == series } }
        if (mios.isNotEmpty()) salida += FilasAdapter.Fila(act.getString(R.string.cat_fila_mi_lista), mios)
        if (recientes.size >= 6) salida += FilasAdapter.Fila(act.getString(R.string.cat_recientes), recientes.take(40))
        // Una fila por género (los más grandes primero), con lo más nuevo adelante.
        todos.groupBy { it.categoria }.entries.sortedByDescending { it.value.size }.take(if (gamaBaja) 25 else 60).forEach { (cat, lista) ->
            salida += FilasAdapter.Fila(cat, lista.sortedByDescending { it.agregado }.take(if (gamaBaja) 40 else 80))
        }
        if (filas.adapter !== adFilas) {
            filas.layoutManager = LinearLayoutManager(act)
            filas.adapter = adFilas
        }
        adFilas.filas = salida
    }

    /* ---------------- Ficha ---------------- */

    private fun abrirDetalle(t: Titulo) {
        tarjetaOrigen = act.currentFocus
        abierto = t
        detalle.visibility = View.VISIBLE
        act.findViewById<View>(R.id.detScroll).scrollTo(0, 0)
        mostrarDetalle(t, recargar = true)
        alAbrirFicha?.invoke(t)
        act.findViewById<View>(R.id.detVer).post { act.findViewById<View>(R.id.detVer).requestFocus() }
    }

    private fun cerrarDetalle() {
        detalle.visibility = View.GONE
        abierto = null
        pintar()
        tarjetaOrigen?.takeIf { it.isAttachedToWindow }?.requestFocus() ?: filas.requestFocus()
    }

    private var capitulosCargados: List<Capitulo> = emptyList()
    private var temporada = 1

    private fun mostrarDetalle(t: Titulo, recargar: Boolean) {
        val (tarjeta, _, _) = medidas()
        val vertical = act.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        val marco = act.findViewById<View>(R.id.detPosterMarco)
        val anchoPoster = if (vertical) (tarjeta * 1.05f).toInt() else (170 * dp).toInt()
        marco.layoutParams = marco.layoutParams.apply { width = anchoPoster; height = anchoPoster * 3 / 2 }
        act.findViewById<TextView>(R.id.detNombre).apply {
            text = t.nombre; textSize = if (vertical) 22f else 28f
        }
        val nota = t.rating.toDoubleOrNull()?.takeIf { it > 0 }?.let { "★ " + (if (it > 10) "%.0f".format(it / 10) else "%.1f".format(it)) }
        act.findViewById<TextView>(R.id.detMeta).text = listOfNotNull(t.anio.takeIf { it.isNotBlank() }, nota, t.categoria).joinToString("  ·  ")
        val poster = act.findViewById<ImageView>(R.id.detPoster)
        val fondo = act.findViewById<ImageView>(R.id.detFondo)
        if (t.poster.isNotBlank()) {
            poster.load(t.poster) { size(anchoPoster, anchoPoster * 3 / 2) }
            if (!gamaBaja) fondo.load(t.poster) { size(480, 270) } else fondo.setImageDrawable(null)
        } else { poster.setImageDrawable(null); fondo.setImageDrawable(null) }
        pintarMiLista(t)
        acomodarBotones(vertical)
        val ver = act.findViewById<TextView>(R.id.detVer)
        val temporadas = act.findViewById<View>(R.id.detTemporadasScroll)
        val contCaps = act.findViewById<LinearLayout>(R.id.detCapitulos)
        if (recargar) {
            act.findViewById<TextView>(R.id.detArgumento).text = ""
            act.findViewById<TextView>(R.id.detReparto).text = ""
            contCaps.removeAllViews(); temporadas.visibility = View.GONE
            capitulosCargados = t.capitulos
        }
        if (!t.esSerie) {
            val pos = progreso.posicion(t.url)
            ver.text = if (pos > 15_000) act.getString(R.string.cat_continuar, tiempo(pos)) else act.getString(R.string.cat_ver_ahora)
            ver.setOnClickListener { ReproductorActivity.abrir(act, t.id, t.nombre, listOf(t.nombre to t.url), t.userAgent, t.referer) }
            act.findViewById<TextView>(R.id.detDescargar).apply {
                visibility = View.VISIBLE
                text = act.getString(R.string.desc_boton)
                val nombre = if (t.anio.isNotBlank() && t.anio !in t.nombre) "${t.nombre} (${t.anio})" else t.nombre
                setOnClickListener { GuardarVideos.descargar(act, listOf(nombre to t.url), t.userAgent, t.referer) }
            }
            if (recargar && "/movie/" in t.url) cargarFicha(t)
            return
        }
        // Serie: capítulos de la lista o, si es de una cuenta Xtream, se piden ahora.
        if (recargar && t.url.startsWith("xtserie:")) cargarCapitulos(t) else pintarCapitulos(t)
    }

    /**
     * Celular vertical: «Ver ahora», «Mi lista» y «Descargar» uno debajo del otro y a lo ancho
     * (en fila no caben y se aplastan). TV/horizontal: en fila, como siempre.
     */
    private fun acomodarBotones(vertical: Boolean) {
        val ver = act.findViewById<TextView>(R.id.detVer)
        val fila = ver.parent as? LinearLayout ?: return
        fila.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        fila.layoutParams = fila.layoutParams.apply { width = if (vertical) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT }
        for (i in 0 until fila.childCount) {
            val b = fila.getChildAt(i) as? TextView ?: continue
            val lp = b.layoutParams as LinearLayout.LayoutParams
            lp.width = if (vertical) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            lp.topMargin = if (vertical && i > 0) (10 * dp).toInt() else 0
            lp.marginStart = if (!vertical && i > 0 && b.id == R.id.detDescargar) (12 * dp).toInt() else 0
            lp.marginEnd = if (!vertical && b.id == R.id.detVer) (12 * dp).toInt() else 0
            b.layoutParams = lp
            b.gravity = android.view.Gravity.CENTER
            b.maxLines = 1
            b.ellipsize = android.text.TextUtils.TruncateAt.END
        }
    }

    private fun pintarMiLista(t: Titulo) {
        val b = act.findViewById<TextView>(R.id.detMiLista)
        b.setText(if (t.id in progreso.miLista) R.string.cat_en_mi_lista else R.string.cat_mi_lista)
        b.setOnClickListener { progreso.alternarMiLista(t.id); pintarMiLista(t) }
    }

    private fun cargarFicha(t: Titulo) {
        val cargando = act.findViewById<View>(R.id.detCargando)
        cargando.visibility = View.VISIBLE
        act.lifecycleScope.launch {
            val f = withContext(Dispatchers.IO) { Xtream.fichaPelicula(cliente, t.url, "SBCTV/1.0") }
            cargando.visibility = View.GONE
            if (abierto?.id != t.id || f == null) return@launch
            ficha(f)
        }
    }

    private fun ficha(f: Xtream.Ficha) {
        act.findViewById<TextView>(R.id.detArgumento).text = f.argumento
        act.findViewById<TextView>(R.id.detReparto).text = listOf(f.genero, f.duracion, f.reparto.take(160))
            .filter { it.isNotBlank() }.joinToString("  ·  ")
        if (f.fondo.startsWith("http") && !gamaBaja) act.findViewById<ImageView>(R.id.detFondo).load(f.fondo) { size(960, 540) }
    }

    private fun cargarCapitulos(t: Titulo) {
        val cargando = act.findViewById<View>(R.id.detCargando)
        cargando.visibility = View.VISIBLE
        act.lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Xtream.capitulos(cliente, t.url, "SBCTV/1.0") }.getOrNull() }
            cargando.visibility = View.GONE
            if (abierto?.id != t.id) return@launch
            r?.first?.let { ficha(it) }
            capitulosCargados = r?.second.orEmpty()
            if (capitulosCargados.isEmpty()) act.findViewById<TextView>(R.id.detArgumento).append("\n\n" + act.getString(R.string.cat_sin_capitulos))
            pintarCapitulos(t)
        }
    }

    private fun pintarCapitulos(t: Titulo) {
        val caps = capitulosCargados
        val ver = act.findViewById<TextView>(R.id.detVer)
        val temporadasScroll = act.findViewById<View>(R.id.detTemporadasScroll)
        val contTemp = act.findViewById<LinearLayout>(R.id.detTemporadas)
        val descargar = act.findViewById<TextView>(R.id.detDescargar)
        if (caps.isEmpty()) { ver.text = act.getString(R.string.cat_ver_ahora); ver.setOnClickListener(null); descargar.visibility = View.GONE; return }
        // Dónde quedó: el último capítulo visto de esta serie (si no, el primero).
        val visto = progreso.vistos().firstOrNull { it.tituloId == t.id }
        val desde = visto?.let { v -> caps.indexOfFirst { it.url == v.url } }?.takeIf { it >= 0 } ?: 0
        ver.text = if (visto != null && desde >= 0) act.getString(R.string.cat_continuar_cap, caps[desde].temporada, caps[desde].numero)
        else act.getString(R.string.cat_ver_ahora)
        ver.setOnClickListener { reproducirDesde(t, desde) }
        val temporadas = caps.map { it.temporada }.distinct()
        if (temporada !in temporadas) temporada = caps[desde].temporada
        temporadasScroll.visibility = if (temporadas.size > 1) View.VISIBLE else View.GONE
        contTemp.removeAllViews()
        temporadas.forEach { n ->
            val chip = LayoutInflater.from(act).inflate(R.layout.item_categoria, contTemp, false) as TextView
            chip.text = act.getString(R.string.cat_temporada, n)
            chip.isActivated = n == temporada
            chip.setOnClickListener { temporada = n; pintarCapitulos(t) }
            contTemp.addView(chip)
        }
        // Descarga la temporada que se está viendo, capítulo por capítulo, a Download/SBC TV.
        descargar.visibility = View.VISIBLE
        descargar.text = act.getString(R.string.desc_boton_temporada, temporada)
        descargar.setOnClickListener {
            val lista = caps.filter { it.temporada == temporada }.map { c ->
                "%s T%02dE%02d".format(t.nombre, c.temporada, c.numero) + (if (c.nombre.isNotBlank() && c.nombre != t.nombre) " ${c.nombre}" else "") to c.url
            }
            GuardarVideos.descargar(act, lista, t.userAgent, t.referer)
        }
        val cont = act.findViewById<LinearLayout>(R.id.detCapitulos)
        cont.removeAllViews()
        val vistos = progreso.vistos()
        caps.forEachIndexed { i, c ->
            if (c.temporada != temporada) return@forEachIndexed
            val fila = LayoutInflater.from(act).inflate(R.layout.item_capitulo, cont, false)
            fila.findViewById<TextView>(R.id.capNumeroGrande).text = c.numero.toString()
            fila.findViewById<TextView>(R.id.capNombre).text = act.getString(R.string.cat_capitulo, c.numero, c.nombre.ifBlank { t.nombre })
            fila.findViewById<TextView>(R.id.capArgumento).apply { text = c.argumento; visibility = if (c.argumento.isBlank()) View.GONE else View.VISIBLE }
            val img = fila.findViewById<ImageView>(R.id.capImagen)
            if (c.imagen.startsWith("http")) img.load(c.imagen) { size(256, 144) }
            vistos.firstOrNull { it.url == c.url }?.let { v ->
                if (v.duracion > 0) fila.findViewById<ProgressBar>(R.id.capProgreso).apply {
                    visibility = View.VISIBLE; progress = (v.posicion * 100 / v.duracion).toInt()
                }
            }
            fila.setOnClickListener { reproducirDesde(t, i) }
            cont.addView(fila)
        }
    }

    /** Reproduce desde el capítulo [i] y sigue con los demás en orden. */
    private fun reproducirDesde(t: Titulo, i: Int) {
        val cola = capitulosCargados.drop(i).take(60).map { c ->
            "T${c.temporada} · E${c.numero}" + (if (c.nombre.isNotBlank() && c.nombre != t.nombre) " · ${c.nombre}" else "") to c.url
        }
        if (cola.isNotEmpty()) ReproductorActivity.abrir(act, t.id, t.nombre, cola, t.userAgent, t.referer)
    }

    private fun tiempo(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format("%d:%02d", s / 60, s % 60)
    }
}
