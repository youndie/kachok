package io.github.youndie.kachok.remote.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import java.net.Proxy

internal actual fun directClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient =
    HttpClient(OkHttp) {
        engine { proxy = Proxy.NO_PROXY }
        configure()
    }
