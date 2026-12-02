package com.smartboxconnect.checker

import android.content.Context
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer

class MainActivity : AppCompatActivity() {

    private val vm = Motor
    private val prefs by lazy { getSharedPreferences("checker", Context.MODE_PRIVATE) }

    private lateinit var etUrl: EditText
    private lateinit var tvMensaje: TextView
    private lateinit var pbCargando: ProgressBar
    private lateinit var tarjetaGrupos: View
    private lateinit var tarjetaRevisar: View
    private lateinit var tarjetaResultado: View
    private lateinit var tvSeleccionados: TextView
    private lateinit var pbProgreso: ProgressBar
    private lateinit var tvProgreso: TextView
    private lateinit var tvRestante: TextView
    private lateinit var btnRevisar: TextView
    private lateinit var btnPausar: TextView
    private lateinit var btnDetener: TextView
    private lateinit var btnVerFuncionan: TextView
    private lateinit var btnVerFallan: TextView

    private val adGrupos = GruposAdapter { actualizarSeleccion() }
    private val adResultados = ResultadosAdapter()
    private var verFuncionan = true
    private var gruposMostrados: List<Pair<String, Int>>? = null

    private val pedirNotificaciones = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        CheckerService.iniciar(this)
    }

    private val guardar = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri == null) return@registerForActivityResult
        val lista = vm.funcionan()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { contentResolver.openOutputStream(uri)?.use { it.write(Listas.exportar(lista).toByteArray()) } }.isSuccess
            }
            Toast.makeText(this@MainActivity, if (ok) getString(R.string.guardado, lista.size) else "No se pudo guardar.", Toast.LENGTH_LONG).show()
        }
    }

    /** Elegir una lista .m3u guardada en el equipo (Descargas, WhatsApp, Telegram, USB…). */
    private val abrirArchivo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) cargarArchivo(uri)
    }

    private fun nombreDe(uri: android.net.Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "lista.m3u"

    private fun cargarArchivo(uri: android.net.Uri) {
        val nombre = nombreDe(uri)
        etUrl.setText("")
        vm.cargarArchivo(nombre) {
            val entrada = contentResolver.openInputStream(uri) ?: throw IllegalStateException("no se pudo abrir el archivo")
            entrada.use { e ->
                // Hasta 60 MB (las listas más grandes tienen decenas de miles de canales).
                val bytes = e.readBytes()
                if (bytes.size > 60 * 1024 * 1024) throw IllegalStateException("el archivo es demasiado grande")
                String(bytes, Charsets.UTF_8)
            }
        }
    }

    /** «Abrir con SBC Checker» desde el administrador de archivos o un chat. */
    @Suppress("DEPRECATION")
    private fun abrirDesdeIntent(i: Intent?) {
        val uri = when (i?.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> i.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
            else -> null
        } ?: return
        cargarArchivo(uri)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        abrirDesdeIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etUrl = findViewById(R.id.url)
        tvMensaje = findViewById(R.id.mensaje)
        pbCargando = findViewById(R.id.cargando)
        tarjetaGrupos = findViewById(R.id.tarjetaGrupos)
        tarjetaRevisar = findViewById(R.id.tarjetaRevisar)
        tarjetaResultado = findViewById(R.id.tarjetaResultado)
        tvSeleccionados = findViewById(R.id.seleccionados)
        pbProgreso = findViewById(R.id.progreso)
        tvProgreso = findViewById(R.id.textoProgreso)
        tvRestante = findViewById(R.id.textoRestante)
        btnRevisar = findViewById(R.id.btnRevisar)
        btnPausar = findViewById(R.id.btnPausar)
        btnDetener = findViewById(R.id.btnDetener)
        btnVerFuncionan = findViewById(R.id.btnVerFuncionan)
        btnVerFallan = findViewById(R.id.btnVerFallan)

        etUrl.setText(prefs.getString("url", ""))

        findViewById<RecyclerView>(R.id.listaGrupos).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = adGrupos
        }
        findViewById<RecyclerView>(R.id.listaResultados).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = adResultados
        }

        findViewById<View>(R.id.btnCargar).setOnClickListener {
            val url = etUrl.text.toString().trim()
            if (url.isEmpty()) return@setOnClickListener
            prefs.edit().putString("url", url).apply()
            vm.cargar(url)
        }
        findViewById<View>(R.id.btnArchivo).setOnClickListener {
            try {
                abrirArchivo.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/x-mpegurl", "application/vnd.apple.mpegurl", "text/plain", "application/octet-stream", "*/*"))
            } catch (_: Exception) {
                Toast.makeText(this, R.string.sin_selector, Toast.LENGTH_LONG).show()
            }
        }
        if (savedInstanceState == null) abrirDesdeIntent(intent)
        findViewById<View>(R.id.btnTodos).setOnClickListener {
            vm.seleccion.addAll(adGrupos.visibles.map { it.first }); adGrupos.notifyDataSetChanged(); actualizarSeleccion()
        }
        findViewById<View>(R.id.btnNinguno).setOnClickListener {
            vm.seleccion.removeAll(adGrupos.visibles.map { it.first }.toSet()); adGrupos.notifyDataSetChanged(); actualizarSeleccion()
        }
        findViewById<EditText>(R.id.filtro).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = filtrarGrupos(s?.toString().orEmpty())
        })

        opciones(R.id.opcionesSimultaneos, listOf(1, 2, 3, 5, 8), vm.simultaneos, { "$it" }) { vm.simultaneos = it }
        opciones(R.id.opcionesEspera, listOf(5, 8, 10, 15, 20), vm.segundos.toInt(), { "$it s" }) { vm.segundos = it.toLong() }

        btnRevisar.setOnClickListener {
            // Android 13+: permiso para mostrar el avance en una notificación (si no se da, revisa igual).
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) pedirNotificaciones.launch(Manifest.permission.POST_NOTIFICATIONS)
            else CheckerService.iniciar(this)
        }
        btnPausar.setOnClickListener {
            if (vm.estado.value.fase == Estado.Fase.PAUSADO) vm.continuar() else vm.pausar()
        }
        btnDetener.setOnClickListener { vm.detener() }
        btnVerFuncionan.setOnClickListener { verFuncionan = true; pintarResultados() }
        btnVerFallan.setOnClickListener { verFuncionan = false; pintarResultados() }
        findViewById<View>(R.id.btnGuardar).setOnClickListener {
            if (vm.funcionan().isEmpty()) Toast.makeText(this, R.string.sin_resultados, Toast.LENGTH_SHORT).show()
            else guardar.launch("canales-que-funcionan.m3u")
        }
        findViewById<View>(R.id.btnCompartir).setOnClickListener { compartir() }

        lifecycleScope.launch {
            vm.estado.collect { e -> pintar(e) }
        }
    }

    /** Fila de botones para elegir un valor (canales a la vez, segundos de espera). */
    private fun opciones(idFila: Int, valores: List<Int>, actual: Int, texto: (Int) -> String, alElegir: (Int) -> Unit) {
        val fila = findViewById<LinearLayout>(idFila)
        val botones = ArrayList<TextView>()
        valores.forEachIndexed { i, v ->
            val b = LayoutInflater.from(this).inflate(R.layout.boton_opcion, fila, false) as TextView
            b.text = texto(v)
            b.isActivated = v == actual
            b.setOnClickListener {
                botones.forEach { it.isActivated = false }
                b.isActivated = true
                alElegir(v)
            }
            if (i > 0) (b.layoutParams as LinearLayout.LayoutParams).marginStart = (8 * resources.displayMetrics.density).toInt()
            botones += b
            fila.addView(b)
        }
    }

    private fun normal(t: String) =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun filtrarGrupos(filtro: String) {
        val f = normal(filtro.trim())
        adGrupos.visibles = if (f.isEmpty()) vm.grupos else vm.grupos.filter { normal(it.first).contains(f) }
        adGrupos.seleccion = vm.seleccion
        adGrupos.notifyDataSetChanged()
    }

    private fun actualizarSeleccion() {
        val n = vm.canales.count { it.grupo in vm.seleccion }
        tvSeleccionados.text = "${vm.seleccion.size} grupos · $n canales"
    }

    private fun pintar(e: Estado) {
        tvMensaje.text = e.mensaje
        pbCargando.visibility = if (e.fase == Estado.Fase.CARGANDO) View.VISIBLE else View.GONE
        val hayLista = vm.canales.isNotEmpty() && e.fase != Estado.Fase.CARGANDO
        tarjetaGrupos.visibility = if (hayLista) View.VISIBLE else View.GONE
        tarjetaRevisar.visibility = if (hayLista) View.VISIBLE else View.GONE
        // Lista nueva cargada: se muestran sus grupos.
        if (vm.grupos !== gruposMostrados) {
            gruposMostrados = vm.grupos
            filtrarGrupos(findViewById<EditText>(R.id.filtro).text.toString())
            actualizarSeleccion()
        }

        val revisando = e.fase == Estado.Fase.REVISANDO || e.fase == Estado.Fase.PAUSADO
        // La pantalla no se apaga mientras revisa.
        if (revisando) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        btnRevisar.isEnabled = !revisando
        btnPausar.isEnabled = revisando
        btnDetener.isEnabled = revisando
        btnPausar.setText(if (e.fase == Estado.Fase.PAUSADO) R.string.continuar else R.string.pausar)

        if (e.total > 0) {
            pbProgreso.max = e.total
            pbProgreso.progress = e.revisados
            tvProgreso.text = getString(R.string.progreso, e.revisados, e.total, e.funcionan, e.fallan)
            val transcurrido = System.currentTimeMillis() - e.inicioMs
            val hechos = e.revisados
            tvRestante.text = if (e.fase == Estado.Fase.REVISANDO && hechos > 0 && hechos < e.total) {
                val resta = transcurrido / hechos.coerceAtLeast(1) * (e.total - hechos) / 1000
                getString(R.string.restante, if (resta >= 3600) "${resta / 3600} h ${(resta % 3600) / 60} min" else "${resta / 60} min ${resta % 60} s")
            } else ""
        } else {
            tvProgreso.text = ""; tvRestante.text = ""; pbProgreso.progress = 0
        }

        tarjetaResultado.visibility = if (e.revisados > 0) View.VISIBLE else View.GONE
        btnVerFuncionan.text = getString(R.string.ver_funcionan, e.funcionan)
        btnVerFallan.text = getString(R.string.ver_fallan, e.fallan)
        // La lista de resultados se redibuja como mucho cada 10 canales para no trabar la pantalla.
        if (!revisando || e.revisados % 10 == 0 || e.revisados == e.total) pintarResultados()
    }

    private fun pintarResultados() {
        btnVerFuncionan.isActivated = verFuncionan
        btnVerFallan.isActivated = !verFuncionan
        adResultados.funcionan = verFuncionan
        adResultados.items = if (verFuncionan) vm.funcionan() else vm.fallan()
    }

    private fun compartir() {
        val lista = vm.funcionan()
        if (lista.isEmpty()) {
            Toast.makeText(this, R.string.sin_resultados, Toast.LENGTH_SHORT).show(); return
        }
        lifecycleScope.launch {
            val archivo = withContext(Dispatchers.IO) {
                File(cacheDir, "compartir").apply { mkdirs() }.resolve("canales-que-funcionan.m3u")
                    .apply { writeText(Listas.exportar(lista)) }
            }
            val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.archivos", archivo)
            startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("audio/x-mpegurl").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    getString(R.string.compartir),
                )
            )
        }
    }
}

