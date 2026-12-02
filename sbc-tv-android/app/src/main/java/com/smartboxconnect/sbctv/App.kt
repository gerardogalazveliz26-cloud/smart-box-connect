package com.smartboxconnect.sbctv

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class App : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        Errores.instalar(this)
        // Índice de logos por nombre de canal (≈ 0,7 MB): se lee en segundo plano.
        Thread { Logos.cargarIndice(this); Paises.cargarIndice(this) }.start()
    }

    /** Logos de canales: en equipos de gama baja, menos memoria y colores de 16 bits. */
    override fun newImageLoader(): ImageLoader {
        val baja = Equipo.gamaBaja(this)
        // Algunos servidores de logos (imgur, CDNs) rechazan pedidos sin identificación de navegador.
        val cliente = OkHttpClient.Builder()
            // Logos: si un servidor no responde rápido se pasa al siguiente intento (no se espera de más).
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .addInterceptor { cadena ->
                cadena.proceed(
                    cadena.request().newBuilder()
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36")
                        .header("Accept", "image/avif,image/webp,image/png,image/svg+xml,image/*;q=0.8,*/*;q=0.5")
                        .build()
                )
            }
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(cliente)
            .components { add(SvgDecoder.Factory()) }
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (baja) 0.08 else 0.2).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("logos")).maxSizeBytes(if (baja) 20L shl 20 else 60L shl 20).build() }
            .allowRgb565(baja)
            .crossfade(!baja)
            .respectCacheHeaders(false)
            .build()
    }
}

object Equipo {
    /** Android TV / TV Box: modo de TV del sistema, launcher de TV o sin pantalla táctil. */
    fun pareceTv(ctx: Context): Boolean {
        val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager
        val pm = ctx.packageManager
        return ui?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) ||
            !pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
    }

    @Volatile private var cache: Boolean? = null

    /** TV Box y celulares de poca memoria (≤ 1,5 GB de RAM o marcados como «low RAM» por Android). */
    fun gamaBaja(ctx: Context): Boolean = cache ?: run {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val r = am.isLowRamDevice || am.memoryClass <= 128 || info.totalMem < 1_600L * 1024 * 1024
        cache = r
        r
    }
}
