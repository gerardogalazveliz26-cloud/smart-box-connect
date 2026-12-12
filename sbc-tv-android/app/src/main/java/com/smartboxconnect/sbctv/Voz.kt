package com.smartboxconnect.sbctv

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.AdapterView
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import java.util.Locale

/**
 * Modo Voz: SBC TV para personas no videntes o con baja visión.
 *
 * - Con el Modo Voz encendido, la app habla con su propia voz (TextToSpeech en español): lo que tiene el
 *   foco, el canal que empieza a sonar, «cargando», «sin señal», favoritos, etc. Mientras habla, el audio
 *   del canal baja ([alHablar]) y vuelve a subir al terminar.
 * - Si el equipo tiene un lector de pantalla (TalkBack) encendido, la app NO usa su propia voz (se
 *   escucharía todo dos veces): los avisos se mandan al lector de pantalla, aunque el Modo Voz esté apagado.
 * - Muchos TV Box no traen voz en español: si falta, se avisa con [alFaltarVoz] para que un familiar la instale.
 */
class Voz(ctx: Context) : TextToSpeech.OnInitListener {

    private val app = ctx.applicationContext
    private val principal = Handler(Looper.getMainLooper())
    private val accesibilidad = app.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager

    /** Modo Voz encendido (se guarda en las preferencias). */
    var activo = false
        set(v) {
            field = v
            if (v) encender() else { callar(); avisarHablando(false) }
        }

    /** true al empezar a hablar y false al terminar: para bajar y subir el volumen del canal. */
    var alHablar: ((Boolean) -> Unit)? = null

    /** El equipo no tiene voz en español (o ningún motor de voz). */
    var alFaltarVoz: (() -> Unit)? = null

    /** Vista para los avisos al lector de pantalla (TalkBack). */
    var vista: View? = null

    private var tts: TextToSpeech? = null
    private var lista = false
    private var pendiente: String? = null
    @Volatile private var ultimoId = ""
    private var contador = 0
    private var hablando = false

    /** Último aviso y cuándo: el foco que llega justo después y repite lo mismo no se vuelve a leer. */
    private var ultimoAviso = ""
    private var ultimoAvisoEn = 0L

    private var tonos: ToneGenerator? = null

