package com.smartboxconnect.sbctv

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache

class App : Application(), ImageLoaderFactory {

    /** Logos de canales: en equipos de gama baja, menos memoria y colores de 16 bits. */
    override fun newImageLoader(): ImageLoader {
        val baja = Equipo.gamaBaja(this)
        return ImageLoader.Builder(this)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (baja) 0.08 else 0.2).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("logos")).maxSizeBytes(if (baja) 20L shl 20 else 60L shl 20).build() }
            .allowRgb565(baja)
            .crossfade(!baja)
            .respectCacheHeaders(false)
            .build()
    }
}

object Equipo {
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
