package io.github.youndie.kachok.remote.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

/**
 * A client that asks the address itself and never the phone's proxy. A proxy is there for the internet:
 * most cannot reach a computer at home, and every one of them would be given the pairing's token to read.
 */
internal expect fun directClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient
