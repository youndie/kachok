package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.control.socket.WebSocketServer
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.swarm.LocalSwarm
import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Version
import io.github.youndie.kachok.wire.wireName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Who is let in from the network, asked by clients that share nothing with the listener but bytes
 * ([B-199](../../../../../../../../../../docs/backlog/B-199-the-listener-refuses-everything-unpaired.md)).
 */
class RemoteListenerTest {
    private val root = Files.createTempDirectory("kachok-remote")
    private val dispatchers = EngineDispatchers()
    private val scope = CoroutineScope(dispatchers.io + SupervisorJob())
    private val set = TorrentSet(dispatchers, scope)
    private val codes = PairingCodes()

    @Volatile
    private var millis = 1_000_000L

    private val devices = RemoteDevices(root.resolve("devices"), currentTimeMillis = { millis })
    private val identity = RemoteIdentity.of(root.resolve("instance.properties"))
    private var backend: Backend? =
        Backend(set, scope, Fetches.of(set, scope, dispatchers), { root }, tick = 50.milliseconds).also { it.start() }
    private val open = mutableListOf<AutoCloseable>()

    @AfterTest
    fun clean() {
        open.asReversed().forEach { it.close() }
        set.close()
        scope.cancel()
        dispatchers.close()
        root.toFile().deleteRecursively()
    }

    private fun listen(
        guard: WebSocketServer.Guard = WebSocketServer.Guard(),
        port: Int = 0,
        hostName: String? = "study-pc.lan",
    ): RemoteListener =
        RemoteListener(RemoteListener.bound(port), codes, devices, identity, hostName, scope, guard) { backend }
            .also { open += it }

    private fun RemoteListener.client(
        address: String = "127.0.0.1",
        receiveBuffer: Int? = null,
    ): RawClient = RawClient(port, address, receiveBuffer).also { open += it }

    private fun hello(
        phone: Reply.Paired,
        version: Int = Version.CURRENT,
    ) = Request.Hello(phone.deviceId, phone.token, version)

    private fun RawClient.pair(name: String = "Pixel"): Reply.Paired {
        send(Request.Pair(codes.show().value, name, Version.CURRENT))
        return expect()
    }

    /** A phone that is in, with its connection. */
    private fun RemoteListener.phone(name: String = "Pixel"): Pair<Reply.Paired, RawClient> {
        val client = client().shake()
        val paired = client.pair(name)
        client.send(hello(paired))
        client.expect<Reply.Welcome>()
        return paired to client
    }

    private fun RawClient.refusal(): Reply.Refused = expect()

    private fun RawClient.refusalAmongSnapshots(): Reply.Refused =
        assertIs(generateSequence { next() }.first { it !is Reply.State })

    private fun await(
        what: String,
        until: () -> Boolean,
    ) {
        val started = TimeSource.Monotonic.markNow()
        while (!until()) {
            assertTrue(started.elapsedNow() < 10.seconds, "not within ten seconds: $what")
            Thread.sleep(5)
        }
    }

    // ---- who is let in

    @Test
    fun aPhoneWithTheCodeIsLetInAndSentTheState() {
        val listener = listen()
        val client = listener.client().shake()
        client.send(Request.Pair(codes.show().text.lowercase(), "Pixel", Version.CURRENT))
        val paired = client.expect<Reply.Paired>()
        assertEquals("study-pc", paired.name)
        assertEquals(identity.instanceId, paired.instanceId)
        assertEquals(emptyList(), devices.devices.value, "not a device before its hello")
        assertEquals(emptySet(), listener.connected.value)

        client.send(hello(paired))
        val welcome = client.expect<Reply.Welcome>()
        assertEquals("study-pc", welcome.name)
        assertEquals(Version.CURRENT, welcome.version)
        client.expect<Reply.State>()
        client.expect<Reply.State>()
        assertEquals(
            "Pixel",
            devices.devices.value
                .single()
                .name,
        )
        await("it is said to be connected") { listener.connected.value == setOf(paired.deviceId) }

        millis = 2_000_000
        client.close()
        await("it is said to be gone") { listener.connected.value.isEmpty() }
        assertEquals(
            2_000_000,
            devices.devices.value
                .single()
                .lastConnectedAtMillis,
            "and by then it is known when",
        )
    }

