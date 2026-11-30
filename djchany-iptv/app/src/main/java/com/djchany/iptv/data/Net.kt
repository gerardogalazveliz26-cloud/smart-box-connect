package com.djchany.iptv.data

import android.content.Context
import android.os.Build
import com.djchany.iptv.R
import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

object Net {
    private var appContext: Context? = null

    /** Se llama al iniciar la app (antes de usar [client]). */
    fun init(c: Context) {
        appContext = c.applicationContext
    }

    val client: OkHttpClient by lazy {
        val b = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val out = if (req.header("User-Agent") == null) {
                    req.newBuilder().header("User-Agent", Prefs.userAgent).build()
                } else req
                chain.proceed(out)
            }
        legacyTrust()?.let { tm ->
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
            b.sslSocketFactory(ssl.socketFactory, tm)
        }
        b.build()
    }

    /**
     * Android 7.0 o anterior (muchos TV Box) no trae la raíz de Let's Encrypt (ISRG),
     * que usan muchos servidores con https. Se suman a las del sistema para que conecten.
     */
    private fun legacyTrust(): X509TrustManager? {
        if (Build.VERSION.SDK_INT >= 25) return null
        val ctx = appContext ?: return null
        return try {
            val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(null as KeyStore?) }
                .trustManagers.filterIsInstance<X509TrustManager>().first()
            val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            system.acceptedIssuers.forEachIndexed { i, c -> ks.setCertificateEntry("system$i", c) }
            val cf = CertificateFactory.getInstance("X.509")
            listOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2).forEachIndexed { i, res ->
                ctx.resources.openRawResource(res).use { ks.setCertificateEntry("isrg$i", cf.generateCertificate(it)) }
            }
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(ks) }
                .trustManagers.filterIsInstance<X509TrustManager>().first()
        } catch (e: Exception) {
            null
        }
    }
}
