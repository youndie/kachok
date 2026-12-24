package io.github.youndie.kachok.remote.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.js.Js

/** The browser's own socket. Whether it goes through a proxy is the browser's to know: a page is not told. */
internal actual fun directClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(Js, configure)
