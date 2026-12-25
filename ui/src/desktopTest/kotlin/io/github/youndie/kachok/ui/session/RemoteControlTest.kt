package io.github.youndie.kachok.ui.session

import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.remote.PairingCodes
import io.github.youndie.kachok.control.remote.RemoteAnswer
import io.github.youndie.kachok.control.remote.RemoteDesk
import io.github.youndie.kachok.control.remote.RemoteQuestion
import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.control.socket.WebPage
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.ui.settings.RemoteAction
import io.github.youndie.kachok.ui.settings.RemoteBody
import io.github.youndie.kachok.ui.settings.RemoteCode
import io.github.youndie.kachok.ui.settings.RemoteDeviceRow
import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.ExecutionException
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource

/**
 * What the section promises, asked by a phone at the port
 * ([B-202](../../../../../../../../../../docs/backlog/B-202-the-window-s-section-remote-control.md)).
 */
class RemoteControlTest {
    private val root = Files.createTempDirectory("kachok-remote-control")
    private val dispatchers = EngineDispatchers()
    private val scope = CoroutineScope(dispatchers.io + SupervisorJob())
    private val set = TorrentSet(dispatchers, scope)
    private val backend = Backend(set, scope, Fetches.of(set, scope, dispatchers), { root }).also { it.start() }
    private val port = freePort()
    private val clock = TestTimeSource()
    private var network = listOf("192.168.0.20")
    private var desk: RemoteDesk? = null
    private val open = mutableListOf<AutoCloseable>()

    private lateinit var remote: RemoteControl
    private lateinit var running: Job

    @BeforeTest
    fun start() {
        root.resolve("remote").createDirectories()
        root
            .resolve("page")
            .createDirectories()
            .resolve("index.html")
            .writeText("the page")
        root.resolve("remote/instance.properties").writeText("instanceId=${"ab".repeat(16)}\nport=$port\n")
        restart()
    }

    @AfterTest
    fun clean() {
        open.asReversed().forEach { it.close() }
        scope.cancel()
        set.close()
        dispatchers.close()
        root.toFile().deleteRecursively()
    }

    private fun restart() {
        val page = { WebPage.at(root.resolve("page")) }
        remote = RemoteControl(root, PairingCodes(time = clock), { network }, ZoneOffset.UTC, clock, page) { desk = it }
        running = scope.launch { remote.run(scope, backend) }
    }

    private fun phone(): PhoneSocket = PhoneSocket(port).also { open += it }

    private inline fun <reified T : RemoteBody> body(
        what: String,
        crossinline expected: (T) -> Boolean = { true },
    ): T {
        await(what) { (remote.settings.value.body as? T)?.let(expected) == true }
        return remote.settings.value.body as T
    }

    private fun await(
        what: String,
        within: Duration = 10.seconds,
        until: () -> Boolean,
    ) {
        val started = TimeSource.Monotonic.markNow()
        while (!until()) {
            assertTrue(started.elapsedNow() < within, "not in time: $what; there is ${remote.settings.value.body}")
            Thread.sleep(5)
        }
    }

    /** What a person does to see one: the switch, the settings, and the row on the screen. */
    private fun codeOnTheScreen(): RemoteCode {
        remote.turn(true)
        remote.shown()
        remote.act(RemoteAction.CodeSeen(true))
        return assertNotNull(body<RemoteBody.Pairing>("a code") { it.code != null }.code)
    }

    private fun nextCode(after: RemoteCode): RemoteCode =
        assertNotNull(body<RemoteBody.Pairing>("a new code") { it.code != null && it.code.text != after.text }.code)

    private fun devices(
        what: String,
        expected: (List<RemoteDeviceRow>) -> Boolean,
    ): List<RemoteDeviceRow> = body<RemoteBody.Listening>(what) { expected(it.devices) }.devices

