package com.smartboxconnect.sbctv

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lector táctil propio de SBC TV (Modo Voz celular): funciona como TalkBack, pero solo dentro de la app
 * y solo mientras el Modo Voz celular está elegido. No cambia nada del sistema.
 *
 * - Tocar: lee lo que hay debajo del dedo y lo marca con un recuadro azul.
 * - Arrastrar el dedo despacio: va leyendo lo que va tocando (explorar).
 * - Doble toque (en cualquier parte): abre lo marcado.
 * - Doble toque manteniendo el dedo: pulsación larga (favoritos).
 * - Deslizar a la derecha / izquierda: siguiente / anterior en la pantalla.
 * - Deslizar arriba / abajo: lo decide la pantalla ([alDeslizarVertical]); si no, siguiente / anterior.
 * - Arrastrar con dos dedos: mueve la lista (como TalkBack) y al soltar lee el primer canal visible.
 * - Tocar con dos dedos sin moverlos: [alDosDedos] (hablarle a la app).
 */
class ExploradorTactil(
    private val raiz: View,
    private val voz: Voz,
    private val activo: () -> Boolean,
) {
    /** Deslizar arriba (+1) o abajo (−1). Devuelve true si la pantalla lo usó (cambiar de canal, etc.). */
    var alDeslizarVertical: ((paso: Int) -> Boolean)? = null

    /** Deslizar a la derecha (+1) o izquierda (−1). true si la pantalla lo usó (filas de Películas, etc.). */
    var alDeslizarHorizontal: ((paso: Int) -> Boolean)? = null

    /** Toque con dos dedos: hablarle a la app (órdenes de voz). */
    var alDosDedos: (() -> Unit)? = null

    /** Texto propio para algunas vistas (por ejemplo, el video: «Estás viendo el canal 7…»). */
    var describirEspecial: ((View) -> String?)? = null

    private val ctx: Context = raiz.context
    private val dp = ctx.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private var elegido: WeakReference<View>? = null
    private var marco: View? = null

    private var x0 = 0f
    private var y0 = 0f
    private var t0 = 0L
    private var explorando = false
    private var segundoToque = false
    private var mantenido = false
    private var ultimoToque = 0L
    private var dosDedos = false
    private var moviendoDos = false
    private var yDos = 0f
    private var yDosInicio = 0f
    private var desplazable: View? = null
    private val mantener = Runnable {
        mantenido = true
        elegidoVista()?.let { it.performLongClick() }
    }

    fun elegidoVista(): View? = elegido?.get()?.takeIf { it.isShown }

    /** Recibe cada toque de la ventana. true = el lector lo usó (no llega a la pantalla). */
    fun tocar(e: MotionEvent): Boolean {
        if (!activo()) {
            ocultarMarco()
            return false
        }
        val quieto = 18 * dp
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y; t0 = e.eventTime
                dosDedos = false
                explorando = false
                mantenido = false
                segundoToque = e.eventTime - ultimoToque < 320
                if (segundoToque) handler.postDelayed(mantener, 550)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                handler.removeCallbacks(mantener)
                if (e.pointerCount == 2 && !explorando) {
                    dosDedos = true
                    moviendoDos = false
                    yDos = (e.getY(0) + e.getY(1)) / 2
                    yDosInicio = yDos
                    desplazable = buscarDesplazable(((e.getX(0) + e.getX(1)) / 2).toInt(), yDos.toInt())
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (dosDedos) {
                    if (e.pointerCount >= 2) {
                        val y = (e.getY(0) + e.getY(1)) / 2
                        if (abs(y - yDosInicio) > quieto) moviendoDos = true
                        if (moviendoDos) desplazable?.scrollBy(0, (yDos - y).toInt())
                        yDos = y
                    }
                    return true
                }
                val d = hypot(e.x - x0, e.y - y0)
                if (d > quieto) handler.removeCallbacks(mantener)
                // Movimiento lento: se explora (un deslizamiento rápido es un gesto y se ve al soltar).
                if (!explorando && !segundoToque && d > quieto && e.eventTime - t0 > 280) explorando = true
                if (explorando) elegirEn(e.x, e.y, soloSiCambia = true)
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(mantener)
                if (dosDedos) {
                    dosDedos = false
                    ultimoToque = 0L
                    if (moviendoDos) leerPrimeroVisible()
                    else if (e.eventTime - t0 < 600) alDosDedos?.invoke()
                    desplazable = null
                    return true
                }
                val dx = e.x - x0
                val dy = e.y - y0
                val d = hypot(dx, dy)
                val esToque = !mantenido && !explorando && d < quieto
                when {
                    mantenido || explorando -> Unit
                    d > 60 * dp && e.eventTime - t0 < 450 -> deslizar(dx, dy)
                    esToque && segundoToque -> activar()
                    esToque -> elegirEn(e.x, e.y, soloSiCambia = false)
                }
                // Solo un toque simple puede ser el primero de un doble toque.
                ultimoToque = if (esToque && !segundoToque) e.eventTime else 0L
            }
            MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(mantener)
        }
        return true
    }

    private fun deslizar(dx: Float, dy: Float) {
        if (abs(dx) > abs(dy)) {
            val paso = if (dx > 0) 1 else -1
            if (alDeslizarHorizontal?.invoke(paso) != true) mover(paso)
        } else {
            val paso = if (dy < 0) 1 else -1
            if (alDeslizarVertical?.invoke(paso) != true) mover(paso)
        }
    }

    /** Siguiente / anterior en el orden de lectura (de arriba abajo y de izquierda a derecha). */
    fun mover(paso: Int) {
        val todos = objetivos()
        if (todos.isEmpty()) return
        val i = elegidoVista()?.let { todos.indexOf(it) } ?: -1
        val n = if (i < 0) (if (paso > 0) 0 else todos.size - 1) else i + paso
        if (n !in todos.indices) {
            voz.tono(Voz.Tono.ERROR) // borde de la pantalla
            return
        }
        elegir(todos[n])
    }

    /** Marca la vista, la muestra con el recuadro y la lee (o lee [textoPropio]). */
    fun elegir(v: View, textoPropio: String? = null) {
        elegido = WeakReference(v)
        mostrarMarco(v)
        val texto = textoPropio ?: describirEspecial?.invoke(v) ?: Voz.describir(v)
        voz.leer(texto.ifBlank { ctx.getString(R.string.voz_sin_texto) })
    }

    private fun activar() {
        val v = elegidoVista() ?: return
        // Opción de una lista de diálogo (Listas, Modo voz…): sus filas no son botones, se elige como en la lista.
        val lista = v.parent as? android.widget.AdapterView<*>
        if (lista != null) {
            val pos = lista.getPositionForView(v)
            if (pos != android.widget.AdapterView.INVALID_POSITION) {
                lista.performItemClick(v, pos, lista.getItemIdAtPosition(pos))
                return
            }
        }
        if (v is EditText) {
            v.requestFocus()
            (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(v, 0)
            return
        }
        v.performClick()
    }

    private fun elegirEn(x: Float, y: Float, soloSiCambia: Boolean) {
        val profundo = buscar(raiz, x.toInt(), y.toInt()) ?: return
        var v: View? = profundo
        while (v != null && v !== raiz && !accionable(v)) v = v.parent as? View
        val destino = if (v != null && v !== raiz) v
        else profundo.takeIf { conTexto(it) } ?: return
        if (soloSiCambia && destino === elegidoVista()) return
        elegir(destino)
    }

    /** La vista más profunda que está debajo del punto (coordenadas de la ventana). */
    private fun buscar(v: View, x: Int, y: Int): View? {
        if (!v.isShown || v === marco) return null
        val r = Rect()
        if (!v.getGlobalVisibleRect(r) || !r.contains(x, y)) return null
        if (v is ViewGroup) {
            for (i in v.childCount - 1 downTo 0) buscar(v.getChildAt(i), x, y)?.let { return it }
        }
        return v
    }

    /** La lista (o lo que se pueda desplazar) que está debajo de los dos dedos. */
    private fun buscarDesplazable(x: Int, y: Int): View? {
        var v: View? = buscar(raiz, x, y)
        while (v != null && !(v.canScrollVertically(1) || v.canScrollVertically(-1))) v = v.parent as? View
        return v
    }

    /** Después de mover la lista con dos dedos: lee el primer elemento que quedó a la vista. */
    private fun leerPrimeroVisible() {
        val g = desplazable as? ViewGroup ?: return
        val zona = Rect()
        if (!g.getGlobalVisibleRect(zona)) return
        handler.post {
            for (i in 0 until g.childCount) {
                val h = g.getChildAt(i)
                val rh = Rect()
                if (h.isShown && h.getGlobalVisibleRect(rh) && rh.top >= zona.top && accionable(h)) { elegir(h); return@post }
            }
        }
    }

    private fun accionable(v: View) =
        v.isEnabled && (v.isClickable || v.isLongClickable || v is EditText || v.parent is android.widget.AdapterView<*>)

    private fun conTexto(v: View) =
        !v.contentDescription.isNullOrBlank() || (v is TextView && !v.text.isNullOrBlank())

    /** Lo que se puede recorrer deslizando: botones, canales, campos y textos sueltos. */
    private fun objetivos(): List<View> {
        val lista = ArrayList<View>()
        fun recorrer(v: View, dentro: Boolean) {
            if (!v.isShown || v === marco) return
            if (v.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) return
            val r = Rect()
            if (!v.getGlobalVisibleRect(r) || r.width() < 4 || r.height() < 4) return
            val acc = v !== raiz && accionable(v)
            if (acc) lista += v
            else if (!dentro && v !is ViewGroup && conTexto(v) &&
                v.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO) lista += v
            if (v is ViewGroup) for (i in 0 until v.childCount) recorrer(v.getChildAt(i), dentro || acc)
        }
        recorrer(raiz, false)
        // Orden de lectura: por filas (con tolerancia) y, dentro de la fila, de izquierda a derecha.
        val fila = (24 * dp).toInt().coerceAtLeast(1)
        return lista.distinct().map { v ->
            val pos = IntArray(2).also { v.getLocationInWindow(it) }
            Triple(v, pos[1] / fila, pos[0])
        }.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }
    }

    private fun mostrarMarco(v: View) {
        val decor = raiz as? FrameLayout ?: return
        val r = Rect()
        if (!v.getGlobalVisibleRect(r)) return
        val m = marco ?: View(ctx).apply {
            background = GradientDrawable().apply {
                setStroke((3 * dp).toInt(), 0xFF35B6FF.toInt())
                cornerRadius = 10 * dp
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
            isFocusable = false
            decor.addView(this, FrameLayout.LayoutParams(0, 0))
            marco = this
        }
        val borde = (3 * dp).toInt()
        m.layoutParams = FrameLayout.LayoutParams(r.width() + borde * 2, r.height() + borde * 2)
        m.x = (r.left - borde).toFloat()
        m.y = (r.top - borde).toFloat()
        m.visibility = View.VISIBLE
        m.bringToFront()
    }

    fun ocultarMarco() {
        marco?.visibility = View.GONE
    }

    companion object {
        /** Diálogos: su ventana también pasa por el lector (si no, se tocarían sin saber qué hay). */
        fun instalar(ventana: Window, voz: Voz, activo: () -> Boolean): ExploradorTactil {
            val original = ventana.callback
            val e = ExploradorTactil(ventana.decorView, voz, activo)
            ventana.callback = object : Window.Callback by original {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean =
                    e.tocar(event) || original.dispatchTouchEvent(event)
            }
            return e
        }
    }
}
