package io.github.youndie.kachok.remote.net

import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Version
import io.github.youndie.kachok.wire.wireName
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.Frame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** The phone's end of the socket, against a server on this machine. */
class BackendClientTest {
    private val quick = BackendClient.Timing(retry = 20.milliseconds)

    @Test
    fun theFirstAddressThatAnswersIsUsed(): Unit =
        test {
            computer({ welcome() }) {
                // 192.0.2.1 is an address nobody has (RFC 5737). Asked first and alone it would take
                // the whole of the time there is for an answer.
                val took =
                    measureTime {
                        val connected = client.connection(it.pairing("192.0.2.1", "127.0.0.1")).connected()
                        assertEquals("desk", connected.name)
                        assertEquals(null, connected.snapshot)
                    }
                assertEquals(true, took < 4.seconds, "it took $took")
            }
        }

    /** A phone's Wi-Fi may have one, and it would be handed the token. */
    @Test
    fun thePhonesProxyIsNotAsked() {
        val before = ProxySelector.getDefault()
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { nobody ->
            try {
                ProxySelector.setDefault(ProxySelector.of(InetSocketAddress(nobody.inetAddress, nobody.localPort)))
                test {
                    computer({ welcome() }) {
                        assertEquals("desk", client.connection(it.pairing()).connected().name)
                    }
                }
            } finally {
                ProxySelector.setDefault(before)
            }
        }
    }

    @Test
    fun aComputerThatAnswersAtTwoAddressesIsGreetedOnce(): Unit =
        test {
            computer({
                welcome()
                awaitCancellation()
            }) { computer ->
                client
                    .connection(computer.pairing("127.0.0.1", "localhost"))
                    .mapNotNull { state ->
                        (state as? Connection.Connected)?.let {
                            delay(500.milliseconds)
                            computer.openNow to computer.hellos.size
                        }
                    }.first()
                    .let { assertEquals(1 to 1, it, "open and greeted") }
            }
        }

    @Test
    fun itSaysWhichPhoneItIsAndWhichVersionItSpeaks(): Unit =
        test {
            computer({ welcome() }) {
                client.connection(it.pairing()).connected()
                val hello = it.hellos.first()
                assertEquals(
                    listOf("phone-1", "secret", Version.CURRENT),
                    listOf(hello.deviceId, hello.token, hello.version),
                )
            }
        }

    @Test
    fun anOlderSnapshotIsDroppedAndOneOfANewConnectionIsNot(): Unit =
        test {
            computer({ connection ->
                welcome()
                if (connection == 1) listOf(5L, 3L, 5L, 6L).forEach { snapshot(it) } else snapshot(1)
            }) {
                val seen =
                    client
                        .connection(it.pairing())
                        .mapNotNull { state -> (state as? Connection.Connected)?.snapshot?.sequence }
                        .take(3)
                        .toList()
                assertEquals(listOf(5L, 6L, 1L), seen)
            }
        }

    @Test
    fun aConnectionThatEndedIsTriedAgain(): Unit =
        test {
            computer({ welcome() }) {
                val states = client.connection(it.pairing()).take(4).toList()
                assertEquals(listOf("Connecting", "Connected", "Connecting", "Connected"), states.names())
            }
        }

    @Test
    fun whatItDoesNotKnowIsSkipped(): Unit =
        test {
            computer({
                readHello()
                send(Frame.Text("""{"type":"somethingNewer","of":1}"""))
                send(Frame.Binary(fin = true, data = byteArrayOf(1, 2)))
                snapshot(7)
                say(Reply.Welcome("desk", Version.CURRENT))
                send(Frame.Text("not even json"))
                snapshot(8)
            }) {
                val seen =
                    client
                        .connection(it.pairing())
                        .filterIsInstance<Connection.Connected>()
                        .take(2)
                        .toList()
                assertEquals(listOf(null, 8L), seen.map { connected -> connected.snapshot?.sequence })
            }
        }

    /** A computer that was updated before the phone was says more than the phone knows, and is still read. */
    @Test
    fun whatANewerComputerAddsToASnapshotIsPassedOver(): Unit =
        test {
            computer({
                welcome()
                send(Frame.Text("""{"type":"snapshot","snapshot":{"sequence":4,"addedLater":true},"also":1}"""))
            }) {
                val seen =
                    client
                        .connection(it.pairing())
                        .mapNotNull { state -> (state as? Connection.Connected)?.snapshot?.sequence }
                        .first()
                assertEquals(4, seen)
            }
        }

