package io.github.youndie.kachok.remote

import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.net.Backend
import io.github.youndie.kachok.remote.net.Connection
import io.github.youndie.kachok.remote.net.LocalNetwork
import io.github.youndie.kachok.remote.net.Pairing
import io.github.youndie.kachok.remote.net.PairingAnswer
import io.github.youndie.kachok.remote.net.PairingRequest
import io.github.youndie.kachok.remote.pairing.PairingStore
import io.github.youndie.kachok.remote.pairing.Scanner
import io.github.youndie.kachok.remote.pairing.Scanner.Scan
import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.TorrentState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/** What the phone shows for what a person presses and what the computer says. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteModelTest {
    @Test
    fun aPhoneThatIsNotPairedSaysWhatItIsFor(): Unit =
        phone {
            val welcome = shows<RemoteState.Welcome>()
            assertNull(welcome.said)
            assertEquals(false, welcome.goesBack, "goes back")
        }

    @Test
    fun aCodeThatWasScannedIsAskedForAtEveryAddressInIt(): Unit =
        phone(scans = Scan.Read(LINK)) {
            press(RemoteAction.Scan)
            assertEquals("192.168.0.20:6890 and 1 more", shows<RemoteState.Connecting>().where)
            val asked = backend.asked.single()
            assertEquals(
                listOf(listOf("192.168.0.20", "10.0.0.7"), 6890, "K7Q2M4XD", "a phone", null),
                listOf(asked.hosts, asked.port, asked.code, asked.phone, asked.deviceId),
            )
            backend.answers(PairingAnswer.Paired(DESK))
            assertEquals("desk", shows<RemoteState.Client>().name)
            assertEquals("phone-1", store.read()?.deviceId)
        }

    @Test
    fun whatKeepsAPhoneFromScanningIsSaidWhereItIsTyped() {
        val scans = listOf(Scan.NoScanner, Scan.NotYet, Scan.NoCamera, Scan.Read("https://example.com"), Scan.Read(""))
        val said =
            scans.map { scan ->
                var said: String? = null
                phone(scans = scan) {
                    press(RemoteAction.Scan)
                    said = shows<RemoteState.Manual>().said
                    assertEquals(0, backend.asked.size, "asked")
                }
                said
            }
        assertEquals(
            listOf(
                "This phone has no scanner for such codes. Type in what the computer shows.",
                "The phone is still fetching its scanner. Type in what the computer shows. Or go back and scan in a minute.",
                "The scanner may not use the camera. Type in what the computer shows.",
                "That code is not kachok's. Type in what the computer shows.",
                "That code is not kachok's. Type in what the computer shows.",
            ),
            said,
        )
    }

    @Test
    fun aScannerThatDoesNotArriveIsNotPromisedForAMinuteTwice(): Unit =
        phone(scans = Scan.NotYet) {
            val said =
                List(3) {
                    press(RemoteAction.Scan)
                    val said = shows<RemoteState.Manual>().said
                    press(RemoteAction.Back)
                    said
                }
            assertEquals(
                listOf(
                    "The phone is still fetching its scanner. Type in what the computer shows. Or go back and scan in a minute.",
                    "The scanner has still not arrived. Type in what the computer shows.",
                    "The scanner has still not arrived. Type in what the computer shows.",
                ),
                said,
            )
        }

    @Test
    fun aScannerThatWasClosedLeavesThePersonWhereTheyWere(): Unit =
        phone(scans = Scan.Cancelled) {
            press(RemoteAction.Scan)
            shows<RemoteState.Welcome>()
        }

    @Test
    fun aSecondPressWhileTheScannerOpensIsNotASecondScanner() {
        var opened = 0
        val closed = CompletableDeferred<Scan>()
        phone(
            scanner = {
                opened++
                closed.await()
            },
        ) {
            press(RemoteAction.Scan)
            press(RemoteAction.Scan)
            assertEquals(1, opened, "scanners")
            closed.complete(Scan.Cancelled)
            runCurrent()
            press(RemoteAction.Scan)
            assertEquals(2, opened, "scanners after the first was closed")
        }
    }

    @Test
    fun anAddressMayHaveAPortAndMayNot(): Unit =
        phone {
            typed("192.168.0.20", "k7q2m4xd")
            typed(" 192.168.0.20:7000 ", "K7Q2-M4XD")
            assertEquals(
                listOf("192.168.0.20:6890:k7q2m4xd", "192.168.0.20:7000:K7Q2-M4XD"),
                backend.asked.map { "${it.hosts.single()}:${it.port}:${it.code}" },
            )
            assertEquals("192.168.0.20:7000", shows<RemoteState.Connecting>().where)
        }

    @Test
    fun whatCannotBeAnAddressIsSaidAndNobodyIsAsked(): Unit =
        phone {
            for (address in listOf(
                "",
                "  ",
                ":6890",
                "192.168.0.20:",
                "192.168.0.20:0",
                "192.168.0.20:65536",
                "a:1:2",
                "a:b",
            )) {
                typed(address, "K7Q2-M4XD")
                assertEquals(
                    "This is not an address. It looks like 192.168.0.20 or 192.168.0.20:6890.",
                    shows<RemoteState.Manual>().said,
                    address,
                )
            }
            typed("192.168.0.20", " ")
            assertEquals(
                "The code is missing. The computer shows it beside the address.",
                shows<RemoteState.Manual>().said,
            )
            assertEquals(0, backend.asked.size, "asked")
        }

    /** The highest port there is, and the first. */
    @Test
    fun theEndsOfTheRangeOfPortsAreInIt(): Unit =
        phone {
            typed("a:1", "K7Q2-M4XD")
            typed("a:65535", "K7Q2-M4XD")
            assertEquals(listOf(1, 65_535), backend.asked.map { it.port })
        }

    @Test
    fun aRefusalIsShownWordForWordAndLeadsBackToWhereItWasTriedFrom() {
        phone {
            typed("192.168.0.20", "K7Q2-M4XD")
            backend.answers(PairingAnswer.Refused("this code has expired; show a new one"))
            assertEquals("this code has expired; show a new one", shows<RemoteState.Refused>().why)
            press(RemoteAction.Back)
            assertNull(shows<RemoteState.Manual>().said)
            press(RemoteAction.Back)
            shows<RemoteState.Welcome>()
        }
        phone(scans = Scan.Read(LINK)) {
            press(RemoteAction.Scan)
            backend.answers(PairingAnswer.Refused("this code was used"))
            press(RemoteAction.Back)
            shows<RemoteState.Welcome>()
        }
    }

    @Test
    fun nobodyAnswersAndThePhoneDoesNotLetTheAppAskAreTwoThings(): Unit =
        phone {
            typed("192.168.0.20", "K7Q2-M4XD")
            backend.answers(PairingAnswer.Unanswered)
            shows<RemoteState.Unreachable>().let {
                assertEquals("192.168.0.20:6890" to true, it.where to it.isPermitted)
            }
            press(RemoteAction.Back)
            typed("192.168.0.20", "K7Q2-M4XD")
            backend.answers(PairingAnswer.NotPermitted)
            shows<RemoteState.Unreachable>().let {
                assertEquals("192.168.0.20:6890" to false, it.where to it.isPermitted)
            }
            press(RemoteAction.OpenSettings)
            assertEquals(1, settingsOpened, "settings opened")
        }

    @Test
    fun cancelEndsTheAskingAndItsAnswerIsNobodys(): Unit =
        phone {
            typed("192.168.0.20", "K7Q2-M4XD")
            assertEquals(1, backend.asking, "asking")
            press(RemoteAction.Back)
            assertEquals(0, backend.asking, "asking after Cancel")
            shows<RemoteState.Manual>()
        }

    @Test
    fun aPairedPhoneConnectsByItselfAndOnlyWhileSomebodyLooks(): Unit =
        phone(paired = DESK, inSight = false) {
            shows<RemoteState.Client>().let { assertEquals("desk" to Standing.CONNECTING, it.name to it.standing) }
            assertEquals(0, backend.connected, "connected before it can be seen")
            model.setInSight(true)
            runCurrent()
            assertEquals(1, backend.connected, "connected")
            says(Connection.Connected("desk again", null))
            shows<RemoteState.Client>().let { assertEquals("desk again" to Standing.CONNECTED, it.name to it.standing) }
            assertNull(shows<RemoteState.Client>().torrents)
            says(
                Connection
                    .Connected(
                        "desk again",
                        Snapshot(listOf(TorrentState("a", "a", 1, 1), TorrentState("b", "b", 1, 1))),
                    ),
            )
            assertEquals(2, shows<RemoteState.Client>().torrents)
            model.setInSight(false)
            runCurrent()
            assertEquals(0, backend.connected, "connected after it was put away")
        }

    /** A new connection says its name first and what it has a second later. */
    @Test
    fun theCountOfTorrentsStaysOverANewConnection(): Unit =
        phone(paired = DESK) {
            says(Connection.Connected("desk", Snapshot(listOf(TorrentState("a", "a", 1, 1)))))
            says(Connection.Connecting)
            says(Connection.Connected("desk", null))
            assertEquals(1, shows<RemoteState.Client>().torrents)
        }

    @Test
    fun whatTheComputerIsNowIsWhatThePageSays(): Unit =
        phone(paired = DESK) {
            val seen =
                listOf(
                    Connection.Connected("desk", null),
                    Connection.Connecting,
                    Connection.Unanswered,
                    Connection.NotPermitted,
                    Connection.Refused(Refusal.OTHER, "try again in a moment"),
                    Connection.Unanswered,
                ).map {
                    says(it)
                    shows<RemoteState.Client>().let { page -> page.standing to page.said }
                }
            assertEquals(
                listOf(
                    Standing.CONNECTED to null,
                    Standing.CONNECTING to null,
                    Standing.UNANSWERED to null,
                    Standing.NOT_PERMITTED to null,
                    Standing.UNANSWERED to "try again in a moment",
                    Standing.UNANSWERED to null,
                ),
                seen,
            )
        }

    @Test
    fun revokedOnTheComputerThePhoneIsBackAtPairingWithNothingKept(): Unit =
        phone(paired = DESK) {
            says(Connection.Refused(Refusal.NOT_PAIRED, "this device is no longer paired"))
            shows<RemoteState.Welcome>().let {
                assertEquals("this device is no longer paired" to false, it.said to it.goesBack)
            }
            assertNull(store.read())
            typed("192.168.0.20", "K7Q2-M4XD")
            assertNull(backend.asked.single().deviceId)
        }

    @Test
    fun aVersionThatCannotBeSpokenToKeepsThePairing(): Unit =
        phone(paired = DESK) {
            says(Connection.Refused(Refusal.VERSION, "update the app"))
            assertEquals("update the app", shows<RemoteState.Refused>().why)
            assertEquals("phone-1", store.read()?.deviceId)
            assertEquals(0, backend.connected, "connected")
            press(RemoteAction.Back)
            shows<RemoteState.Client>()
            assertEquals(1, backend.connected, "connected after Try again")
        }

    @Test
    fun afterHalfAMinuteWithoutAnAnswerItOffersToPairAgain(): Unit =
        phone(paired = DESK) {
            says(Connection.Connecting)
            advanceTimeBy(20.seconds)
            says(Connection.Unanswered)
            advanceTimeBy(9.9.seconds)
            assertEquals(false, shows<RemoteState.Client>().isLost, "lost after 29.9 s")
            advanceTimeBy(0.2.seconds)
            assertEquals(true, shows<RemoteState.Client>().isLost, "lost after 30.1 s")
            says(Connection.Connected("desk", null))
            assertEquals(false, shows<RemoteState.Client>().isLost, "lost once it answered")
            advanceTimeBy(40.seconds)
            assertEquals(false, shows<RemoteState.Client>().isLost, "lost while it is connected")
        }

    @Test
    fun theHalfMinuteBeginsAgainWithEachConnection(): Unit =
        phone(paired = DESK) {
            says(Connection.Connecting)
            advanceTimeBy(20.seconds)
            says(Connection.Connected("desk", null))
            says(Connection.Connecting)
            advanceTimeBy(20.seconds)
            assertEquals(false, shows<RemoteState.Client>().isLost, "lost after 20 s")
            advanceTimeBy(11.seconds)
            assertEquals(true, shows<RemoteState.Client>().isLost, "lost after 31 s")
        }

    @Test
    fun pairingAgainKeepsTheOldPairingUntilThereIsANewOne(): Unit =
        phone(paired = DESK) {
            press(RemoteAction.PairAgain)
            assertEquals(true, shows<RemoteState.Welcome>().goesBack, "goes back")
            typed("192.168.0.21", "K7Q2-M4XD")
            assertEquals("phone-1", backend.asked.single().deviceId)
            backend.answers(PairingAnswer.Refused("wrong"))
            assertEquals("192.168.0.20", store.read()?.hosts?.single())
            press(RemoteAction.Back)
            press(RemoteAction.Back)
            press(RemoteAction.Back)
            shows<RemoteState.Client>()
            press(RemoteAction.PairAgain)
            typed("192.168.0.21", "K7Q2-M4XD")
            backend.answers(PairingAnswer.Paired(Pairing(listOf("192.168.0.21"), 6890, "phone-2", "new", "desk")))
            shows<RemoteState.Client>()
            assertEquals("phone-2", store.read()?.deviceId)
        }

    /** Where it is not the app's, the system's back leaves the app. */
    @Test
    fun theSystemsBackIsTheAppsOnlyWhereThereIsSomewhereToGo(): Unit =
        phone {
            assertEquals(false, RemoteState.Starting.goesBack, "while it looks whether it is paired")
            assertEquals(false, model.state.value.goesBack, "from the first page")
            press(RemoteAction.TypeInstead)
            assertEquals(true, model.state.value.goesBack, "from typing")
            typed("192.168.0.20", "K7Q2-M4XD")
            assertEquals(true, model.state.value.goesBack, "from connecting")
            backend.answers(PairingAnswer.Paired(DESK))
            assertEquals(false, model.state.value.goesBack, "from the computer's page")
        }

    @Test
    fun forgettingAsksFirst(): Unit =
        phone(paired = DESK) {
            press(RemoteAction.Forget)
            assertEquals(true, shows<RemoteState.Client>().isForgetting, "asks")
            says(Connection.Connected("desk", null))
            assertEquals(true, shows<RemoteState.Client>().isForgetting, "asks still, after the computer spoke")
            press(RemoteAction.KeepClient)
            assertEquals(false, shows<RemoteState.Client>().isForgetting, "asks after it was kept")
            assertEquals("phone-1", store.read()?.deviceId)
            press(RemoteAction.Forget)
            press(RemoteAction.ConfirmForget)
            assertNull(shows<RemoteState.Welcome>().said)
            assertNull(store.read())
            assertEquals(0, backend.connected, "connected")
        }

    private class Phone(
        val model: RemoteModel,
        val backend: Scripted,
        val store: PairingStore,
        private val settings: () -> Int,
        private val scope: TestScope,
    ) {
        val settingsOpened: Int get() = settings()

        inline fun <reified T : RemoteState> shows(): T = assertIs<T>(model.state.value)

        fun runCurrent() = scope.runCurrent()

        fun advanceTimeBy(time: kotlin.time.Duration) = scope.advanceTimeBy(time)

        fun press(action: RemoteAction) {
            model.act(action)
            runCurrent()
        }

        fun typed(
            address: String,
            code: String,
        ) = press(RemoteAction.Pair(address, code))

        fun Scripted.answers(answer: PairingAnswer) {
            next.trySend(answer)
            runCurrent()
        }

        fun says(connection: Connection) {
            backend.said.trySend(connection)
            runCurrent()
        }
    }

    /** A computer that says what a test tells it to. */
    private class Scripted : Backend {
        val next = Channel<PairingAnswer>(Channel.UNLIMITED)
        val said = Channel<Connection>(Channel.UNLIMITED)
        val asked = mutableListOf<PairingRequest>()
        var asking = 0
        var connected = 0

        override fun connection(pairing: Pairing): Flow<Connection> =
            flow {
                connected++
                try {
                    for (connection in said) emit(connection)
                } finally {
                    connected--
                }
            }

        override suspend fun pair(request: PairingRequest): PairingAnswer {
            asked += request
            asking++
            try {
                return next.receive()
            } finally {
                asking--
            }
        }
    }

    private fun phone(
        paired: Pairing? = null,
        inSight: Boolean = true,
        scans: Scan = Scan.Cancelled,
        scanner: Scanner = Scanner { scans },
        body: suspend Phone.() -> Unit,
    ): Unit =
        runTest {
            val backend = Scripted()
            val store = PairingStore.InMemory(paired)
            var opened = 0
            val network =
                object : LocalNetwork {
                    override fun isPermitted() = true

                    override fun openSettings() {
                        opened++
                    }
                }
            val model = RemoteModel(backend, store, scanner, network, "a phone", backgroundScope)
            // Said by the activity once it is, so a model nobody told anything is out of sight.
            if (inSight) model.setInSight(true)
            runCurrent()
            Phone(model, backend, store, { opened }, this).body()
        }

    private companion object {
        const val LINK = "kachok://pair?host=192.168.0.20&host=10.0.0.7&port=6890&code=K7Q2M4XD"
        val DESK = Pairing(listOf("192.168.0.20"), 6890, "phone-1", "secret", "desk")
    }
}
