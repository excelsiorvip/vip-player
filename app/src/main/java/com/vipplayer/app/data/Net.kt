package com.vipplayer.app.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object Net {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            // The proxy from Settings (none by default), read on every connection.
            .proxySelector(AppProxy)
            .proxyAuthenticator(okhttp3.Authenticator.JAVA_NET_AUTHENTICATOR)
            .build()
    }
}