    @Test
    fun whatIsAskedForReachesTheComputerAndItsAnswersComeBack(): Unit =
        test {
            computer({
                welcome()
                val asked = readRequest()
                say(Reply.Refused(asked.wireName, (asked as Request.Pause).infoHash))
                say(Reply.Added("cd"))
                // Out of turn, and nothing to say about it.
                say(Reply.Welcome("desk", Version.CURRENT))
                snapshot(1)
            }) {
                val states =
                    client
                        .connection(it.pairing())
                        .onEach { state ->
                            val connected = state as? Connection.Connected
                            if (connected != null && connected.snapshot == null) {
                                assertEquals(true, connected.line.send(Request.Pause("ab")))
                            }
                        }.take(5)
                        .toList()
                assertEquals(listOf("Connecting", "Connected", "Answered", "Answered", "Connected"), states.names())
                val refused = assertIs<Reply.Refused>(assertIs<Connection.Answered>(states[2]).reply)
                assertEquals("pause" to "ab", refused.request to refused.why)
                assertEquals("cd", assertIs<Reply.Added>(assertIs<Connection.Answered>(states[3]).reply).infoHash)
                assertEquals(1L, assertIs<Connection.Connected>(states[4]).snapshot?.sequence)
            }
        }

    @Test
    fun overAConnectionThatHasEndedNothingGoesOut(): Unit =
        test {
            computer({ welcome() }) {
                val states = client.connection(it.pairing()).take(3).toList()
                assertEquals(false, assertIs<Connection.Connected>(states[1]).line.send(Request.Pause("ab")))
            }
        }

    /** A desk has no such permission, and nobody there is asked for one. */
    @Test
    fun whereThereIsNoSuchPermissionItConnects(): Unit =
        test {
            computer({ welcome() }) { computer ->
                BackendClient(timing = quick).use {
                    val states = it.connection(computer.pairing()).take(2).toList()
                    assertEquals(listOf("Connecting", "Connected"), states.names())
                }
            }
        }

    @Test
    fun aRefusalIsShownWithItsReasonAndItsSentence(): Unit =
        test {
            computer({ refuse(Refusal.OTHER) }) {
                val states = client.connection(it.pairing()).take(3).toList()
                assertEquals(listOf("Connecting", "Refused", "Refused"), states.names(), "and it is tried again")
                val refused = assertIs<Connection.Refused>(states[1])
                assertEquals(Refusal.OTHER to "because", refused.reason to refused.why)
            }
        }

    @Test
    fun aRefusalThatAskingAgainCannotChangeIsTheEnd(): Unit =
        test {
            for (final in listOf(Refusal.NOT_PAIRED, Refusal.VERSION)) {
                computer({ refuse(final) }) {
                    assertEquals(listOf("Connecting", "Refused"), client.connection(it.pairing()).toList().names())
                    delay(200.milliseconds)
                    assertEquals(1, it.connections)
                }
            }
        }

    @Test
    fun nobodyListeningIsUnanswered(): Unit =
        test {
            val free = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
            val states =
                client.connection(Pairing(listOf("127.0.0.1"), free, "phone-1", "secret", "desk")).take(3).toList()
            assertEquals(listOf("Connecting", "Unanswered", "Unanswered"), states.names())
        }

    @Test
    fun aComputerThatSaysNothingIsUnansweredWhenTheTimeIsUp(): Unit =
        test(BackendClient.Timing(answer = 300.milliseconds)) {
            // One takes the connection and never speaks; the other lets it as far as `hello`.
            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { silent ->
                val pairing = Pairing(listOf("127.0.0.1"), silent.localPort, "phone-1", "secret", "desk")
                assertEquals(
                    listOf("Connecting", "Unanswered"),
                    client
                        .connection(pairing)
                        .take(2)
                        .toList()
                        .names(),
                )
            }
            computer({
                readHello()
                awaitCancellation()
            }) {
                assertEquals(
                    listOf("Connecting", "Unanswered"),
                    client
                        .connection(it.pairing())
                        .take(2)
                        .toList()
                        .names(),
                )
            }
        }

    @Test
    fun aComputerThatHangsUpInsteadOfAnsweringIsUnanswered(): Unit =
        test {
            computer({ readHello() }) {
                assertEquals(
                    listOf("Connecting", "Unanswered"),
                    client
                        .connection(it.pairing())
                        .take(2)
                        .toList()
                        .names(),
                )
            }
        }