    /** Lector de pantalla del sistema encendido (TalkBack u otro que hable). */
    fun lectorActivo(): Boolean = runCatching {
        accesibilidad.isEnabled && (accesibilidad.isTouchExplorationEnabled ||
            accesibilidad.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_SPOKEN).isNotEmpty())
    }.getOrDefault(false)

    /** Hay que hablar con la voz propia (Modo Voz encendido y sin lector de pantalla). */
    private fun vozPropia() = activo && !lectorActivo()

    private fun encender() {
        if (tts != null) return
        lista = false
        tts = runCatching { TextToSpeech(app, this) }.getOrNull()
        if (tts == null) principal.post { alFaltarVoz?.invoke() }
    }

    // Algunos motores llaman a onInit dentro del mismo constructor (antes de que [tts] quede asignado):
    // por eso se termina de preparar en el hilo principal.
    override fun onInit(status: Int) {
        principal.post { preparar(status) }
    }

    private fun preparar(status: Int) {
        val motor = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            alFaltarVoz?.invoke()
            return
        }
        // Español de Chile; si el equipo no lo tiene, cualquier español.
        val idiomas = listOf(Locale("es", "CL"), Locale("es", "US"), Locale("es", "MX"), Locale("es", "ES"), Locale("es"))
        val ok = idiomas.any { l ->
            val r = runCatching { motor.setLanguage(l) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        }
        if (!ok) {
            alFaltarVoz?.invoke()
            return
        }
        motor.setSpeechRate(1.05f)
        motor.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = avisarHablando(true)
            override fun onDone(id: String?) { if (id == ultimoId) avisarHablando(false) }
            @Deprecated("Se mantiene por compatibilidad con Android 5")
            override fun onError(id: String?) { if (id == ultimoId) avisarHablando(false) }
            override fun onStop(id: String?, interrumpido: Boolean) { if (id == ultimoId) avisarHablando(false) }
        })
        lista = true
        pendiente?.let { pendiente = null; hablar(it, interrumpir = true) }
    }

    private fun avisarHablando(si: Boolean) {
        principal.post {
            if (hablando == si) return@post
            hablando = si
            alHablar?.invoke(si)
        }
    }

    private fun hablar(texto: String, interrumpir: Boolean) {
        val motor = tts
        if (motor == null || !lista) {
            pendiente = if (interrumpir || pendiente == null) texto else "$pendiente. $texto"
            return
        }
        ultimoId = "sbc${contador++}"
        val modo = if (interrumpir) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        runCatching { motor.speak(paraDecir(texto), modo, null, ultimoId) }
    }

    /**
     * Aviso de algo que pasó (canal nuevo, cargando, sin señal, favorito…). Va al lector de pantalla si
     * está encendido; si no, a la voz propia cuando el Modo Voz está activo.
     */
    fun anunciar(texto: String?, interrumpir: Boolean = true) {
        val t = texto?.trim().orEmpty()
        if (t.isEmpty()) return
        ultimoAviso = t
        ultimoAvisoEn = System.currentTimeMillis()
        if (lectorActivo()) {
            vista?.announceForAccessibility(t)
            return
        }
        if (activo) hablar(t, interrumpir)
    }

    /** Lee lo que acaba de recibir el foco (solo con la voz propia: TalkBack ya lo lee solo). */
    fun leerFoco(texto: String?) {
        if (!vozPropia()) return
        val t = texto?.trim().orEmpty()
        if (t.isEmpty()) return
        // Justo después de un aviso que ya dijo lo mismo («Canal 7, TVN»), no se repite.
        val reciente = System.currentTimeMillis() - ultimoAvisoEn < 1_500
        if (reciente && ultimoAviso.isNotEmpty() && t.startsWith(ultimoAviso)) return
        hablar(t, interrumpir = !reciente)
    }

    /** Lee lo que se tocó con el lector táctil (siempre interrumpe lo anterior). */
    fun leer(texto: String?) {
        if (!vozPropia()) return
        val t = texto?.trim().orEmpty()
        if (t.isNotEmpty()) hablar(t, interrumpir = true)
    }

    /** Muestra un aviso breve y además lo dice (si TalkBack está encendido, él mismo lee el aviso). */
    fun avisar(ctx: Context, texto: String, largo: Boolean = false) {
        Toast.makeText(ctx, texto, if (largo) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        if (vozPropia()) anunciar(texto.removePrefix("★").trim())
    }

    fun callar() {
        pendiente = null
        runCatching { tts?.stop() }
    }

    enum class Tono { LISTO, ERROR }

    /** Sonido corto de estado (solo en Modo Voz): «listo» cuando el canal empieza, «error» si no hay señal. */
    fun tono(t: Tono) {
        if (!activo) return
        runCatching {
            val g = tonos ?: ToneGenerator(AudioManager.STREAM_MUSIC, 45).also { tonos = it }
            when (t) {
                Tono.LISTO -> g.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                Tono.ERROR -> g.startTone(ToneGenerator.TONE_PROP_NACK, 300)
            }
        }
    }

    /** Lee en voz alta lo que recibe el foco dentro de una ventana (la pantalla principal o un diálogo). */
    fun vigilar(raiz: View) {
        raiz.viewTreeObserver.addOnGlobalFocusChangeListener { _, nueva ->
            if (nueva != null && leible(nueva)) leerFoco(describir(nueva))
        }
    }

    /** Diálogos: lee el título y el mensaje al abrirse, el foco de sus botones y la opción elegida en listas. */
    fun vigilar(d: AlertDialog) {
        val ventana = d.window?.decorView ?: return
        vigilar(ventana)
        val titulo = d.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.text?.toString().orEmpty()
        val mensaje = d.findViewById<TextView>(android.R.id.message)?.text?.toString().orEmpty()
        val lista = d.listView
        lista?.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                leerFoco(opcion(lista.adapter?.getItem(pos)?.toString()))
            }
            override fun onNothingSelected(p: AdapterView<*>?) = Unit
        }
        val partes = listOf(titulo, mensaje).filter { it.isNotBlank() }.toMutableList()
        // Lista de opciones: se dice cuántas hay y cuál está marcada.
        val n = lista?.adapter?.count ?: 0
        if (n > 0) partes += app.getString(R.string.voz_opciones, n)
        val inicio = partes.joinToString(". ")
        ventana.post {
            anunciar(inicio)
            val enfocada = ventana.findFocus()
            val sel = lista?.selectedItemPosition ?: AdapterView.INVALID_POSITION
            when {
                lista != null && sel != AdapterView.INVALID_POSITION -> leerFoco(opcion(lista.adapter?.getItem(sel)?.toString()))
                enfocada != null && enfocada !== lista -> leerFoco(describir(enfocada))
            }
        }
    }

    private fun opcion(texto: String?): String {
        val t = texto?.trim().orEmpty()
        return if (t.startsWith("✓")) app.getString(R.string.voz_marcada, t.removePrefix("✓").trim()) else t
    }

    fun apagar() {
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        lista = false
        runCatching { tonos?.release() }
        tonos = null
        avisarHablando(false)
    }

    companion object {
        /**
         * Solo se lee lo que se puede elegir o un texto: una lista o un contenedor que recibe el foco de paso
         * (por ejemplo, las filas de Películas) no se lee entero, porque diría todo lo que hay en pantalla.
         */
        fun leible(v: View): Boolean =
            v.isClickable || v.isLongClickable || v is TextView || !v.contentDescription.isNullOrBlank()

        /** Símbolos que la voz leería mal («★» se oye como «estrella negra»). */
        fun paraDecir(texto: String): String =
            texto.replace("★", "").replace(Regex("\\s*·\\s*"), ", ").replace(Regex("\\s+"), " ").trim()

        private val ORDEN = Regex("^(pon(er|me)?|busca(r)?|quiero ver|ver|el canal|canal)\\s+", RegexOption.IGNORE_CASE)

        /** Búsqueda hablada: «pon el canal 13» → «13», «busca Chilevisión» → «Chilevisión». */
        fun sinOrden(dicho: String): String {
            var q = dicho.trim()
            repeat(2) { q = q.replace(ORDEN, "").trim() }
            return q
        }

        /** Texto para leer de una vista: su descripción, su texto o el de sus hijos visibles. */
        fun describir(v: View): String {
            v.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
            if (v is EditText) {
                val texto = v.text?.toString().orEmpty()
                val pista = v.hint?.toString().orEmpty()
                val campo = v.context.getString(R.string.voz_campo)
                return listOf(pista, texto, campo).filter { it.isNotBlank() }.joinToString(", ")
            }
            if (v is TextView) return v.text?.toString().orEmpty()
            if (v is ViewGroup) {
                val partes = ArrayList<String>()
                juntar(v, partes)
                return partes.distinct().joinToString(", ")
            }
            return ""
        }

        private fun juntar(g: ViewGroup, partes: MutableList<String>) {
            for (i in 0 until g.childCount) {
                val h = g.getChildAt(i)
                if (h.visibility != View.VISIBLE || h.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO) continue
                val d = h.contentDescription?.toString()
                when {
                    !d.isNullOrBlank() -> partes += d
                    h is TextView -> h.text?.toString()?.takeIf { it.isNotBlank() }?.let { partes += it }
                    h is ViewGroup -> juntar(h, partes)
                }
            }
        }
    }
}
