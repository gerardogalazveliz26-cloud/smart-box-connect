package com.smartboxconnect.sbctv

import android.app.Activity
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Teclado en pantalla para los buscadores. En muchos TV Box Android no lo abre solo al enfocar o
 * pulsar OK en un campo: se pide de dos formas (WindowInsetsController y, si no, SHOW_FORCED) y se reintenta.
 */
object Teclado {

    fun mostrar(campo: EditText, ventana: Window?) {
        if (!campo.isAttachedToWindow) return
        campo.requestFocus()
        val imm = campo.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        ventana?.let { WindowCompat.getInsetsController(it, campo).show(WindowInsetsCompat.Type.ime()) }
        if (!imm.showSoftInput(campo, InputMethodManager.SHOW_IMPLICIT)) {
            @Suppress("DEPRECATION")
            imm.showSoftInput(campo, InputMethodManager.SHOW_FORCED)
        }
    }

    /** Muestra el teclado ahora y lo reintenta un par de veces (el sistema a veces lo ignora la primera). */
    fun mostrarConReintentos(campo: EditText, ventana: Window?) {
        for (ms in longArrayOf(0, 250, 700)) campo.postDelayed({ mostrar(campo, ventana) }, ms)
    }

    /** Campo de búsqueda usable con control remoto: OK (o un toque) sobre él abre el teclado. */
    fun alPulsarOk(campo: EditText, act: Activity) {
        campo.setOnClickListener { mostrarConReintentos(campo, act.window) }
        campo.setOnKeyListener { _, tecla, evento ->
            val ok = tecla == KeyEvent.KEYCODE_DPAD_CENTER || tecla == KeyEvent.KEYCODE_ENTER ||
                tecla == KeyEvent.KEYCODE_NUMPAD_ENTER || tecla == KeyEvent.KEYCODE_BUTTON_A
            if (ok && evento.action == KeyEvent.ACTION_UP) { mostrarConReintentos(campo, act.window); true }
            else ok && evento.action == KeyEvent.ACTION_DOWN
        }
    }

    fun ocultar(v: View) {
        (v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }
}
