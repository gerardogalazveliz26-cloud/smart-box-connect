package com.smartboxconnect.sbctv

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Un mismo resolvedor para el catálogo, los reproductores del plugin y los segmentos HLS. */
internal object DnsDeportes {
    val google: DnsOverHttps by lazy {
        // Cliente independiente para que las consultas DNS no esperen por las descargas de video.
        val consultas = OkHttpClient.Builder().callTimeout(7, TimeUnit.SECONDS).build()
        val servidores = listOf("8.8.8.8", "8.8.4.4", "2001:4860:4860::8888", "2001:4860:4860::8844")
        DnsOverHttps.Builder()
            .client(consultas)
            .url("https://dns.google/dns-query".toHttpUrl())
            .bootstrapDnsHosts(servidores.map { InetAddress.getByName(it) })
            .build()
    }
}