    /** A backend that was never started has no next tick, so what arrives was not waited for. */
    @Test
    fun aPhoneIsSentTheStateAtOnceAndNotAtTheNextTick() {
        backend = Backend(set, scope, Fetches.of(set, scope, dispatchers), { root })
        listen().phone().second.expect<Reply.State>()
    }

    @Test
    fun aPairedPhoneNeedsNoCodeAgain() {
        val listener = listen()
        val (paired, first) = listener.phone()
        first.close()
        val again = listener.client().shake()
        again.send(hello(paired))
        again.expect<Reply.Welcome>()
        again.expect<Reply.State>()
    }

    @Test
    fun aWordOfANewerPhoneIsSkipped() {
        val client = listen().client().shake()
        client.send("""{"type":"pair","code":"${codes.show().value}","name":"Pixel","version":1,"colour":"blue"}""")
        client.expect<Reply.Paired>()
    }

    /** The disk refused the record while the phone was in; it is asked once more when the phone leaves. */
    @Test
    fun aRecordTheDiskRefusedIsWrittenWhenThePhoneLeaves() {
        val directory = root.resolve("devices")
        Files.writeString(directory, "in the way")
        val (paired, phone) = listen().phone()
        Files.delete(directory)
        phone.close()
        await("the record is on the disk") { directory.resolve("${paired.deviceId}.properties").exists() }
    }

    @Test
    fun aClientWithNoNameWorthShowingIsCalledByItsAddress() {
        val client = listen(hostName = "localhost").client().shake()
        assertEquals("kachok at 127.0.0.1", client.pair().name)
    }

    @Test
    fun aRefusedCodeSaysWhichItWas() {
        val listener = listen()
        val code = codes.show().value

        fun present(typed: String) =
            listener.client().shake().run {
                send(Request.Pair(typed, "Pixel", Version.CURRENT))
                next().also { if (it is Reply.Refused) assertEquals(emptyList(), untilTheEnd()) }
            }
        val wrong = assertIs<Reply.Refused>(present("ACDEFGHJ"))
        assertEquals("pair", wrong.request)
        assertEquals(Refusal.CODE_WRONG, wrong.reason)
        assertContains(wrong.why, "not the code on the screen")
        assertIs<Reply.Paired>(present(code))
        assertEquals(Refusal.CODE_USED, assertIs<Reply.Refused>(present(code)).reason)
    }

    /** One refusal ends it: whoever guesses codes does not get another guess while it is being told goodbye. */
    @Test
    fun whatAStrangerSaysAfterItsRefusalIsNotHeard() {
        val listener = listen()
        val code = codes.show().value
        val stranger = listener.client().shake()
        stranger.send(Request.Pair("ACDEFGHJ", "Pixel", Version.CURRENT))
        stranger.send(Request.Pair(code, "Pixel", Version.CURRENT))
        assertEquals(Refusal.CODE_WRONG, stranger.refusal().reason)
        assertEquals(emptyList(), stranger.untilTheEnd())

        val phone = listener.client().shake()
        phone.send(Request.Pair(code, "Pixel", Version.CURRENT))
        phone.expect<Reply.Paired>()
    }

    @Test
    fun aVersionThisSideCannotSpeakIsRefusedAndTheCodeIsStillGood() {
        val listener = listen()
        val code = codes.show().value
        val newer = listener.client().shake()
        newer.send(Request.Pair(code, "Pixel", Version.CURRENT + 1))
        val refused = newer.refusal()
        assertEquals("pair", refused.request)
        assertEquals(Refusal.VERSION, refused.reason)
        assertEquals(emptyList(), newer.untilTheEnd())

        val client = listener.client().shake()
        client.send(Request.Pair(code, "Pixel", Version.CURRENT))
        val paired = client.expect<Reply.Paired>()
        client.send(hello(paired, version = Version.OLDEST - 1))
        val helloRefused = client.refusal()
        assertEquals("hello", helloRefused.request)
        assertEquals(Refusal.VERSION, helloRefused.reason)
        assertEquals(emptyList(), client.untilTheEnd())
    }

