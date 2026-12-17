package com.osorio.freemanga

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.UnknownHostException
import java.net.Proxy
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Discovered sites have a source identity scoped to exactly one publisher host. */
internal object WebPublic {
    private val retired = setOf("mangavault", "kumanga", "kmanga", "mangaoni", "novelcool")
    fun source(url: String): Source? {
        if (!PublishedImages.validUrl(url) || Sources.match(url) != null) return null
        val host = Sources.host(url) ?: return null
        if (host.split('.').any { it.replace("-", "") in retired }) return null
        return Source("Web · $host", "https://${url.toHttpUrlOrNull()!!.host}/")
    }

    fun owner(url: String, name: String): Source? =
        (Sources.match(url) ?: if (name.startsWith("Web · ")) source(url) else null)?.takeIf { it.name == name }

    private fun routable(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
        val b = a.address.map { it.toInt() and 255 }
        if (b.size == 16) return b[0] in 0x20..0x3f && !(b[0] == 0x20 && b[1] == 2) &&
            !(b[0] == 0x20 && b[1] == 1 && b[2] == 0 && b[3] == 0)
        return b[0] !in setOf(0,127) && b[0] < 224 && !(b[0] == 100 && b[1] in 64..127) &&
            !(b[0] == 198 && b[1] in 18..19)
    }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().proxy(Proxy.NO_PROXY).dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).takeIf { it.isNotEmpty() && it.all(::routable) }
                    ?: throw UnknownHostException("Public hosts only")
        }).addNetworkInterceptor { chain ->
            if (!PublishedImages.validUrl(chain.request().url.toString())) throw IOException("Invalid public URL")
            chain.proceed(chain.request())
        }.followSslRedirects(false).callTimeout(7, TimeUnit.SECONDS).build()
    }
}
