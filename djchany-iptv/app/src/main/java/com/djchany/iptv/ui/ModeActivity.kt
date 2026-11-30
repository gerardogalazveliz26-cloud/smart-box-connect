package com.djchany.iptv.ui

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.djchany.iptv.R
import com.djchany.iptv.data.Prefs

/** Pregunta, la primera vez, si la app se usará en celular, tablet o Android TV. */
class ModeActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_CHANGE = "change"
        fun change(ctx: Context) = ctx.startActivity(Intent(ctx, ModeActivity::class.java).putExtra(EXTRA_CHANGE, true))
    }

    private data class Option(val mode: String, val tile: Int, val rec: Int)

    private val options = listOf(
        Option(Device.PHONE, R.id.optMobile, R.id.tvRecMobile),
        Option(Device.TABLET, R.id.optTablet, R.id.tvRecTablet),
        Option(Device.TV, R.id.optTv, R.id.tvRecTv),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mode)
        layoutFor(resources.configuration)

        val suggested = Device.suggested(this)
        options.forEach { o ->
            val tile = findViewById<View>(o.tile)
            findViewById<View>(o.rec).visibility = if (o.mode == suggested) View.VISIBLE else View.GONE
            tile.focusZoom(1.06f)
            tile.setOnClickListener { pick(o.mode) }
        }
        val current = Prefs.deviceMode?.takeIf { m -> options.any { it.mode == m } } ?: suggested
        findViewById<View>(options.first { it.mode == current }.tile).requestFocus()
    }

    /** En horizontal, las tres tarjetas se achican si la pantalla es angosta (celular acostado). */
    private fun layoutFor(config: Configuration) {
        if (config.orientation == Configuration.ORIENTATION_PORTRAIT) return
        val d = resources.displayMetrics.density
        val w = minOf(210, (config.screenWidthDp - 40) / 3 - 16)
        options.forEach { o ->
            val tile = findViewById<View>(o.tile)
            tile.layoutParams = tile.layoutParams.apply { width = (w * d).toInt() }
        }
    }

    private fun pick(mode: String) {
        Prefs.deviceMode = mode
        val change = intent.getBooleanExtra(EXTRA_CHANGE, false)
        val next = if (change) Intent(this, HomeActivity::class.java) else Intent(this, LoginActivity::class.java)
        startActivity(next.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