    @Test
    fun withNoEngineYetTheCallerIsToldAndTheCodeIsStillGood() {
        val listener = listen()
        val engine = backend
        backend = null
        val code = codes.show().value
        val early = listener.client().shake()
        early.send(Request.Pair(code, "Pixel", Version.CURRENT))
        val refused = early.refusal()
        assertEquals("pair", refused.request)
        assertContains(refused.why, "not ready yet")
        assertEquals(Refusal.OTHER, refused.reason)
        assertEquals(emptyList(), early.untilTheEnd())

        backend = engine
        val client = listener.client().shake()
        client.send(Request.Pair(code, "Pixel", Version.CURRENT))
        val paired = client.expect<Reply.Paired>()
        backend = null
        client.send(hello(paired))
        val helloRefused = client.refusal()
        assertEquals("hello", helloRefused.request)
        assertContains(helloRefused.why, "not ready yet")
    }

    @Test
    fun whenTheEngineIsStoppingARequestIsAnsweredInWords() {
        val (_, phone) = listen().phone()
        assertNotNull(backend).stop()
        phone.send(Request.SetLimits(downloadBytesPerSecond = 1))
        val refused = phone.refusalAmongSnapshots()
        assertEquals("setLimits", refused.request)
        assertContains(refused.why, "is closing")
        assertEquals(0, set.limits.value.downloadBytesPerSecond)
    }

    // ---- who is not

    /** Everything a stranger may try, from this computer and from its address on the network. */
    @Test
    fun aStrangerLearnsNothingAndIsHungUpOn() {
        val listener = listen(WebSocketServer.Guard(time = 700.milliseconds))
        val hash = "0".repeat(40)
        val everyRequest =
            listOf(
                Request.Pause(hash),
                Request.Resume(hash),
                Request.Recheck(hash),
                Request.Announce(hash),
                Request.Sequential(hash, on = true),
                Request.Move(hash, "/"),
                Request.SetLimits(downloadBytesPerSecond = 1),
                Request.Remove(hash),
                Request.RemoveWithData(hash),
                Request.AddTorrent(""),
                Request.AddMagnet("magnet:?xt=urn:btih:$hash"),
                Request.Hello("nobody", "guess", Version.CURRENT),
                Request.Pair("ACDEFGHJ", "Pixel", Version.CURRENT),
            )
        val inWords: List<Pair<String, (RawClient) -> Unit>> =
            everyRequest.map { request -> "$request" to { client: RawClient -> client.send(request) } } +
                listOf(
                    "bad JSON" to { it.send("{not json") },
                    "two at once" to {
                        it.send(everyRequest.first())
                        it.send(everyRequest.last())
                    },
                )
        val inSilence: List<Pair<String, (RawClient) -> Unit>> =
            listOf(
                "nothing" to {},
                "a frame that claims 16 MiB" to { it.frame(RawClient.TEXT, ByteArray(0), claims = 16L * 1024 * 1024) },
                "a message over the limit" to { it.send("x".repeat(4 * 1024 + 1)) },
                "a message without an end" to {
                    it.frame(RawClient.TEXT, ByteArray(1_000), fin = false)
                    repeat(4) { _ -> it.frame(RawClient.CONTINUATION, ByteArray(1_000), fin = false) }
                },
                "binary" to { it.frame(2, ByteArray(3)) },
                "a ping" to { it.frame(RawClient.PING, ByteArray(3)) },
                "an unknown opcode" to { it.frame(5, ByteArray(3)) },
            )
        val addresses = listOf("127.0.0.1") + HomeNetwork.addresses().take(1)
        val limits = set.limits.value
        for (address in addresses) {
            for ((what, act) in inWords + inSilence) {
                val client = listener.client(address).shake()
                val started = TimeSource.Monotonic.markNow()
                act(client)
                val told = client.untilTheEnd()
                assertTrue(started.elapsedNow() < 5.seconds, "$what was heard for ${started.elapsedNow()}")
                val expected = if (inWords.any { it.first == what }) 1 else 0
                assertEquals(expected, told.count { it is Reply.Refused }, "$what from $address")
                assertEquals(expected, told.size, "$what from $address was told $told")
            }
        }
        assertEquals(limits, set.limits.value)
        assertEquals(emptyList(), devices.devices.value)
    }