class GruposAdapter(private val alCambiar: () -> Unit) : RecyclerView.Adapter<GruposAdapter.VH>() {
    var visibles: List<Pair<String, Int>> = emptyList()
    var seleccion: MutableSet<String> = mutableSetOf()

    class VH(val caja: CheckBox) : RecyclerView.ViewHolder(caja)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_grupo, parent, false) as CheckBox)

    override fun getItemCount() = visibles.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val (grupo, n) = visibles[pos]
        h.caja.setOnCheckedChangeListener(null)
        h.caja.text = "$grupo  ($n)"
        h.caja.isChecked = grupo in seleccion
        h.caja.setOnCheckedChangeListener { _, marcado ->
            if (marcado) seleccion.add(grupo) else seleccion.remove(grupo)
            alCambiar()
        }
    }
}

class ResultadosAdapter : RecyclerView.Adapter<ResultadosAdapter.VH>() {
    var funcionan = true
    var items: List<Canal> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val marca: TextView = v.findViewById(R.id.marca)
        val nombre: TextView = v.findViewById(R.id.nombre)
        val grupo: TextView = v.findViewById(R.id.grupoCanal)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_resultado, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val c = items[pos]
        h.marca.text = if (funcionan) "✓" else "✗"
        h.marca.setTextColor(if (funcionan) 0xFF22C55E.toInt() else 0xFFEF4444.toInt())
        h.nombre.text = c.nombre
        h.grupo.text = c.grupo
    }
}