    /** `kachok remote` has somebody to ask, who shows no code while nobody could use one. */
    private fun assertNoCodeFromTheDesk() {
        await("somebody answers `kachok remote`") { desk != null }
        assertContains(assertIs<RemoteAnswer.Refused>(desk?.answer(RemoteQuestion.Code)).why, "lets no remotes in")
    }

    /** A phone let in on another day, as it is found on the disk. */
    private fun remember(
        id: String,
        name: String,
        paired: Instant,
    ) {
        val at = paired.toEpochMilli()
        root
            .resolve("remote/devices")
            .createDirectories()
            .resolve("${id.padEnd(32, '0')}.properties")
            .writeText("name=$name\npairedAt=$at\nlastConnectedAt=$at\ntokenSha256=${"ab".repeat(32)}\n")
    }

    private fun assertNobodyAnswers() {
        await("nothing listens") {
            remote.settings.value.body
                .let { it == RemoteBody.Nothing || it is RemoteBody.Off }
        }
        assertFailsWith<ConnectException> { Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 2_000) } }
    }

    private fun assertRefused(
        reason: Refusal,
        code: RemoteCode,
    ) = assertEquals(reason, assertIs<Reply.Refused>(phone().offer(code.text)).reason)

    @Test
    fun offUntilItIsTurnedOnAndThenItAnswersFromTheNetwork() {
        assertFailsWith<ConnectException> { Socket("127.0.0.1", port) }
        assertNoCodeFromTheDesk()
        remote.turn(true)
        body<RemoteBody.Pairing>("it listens")
        Socket(InetAddress.getLocalHost(), port).close()
        assertIs<RemoteAnswer.Code>(desk?.answer(RemoteQuestion.Code))
        remote.turn(false)
        assertNobodyAnswers()
        assertNoCodeFromTheDesk()
    }

    @Test
    fun thereIsNoCodeUntilItsRowIsSeen() {
        remote.turn(true)
        remote.shown()
        val before = body<RemoteBody.Pairing>("it listens") { it.addresses.isNotEmpty() }
        assertEquals(listOf("192.168.0.20:$port"), before.addresses)
        assertNull(before.code)
        remote.act(RemoteAction.CodeSeen(true))
        val code = assertNotNull(body<RemoteBody.Pairing>("a code") { it.code != null }.code)
        assertEquals("2 min left", code.left)
        assertTrue(code.text.matches(Regex("[2-9A-Z]{4}-[2-9A-Z]{4}")), code.text)
        clock += 20.seconds
        body<RemoteBody.Pairing>("it counts down by itself") { it.code?.left == "1 min 40 s left" }
    }

    @Test
    fun aPairedPhoneAppearsByItselfAndIsConnectedWhileItIs() {
        val code = codeOnTheScreen()
        val phone = phone()
        phone.pair(code.text)
        val row = body<RemoteBody.Devices>("the phone takes the code's place") { it.devices.any { it.isConnected } }
        assertEquals("Pixel 8", row.devices.single().name)
        assertTrue(
            row.devices
                .single()
                .paired
                .matches(Regex("""\d{4}-\d\d-\d\d""")),
            row.devices.single().paired,
        )
        assertRefused(Refusal.CODE_USED, code)
        phone.close()
        val away = devices("it is not connected any more") { it.single().isConnected.not() }.single()
        assertTrue(away.lastConnected.matches(Regex("""${away.paired} \d\d:\d\d""")), away.lastConnected)
    }

    @Test
    fun offClosesThePhoneAndOnAgainItComesBackWithoutPairing() {
        val code = codeOnTheScreen()
        val phone = phone()
        val paired = phone.pair(code.text)
        remote.turn(false)
        await("the phone is hung up on") { phone.isOver }
        assertNobodyAnswers()
        remote.turn(true)
        body<RemoteBody.Listening>("it listens again")
        assertIs<Reply.Welcome>(phone().hello(paired))
        devices("it is connected") { it.single().isConnected }
    }

    /** Whoever lost a phone turns the switch off first. It is out before anybody could be in again. */
    @Test
    fun aPhoneIsRevokedWhileTheSwitchIsOff() {
        val code = codeOnTheScreen()
        val lost = phone().pair(code.text)
        remote.turn(false)
        val off = body<RemoteBody.Off>("the phone is still shown").devices.single()
        assertEquals("Pixel 8", off.name)
        assertFalse(off.isConnected)
        remote.act(RemoteAction.AskToRevoke(lost.deviceId))
        await("the question") {
            remote.settings.value.revoking
                ?.id == lost.deviceId
        }
        remote.act(RemoteAction.Revoke(lost.deviceId))
        await("nobody is left") { remote.settings.value.body == RemoteBody.Nothing }
        assertNobodyAnswers()
        remote.turn(true)
        body<RemoteBody.Pairing>("it listens")
        assertEquals(Refusal.NOT_PAIRED, assertIs<Reply.Refused>(phone().hello(lost)).reason)
    }

    /** From before this start, thrown out by `kachok remote revoke`: the row goes by itself. */
    @Test
    fun theCommandRevokesWhileTheSwitchHasNeverBeenOn() {
        runBlocking { running.cancelAndJoin() }
        val paired = Instant.parse("2026-12-20T12:00:00Z")
        remember("a1", "Pixel 8", paired)
        remember("b1", "iPad", paired)
        restart()
        body<RemoteBody.Off>("both are shown") { it.devices.size == 2 }
        assertIs<RemoteAnswer.Revoked>(desk?.answer(RemoteQuestion.Revoke("a1")))
        assertEquals("iPad", body<RemoteBody.Off>("one is left") { it.devices.size == 1 }.devices.single().name)
        remote.turn(true)
        assertEquals("iPad", body<RemoteBody.Devices>("and it is what the open port knows").devices.single().name)
    }

    @Test
    fun aCodeThatRanOutIsFollowedByAnother() {
        val old = codeOnTheScreen()
        clock += 2.minutes - 1.seconds
        body<RemoteBody.Pairing>("one second") { it.code?.left == "1 s left" }
        clock += 1.seconds
        val new = nextCode(old)
        assertEquals("2 min left", new.left)
        assertRefused(Refusal.CODE_EXPIRED, old)
        phone().pair(new.text)
    }

    @Test
    fun aNewCodeOnRequestEndsTheOldOne() {
        val old = codeOnTheScreen()
        remote.act(RemoteAction.NewCode)
        val new = nextCode(old)
        assertRefused(Refusal.CODE_EXPIRED, old)
        phone().pair(new.text)
    }

    @Test
    fun aCodeNobodySeesOpensNothing() {
        val scrolledAway = codeOnTheScreen()
        remote.act(RemoteAction.CodeSeen(false))
        body<RemoteBody.Pairing>("no code") { it.code == null }
        assertRefused(Refusal.CODE_EXPIRED, scrolledAway)

        val left = codeOnTheScreen()
        remote.left()
        body<RemoteBody.Pairing>("no code") { it.code == null }
        assertRefused(Refusal.CODE_EXPIRED, left)
        clock += 5.minutes
        Thread.sleep(600)
        assertNull(body<RemoteBody.Pairing>("still listening").code, "nobody is looking, so none is made")

        // The row did not move while the window was in the tray, so it does not say again that it is seen.
        remote.shown()
        body<RemoteBody.Pairing>("a code again") { it.code != null }
    }

    /** Guessed at five times it is cancelled, and the person watching sees another. */
    @Test
    fun aCodeThatWasGuessedAtIsFollowedByAnother() {
        val old = codeOnTheScreen()
        repeat(5) { assertEquals(Refusal.CODE_WRONG, assertIs<Reply.Refused>(phone().offer("2222-222$it")).reason) }
        val new = nextCode(old)
        phone().pair(new.text)
    }

    @Test
    fun aPhoneThatTookTheCodeAndNeverCameLeavesRoomForAnother() {
        val old = codeOnTheScreen()
        assertIs<Reply.Paired>(phone().offer(old.text))
        Thread.sleep(600)
        assertEquals(old.text, body<RemoteBody.Pairing>("waiting for it").code?.text, "it may be a moment away")
        clock += 6.seconds + 1.milliseconds
        val new = nextCode(old)
        phone().pair(new.text)
    }

    @Test
    fun anotherPhoneIsPairedBesideTheFirst() {
        val first = codeOnTheScreen()
        phone().pair(first.text)
        body<RemoteBody.Devices>("the first is in")
        remote.act(RemoteAction.PairAnother)
        // What the row says when it comes into sight.
        remote.act(RemoteAction.CodeSeen(true))
        val pairing = body<RemoteBody.Pairing>("a code beside the first phone") { it.code != null }
        assertEquals(1, pairing.devices.size)
        assertNotEquals(first.text, pairing.code?.text)
        phone().pair(assertNotNull(pairing.code).text)
        assertEquals(2, body<RemoteBody.Devices>("both are in") { it.devices.size == 2 }.devices.size)
    }

    /** One model, one day, both here: the row and the question are all a person has to go by. */
    @Test
    fun twoPhonesOfOneNameNeverHaveTheSameWords() {
        runBlocking { running.cancelAndJoin() }
        val noon = Instant.parse("2026-12-23T12:00:00Z")
        remember("a1", "Pixel 8", noon)
        remember("a2", "Pixel 8", noon.plusSeconds(60))
        remember("b1", "Pixel 9", noon)
        remember("c1", "Pixel 8", noon.plus(1, ChronoUnit.DAYS))
        remember("d1", "iPhone 15", noon)
        remember("d2", "iPhone 15", noon.plusSeconds(59))
        restart()
        remote.turn(true)
        remote.shown()
        val rows = devices("everybody is listed") { it.size == 6 }.associate { it.id.take(2) to it.paired }
        assertEquals(
            mapOf(
                "a1" to "2026-12-23 12:00",
                "a2" to "2026-12-23 12:01",
                "b1" to "2026-12-23",
                "c1" to "2026-12-24",
                "d1" to "2026-12-23 12:00, d1000000",
                "d2" to "2026-12-23 12:00, d2000000",
            ),
            rows,
        )
        remote.act(RemoteAction.AskToRevoke("a2".padEnd(32, '0')))
        await("a question") { remote.settings.value.revoking != null }
        assertEquals(
            "2026-12-23 12:01",
            remote.settings.value.revoking
                ?.paired,
        )
    }

    /** Asked for and then not wanted: the settings open again on the phones. */
    @Test
    fun leavingEndsTheWishToPairAnother() {
        val code = codeOnTheScreen()
        phone().pair(code.text)
        body<RemoteBody.Devices>("the first is in")
        remote.act(RemoteAction.PairAnother)
        body<RemoteBody.Pairing>("a place for a code")
        remote.left()
        body<RemoteBody.Devices>("the phones again")
        remote.act(RemoteAction.PairAnother)
        body<RemoteBody.Pairing>("a place for a code")
        remote.turn(false)
        assertNobodyAnswers()
        remote.turn(true)
        body<RemoteBody.Devices>("the phones again")
    }

    @Test
    fun revokingAsksFirstAndThenHangsUp() {
        val code = codeOnTheScreen()
        val phone = phone()
        val paired = phone.pair(code.text)
        remote.act(RemoteAction.AskToRevoke(paired.deviceId))
        await("the question names it") {
            remote.settings.value.revoking
                ?.name == "Pixel 8"
        }
        remote.act(RemoteAction.KeepDevice)
        await("no question") { remote.settings.value.revoking == null }
        assertEquals(1, devices("it is still there") { it.isNotEmpty() }.size)
        assertFalse(phone.isOver)

        remote.act(RemoteAction.AskToRevoke(paired.deviceId))
        remote.act(RemoteAction.Revoke(paired.deviceId))
        devices("its row is gone") { it.isEmpty() }
        assertNull(remote.settings.value.revoking)
        await("it is hung up on") { phone.isOver }
        assertEquals(Refusal.NOT_PAIRED, assertIs<Reply.Refused>(phone().hello(paired)).reason)
    }

    /** The settings closed with the question open: it is not there when they open again. */
    @Test
    fun aQuestionDoesNotOutliveTheScreen() {
        val code = codeOnTheScreen()
        val paired = phone().pair(code.text)
        for (over in listOf({ remote.left() }, { remote.turn(false) })) {
            remote.turn(true)
            remote.act(RemoteAction.AskToRevoke(paired.deviceId))
            await("a question") { remote.settings.value.revoking != null }
            over()
            remote.turn(true)
            body<RemoteBody.Devices>("the phones") { remote.settings.value.revoking == null }
        }
    }

    @Test
    fun aRecordThatCannotBeDeletedStaysWithASentence() {
        val code = codeOnTheScreen()
        val paired = phone().pair(code.text)
        body<RemoteBody.Devices>("it is in")
        val record: Path = root.resolve("remote/devices").listDirectoryEntries().single()
        Files.delete(record)
        // A directory that is not empty is what no system deletes.
        record.createDirectories().resolve("inside").writeText("")
        remote.act(RemoteAction.Revoke(paired.deviceId))
        val row = devices("a row with a sentence") { it.singleOrNull()?.problem != null }.single()
        assertContains(row.problem.orEmpty(), "could not be deleted")
        assertEquals("Pixel 8", row.name)
        assertFalse(row.isConnected)
        assertEquals(Refusal.NOT_PAIRED, assertIs<Reply.Refused>(phone().hello(paired)).reason)

        Files.delete(record.resolve("inside"))
        remote.act(RemoteAction.Revoke(paired.deviceId))
        devices("its row is gone") { it.isEmpty() }
    }

    @Test
    fun aTakenPortIsTheSystemsSentenceAndOffAndOnTriesAgain() {
        val other = ServerSocket(port).also { open += it }
        remote.turn(true)
        val failed = body<RemoteBody.BindFailed>("it says so")
        assertEquals(port, failed.port)
        assertEquals(assertFailsWith<java.io.IOException> { ServerSocket(port) }.message, failed.why)
        assertNoCodeFromTheDesk()
        remote.turn(false)
        await("the sentence goes with the switch") { remote.settings.value.body == RemoteBody.Nothing }
        remote.turn(true)
        body<RemoteBody.BindFailed>("still taken")
        other.close()
        remote.turn(false)
        remote.turn(true)
        body<RemoteBody.Pairing>("it listens")
        Socket("127.0.0.1", port).close()
    }

    @Test
    fun withoutANetworkThereIsNoCodeUntilThereIsOne() {
        network = emptyList()
        remote.turn(true)
        remote.shown()
        remote.act(RemoteAction.CodeSeen(true))
        assertNull(body<RemoteBody.Pairing>("no address") { it.addresses.isEmpty() }.code)
        network = listOf("10.0.0.7")
        clock += 2.seconds + 1.milliseconds
        val found = body<RemoteBody.Pairing>("an address") { it.code != null }
        assertEquals(listOf("10.0.0.7:$port"), found.addresses)
        network = emptyList()
        clock += 2.seconds + 1.milliseconds
        body<RemoteBody.Pairing>("none again") { it.code == null && it.addresses.isEmpty() }
    }

    private fun askForThePage(): Pair<Int, String> =
        (URI("http://127.0.0.1:$port/").toURL().openConnection() as HttpURLConnection).run {
            responseCode to (errorStream ?: inputStream).use { it.readAllBytes().decodeToString() }
        }

    private fun browser() = PhoneSocket(port, origin = "http://127.0.0.1:$port").also { open += it }

    /** The link is the page's from then on, and with the same code: whoever read it from the screen types it still. */
    @Test
    fun turnedOnTheAddressIsAPageAndTheCodeALinkToIt() {
        val before = codeOnTheScreen()
        assertNull(before.link)
        assertEquals(426, askForThePage().first)
        remote.turnPage(true)
        val code = assertNotNull(body<RemoteBody.Pairing>("a link") { it.code?.link != null }.code)
        assertEquals(before.text, code.text)
        assertEquals("http://192.168.0.20:$port/#code=${code.text.replace("-", "")}", code.link)
        assertNotEquals(before.picture, code.picture)
        assertEquals(200 to "the page", askForThePage())
        browser().pair(code.text)
        assertEquals("Pixel 8", devices("it is in") { it.any { row -> row.isConnected } }.single().name)
    }

    @Test
    fun turnedOffTheBrowserIsHungUpOnAndThePhoneIsNot() {
        remote.turnPage(true)
        val first = codeOnTheScreen()
        val browser = browser()
        val paired = browser.pair(first.text)
        remote.act(RemoteAction.PairAnother)
        remote.act(RemoteAction.CodeSeen(true))
        val phone = phone()
        val code = assertNotNull(body<RemoteBody.Pairing>("a code for the phone") { it.code != null }.code)
        phone.pair(code.text)
        devices("both are in") { rows -> rows.count { it.isConnected } == 2 }

        remote.turnPage(false)
        await("the browser is hung up on") { browser.isOver }
        assertEquals(
            1,
            devices("the phone is left") { rows -> rows.count { it.isConnected } == 1 }.count { it.isConnected },
        )
        assertFalse(phone.isOver)
        assertEquals(426, askForThePage().first)
        assertFailsWith<ExecutionException> { browser() }

        remote.turnPage(true)
        await("the page again") { askForThePage().first == 200 }
        assertIs<Reply.Welcome>(browser().hello(paired))
        assertFalse(phone.isOver, "on again neither")
    }

    /** As it was left: asked for before the port is open, and kept while the port is closed. */
    @Test
    fun itIsKeptWhileNobodyIsLetIn() {
        remote.turnPage(true)
        assertNobodyAnswers()
        repeat(2) {
            remote.turn(true)
            body<RemoteBody.Pairing>("it listens")
            assertEquals(200, askForThePage().first)
            remote.turn(false)
            assertNobodyAnswers()
        }
    }

    @Test
    fun aBuildWithoutThePageOffersNone() {
        await("it says that it has one") { remote.settings.value.hasPage == true }
        runBlocking { running.cancelAndJoin() }
        root.resolve("page/index.html").deleteExisting()
        restart()
        remote.turnPage(true)
        assertNull(codeOnTheScreen().link)
        assertEquals(false, remote.settings.value.hasPage)
        assertEquals(426, askForThePage().first)
    }

    /** The port is free for whoever comes next, and what was turned on twice is one listener. */
    @Test
    fun whenItEndsThePortIsFree() {
        remote.turn(true)
        remote.turn(true)
        body<RemoteBody.Pairing>("it listens")
        runBlocking { running.cancelAndJoin() }
        ServerSocket(port).close()
        assertNull(desk)
        restart()
        remote.turn(true)
        body<RemoteBody.Pairing>("and it listens in the next run")
    }

    @Test
    fun theTimeLeftIsRoundedUp() {
        val said =
            listOf(120_000, 119_999, 100_001, 100_000, 60_000, 59_999, 1_000, 1, 0).map { timeLeft(it.milliseconds) }
        val expected =
            listOf(
                "2 min left",
                "2 min left",
                "1 min 41 s left",
                "1 min 40 s left",
                "1 min left",
                "1 min left",
                "1 s left",
                "1 s left",
                "0 s left",
            )
        assertEquals(expected, said)
    }
}