    /** With a minute to say something in, so that it is the size that ends it and not the time. */
    @Test
    fun aStrangersClaimIsRefusedBeforeItIsWaitedForOrKept() {
        val listener = listen(WebSocketServer.Guard(time = 60.seconds))
        val claiming = listener.client().shake()
        claiming.frame(RawClient.TEXT, ByteArray(0), claims = 16L * 1024 * 1024)
        assertEquals(emptyList(), claiming.untilTheEnd())
        assertEquals(1009, claiming.closeCode)

        val endless = listener.client().shake()
        endless.frame(RawClient.TEXT, ByteArray(4_096), fin = false)
        endless.frame(RawClient.CONTINUATION, ByteArray(1), fin = false)
        assertEquals(emptyList(), endless.untilTheEnd())
        assertEquals(1009, endless.closeCode)
        assertContains(endless.closeReason, "4096 bytes")

        val atTheLimit = listener.client().shake()
        atTheLimit.frame(RawClient.TEXT, ByteArray(4_095) { ' '.code.toByte() }, fin = false)
        atTheLimit.frame(RawClient.CONTINUATION, ByteArray(1) { ' '.code.toByte() })
        assertEquals("?", atTheLimit.refusal().request)
    }

    @Test
    fun aRequestBeforeAHelloIsNamedInItsRefusal() {
        val client = listen().client().shake()
        client.send(Request.SetLimits(downloadBytesPerSecond = 1))
        val refused = client.refusal()
        assertEquals("setLimits", refused.request)
        assertContains(refused.why, "say who you are first")
        assertEquals(Refusal.OTHER, refused.reason, "a phone forgets its pairing for one reason, and it is not this")
        assertEquals(emptyList(), client.untilTheEnd())
        assertEquals(1008, client.closeCode)

        val nonsense = listen().client().shake()
        nonsense.send("{not json")
        val unread = nonsense.refusal()
        assertEquals("?", unread.request)
        assertEquals("not a request this client understands", unread.why)
        assertContains(nonsense.lastText, "\"reason\":\"other\"", message = "said, and not left to a default")
    }

    @Test
    fun aHeadThatDoesNotEndIsHungUpOn() {
        val listener = listen(WebSocketServer.Guard(time = 700.milliseconds))
        val long = listener.client()
        long.raw("GET / HTTP/1.1\r\n")
        writeUntilHungUpOn(within = 600.milliseconds) { long.raw("a: " + "b".repeat(100) + "\r\n") }
        assertEquals(emptyList(), long.untilTheEnd())

        // One byte at a time is something every time, and still its time in all.
        val slow = listener.client()
        writeUntilHungUpOn(within = 2.seconds) {
            slow.raw("x")
            Thread.sleep(50)
        }
    }

    /** Fails when it could still write after [within]. */
    private fun writeUntilHungUpOn(
        within: Duration,
        write: () -> Unit,
    ) {
        val started = TimeSource.Monotonic.markNow()
        try {
            while (started.elapsedNow() < within) write()
        } catch (hungUp: IOException) {
            return
        }
        fail("still heard after $within")
    }

    @Test
    fun aStrangerHasFiveSecondsFourKibibytesAndOnePlaceOfEight() {
        val guard = WebSocketServer.Guard()
        assertEquals(5.seconds, guard.time)
        assertEquals(4096, guard.bytes)
        assertEquals(8, guard.atOnce)
        val listener = listen(guard)
        val started = TimeSource.Monotonic.markNow()
        val silent = List(8) { listener.client().shake() }
        assertEquals(emptyList(), silent.last().untilTheEnd())
        // The five is held above. Here, that the time is not cut short, and that it ends at all: a busy machine
        // has taken eight seconds over it.
        assertTrue(started.elapsedNow() in 4.5.seconds..30.seconds, "${started.elapsedNow()}")
    }

    /** The time a phone took to pair is not taken from its hello, and a hello that never comes ends it. */
    @Test
    fun aPairedPhoneHasItsFiveSecondsAgain() {
        val client = listen(WebSocketServer.Guard(time = 1.seconds)).client().shake()
        Thread.sleep(500)
        val paired = client.pair()
        Thread.sleep(1_500)
        client.send(hello(paired))
        client.expect<Reply.Welcome>()
        Thread.sleep(1_500)
        client.expect<Reply.State>()
    }

