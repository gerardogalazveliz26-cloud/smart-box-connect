package com.smartboxconnect.sbctv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test

/** Capturas del diseño (TV y celular) para revisarlo sin un equipo. Solo con -Ppreviews. */
class CapturasTest {

    private val tv = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320,
        density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
    )
    private val celular = DeviceConfig.PIXEL_5

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = tv, theme = "Tema", maxPercentDifference = 100.0)

    private val canales = listOf(
        "UCV Televisión" to "Chile", "TV+" to "Chile", "UChile TV" to "Chile", "El Pingüino TV" to "Chile",
        "Canal 13" to "Nacionales", "TVN" to "Nacionales", "Mega" to "Nacionales", "Chilevisión" to "Nacionales",
        "ESPN" to "Deportes", "TNT Sports" to "Deportes", "Discovery" to "Documentales", "Cartoon" to "Infantil",
    ).mapIndexed { i, (n, c) -> Canal(i + 1, n, c, "", "http://x/$i") }

    private fun llenar(root: View, foco: Int = 2, info: Boolean = true) {
        root.findViewById<View>(R.id.splash).visibility = View.GONE
        root.findViewById<TextView>(R.id.fuente).text = "Lista principal"
        root.findViewById<TextView>(R.id.reloj).text = "21:45"
        root.findViewById<View>(R.id.btnTodos).isActivated = true
        root.findViewById<View>(R.id.marcaTexto).visibility = View.GONE
        root.findViewById<TextView>(R.id.tituloLista).text = "Todos los canales · 12"
        listOf(R.id.btnAyuda).forEach { id ->
            root.findViewById<TextView>(id).apply {
                text = ""; compoundDrawablePadding = 0
                val p = (14 * root.resources.displayMetrics.density).toInt()
                setPadding(p, paddingTop, p, paddingBottom)
            }
        }
        root.findViewById<View>(R.id.categorias).visibility = View.INVISIBLE
        listOf(R.id.btnBuscar, R.id.btnListas).forEach { id ->
            root.findViewById<TextView>(id).apply {
                compoundDrawablePadding = 0
                val p = (14 * root.resources.displayMetrics.density).toInt()
                setPadding(p, paddingTop, p, paddingBottom)
            }
        }

        val cats = root.findViewById<RecyclerView>(R.id.categorias)
        cats.layoutManager = LinearLayoutManager(root.context, RecyclerView.HORIZONTAL, false)
        cats.adapter = CategoriasAdapter {}.apply {
            categorias = listOf("Todos los canales")
            activa = 0
        }

        val rv = root.findViewById<RecyclerView>(R.id.lista)
        rv.layoutManager = LinearLayoutManager(root.context)
        val ad = CanalesAdapter({}, {}, {}, { it.numero == 2 || it.numero == 5 }, animar = false)
        rv.adapter = ad
        ad.canales = canales
        ad.sonando = canales[1]
        rv.post {
            rv.findViewHolderForAdapterPosition(foco)?.itemView?.apply {
                isFocusableInTouchMode = true; requestFocus()
            }
        }

        root.findViewById<View>(R.id.marcaAgua).visibility = View.GONE
        root.findViewById<View>(R.id.bienvenida).visibility = if (info) View.GONE else View.VISIBLE
        root.findViewById<ImageView>(R.id.bienvenidaMascota).setImageResource(R.drawable.mascota)
        if (info) {
            root.findViewById<View>(R.id.info).visibility = View.VISIBLE
            root.findViewById<TextView>(R.id.infoNum).text = "2"
            root.findViewById<TextView>(R.id.infoNombre).text = "★ TV+"
            root.findViewById<TextView>(R.id.infoCategoria).text = "Chile · TV abierta"
            root.findViewById<ImageView>(R.id.infoBandera).setImageResource(R.drawable.bandera_cl)
            root.findViewById<ImageView>(R.id.infoLogo).setImageResource(R.drawable.icono_sbctv)
        }
    }

    @Test
    fun principal_tv() {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root)
        paparazzi.snapshot(root)
    }

    @Test
    fun bienvenida_tv() {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root, foco = 0, info = false)
        paparazzi.snapshot(root)
    }

    private fun llenarComunidad(root: View, vertical: Boolean) {
        root.findViewById<View>(R.id.splash).visibility = View.GONE
        val panel = root.findViewById<View>(R.id.panelSocial)
        panel.visibility = View.VISIBLE
        val cont = root.findViewById<LinearLayout>(R.id.tarjetasRedes)
        cont.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        val lado = (124 * root.resources.displayMetrics.density).toInt()
        Redes.todas.forEach { red ->
            val t = LayoutInflater.from(root.context).inflate(R.layout.tarjeta_red, cont, false)
            t.findViewById<ImageView>(R.id.redIcono).apply { setImageResource(red.icono); setBackgroundResource(red.insignia) }
            t.findViewById<TextView>(R.id.redTitulo).setText(red.titulo)
            t.findViewById<TextView>(R.id.redDescripcion).setText(red.descripcion)
            t.findViewById<View>(R.id.redLinea).setBackgroundResource(red.linea)
            t.findViewById<ImageView>(R.id.redQr).setImageBitmap(Redes.qr(red.url, lado))
            t.findViewById<TextView>(R.id.redBoton).apply { setText(red.boton); setBackgroundResource(red.fondoBoton) }
            cont.addView(t)
        }
    }

    @Test
    fun comunidad_tv() {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root, info = false)
        llenarComunidad(root, vertical = false)
        paparazzi.snapshot(root)
    }

    @Test
    fun comunidad_celular() {
        paparazzi.unsafeUpdateConfig(deviceConfig = celular)
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenarComunidad(root, vertical = true)
        paparazzi.snapshot(root)
    }

    @Test
    fun categorias_tv() {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root, info = false)
        root.findViewById<View>(R.id.panelCategorias).visibility = View.VISIBLE
        val grid = root.findViewById<RecyclerView>(R.id.gridCategorias)
        grid.layoutManager = androidx.recyclerview.widget.GridLayoutManager(root.context, 3)
        grid.adapter = TilesAdapter {}.apply {
            activa = "Deportes"
            items = Categorias.todas.mapIndexed { i, c -> c to (30 - i * 2) }
        }
        paparazzi.snapshot(root)
    }

    @Test
    fun ayuda_tv() {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root, info = false)
        root.findViewById<View>(R.id.panelAyuda).visibility = View.VISIBLE
        root.findViewById<ImageView>(R.id.ayudaMascota).setImageResource(R.drawable.mascota)
        val cont = root.findViewById<LinearLayout>(R.id.tarjetasAyuda)
        listOf(
            R.string.ayuda_tv_titulo to R.array.ayuda_tv,
            R.string.ayuda_celular_titulo to R.array.ayuda_celular,
            R.string.ayuda_trucos_titulo to R.array.ayuda_trucos,
        ).forEach { (titulo, pasos) ->
            val t = LayoutInflater.from(root.context).inflate(R.layout.tarjeta_ayuda, cont, false)
            t.findViewById<ImageView>(R.id.ayudaIcono).apply {
                setImageResource(R.drawable.ic_cat_series)
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF2FA8FF.toInt(), 0xFF1565D8.toInt()),
                ).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
            }
            t.findViewById<TextView>(R.id.ayudaTitulo).setText(titulo)
            t.findViewById<View>(R.id.ayudaLinea).setBackgroundResource(R.drawable.linea_telegram)
            val lista = t.findViewById<LinearLayout>(R.id.ayudaPasos)
            root.resources.getStringArray(pasos).forEachIndexed { i, texto ->
                val p = LayoutInflater.from(root.context).inflate(R.layout.item_paso, lista, false)
                p.findViewById<TextView>(R.id.pasoNumero).text = (i + 1).toString()
                p.findViewById<TextView>(R.id.pasoTexto).text = texto
                lista.addView(p)
            }
            cont.addView(t)
        }
        paparazzi.snapshot(root)
    }

    @Test
    fun icono() {
        val v = ImageView(paparazzi.context)
        v.setImageResource(R.mipmap.ic_launcher)
        v.setBackgroundColor(0xFF202028.toInt())
        paparazzi.snapshot(v)
    }

    @Test
    fun inicio_tv() {
        paparazzi.snapshot(paparazzi.inflate<View>(R.layout.activity_main).also {
            it.findViewById<ImageView>(R.id.splashArte).setImageResource(R.drawable.splash_arte)
        })
    }

    @Test
    fun favoritos_vacio_tv() {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root, info = false)
        root.findViewById<RecyclerView>(R.id.lista).adapter = CanalesAdapter({}, {}, {}, { false }, false)
        root.findViewById<View>(R.id.vacioCaja).visibility = View.VISIBLE
        root.findViewById<View>(R.id.btnFavoritos).isActivated = true
        root.findViewById<View>(R.id.btnTodos).isActivated = false
        (root.findViewById<RecyclerView>(R.id.categorias).adapter as CategoriasAdapter).activa = -1
        root.findViewById<ImageView>(R.id.vacioMascota).setImageResource(R.drawable.mascota)
        root.findViewById<TextView>(R.id.vacio).setText(R.string.sin_favoritos)
        paparazzi.snapshot(root)
    }

    @Test
    fun principal_celular() {
        paparazzi.unsafeUpdateConfig(deviceConfig = celular)
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root, foco = -1)
        // Disposición vertical: video arriba, lista abajo (como aplicarDisposicion()).
        val cuerpo = root.findViewById<LinearLayout>(R.id.cuerpo)
        val pantalla = root.findViewById<View>(R.id.pantalla)
        val listaWrap = root.findViewById<View>(R.id.listaWrap)
        cuerpo.removeAllViews()
        cuerpo.orientation = LinearLayout.VERTICAL
        val ancho = root.resources.displayMetrics.widthPixels
        cuerpo.addView(pantalla, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ancho * 9 / 16))
        cuerpo.addView(listaWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.findViewById<View>(R.id.reloj).visibility = View.GONE
        // Barra en dos filas (como acomodarBarra()).
        val fila = root.findViewById<LinearLayout>(R.id.filaBarra)
        val cats = root.findViewById<RecyclerView>(R.id.categorias)
        fila.removeView(cats)
        root.findViewById<android.widget.FrameLayout>(R.id.filaCategorias).apply {
            visibility = View.VISIBLE
            addView(cats, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.findViewById<View>(R.id.marcaTexto).visibility = View.GONE
        val dp = root.resources.displayMetrics.density
        root.findViewById<ImageView>(R.id.logoBarra).apply {
            scaleType = ImageView.ScaleType.FIT_START
            layoutParams = LinearLayout.LayoutParams(0, (48 * dp).toInt(), 1f)
        }
        root.findViewById<View>(R.id.divisorReloj).visibility = View.GONE
        listOf(R.id.btnTodos, R.id.btnFavoritos, R.id.btnBuscar, R.id.btnComunidad, R.id.btnListas).forEach { id ->
            root.findViewById<TextView>(id).apply {
                text = ""; compoundDrawablePadding = 0
                setPadding((14 * dp).toInt(), paddingTop, (14 * dp).toInt(), paddingBottom)
            }
        }
        pantalla.setBackgroundColor(0xFF000000.toInt())
        pantalla.setPadding(0, 0, 0, 0)
        root.findViewById<View>(R.id.luzArriba).visibility = View.GONE
        root.findViewById<View>(R.id.luzAbajo).visibility = View.GONE
        (listaWrap.layoutParams as LinearLayout.LayoutParams).setMargins((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
        paparazzi.snapshot(root)
    }

    @Test
    fun inicio_celular() {
        paparazzi.unsafeUpdateConfig(deviceConfig = celular)
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        root.findViewById<View>(R.id.splashFondo).visibility = View.VISIBLE
        root.findViewById<ImageView>(R.id.splashArte).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(R.drawable.splash_arte)
        }
        paparazzi.snapshot(root)
    }

    /** Un diálogo centrado sobre la app, como lo muestra AlertDialog. */
    private fun dialogo(layout: Int, anchoDp: Int, llenarDialogo: (View) -> Unit) {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root, info = false)
        val marco = android.widget.FrameLayout(paparazzi.context)
        marco.addView(root)
        marco.addView(View(paparazzi.context).apply { setBackgroundColor(0x99000000.toInt()) })
        val d = LayoutInflater.from(paparazzi.context).inflate(layout, marco, false)
        llenarDialogo(d)
        val dp = paparazzi.context.resources.displayMetrics.density
        marco.addView(d, android.widget.FrameLayout.LayoutParams((anchoDp * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        paparazzi.snapshot(marco)
    }

    @Test
    fun modo_tv() = dialogo(R.layout.dialogo_modo, 560) { d ->
        d.findViewById<TextView>(R.id.modoSugerido).text = d.resources.getString(R.string.modo_sugerido, d.resources.getString(R.string.modo_tv))
        d.findViewById<View>(R.id.modoTv).apply { isFocusableInTouchMode = true; post { requestFocus() } }
    }

    @Test
    fun modo_celular() {
        paparazzi.unsafeUpdateConfig(deviceConfig = celular)
        dialogo(R.layout.dialogo_modo, 340) { d ->
            d.findViewById<TextView>(R.id.modoSugerido).text = d.resources.getString(R.string.modo_sugerido, d.resources.getString(R.string.modo_celular))
        }
    }

    @Test
    fun actualizacion_tv() = dialogo(R.layout.dialogo_actualizacion, 560) { d ->
        d.findViewById<TextView>(R.id.actTitulo).text = d.resources.getString(R.string.act_titulo, "2.7.0")
        d.findViewById<TextView>(R.id.actNotas).text = "• Elige dónde usarás SBC TV: TV o Celular.\n• Boxi viaja por el mundo con la bandera de cada canal.\n• Nuevo diseño metalizado."
        d.findViewById<View>(R.id.actAhora).apply { isFocusableInTouchMode = true; post { requestFocus() } }
    }

    @Test
    fun actualizacion_descargando_celular() {
        paparazzi.unsafeUpdateConfig(deviceConfig = celular)
        dialogo(R.layout.dialogo_actualizacion, 340) { d ->
            d.findViewById<TextView>(R.id.actTitulo).text = d.resources.getString(R.string.act_titulo, "2.7.0")
            d.findViewById<TextView>(R.id.actNotas).setText(R.string.act_notas_defecto)
            d.findViewById<View>(R.id.actBotones).visibility = View.GONE
            d.findViewById<android.widget.ProgressBar>(R.id.actAvance).apply { visibility = View.VISIBLE; progress = 64 }
            d.findViewById<TextView>(R.id.actEstado).apply { visibility = View.VISIBLE; text = d.resources.getString(R.string.act_descargando, 64) }
        }
    }

    private fun titulos(serie: Boolean): List<Titulo> = listOf(
        "Batman Inicia", "El vacío", "Duna", "Interestelar", "Coco", "Oppenheimer", "Intensamente 2", "Gladiador",
    ).mapIndexed { i, n ->
        Titulo("x$i", serie, n, "", if (i % 2 == 0) "Acción" else "Familia", "http://x/$i.mp4", "20${10 + i}", "${6 + i % 4}.${i}", 100L - i, "", "")
    }

    private fun catalogo(root: View, vertical: Boolean) {
        root.findViewById<View>(R.id.splash).visibility = View.GONE
        root.findViewById<View>(R.id.panelCatalogo).visibility = View.VISIBLE
        root.findViewById<TextView>(R.id.catTitulo).setText(R.string.peliculas)
        val dp = root.resources.displayMetrics.density
        val ancho = root.resources.displayMetrics.widthPixels
        val tarjeta = if (vertical) ((ancho - 60 * dp) / 3.3f).toInt() else (128 * dp).toInt()
        val hero = if (vertical) (ancho * 0.62f).toInt() else (230 * dp).toInt()
        val rv = root.findViewById<RecyclerView>(R.id.catFilas)
        rv.layoutManager = LinearLayoutManager(root.context)
        val t = titulos(false)
        rv.adapter = FilasAdapter(tarjeta, hero, hero * 3 / 2, false, { if (it.id == "x1") 40 else -1 }, {}).apply {
            filas = listOf(
                FilasAdapter.Fila("", t, destacados = true),
                FilasAdapter.Fila("Seguir viendo", t.drop(1).take(3)),
                FilasAdapter.Fila("Acción", t.filter { it.categoria == "Acción" }),
                FilasAdapter.Fila("Familia", t.filter { it.categoria == "Familia" }),
            )
        }
    }

    @Test
    fun catalogo_tv() {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        catalogo(root, vertical = false)
        paparazzi.snapshot(root)
    }

    @Test
    fun catalogo_celular() {
        paparazzi.unsafeUpdateConfig(deviceConfig = celular)
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        catalogo(root, vertical = true)
        paparazzi.snapshot(root)
    }

    @Test
    fun ficha_serie_tv() {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        root.findViewById<View>(R.id.splash).visibility = View.GONE
        root.findViewById<View>(R.id.panelDetalle).visibility = View.VISIBLE
        root.findViewById<TextView>(R.id.detNombre).text = "El vacío"
        root.findViewById<TextView>(R.id.detMeta).text = "2025  ·  ★ 7.8  ·  Misterio"
        root.findViewById<TextView>(R.id.detVer).text = root.resources.getString(R.string.cat_continuar_cap, 1, 3)
        root.findViewById<TextView>(R.id.detMiLista).setText(R.string.cat_en_mi_lista)
        root.findViewById<TextView>(R.id.detArgumento).text = "Un grupo de amigos encuentra una señal extraña que viene del bosque. Cada noche, la señal se hace más fuerte."
        root.findViewById<View>(R.id.detTemporadasScroll).visibility = View.VISIBLE
        val temps = root.findViewById<LinearLayout>(R.id.detTemporadas)
        (1..3).forEach { n ->
            val chip = LayoutInflater.from(root.context).inflate(R.layout.item_categoria, temps, false) as TextView
            chip.text = root.resources.getString(R.string.cat_temporada, n); chip.isActivated = n == 1
            temps.addView(chip)
        }
        val caps = root.findViewById<LinearLayout>(R.id.detCapitulos)
        (1..4).forEach { n ->
            val f = LayoutInflater.from(root.context).inflate(R.layout.item_capitulo, caps, false)
            f.findViewById<TextView>(R.id.capNumeroGrande).text = n.toString()
            f.findViewById<TextView>(R.id.capNombre).text = root.resources.getString(R.string.cat_capitulo, n, "Capítulo $n")
            f.findViewById<TextView>(R.id.capArgumento).text = "La señal vuelve a aparecer."
            if (n == 3) f.findViewById<android.widget.ProgressBar>(R.id.capProgreso).apply { visibility = View.VISIBLE; progress = 45 }
            caps.addView(f)
        }
        paparazzi.snapshot(root)
    }

    @Test
    fun barra_con_catalogo_celular() {
        paparazzi.unsafeUpdateConfig(deviceConfig = celular)
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        llenar(root, foco = -1)
        root.findViewById<View>(R.id.filaSecciones).visibility = View.VISIBLE
        paparazzi.snapshot(root)
    }
}
