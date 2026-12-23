package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.control.socket.WebSocketServer
import io.github.youndie.kachok.wire.PairingLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.nio.file.Files
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What `kachok remote` is answered, without the lock it asks through (B-218). */
class RemoteDeskTest {
    private val root = Files.createTempDirectory("kachok-desk")
    private val kept = root.resolve("remote").resolve("devices")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val open = mutableListOf<AutoCloseable>()

    @AfterTest
    fun clean() {
        open.forEach { it.close() }
        scope.cancel()
        root.toFile().deleteRecursively()
    }

    private fun desk(
        access: RemoteAccess,
        addresses: List<String> = listOf("192.168.0.20"),
    ): RemoteDesk {
        val listener =
            RemoteListener(
                RemoteListener.bound(0),
                access.codes,
                access.devices,
                access.identity,
                null,
                scope,
                WebSocketServer.Guard(),
            ) { null }
        open += listener
        return RemoteDesk(access, listener) { addresses }
    }

    /** A phone that has said hello once, and the id it was given. */
    private fun paired(name: String): String {
        val devices = RemoteAccess(root).devices
        val issued = devices.issue(name, replaces = null)
        assertNotNull(devices.hello(issued.deviceId, issued.token))
        return issued.deviceId
    }

    private fun RemoteDesk.names() =
        assertIs<RemoteAnswer.Devices>(answer(RemoteQuestion.Devices)).devices.map { it.name }

    @Test
    fun aDeviceIsRevokedByTheBeginningOfItsId() {
        val phone = paired("Pixel")
        paired("iPad")
        val access = RemoteAccess(root)
        val desk = desk(access)
        assertEquals(setOf("Pixel", "iPad"), desk.names().toSet())
        val revoked = assertIs<RemoteAnswer.Revoked>(desk.answer(RemoteQuestion.Revoke(phone.take(12).uppercase())))
        assertEquals("Pixel", revoked.device.name)
        assertEquals(phone, revoked.device.id)
        assertEquals(listOf("iPad"), desk.names())
        assertEquals(false, kept.resolve("$phone.properties").exists())
    }

    @Test
    fun anIdThatNamesNobodyOrTwoIsRefusedAndNobodyIsRevoked() {
        val phone = paired("Pixel")
        val twin = phone.dropLast(1) + if (phone.last() == '0') '1' else '0'
        kept.resolve("$phone.properties").copyTo(kept.resolve("$twin.properties"))
        val desk = desk(RemoteAccess(root))

        fun refusal(id: String) = assertIs<RemoteAnswer.Refused>(desk.answer(RemoteQuestion.Revoke(id))).why
        assertEquals("no device here has an id that begins with 'zz'", refusal("zz"))
        assertEquals("no device here has an id that begins with ''", refusal(""))
        val both = phone.dropLast(1)
        assertEquals("2 devices have an id that begins with '$both'; give more of it", refusal(both))
        assertEquals(2, desk.names().size)
        assertIs<RemoteAnswer.Revoked>(desk.answer(RemoteQuestion.Revoke(twin)))
        assertEquals(1, desk.names().size)
    }

    /** The switch is off, or no client runs: a record is all there is to delete. */
    @Test
    fun whileNobodyMayConnectAPhoneIsRevokedAndNothingElseIsAnswered() {
        val phone = paired("Pixel")
        paired("iPad")
        val devices = RemoteAccess.devicesIn(root)
        val desk = RemoteDesk(devices)
        for (question in listOf(RemoteQuestion.Devices, RemoteQuestion.Code)) {
            assertContains(assertIs<RemoteAnswer.Refused>(desk.answer(question)).why, "lets no remotes in")
        }
        val revoked = assertIs<RemoteAnswer.Revoked>(desk.answer(RemoteQuestion.Revoke(phone.take(8)))).device
        assertEquals("Pixel", revoked.name)
        assertEquals(false, revoked.isConnected)
        assertEquals(listOf("iPad"), devices.devices.value.map { it.name })
        assertEquals(false, kept.resolve("$phone.properties").exists())
    }

    @Test
    fun aRecordThatCannotBeDeletedIsNotCalledRevoked() {
        val phone = paired("Pixel")
        val other = paired("iPad")
        val desk = RemoteDesk(RemoteAccess.devicesIn(root))
        val record = kept.resolve("$phone.properties")
        record.deleteExisting()
        // A directory that is not empty is what no system deletes.
        record.createDirectories().resolve("inside").writeText("")
        assertEquals(
            "the record of Pixel could not be deleted, so the next kachok that starts lets it in again",
            assertIs<RemoteAnswer.Refused>(desk.answer(RemoteQuestion.Revoke(phone))).why,
        )
        assertEquals("iPad", assertIs<RemoteAnswer.Revoked>(desk.answer(RemoteQuestion.Revoke(other))).device.name)
    }

    @Test
    fun aNewCodeComesWithWhereThisComputerIs() {
        val access = RemoteAccess(root)
        val code =
            assertIs<RemoteAnswer.Code>(
                desk(access, listOf("192.168.0.20", "10.0.0.7")).answer(RemoteQuestion.Code),
            )
        assertEquals(listOf("192.168.0.20", "10.0.0.7"), code.addresses)
        assertEquals(access.identity.port, code.port)
        assertEquals(120L, code.seconds, "two minutes, rounded up")
        val link = assertNotNull(PairingLink.parse(code.link))
        assertEquals(code.addresses, link.hosts)
        assertEquals(code.text.replace("-", ""), link.code)
        assertNull(access.codes.use(link.code), "the code that was shown is the one that works")
    }

    @Test
    fun onNoNetworkThereIsNoCodeToShow() {
        val refused = assertIs<RemoteAnswer.Refused>(desk(RemoteAccess(root), emptyList()).answer(RemoteQuestion.Code))
        assertEquals(
            "this computer is on no network a phone could reach it by, so there is no code to show",
            refused.why,
        )
    }
}