    @Test
    fun programsThatSayNothingDoNotKeepAPhoneOut() {
        val listener = listen(WebSocketServer.Guard(time = 60.seconds, atOnce = 3))
        val silent = List(3) { listener.client().shake() }
        val (_, phone) = listener.phone()
        assertEquals(emptyList(), silent.first().untilTheEnd(), "the oldest gave up its place")
        phone.expect<Reply.State>()
        // Somebody who is in takes no place: two silent ones are left and one more fits.
        listener.client().shake()
        silent[1].send("{not json")
        assertIs<Reply.Refused>(silent[1].next())
    }

    @Test
    fun aPageOfAnySiteIsForbidden() {
        val client = listen().client()
        client.raw("GET / HTTP/1.1\r\nOrigin: http://127.0.0.1\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n")
        assertContains(client.answer(), "403 Forbidden")
    }

    /** What is said wherever the switch is: this protects against the other devices, not against the wire. */
    @Test
    fun whoeverReadsTheTrafficReadsTheTokenAndMayUseIt() {
        val listener = listen()
        val overheard = ByteArrayOutputStream()
        val router = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).also { open += it }
        thread(isDaemon = true) {
            router.accept().use { phone ->
                Socket("127.0.0.1", listener.port).use { computer ->
                    thread(isDaemon = true) { phone.getInputStream().copyTo(computer.getOutputStream()) }
                    val chunk = ByteArray(8_192)
                    while (true) {
                        val read = computer.getInputStream().read(chunk)
                        if (read < 0) break
                        synchronized(overheard) { overheard.write(chunk, 0, read) }
                        phone.getOutputStream().write(chunk, 0, read)
                    }
                }
            }
        }
        val phone = RawClient(router.localPort).also { open += it }.shake()
        val paired = phone.pair()
        val heard = synchronized(overheard) { overheard.toByteArray().decodeToString() }
        assertContains(heard, paired.token)
        assertContains(heard, paired.deviceId)

