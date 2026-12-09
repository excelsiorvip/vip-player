package com.vipplayer.app.data

import java.io.IOException
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * The proxy from Settings, for everything the app downloads: playlists, the TV guide,
 * pictures and the streams themselves (ExoPlayer and VLC). It is read on every
 * connection, so a change applies at once, without restarting the app.
 */
object AppProxy : ProxySelector() {
    private val system: ProxySelector? = getDefault()

    /** Settings value: "" = no proxy, else "http://host:port" or "socks://host:port". */
    val current: Parsed? get() = parse(Store.proxy)

    class Parsed(val type: Proxy.Type, val host: String, val port: Int) {
        val scheme: String get() = if (type == Proxy.Type.SOCKS) "socks" else "http"
        override fun toString() = "$scheme://$host:$port"
    }

    fun parse(value: String): Parsed? {
        val v = value.trim()
        if (v.isEmpty()) return null
        val socks = v.startsWith("socks", ignoreCase = true)
        val rest = v.substringAfter("://", v)
        val host = rest.substringBeforeLast(':').trim().trim('[', ']')
        val port = rest.substringAfterLast(':', "").trim().trimEnd('/').toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return Parsed(if (socks) Proxy.Type.SOCKS else Proxy.Type.HTTP, host, port)
    }

    fun install() {
        setDefault(this)
        Authenticator.setDefault(object : Authenticator() {
            override fun getPasswordAuthentication(): PasswordAuthentication? {
                if (requestorType != RequestorType.SERVER || requestingHost == current?.host) {
                    val user = Store.proxyUser
                    if (user.isNotEmpty()) return PasswordAuthentication(user, Store.proxyPassword.toCharArray())
                }
                return null
            }
        })
    }

    private fun isLocal(host: String?): Boolean {
        val h = host?.lowercase() ?: return true
        return h == "localhost" || h.startsWith("127.") || h == "::1" || h.startsWith("10.") ||
            h.startsWith("192.168.") || h.endsWith(".local")
    }

    override fun select(uri: URI?): List<Proxy> {
        val p = current
        if (p == null || uri == null || isLocal(uri.host)) return system?.select(uri) ?: listOf(Proxy.NO_PROXY)
        return listOf(Proxy(p.type, InetSocketAddress.createUnresolved(p.host, p.port)))
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        system?.connectFailed(uri, sa, ioe)
    }
}