    @Test
    fun aConnectionThatWentSilentIsGivenUp(): Unit =
        test(BackendClient.Timing(silence = 300.milliseconds)) {
            computer({
                welcome()
                snapshot(1)
                awaitCancellation()
            }) {
                val states = client.connection(it.pairing()).take(4).toList()
                assertEquals(listOf("Connecting", "Connected", "Connected", "Connecting"), states.names())
            }
        }

    @Test
    fun whoeverStopsListeningHangsUp(): Unit =
        test {
            computer({
                welcome()
                for (more in incoming) continue
            }) {
                client.connection(it.pairing()).connected()
                while (it.openNow > 0) delay(10.milliseconds)
            }
        }

    @Test
    fun aPhoneThatDoesNotPermitItAsksNobodyAndConnectsOnceItDoes(): Unit =
        test(isPermitted = { asked -> asked > 2 }) {
            computer({ welcome() }) {
                val states = client.connection(it.pairing()).take(3).toList()
                assertEquals(listOf("Connecting", "NotPermitted", "NotPermitted"), states.names())
                assertEquals(0, it.connections)
                client.connection(it.pairing()).connected()
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun itWaitsTwiceAsLongEachTimeAndNeverLongerThanFifteenSeconds(): Unit =
        runTest {
            val asked = mutableListOf<Long>()
            BackendClient(
                localNetwork = {
                    asked += currentTime
                    false
                },
            ).use { it.connection(Pairing(emptyList(), 1, "", "", "")).take(8).toList() }
            assertEquals(listOf(0L, 1_000, 3_000, 7_000, 15_000, 30_000, 45_000), asked)
        }

    @Test
    fun afterAConnectionThatWasOneTheWaitBeginsAgain(): Unit =
        test(BackendClient.Timing(retry = 100.milliseconds)) {
            computer({ welcome() }) {
                // Doubled each time, the sixth would come after 3.1 s.
                val took =
                    measureTime {
                        client
                            .connection(it.pairing())
                            .filterIsInstance<Connection.Connected>()
                            .take(6)
                            .toList()
                    }
                assertEquals(true, took < 2.seconds, "it took $took")
            }
        }

    @Test
    fun itIsPairedWithTheCodeAndSaysWhoItIsOnTheSameConnection(): Unit =
        test {
            computer({ pair() }) { computer ->
                val answer = client.pair(computer.request("127.0.0.1", "192.0.2.1", deviceId = "phone-0"))
                val pairing = assertIs<PairingAnswer.Paired>(answer).pairing
                assertEquals(
                    listOf(listOf("127.0.0.1", "192.0.2.1"), computer.port, "phone-1", "secret", "desk"),
                    listOf(pairing.hosts, pairing.port, pairing.deviceId, pairing.token, pairing.name),
                )
                val asked = computer.pairs.single()
                assertEquals(
                    listOf("k7q2 m4xd", "a phone", Version.CURRENT, "phone-0"),
                    listOf(asked.code, asked.name, asked.version, asked.deviceId),
                )
                val hello = computer.hellos.single()
                assertEquals(listOf("phone-1", "secret"), listOf(hello.deviceId, hello.token))
                assertEquals(1, computer.connections, "connections")
                eventually { computer.openNow == 0 }
            }
        }

    /** A newer computer may have more to say to whoever connects. */
    @Test
    fun whatIsSaidBeforeTheAnswerIsNotTheAnswer(): Unit =
        test {
            computer({
                readPair()
                snapshot(1)
                say(Reply.Paired("phone-1", "secret", "desk", "instance"))
                readHello()
                snapshot(2)
                say(Reply.Welcome("desk", Version.CURRENT))
                untilHungUp()
            }) { computer ->
                assertIs<PairingAnswer.Paired>(client.pair(computer.request("127.0.0.1")))
            }
        }

    @Test
    fun aRefusedCodeIsTheComputersSentence(): Unit =
        test {
            computer({
                readPair()
                say(Reply.Refused("pair", "this code has expired; show a new one", Refusal.CODE_EXPIRED))
            }) { computer ->
                val answer = client.pair(computer.request("127.0.0.1"))
                assertEquals("this code has expired; show a new one", assertIs<PairingAnswer.Refused>(answer).why)
                assertEquals(0, computer.hellos.size, "hellos")
            }
        }

    @Test
    fun aRefusalOfTheFirstHelloIsNoPairing(): Unit =
        test {
            computer({
                paired()
                readHello()
                say(Reply.Refused("hello", "try again in a moment", Refusal.OTHER))
            }) { computer ->
                val answer = client.pair(computer.request("127.0.0.1"))
                assertEquals("try again in a moment", assertIs<PairingAnswer.Refused>(answer).why)
            }
        }

    /** The computer does not list a phone that never said `hello`, so what the phone has is worth nothing. */
    @Test
    fun pairingWithNobodyIsUnanswered(): Unit =
        test {
            val gone = Computer { }.use { it.request("127.0.0.1") }
            assertEquals(PairingAnswer.Unanswered, client.pair(gone))
        }

    @Test
    fun aComputerThatIsGoneBeforeItsWelcomeIsUnanswered(): Unit =
        test {
            computer({
                paired()
                readHello()
            }) { computer ->
                assertEquals(PairingAnswer.Unanswered, client.pair(computer.request("127.0.0.1")))
            }
        }

    @Test
    fun aComputerThatTakesThePairingAndSaysNothingIsUnansweredInTime(): Unit =
        test(BackendClient.Timing(answer = 300.milliseconds)) {
            computer({ untilHungUp() }) { computer ->
                val took =
                    measureTime {
                        assertEquals(PairingAnswer.Unanswered, client.pair(computer.request("127.0.0.1")))
                    }
                assertEquals(true, took < 2.seconds, "it took $took")
                eventually { computer.openNow == 0 }
            }
        }

    /** Cancel leaves nothing connected at the computer's end. */
    @Test
    fun aPairingThatIsCancelledHangsUp(): Unit =
        test { scope ->
            computer({ untilHungUp() }) { computer ->
                val asking = scope.launch { client.pair(computer.request("127.0.0.1")) }
                eventually { computer.openNow == 1 }
                asking.cancelAndJoin()
                eventually { computer.openNow == 0 }
            }
        }

    @Test
    fun aPhoneThatMayNotUseTheNetworkAsksThePersonAndNobodyElse(): Unit =
        test(isPermitted = { false }) {
            computer({ pair() }) { computer ->
                assertEquals(PairingAnswer.NotPermitted, client.pair(computer.request("127.0.0.1")))
                assertEquals(0, computer.connections, "connections")
            }
        }

    private fun Computer.request(
        vararg hosts: String,
        deviceId: String? = null,
    ) = PairingRequest(hosts.toList(), port, "k7q2 m4xd", "a phone", deviceId)

    private suspend fun eventually(isSo: () -> Boolean) {
        while (!isSo()) delay(10.milliseconds)
    }

    private class Bench(
        val client: BackendClient,
    )

    private fun test(
        timing: BackendClient.Timing = quick,
        isPermitted: (Int) -> Boolean = { true },
        body: suspend Bench.(CoroutineScope) -> Unit,
    ): Unit =
        runBlocking {
            var asked = 0
            BackendClient({ isPermitted(++asked) }, timing).use { client ->
                withTimeout(10.seconds) { Bench(client).body(this) }
            }
        }

    private suspend fun computer(
        script: suspend ComputerScript.(Int) -> Unit,
        act: suspend (Computer) -> Unit,
    ) {
        lateinit var computer: Computer
        computer = Computer { number -> ComputerScript(computer, this).script(number) }
        computer.use { act(it) }
    }

    private suspend fun kotlinx.coroutines.flow.Flow<Connection>.connected(): Connection.Connected =
        filterIsInstance<Connection.Connected>().first()

    private fun List<Connection>.names(): List<String?> = map { it::class.simpleName }

    /** What a connection's script may say. */
    private class ComputerScript(
        private val computer: Computer,
        private val session: DefaultWebSocketServerSession,
    ) : DefaultWebSocketServerSession by session {
        suspend fun readHello(): Unit = with(computer) { session.readHello() }

        suspend fun readRequest() = with(computer) { session.readRequest() }

        suspend fun welcome(): Unit = with(computer) { session.welcome() }

        suspend fun readPair(): Unit = with(computer) { session.readPair() }

        /** The answer to a good code, and nothing after it. */
        suspend fun paired() {
            readPair()
            say(Reply.Paired("phone-1", "secret", "desk", "instance"))
        }

        /** A handler of Ktor's is not cancelled when the other end closes. */
        suspend fun untilHungUp() {
            incoming.receiveCatching().getOrNull()?.let { untilHungUp() }
        }

        suspend fun pair() {
            paired()
            welcome()
            untilHungUp()
        }

        suspend fun say(reply: Reply): Unit = with(computer) { session.say(reply) }

        suspend fun snapshot(sequence: Long): Unit = with(computer) { session.snapshot(sequence) }

        suspend fun refuse(reason: Refusal) {
            readHello()
            say(Reply.Refused("hello", "because", reason))
        }
    }
}
