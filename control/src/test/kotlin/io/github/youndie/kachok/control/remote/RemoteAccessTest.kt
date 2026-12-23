package io.github.youndie.kachok.control.remote

import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RemoteAccessTest {
    private val config = Files.createTempDirectory("kachok-access")

    @AfterTest
    fun clean() {
        config.toFile().deleteRecursively()
    }

    /** The places are a promise: a later version that looked elsewhere would let none of the phones in. */
    @Test
    fun whatIsKeptIsWhereTheNextVersionLooksForIt() {
        val access = RemoteAccess(config)
        val issued = access.devices.issue("Pixel", replaces = null)
        assertNotNull(access.devices.hello(issued.deviceId, issued.token))
        assertTrue(config.resolve("remote/instance.properties").exists())
        assertEquals(
            listOf("${issued.deviceId}.properties"),
            config.resolve("remote/devices").listDirectoryEntries().map { it.name },
        )
    }

    @Test
    fun aLinkCarriesTheFirstEightAddressesThePortAndTheCode() {
        val access = RemoteAccess(config)
        val code = access.codes.show()
        val many = List(9) { "10.0.0.$it" }
        val link = access.link(code, many)
        assertEquals(many.take(8), link.hosts)
        assertEquals(access.identity.port to code.value, link.port to link.code)
    }
}