        val eavesdropper = listener.client().shake()
        eavesdropper.send(hello(paired))
        eavesdropper.expect<Reply.Welcome>()
    }

    // ---- shut out, and off

    @Test
    fun aRevokedPhoneIsClosedAtOnceAndToldSoAtItsNextHello() {
        val listener = listen()
        val (paired, phone) = listener.phone()
        val (_, other) = listener.phone("Other")
        val started = TimeSource.Monotonic.markNow()
        devices.revoke(paired.deviceId)
        assertTrue(phone.untilTheEnd().all { it is Reply.State })
        assertTrue(started.elapsedNow() < 5.seconds, "${started.elapsedNow()}")
        assertEquals(1008, phone.closeCode)
        assertEquals("this device is no longer paired", phone.closeReason)

        val again = listener.client().shake()
        again.send(hello(paired))
        val refused = again.refusal()
        assertEquals("hello", refused.request)
        assertEquals("this device is no longer paired", refused.why)
        assertEquals(Refusal.NOT_PAIRED, refused.reason)
        assertEquals(emptyList(), again.untilTheEnd())
        other.expect<Reply.State>()
    }

    @Test
    fun aPhoneThatPairsAgainShutsItsOldSelfOut() {
        val listener = listen()
        val (old, phone) = listener.phone()
        val client = listener.client().shake()
        client.send(Request.Pair(codes.show().value, "Pixel", Version.CURRENT, deviceId = old.deviceId))
        val paired = client.expect<Reply.Paired>()
        assertNotEquals(old.deviceId, paired.deviceId)
        client.send(hello(paired))
        client.expect<Reply.Welcome>()
        phone.untilTheEnd()
        assertEquals(1008, phone.closeCode)
        assertEquals(listOf(paired.deviceId), devices.devices.value.map { it.id })
    }

    @Test
    fun aSecondHelloOfTheSameDeviceClosesTheFirst() {
        val listener = listen()
        val (paired, first) = listener.phone()
        val second = listener.client().shake()
        second.send(hello(paired))
        second.expect<Reply.Welcome>()
        first.untilTheEnd()
        assertEquals(4000, first.closeCode)
        assertContains(first.closeReason, "connected again")
        first.close()
        Thread.sleep(200)
        second.expect<Reply.State>()
        assertEquals(
            setOf(paired.deviceId),
            listener.connected.value,
            "the end of the first is not the end of the device",
        )
    }

    @Test
    fun offMeansThatNothingListensAndEverybodyIsToldGoodbye() {
        val running =
            scope.coroutineContext.job.children
                .count()
        val listener = listen()
        val (_, phone) = listener.phone()
        val port = listener.port
        val code = codes.show().value
        assertEquals(listOf("any"), listeningOn(port))
        listener.close()
        phone.untilTheEnd()
        assertEquals(1001, phone.closeCode)
        assertEquals(emptyList(), listeningOn(port))
        assertFailsWith<ConnectException> { RawClient(port).close() }
        assertNotNull(codes.use(code), "a code nobody can present any more")
        await("nothing of it goes on") {
            scope.coroutineContext.job.children
                .count() <= running
        }

        // The same port again, at once: the phones know no other.
        assertEquals(port, listen(port = port).port)
    }

    @Test
    fun theLoopbackSocketIsOnLoopbackAlone() {
        WebSocketServer(onConnection = {}).use { assertEquals(listOf("loopback"), listeningOn(it.port)) }
    }

    /** What the system says listens on [port]: "any", "loopback" or an address. */
    private fun listeningOn(port: Int): List<String> {
        val tables = listOf("tcp", "tcp6").map { Path.of("/proc/net", it) }.filter { it.exists() }
        val addresses =
            if (tables.isNotEmpty()) {
                val suffix = ":%04X".format(port)
                tables
                    .flatMap { it.readLines() }
                    .map { it.trim().split(Regex(" +")) }
                    .filter { it[1].endsWith(suffix) && it[3] == "0A" }
                    .map { it[1].substringBefore(':') }
            } else if (System.getProperty("os.name").startsWith("Windows")) {
                said("netstat", "-an")
                    .filter { "LISTEN" in it }
                    .flatMap { it.trim().split(Regex(" +")) }
                    .filter { it.endsWith(":$port") }
                    .map { it.dropLast("$port".length + 1) }
            } else {
                // Not `netstat`: macOS 27's lists no TCP socket at all when a JVM starts it, and says nothing about it.
                said("lsof", "-nP", "-Fn", "-iTCP:$port", "-sTCP:LISTEN")
                    .filter { it.startsWith("n") }
                    .map { it.removePrefix("n").dropLast("$port".length + 1) }
            }
        return addresses.map {
            when {
                it == "*" || it == "0.0.0.0" || it == "[::]" || it.all { c -> c == '0' } -> "any"
                it == "127.0.0.1" || it == "0100007F" || it == "0000000000000000FFFF00000100007F" -> "loopback"
                else -> it
            }
        }
    }

    private fun said(vararg command: String): List<String> =
        ProcessBuilder(*command)
            .redirectErrorStream(true)
            .start()
            .inputStream
            .bufferedReader()
            .readLines()

    @Test
    fun aTakenPortIsTheSystemsOwnErrorAndNotAnotherPort() {
        val first = listen()
        val taken =
            assertFailsWith<IOException> {
                RemoteListener.open(first.port, codes, devices, identity, null, scope) { backend }
            }
        assertTrue(taken.message.orEmpty().isNotBlank())
        first.phone()
    }

    @Test
    fun openListensWithTheGuardAStrangerMeetsInAReleasedClient() {
        val free = RemoteListener.bound(0).use { it.localPort }
        val listener =
            RemoteListener.open(free, codes, devices, identity, "study-pc", scope) { backend }.also { open += it }
        assertEquals(free, listener.port)
        val client = listener.client().shake()
        client.send("x".repeat(4 * 1024 + 1))
        assertEquals(emptyList(), client.untilTheEnd())
        assertEquals(1009, client.closeCode)
    }

    // ---- what one who is in may do

    @Test
    fun whatNamesAPlaceOnTheDiskIsNotForARemote() {
        val (_, phone) = listen().phone()
        val hash = "0".repeat(40)
        listOf(
            "recheck" to Request.Recheck(hash),
            "announce" to Request.Announce(hash),
            "sequential" to Request.Sequential(hash, on = true),
            "move" to Request.Move(hash, root.toString()),
            "addTorrent" to Request.AddTorrent("", directory = root.toString()),
            "addMagnet" to Request.AddMagnet("magnet:", directory = root.toString()),
        ).forEach { (name, request) ->
            phone.send(request)
            val refused = phone.refusalAmongSnapshots()
            assertEquals(name, refused.request)
            assertEquals(Refusal.NOT_FOR_REMOTE, refused.reason)
            assertEquals("not available to a remote", refused.why)
        }
        listOf(Request.Pause(hash), Request.Resume(hash), Request.Remove(hash), Request.RemoveWithData(hash)).forEach {
            phone.send(it)
            val refused = phone.refusalAmongSnapshots()
            assertContains(refused.why, "no torrent here", message = "$it reached the engine")
            assertEquals(it.wireName, refused.request)
        }
        phone.send(Request.AddMagnet("magnet:"))
        assertEquals(Refusal.OTHER, phone.refusalAmongSnapshots().reason)
        phone.send(Request.SetLimits(downloadBytesPerSecond = 4_096))
        await("the limit is set") { set.limits.value.downloadBytesPerSecond == 4_096L }
        listOf(Request.Hello("d", "t", 1), Request.Pair("c", "n", 1)).forEach {
            phone.send(it)
            assertContains(phone.refusalAmongSnapshots().why, "already said who it is")
        }
    }

    @Test
    fun aRemoteAddsATorrentByItsBytes() {
        val swarm = LocalSwarm.start().also { open += it }
        val (_, phone) = listen().phone()
        phone.send(Request.AddTorrent(Base64.getEncoder().encodeToString(swarm.torrent)))
        val answers = generateSequence { phone.next() }
        val state = answers.filterIsInstance<Reply.State>().first { it.snapshot.torrents.isNotEmpty() }
        assertEquals(
            "payload.bin",
            state.snapshot.torrents
                .single()
                .name,
        )
    }

    @Test
    fun theLargestTorrentThereMayBeIsReadAndALongerMessageIsRefusedInWords() {
        val listener = listen()
        val (_, phone) = listener.phone()
        // No torrent, and it is told so: what matters is that somebody read it to the end.
        phone.send(Request.AddTorrent(Base64.getEncoder().encodeToString(ByteArray(Request.AddTorrent.MAX_BYTES))))
        assertContains(phone.refusalAmongSnapshots().why, "not a usable torrent")
        phone.frame(RawClient.TEXT, ByteArray(3 * 1024 * 1024), fin = false)
        phone.frame(RawClient.CONTINUATION, ByteArray(1024 * 1024 + 1024 + 1))
        phone.untilTheEnd()
        assertEquals(1009, phone.closeCode)
        assertEquals("a message may have 4195328 bytes and this one has more", phone.closeReason)
    }

    /** One that reads nothing is closed, and the other never waits for it. */
    @Test
    fun aClientThatNeverReadsDoesNotHoldUpTheOthers() {
        // Fast, so that what the system holds for a client that is not reading fills up in the test.
        backend =
            Backend(set, scope, Fetches.of(set, scope, dispatchers), { root }, tick = 1.milliseconds).also {
                it.start()
            }
        val listener = listen()
        val (_, reading) = listener.phone("Reading")
        val asleep = listener.client(receiveBuffer = 2_048).shake()
        val paired = asleep.pair("Asleep")
        asleep.send(hello(paired))
        await("it is in") { paired.deviceId in listener.connected.value }

        val started = TimeSource.Monotonic.markNow()
        var last = started
        var longest = Duration.ZERO
        while (paired.deviceId in listener.connected.value) {
            assertTrue(started.elapsedNow() < 60.seconds, "never closed")
            reading.expect<Reply.State>()
            longest = maxOf(longest, last.elapsedNow())
            last = TimeSource.Monotonic.markNow()
        }
        assertTrue(longest < 1.seconds, "the other one waited $longest")
        reading.expect<Reply.State>()
    }
}
