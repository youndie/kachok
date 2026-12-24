package io.github.youndie.kachok.wire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PairingLinkTest {
    @Test
    fun theTextIsTheOneAPhoneOfAnyVersionReads() {
        assertEquals(
            "kachok://pair?host=192.168.0.20&host=10.0.0.7&port=6890&code=K7Q2M4XD",
            PairingLink(listOf("192.168.0.20", "10.0.0.7"), 6890, "K7Q2M4XD").text,
        )
    }

    @Test
    fun whatWasWrittenIsRead() {
        val read = assertNotNull(PairingLink.parse(PairingLink(listOf("192.168.0.20", "10.0.0.7"), 1, "K7Q2M4XD").text))
        assertEquals(listOf("192.168.0.20", "10.0.0.7"), read.hosts)
        assertEquals(1, read.port)
        assertEquals("K7Q2M4XD", read.code)
    }

    @Test
    fun aWordOfALaterVersionIsSkippedAndTheOrderDoesNotMatter() {
        val read =
            assertNotNull(PairingLink.parse("kachok://pair?code=K7Q2M4XD&name=study&flag&port=65535&host=10.0.0.7"))
        assertEquals(listOf("10.0.0.7"), read.hosts)
        assertEquals(65_535, read.port)
        assertEquals("K7Q2M4XD", read.code)
    }

    @Test
    fun theSameLinkIsAPagesAddress() {
        val link = PairingLink(listOf("192.168.0.20", "10.0.0.7"), 6890, "K7Q2M4XD")
        assertEquals("http://192.168.0.20:6890/#code=K7Q2M4XD&host=10.0.0.7", link.page)
        val read = assertNotNull(PairingLink.parse(link.page))
        assertEquals(listOf("192.168.0.20", "10.0.0.7"), read.hosts)
        assertEquals(6890, read.port)
        assertEquals("K7Q2M4XD", read.code)
    }

    @Test
    fun aBrowserLeavesOutThePortOfEveryPage() {
        assertEquals(80, assertNotNull(PairingLink.parse("http://192.168.0.20/#code=K7Q2M4XD")).port)
    }

    @Test
    fun somethingElseIsNotALink() {
        listOf(
            "",
            "http://192.168.0.20:6890/",
            "http://192.168.0.20:6890/#",
            "http://192.168.0.20:6890/#code=",
            "http://192.168.0.20:6890/?code=K7Q2M4XD",
            "http://192.168.0.20:http/#code=K7Q2M4XD",
            "http://:6890/#code=K7Q2M4XD",
            "https://192.168.0.20:6890/#code=K7Q2M4XD",
            "https://example.com/?host=10.0.0.7&port=6890&code=K7Q2M4XD",
            "https://example.com/?from=somewhere&host=10.0.0.7&port=6890&code=K7Q2M4XD",
            "kachok://pair?",
            "kachok://pair?port=6890&code=K7Q2M4XD",
            "kachok://pair?host=&port=6890&code=K7Q2M4XD",
            "kachok://pair?host=10.0.0.7&code=K7Q2M4XD",
            "kachok://pair?host=10.0.0.7&port=0&code=K7Q2M4XD",
            "kachok://pair?host=10.0.0.7&port=65536&code=K7Q2M4XD",
            "kachok://pair?host=10.0.0.7&port=http&code=K7Q2M4XD",
            "kachok://pair?host=10.0.0.7&port=6890",
            "kachok://pair?host=10.0.0.7&port=6890&code=",
        ).forEach { assertNull(PairingLink.parse(it), "for '$it'") }
    }
}
