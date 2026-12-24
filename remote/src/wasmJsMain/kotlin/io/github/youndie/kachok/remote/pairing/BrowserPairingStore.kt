@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.youndie.kachok.remote.pairing

import io.github.youndie.kachok.remote.net.Pairing
import kotlinx.serialization.json.Json

/**
 * What the browser keeps for this address and shows to no other. It is not sealed, as a phone's is: a browser has no key
 * that it would not give the page, and a page that came over a cleartext address is given none at all.
 */
internal class BrowserPairingStore : PairingStore {
    /** Of a browser that keeps nothing, as a private window may: until the page is closed. */
    private var pairing: Pairing? = null

    override suspend fun read(): Pairing? = pairing ?: kept(KEY)?.let(::pairingIn)

    override suspend fun write(pairing: Pairing) {
        this.pairing = pairing
        if (!keep(KEY, Json.encodeToString(pairing))) {
            println(
                "kachok: this browser keeps nothing, so it is paired until the page is closed",
            )
        }
    }

    override suspend fun forget() {
        pairing = null
        drop(KEY)
    }

    private fun pairingIn(text: String): Pairing? =
        try {
            Json.decodeFromString<Pairing>(text)
        } catch (unknown: IllegalArgumentException) {
            // Not its text: the token is in it.
            println("kachok: what this browser kept of the pairing cannot be read")
            null
        }

    private companion object {
        const val KEY = "kachok.pairing"
    }
}

@JsFun("(key) => { try { return window.localStorage.getItem(key); } catch (e) { return null; } }")
private external fun kept(key: String): String?

@JsFun("(key, text) => { try { window.localStorage.setItem(key, text); return true; } catch (e) { return false; } }")
private external fun keep(
    key: String,
    text: String,
): Boolean

@JsFun("(key) => { try { window.localStorage.removeItem(key); } catch (e) { } }")
private external fun drop(key: String)
