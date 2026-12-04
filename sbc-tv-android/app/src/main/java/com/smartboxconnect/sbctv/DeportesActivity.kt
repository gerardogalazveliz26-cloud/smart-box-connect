package com.smartboxconnect.sbctv

import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

class DeportesActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private val origen = "https://deportes.sbc.invalid/"
    private val paginas = setOf("index.html", "host.js", "plugin.js", "ui.js", "marcas.js")
    private val imagenes by lazy { assets.list("deportes/imagenes").orEmpty().map { "imagenes/$it" }.toSet() }
    private val cliente = OkHttpClient.Builder().dns(DnsDeportes.google).followRedirects(false).build()
    private val sitios = setOf("api.wqxag.com", "futbol-libretv.top", "futbol-libre.app",
        "tvf90.com", "la18hd.su", "streamxhd.st", "streamtp99a.sbs")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        web.webViewClient = object : WebViewClient() {
            @Deprecated("Compatibilidad con Android TV antiguo")
            override fun shouldOverrideUrlLoading(view: WebView, url: String) = true
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val path = request.url.toString().removePrefix(origen)
                if (request.url.host == "deportes.sbc.invalid" && request.url.path == "/arte") {
                    return imagenCanal(request.url.getQueryParameter("url").orEmpty())
                }
                if (path in imagenes) return WebResourceResponse("image/webp", null, assets.open("deportes/" + path))
                if (path in paginas && request.url.toString() == origen + path) {
                    val tipo = if (path.endsWith(".js")) "application/javascript" else "text/html"
                    return WebResourceResponse(tipo, "UTF-8", assets.open("deportes/" + path))
                }
                return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(byteArrayOf()))
            }
        }
        web.addJavascriptInterface(Puente(), "Deportes")
        web.loadUrl(origen + "index.html")
    }

    private fun imagenCanal(direccion: String): WebResourceResponse {
        val vacia = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(byteArrayOf()))
        val url = direccion.toHttpUrlOrNull() ?: return vacia
        if (!url.isHttps || url.port != 443 || url.host !in sitios) return vacia
        return runCatching {
            cliente.newCall(Request.Builder().url(url).build()).execute().use { respuesta ->
                val body = respuesta.body ?: return vacia
                val mime = body.contentType()?.let { it.type + "/" + it.subtype }
                if (!respuesta.isSuccessful || mime !in setOf("image/png", "image/jpeg", "image/webp", "image/gif")) return vacia
                val fuente = body.source()
                if (fuente.request(500_001)) return vacia
                WebResourceResponse(mime, null, ByteArrayInputStream(fuente.readByteArray()))
            }
        }.getOrDefault(vacia)
    }

    inner class Puente {
        @JavascriptInterface fun cerrar() = runOnUiThread { finish() }

        @JavascriptInterface fun reproducir(titulo: String, url: String) = runOnUiThread {
            if (!isFinishing && url.toHttpUrlOrNull()?.isHttps == true) {
                ReproductorActivity.abrir(this@DeportesActivity, "", titulo, listOf(titulo to url), enVivo = true)
            }
        }

        @JavascriptInterface fun leer(id: Int, url: String, cabeceras: String, espera: Int) {
            lifecycleScope.launch {
                val (codigo, texto) = withContext(Dispatchers.IO) {
                    runCatching {
                        val destino = requireNotNull(url.toHttpUrlOrNull())
                        require(destino.isHttps && destino.port == 443 && (destino.host in sitios ||
                            listOf(".ftlly.com", ".fubo18.com", ".domhsd.com").any { destino.host.endsWith(it) }))
                        val req = Request.Builder().url(destino)
                        val headers = JSONObject(cabeceras)
                        for (nombre in listOf("Referer", "Sec-Fetch-Dest")) {
                            if (headers.has(nombre)) req.header(nombre, headers.getString(nombre))
                        }
                        val call = cliente.newCall(req.build())
                        call.timeout().timeout(espera.coerceIn(1000, 15000).toLong(), TimeUnit.MILLISECONDS)
                        call.execute().use { respuesta ->
                            val fuente = requireNotNull(respuesta.body).source()
                            require(!fuente.request(2_000_001))
                            respuesta.code to fuente.readUtf8()
                        }
                    }.getOrDefault(0 to "")
                }
                if (!isDestroyed && !isFinishing) web.evaluateJavascript(
                    "window.respuestaSbc($id,$codigo," + JSONObject.quote(texto) + ")", null)
            }
        }
    }

    override fun onDestroy() {
        cliente.dispatcher.cancelAll()
        web.removeJavascriptInterface("Deportes")
        web.destroy()
        super.onDestroy()
    }
}
