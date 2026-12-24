package io.github.youndie.kachok.remote.adding

import kotlin.test.Test
import kotlin.test.assertEquals

class MagnetTest {
    @Test
    fun theHashIsAsTheListHasIt() {
        val read =
            mapOf(
                "magnet:?xt=urn:btih:$HEX" to HEX,
                "magnet:?xt=urn:btih:${HEX.uppercase()}&dn=a" to HEX,
                "magnet:?dn=a%20b&xt=urn:btih:$HEX&tr=udp%3A%2F%2Fa" to HEX,
                "magnet:?xt=urn%3Abtih%3a$HEX" to HEX,
                // The same twenty bytes in the other spelling.
                "magnet:?xt=urn:btih:$BASE32" to HEX,
                "magnet:?xt=urn:btih:${BASE32.lowercase()}" to HEX,
                "magnet:?xt=urn:btmh:1220aa&xt=urn:btih:$HEX" to HEX,
            )
        assertEquals(read, read.mapValues { (link) -> infoHashOf(link) })
    }

    @Test
    fun whatIsNoLinkIsToldApartFromALinkWithoutAHash() {
        val noLink = "This is not a magnet link. One begins with magnet:?"
        val noHash = "This magnet link has no info hash in it."
        val wrong =
            mapOf(
                "https://example.org/file.iso" to noLink,
                "xt=urn:btih:$HEX" to noLink,
                "magnet:?" to noHash,
                "magnet:?dn=$HEX" to noHash,
                "magnet:?xt=urn:btih:${HEX.dropLast(1)}" to noHash,
                "magnet:?xt=urn:btih:${HEX}0" to noHash,
                "magnet:?xt=urn:btih:${HEX.replace('e', 'g')}" to noHash,
                "magnet:?xt=urn:btih:${BASE32.replace('4', '1')}" to noHash,
                "magnet:?xt=urn:btih:$HEX" to null,
            )
        assertEquals(wrong, wrong.mapValues { (link) -> whatIsWrongWith(link) })
    }

    private companion object {
        const val HEX = "e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08"
        const val BASE32 = "4TZMDKOTW6QFZCAS6TTLBHIXYOS6E3YI"
    }
}
