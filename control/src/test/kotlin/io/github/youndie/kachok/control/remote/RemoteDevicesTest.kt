package io.github.youndie.kachok.control.remote

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import kotlin.concurrent.thread
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class RemoteDevicesTest {
    private val root = Files.createTempDirectory("kachok-devices")
    private val directory = root.resolve("remote").resolve("devices")
    private val said = mutableListOf<String>()
    private val time = TestTimeSource()
    private var millis = 1_000_000L

    @AfterTest
    fun clean() {
        root.toFile().deleteRecursively()
    }

    private fun open(at: Path = directory) =
        RemoteDevices(at, time = time, currentTimeMillis = { millis }, report = { said += it })

    private fun RemoteDevices.pair(
        name: String = "Pixel",
        replaces: String? = null,
    ): IssuedToken = issue(name, replaces).also { assertNotNull(hello(it.deviceId, it.token)) }

    private fun fileOf(deviceId: String): Path = directory.resolve("$deviceId.properties")

    @Test
    fun aPhoneIsADeviceFromItsFirstHello() {
        val devices = open()
        val issued = devices.issue("Pixel", replaces = null)
        assertEquals(emptyList(), devices.devices.value)
        assertTrue(!directory.exists(), "nothing is written for a phone that has not answered")

        millis += 7
        val device = assertNotNull(devices.hello(issued.deviceId, issued.token))
        assertEquals("Pixel", device.name)
        assertEquals(1_000_000, device.pairedAtMillis)
        assertEquals(1_000_007, device.lastConnectedAtMillis)
        assertEquals(listOf(device), devices.devices.value)
    }

    @Test
    fun aPairingNeverFollowedByAHelloLeavesNoDevice() {
        val devices = open()
        val lost = devices.issue("Pixel", replaces = null)
        time += 5.seconds
        assertNull(devices.hello(lost.deviceId, lost.token))
        assertEquals(emptyList(), devices.devices.value)
        assertEquals(emptyList(), open().devices.value)
    }

    @Test
    fun aHelloJustInTimeIsLetInAndAnotherPairingDoesNotEndIt() {
        val devices = open()
        val issued = devices.issue("Pixel", replaces = null)
        time += 5.seconds - 1.nanoseconds
        devices.issue("Another", replaces = null)
        assertNotNull(devices.hello(issued.deviceId, issued.token))
    }

    @Test
    fun aWrongTokenOpensNothing() {
        val devices = open()
        val waiting = devices.issue("Pixel", replaces = null)
        assertNull(devices.hello(waiting.deviceId, "guess"))
        assertNotNull(devices.hello(waiting.deviceId, waiting.token))
        assertNull(devices.hello(waiting.deviceId, "guess"))
        assertNull(devices.hello("nobody", waiting.token))
        assertEquals(1, devices.devices.value.size)
    }

    @Test
    fun everyPhoneHasATokenOf256BitsAndAnIdOfItsOwn() {
        val devices = open()
        val one = devices.issue("Pixel", replaces = null)
        val other = devices.issue("Pixel", replaces = null)
        assertEquals(43, one.token.length, "32 bytes in base64 without padding")
        assertTrue(one.token.all { it.isLetterOrDigit() || it in "-_" }, one.token)
        assertEquals(32, one.deviceId.length)
        assertNotEquals(one.token, other.token)
        assertNotEquals(one.deviceId, other.deviceId)
    }

    @Test
    fun aTokenWorksAfterARestartAndARevokedOneDoesNot() {
        val before = open()
        val kept = before.pair("Kept")
        val revoked = before.pair("Revoked")
        before.revoke(revoked.deviceId)
        assertNull(before.hello(revoked.deviceId, revoked.token))
        assertEquals(listOf("Kept"), before.devices.value.map { it.name })

        val after = open()
        assertEquals(listOf("Kept"), after.devices.value.map { it.name })
        assertNull(after.hello(revoked.deviceId, revoked.token))
        val device = assertNotNull(after.hello(kept.deviceId, kept.token))
        assertEquals("Kept", device.name)
        assertEquals(1_000_000, device.pairedAtMillis)
        assertEquals(emptyList(), said)
    }

    @Test
    fun theLastConnectionIsWhenThePhoneLeftAndUntilThenWhenItCame() {
        val before = open()
        val phone = before.pair()
        millis = 2_000_000
        before.hello(phone.deviceId, phone.token)
        millis = 3_000_000
        before.hello(phone.deviceId, "guess")
        // The second is a computer that was killed with the phone on it.
        for (devices in listOf(before, open())) {
            assertEquals(
                2_000_000,
                devices.devices.value
                    .single()
                    .lastConnectedAtMillis,
            )
        }
        before.closed(phone.deviceId)
        for (devices in listOf(before, open())) {
            val device = devices.devices.value.single()
            assertEquals(3_000_000, device.lastConnectedAtMillis)
            assertEquals(1_000_000, device.pairedAtMillis)
            assertEquals("Pixel", device.name)
        }
        assertNotNull(before.hello(phone.deviceId, phone.token), "the token is still its own")
    }

    @Test
    fun devicesAreInTheOrderTheyWerePaired() {
        val before = open()
        val names = (1..6).map { "phone $it" }
        names.forEach {
            before.pair(it)
            millis += 1
        }
        assertEquals(names, before.devices.value.map { it.name })
        assertEquals(names, open().devices.value.map { it.name })
    }

    @Test
    fun aPhoneThatPairsAgainLeavesOneRecord() {
        val devices = open()
        val old = devices.pair("Pixel")
        val again = devices.issue("Pixel", replaces = old.deviceId)
        assertNotNull(devices.hello(old.deviceId, old.token), "the old one stays until the new one is made")

        assertNotNull(devices.hello(again.deviceId, again.token))
        assertNull(devices.hello(old.deviceId, old.token))
        assertEquals(listOf(again.deviceId), devices.devices.value.map { it.id })
        assertEquals(listOf(again.deviceId), open().devices.value.map { it.id })
    }

    @Test
    fun aPhoneThatWasADeviceNobodyKnowsIsPairedAllTheSame() {
        root.resolve("remote").toFile().mkdirs()
        val bystander = root.resolve("remote").resolve("instance.properties").apply { writeText("mine") }
        val devices = open()
        devices.pair("Pixel", replaces = "../instance")
        devices.revoke("../instance")
        assertEquals(1, devices.devices.value.size)
        assertEquals("mine", bystander.readText(), "a stranger's word is never a file name")
    }

    @Test
    fun noFileHasATokenAndNobodyElseMayReadOne() {
        val devices = open()
        val tokens = List(3) { devices.pair("phone $it").token }
        val files = directory.listDirectoryEntries()
        assertEquals(3, files.size, "one each, and nothing left beside them: $files")
        files.forEach { file -> tokens.forEach { assertTrue(it !in file.readText()) } }

        (files + listOf(directory)).forEach { file ->
            val posix = Files.getFileAttributeView(file, PosixFileAttributeView::class.java)
            if (posix != null) {
                val expected = if (file == directory) "rwx------" else "rw-------"
                assertEquals(expected, PosixFilePermissions.toString(posix.readAttributes().permissions()))
            } else {
                // Windows: nobody but the user, the system and its administrators is named by the file.
                val acl = Files.getFileAttributeView(file, AclFileAttributeView::class.java).acl
                val named = acl.map { it.principal().name }
                assertTrue(named.isNotEmpty())
                assertTrue(named.none { it.endsWith("Everyone") || it.endsWith("\\Users") }, "$file is open to $named")
            }
        }
    }

    /** What a killed process left half-written keeps its own permissions if it is written into. */
    @Test
    fun whatAKilledProcessLeftIsReplaced() {
        val devices = open()
        val phone = devices.pair()
        val left = directory.resolve("${phone.deviceId}.properties.new").apply { writeText("half") }
        assertNotNull(devices.hello(phone.deviceId, phone.token))
        assertTrue(!left.exists())
        left.writeText("half")
        assertEquals(1, open().devices.value.size)
        assertEquals(emptyList(), said, "it is not a record, and nobody is told about it")
    }

    @Test
    fun aRecordWithoutOneOfItsLinesIsBroken() {
        val phone = open().pair("Broken")
        val lines = fileOf(phone.deviceId).readLines().filter { '=' in it }
        assertEquals(4, lines.size)
        lines.forEach { missing ->
            said.clear()
            fileOf(phone.deviceId).writeText((lines - missing).joinToString("\n"))
            assertEquals(emptyList(), open().devices.value, "without $missing")
            assertContains(said.single(), "cannot be used: it is not whole")
        }
    }

    @Test
    fun devicesPairedInOneMomentHaveOneOrderAtEveryStart() {
        val ids = open().let { devices -> List(6) { devices.pair().deviceId } }
        assertEquals(ids.sorted(), open().devices.value.map { it.id })
    }

    /** The device is out for this run whatever the disk says, and the person is told what is left. */
    @Test
    fun aRecordThatCannotBeDeletedIsSaid() {
        val devices = open()
        val phone = devices.pair()
        // A directory that is not empty is what no system deletes.
        Files.delete(fileOf(phone.deviceId))
        Files.createDirectory(fileOf(phone.deviceId))
        fileOf(phone.deviceId).resolve("inside").writeText("")
        devices.revoke(phone.deviceId)
        assertNull(devices.hello(phone.deviceId, phone.token))
        assertContains(said.single(), "cannot forget")
        assertEquals(emptyList(), devices.devices.value)
        assertEquals(listOf("Pixel"), devices.undeleted.value.map { it.name })

        devices.revoke(phone.deviceId)
        assertEquals(listOf(phone.deviceId), devices.undeleted.value.map { it.id }, "the file is still there")
        Files.delete(fileOf(phone.deviceId).resolve("inside"))
        devices.revoke(phone.deviceId)
        assertEquals(emptyList(), devices.undeleted.value)
        assertFalse(Files.exists(fileOf(phone.deviceId)))
        assertEquals(2, said.size, "said of each try that failed")
    }

    /** Only where there are permissions to take away; elsewhere a directory cannot be made unreadable like this. */
    @Test
    fun aDirectoryThatCannotBeReadIsNoDevicesAndIsSaid() {
        val phone = open().pair()
        val posix = Files.getFileAttributeView(directory, PosixFileAttributeView::class.java) ?: return
        posix.setPermissions(PosixFilePermissions.fromString("-wx------"))
        try {
            assertEquals(emptyList(), open().devices.value)
            assertContains(said.single(), "cannot read the paired devices")
        } finally {
            posix.setPermissions(PosixFilePermissions.fromString("rwx------"))
        }
        assertEquals(
            phone.deviceId,
            open()
                .devices.value
                .single()
                .id,
        )
    }

    @Test
    fun withoutAClockAndAReporterOfItsOwnItUsesTheSystems() {
        Files.createDirectories(directory)
        fileOf("broken").writeText("")
        val standardError = System.err
        val written = ByteArrayOutputStream()
        System.setErr(PrintStream(written, true))
        val device =
            try {
                val devices = RemoteDevices(directory)
                val issued = devices.issue("Pixel", replaces = null)
                assertNotNull(devices.hello(issued.deviceId, issued.token))
            } finally {
                System.setErr(standardError)
            }
        // The filesystem's clock said when the broken record was written, a moment before.
        val before = Files.getLastModifiedTime(fileOf("broken")).toMillis()
        assertTrue(device.pairedAtMillis in before..before + 60_000)
        assertContains(written.toString(), "kachok: a paired device has to be paired again")
    }

    /** Cut anywhere, a record is either whole or said to be broken, and the others load. */
    @Test
    fun aTruncatedRecordCostsThatDeviceItsPairingAndNobodyElse() {
        val before = open()
        val broken = before.pair("Broken")
        val whole = before.pair("Whole")
        val file = fileOf(broken.deviceId)
        val bytes = file.readBytes()
        val withoutTheLastLineEnd = bytes.size - System.lineSeparator().length
        for (length in 0 until withoutTheLastLineEnd) {
            said.clear()
            file.writeBytes(bytes.copyOf(length))
            val after = open()
            assertEquals(listOf("Whole"), after.devices.value.map { it.name }, "cut at $length")
            assertNotNull(after.hello(whole.deviceId, whole.token))
            assertNull(after.hello(broken.deviceId, broken.token))
            assertEquals(1, said.size, "once: $said")
            assertContains(said.single(), "has to be paired again")
            assertContains(said.single(), file.toString())
        }
    }

    @Test
    fun aRecordOfNonsenseIsTheSame() {
        val before = open()
        before.pair("Whole")
        directory.resolve("a.properties").writeText("name=\\uZZZZ")
        directory.resolve("b.properties").writeText(
            "name=x\npairedAt=1\nlastConnectedAt=1\ntokenSha256=${"z".repeat(64)}",
        )
        Files.createDirectory(directory.resolve("c.properties"))
        assertEquals(listOf("Whole"), open().devices.value.map { it.name })
        assertEquals(3, said.size, "$said")
        said.forEach { assertContains(it, "cannot be used: ") }
    }

    @Test
    fun aStrangersNameIsCutAndCleaned() {
        val devices = open()
        devices.pair("a\nb\r\u0000\u202E\u2028" + "c".repeat(10_000))
        val expected = "ab" + "c".repeat(62)
        assertEquals(
            expected,
            devices.devices.value
                .single()
                .name,
        )
        assertEquals(
            expected,
            open()
                .devices.value
                .single()
                .name,
        )
        assertTrue(directory.listDirectoryEntries().single().fileSize() < 1_000)
    }

    @Test
    fun aNameIsNotCutThroughACharacterAndIsNeverEmpty() {
        val phone = "\uD83D\uDCF1"
        assertEquals("a".repeat(63), RemoteDevices.cleaned("a".repeat(63) + phone))
        assertEquals("a".repeat(62) + phone, RemoteDevices.cleaned("a".repeat(62) + phone))
        assertEquals("a phone", RemoteDevices.cleaned(" \n "))
        assertEquals("a phone", RemoteDevices.cleaned(""))
        assertEquals("Pixel 9", RemoteDevices.cleaned(" Pixel 9 "))
    }

    /** The disk refuses: the phone works for this run, it is said, and the end of the connection tries again. */
    @Test
    fun aDiskThatCannotBeWrittenIsTriedAgainWhenTheConnectionEnds() {
        val inTheWay = root.resolve("remote").apply { writeText("a file where the directory goes") }
        val devices = open()
        val phone = devices.pair()
        assertEquals(1, said.size)
        assertContains(said.single(), "cannot remember")

        Files.delete(inTheWay)
        devices.closed(phone.deviceId)
        assertEquals(1, open().devices.value.size)
        devices.closed("nobody")
        devices.revoke(phone.deviceId)
        devices.closed(phone.deviceId)
        assertEquals(0, open().devices.value.size, "one that was revoked does not come back when it hangs up")
    }

    @Test
    fun aDirectoryThatIsNotThereIsNoDevicesAndNoComplaint() {
        assertEquals(emptyList(), open(root.resolve("nowhere")).devices.value)
        assertEquals(emptyList(), said)
    }

    /** Or a phone revoked at the moment it says hello would stay connected, seen by nobody. */
    @Test
    fun aDeviceIsNotRevokedWhileItIsBeingLetIn() {
        val devices = open()
        val phone = devices.issue("Pixel", replaces = null)
        var revoked = false
        lateinit var revoking: Thread
        devices.hello(phone.deviceId, phone.token) { device ->
            assertEquals(phone.deviceId, device.id)
            revoking =
                thread {
                    devices.revoke(device.id)
                    revoked = true
                }
            revoking.join(200)
            assertFalse(revoked, "it was revoked before anybody knew whose connection it is")
        }
        revoking.join(5_000)
        assertTrue(revoked)
        assertEquals(emptyList(), devices.devices.value)
    }
}
