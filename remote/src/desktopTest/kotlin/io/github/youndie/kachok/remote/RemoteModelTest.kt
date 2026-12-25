package io.github.youndie.kachok.remote

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.RemoteState.Tab
import io.github.youndie.kachok.remote.adding.Adding
import io.github.youndie.kachok.remote.adding.TorrentFile
import io.github.youndie.kachok.remote.client.Limit
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.RowState
import io.github.youndie.kachok.remote.list.TorrentList
import io.github.youndie.kachok.remote.net.Backend
import io.github.youndie.kachok.remote.net.Connection
import io.github.youndie.kachok.remote.net.LocalNetwork
import io.github.youndie.kachok.remote.net.Pairing
import io.github.youndie.kachok.remote.net.PairingAnswer
import io.github.youndie.kachok.remote.net.PairingRequest
import io.github.youndie.kachok.remote.pairing.PairingStore
import io.github.youndie.kachok.remote.pairing.Scanner
import io.github.youndie.kachok.remote.pairing.Scanner.Scan
import io.github.youndie.kachok.remote.pairing.ServedFrom
import io.github.youndie.kachok.wire.FetchState
import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.TorrentState
import io.github.youndie.kachok.wire.wireName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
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
    fun aPageWithACodeInItsLinkIsLetInWithoutAPress(): Unit =
        phone(served = page("#code=K7Q2M4XD")) {
            assertEquals("192.168.0.20:6890", shows<RemoteState.Connecting>().where)
            val asked = backend.asked.single()
            assertEquals(
                listOf(listOf("192.168.0.20"), 6890, "K7Q2M4XD", null),
                listOf(asked.hosts, asked.port, asked.code, asked.deviceId),
            )
            backend.answers(PairingAnswer.Paired(DESK))
            assertEquals("desk", shows<RemoteState.Client>().name)
            assertEquals("phone-1", store.read()?.deviceId)
        }

    @Test
    fun aPageThatIsNotLetInAsksForTheCodeAlone(): Unit =
        phone(served = page("")) {
            val page = shows<RemoteState.Code>()
            assertNull(page.said)
            assertEquals(false, page.goesBack, "goes back")
            press(RemoteAction.Pair(address = "", code = " "))
            assertEquals(
                "The code is missing. The computer shows it beside the address.",
                shows<RemoteState.Code>().said,
            )
            press(RemoteAction.Pair(address = "", code = "K7Q2-M4XD"))
            val asked = backend.asked.single()
            assertEquals(listOf(listOf("192.168.0.20"), 6890, "K7Q2-M4XD"), listOf(asked.hosts, asked.port, asked.code))
            backend.answers(PairingAnswer.Refused("this code has expired; show a new one"))
            shows<RemoteState.Refused>()
            press(RemoteAction.Back)
            assertNull(shows<RemoteState.Code>().said)
        }

    @Test
    fun aRefusedLinkIsSaidToWhoeverIsNotLetInYet(): Unit =
        phone(served = page("#code=K7Q2M4XD")) {
            backend.answers(PairingAnswer.Refused("this code has already been used; show a new one"))
            assertEquals("this code has already been used; show a new one", shows<RemoteState.Refused>().why)
            press(RemoteAction.Back)
            shows<RemoteState.Code>()
        }

    @Test
    fun aLinkInABrowserThatIsLetInPairsTheSameDeviceAgain(): Unit =
        phone(paired = DESK, served = page("#code=K7Q2M4XD")) {
            assertEquals("phone-1", backend.asked.single().deviceId)
            backend.answers(PairingAnswer.Paired(Pairing(listOf("192.168.0.20"), 6890, "phone-2", "another", "desk")))
            shows<RemoteState.Client>()
            assertEquals("phone-2", store.read()?.deviceId)
        }

    @Test
    fun aSpentLinkDoesNotKeepOutABrowserThatIsLetIn() {
        val answers =
            listOf(PairingAnswer.Refused("this code has already been used; show a new one"), PairingAnswer.Unanswered)
        for (answer in answers) {
            phone(paired = DESK, served = page("#code=K7Q2M4XD")) {
                backend.answers(answer)
                assertEquals("desk", shows<RemoteState.Client>().name)
                assertEquals("phone-1", store.read()?.deviceId)
            }
        }
    }

    @Test
    fun aPageThatPairsAgainMayKeepWhatItHas(): Unit =
        phone(paired = DESK, served = page("")) {
            press(RemoteAction.PairAgain)
            assertEquals(true, shows<RemoteState.Code>().goesBack, "goes back")
            press(RemoteAction.Back)
            shows<RemoteState.Client>()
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
            says(connected("desk again", null))
            shows<RemoteState.Client>().let { assertEquals("desk again" to Standing.CONNECTED, it.name to it.standing) }
            assertNull(shows<RemoteState.Client>().list)
            says(
                connected(
                    "desk again",
                    Snapshot(listOf(TorrentState("a", "a", 1, 1), TorrentState("b", "b", 1, 1))),
                ),
            )
            assertEquals(2, list().rows.size)
            model.setInSight(false)
            runCurrent()
            assertEquals(0, backend.connected, "connected after it was put away")
        }

    /** A new connection says its name first and what it has a second later. */
    @Test
    fun theCountOfTorrentsStaysOverANewConnection(): Unit =
        phone(paired = DESK) {
            says(connected("desk", Snapshot(listOf(TorrentState("a", "a", 1, 1)))))
            says(Connection.Connecting)
            says(connected("desk", null))
            assertEquals(1, list().rows.size)
        }

    @Test
    fun whatTheComputerIsNowIsWhatThePageSays(): Unit =
        phone(paired = DESK) {
            val seen =
                listOf(
                    connected("desk", null),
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
            says(connected("desk", null))
            assertEquals(false, shows<RemoteState.Client>().isLost, "lost once it answered")
            advanceTimeBy(40.seconds)
            assertEquals(false, shows<RemoteState.Client>().isLost, "lost while it is connected")
        }

    @Test
    fun theHalfMinuteBeginsAgainWithEachConnection(): Unit =
        phone(paired = DESK) {
            says(Connection.Connecting)
            advanceTimeBy(20.seconds)
            says(connected("desk", null))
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
            shows<RemoteState.Refused>()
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

    // ---- the list, and what is asked for (B-232)

    @Test
    fun aRequestIsWaitedForUntilASnapshotShowsIt(): Unit =
        listed(torrent("a"), torrent("b")) {
            press(RemoteAction.Ask(Request.Pause("a")))
            press(RemoteAction.Ask(Request.Pause("a")))
            press(RemoteAction.Ask(Request.Remove("a")))
            press(RemoteAction.Ask(Request.Remove("b")))
            assertEquals(listOf("pause a", "remove b"), sent, "one at a time of each torrent")
            assertEquals(listOf("pause a", "remove b"), waiting())

            snapshot(torrent("a"), torrent("b"))
            assertEquals(listOf("pause a", "remove b"), waiting(), "not yet")
            assertEquals(listOf(RowState.DOWNLOADING, RowState.DOWNLOADING), list().rows.map { it.state })
            snapshot(torrent("a", paused = true), torrent("b"))
            assertEquals(listOf("remove b"), waiting())
            snapshot(torrent("a", paused = true))
            assertEquals(emptyList(), waiting())

            press(RemoteAction.Ask(Request.Resume("a")))
            snapshot(torrent("a", paused = true))
            assertEquals(listOf("resume a"), waiting())
            snapshot(torrent("a"))
            assertEquals(emptyList(), waiting())
            advanceTimeBy(6.seconds)
            assertNull(shows<RemoteState.Client>().answer, "nothing to say of what was done")
        }

    /** Its refusal is on the way, and this is not what says so. */
    @Test
    fun aTorrentThatIsGoneIsNeitherPausedNorResumed(): Unit =
        listed(torrent("a"), torrent("b", paused = true)) {
            press(RemoteAction.Ask(Request.Pause("a")))
            press(RemoteAction.Ask(Request.Resume("b")))
            snapshot(torrent("c"))
            assertEquals(listOf("pause a", "resume b"), waiting())
            says(Connection.Answered(Reply.Refused("resume", "no torrent here")))
            assertEquals(listOf("pause a"), waiting())
        }

    @Test
    fun aRefusalEndsTheWaitWithTheComputersSentence(): Unit =
        listed(torrent("a"), torrent("b")) {
            press(RemoteAction.Ask(Request.Pause("a")))
            press(RemoteAction.Ask(Request.Remove("b")))
            press(RemoteAction.Ask(Request.Remove("c")))
            says(Connection.Answered(Reply.Refused("remove", "no torrent here")))
            assertEquals(listOf("pause a", "remove c"), waiting(), "one refusal is about one request")
            assertEquals("no torrent here", shows<RemoteState.Client>().answer?.why)
            says(Connection.Answered(Reply.Refused("remove", "no torrent here")))

            // About nothing that waits: files that stayed behind are said after their torrent has gone.
            says(Connection.Answered(Reply.Refused("removeWithData", "one.bin was not deleted")))
            assertEquals(listOf("pause a"), waiting())
            assertEquals("one.bin was not deleted", shows<RemoteState.Client>().answer?.why)

            snapshot(torrent("a", paused = true))
            assertEquals("one.bin was not deleted", shows<RemoteState.Client>().answer?.why, "until it is dismissed")
            press(RemoteAction.Dismiss)
            assertNull(shows<RemoteState.Client>().answer)
        }

    @Test
    fun whatIsAddedIsAnsweredWithAWord(): Unit =
        listed {
            press(RemoteAction.Ask(Request.SetLimits(1, 2, 3)))
            press(RemoteAction.Ask(Request.AddMagnet("magnet:?1")))
            press(RemoteAction.Ask(Request.AddMagnet("magnet:?2")))
            press(RemoteAction.Ask(Request.AddTorrent("YWJj")))
            assertEquals(listOf("setLimits 1 2 3", "addMagnet magnet:?1", "addTorrent abc"), waiting(), "one of a kind")
            snapshot(torrent("a"))
            assertEquals(3, waiting().size)
            says(Connection.Answered(Reply.Added("a")))
            assertEquals(listOf("setLimits 1 2 3", "addTorrent abc"), waiting())
            says(Connection.Answered(Reply.Added("b")))
            assertEquals(listOf("setLimits 1 2 3"), waiting())
        }

    @Test
    fun limitsAreSetWhenEachOfThoseThatWereAskedForIs(): Unit =
        listed {
            press(RemoteAction.Ask(Request.SetLimits(1, 2, 3)))
            for ((down, up, active) in listOf(listOf(0, 2, 3), listOf(1, 0, 3), listOf(1, 2, 0))) {
                says(connected("desk", limits(down, up, active)))
                assertEquals(listOf("setLimits 1 2 3"), waiting())
            }
            says(connected("desk", limits(1, 2, 3)))
            assertEquals(emptyList(), waiting())

            press(RemoteAction.Ask(Request.SetLimits(uploadBytesPerSecond = 0)))
            says(connected("desk", limits(1, 0, 3)))
            assertEquals(emptyList(), waiting(), "the others were left as they are")
        }

    @Test
    fun aMagnetIsRemovedWhenItIsInNeitherList(): Unit =
        listed {
            says(connected("desk", Snapshot(fetching = listOf(FetchState("a", "arch")))))
            press(RemoteAction.Ask(Request.RemoveWithData("a")))
            says(connected("desk", Snapshot(fetching = listOf(FetchState("a", "arch")))))
            assertEquals(listOf("removeWithData a"), waiting())
            says(connected("desk", Snapshot(fetching = listOf(FetchState("b", "other")))))
            assertEquals(emptyList(), waiting())
        }

    /** The snapshots go on: it is the one request that nobody answers. */
    @Test
    fun afterFiveSecondsItDidNotAnswer(): Unit =
        listed(torrent("a")) {
            press(RemoteAction.Ask(Request.Pause("a")))
            repeat(4) {
                advanceTimeBy(1.seconds)
                snapshot(torrent("a"))
            }
            assertEquals(listOf("pause a"), waiting())
            advanceTimeBy(1.seconds)
            runCurrent()
            assertEquals(emptyList(), waiting())
            assertEquals("The computer did not answer.", shows<RemoteState.Client>().answer?.why)
            assertEquals(listOf("pause a"), sent, "sent once")

            // It was only late, and the sentence is wrong now.
            snapshot(torrent("a"))
            assertEquals("The computer did not answer.", shows<RemoteState.Client>().answer?.why)
            snapshot(torrent("a", paused = true))
            assertNull(shows<RemoteState.Client>().answer)
        }

    @Test
    fun oneThatIsNotAnsweredTakesNoOtherWithIt(): Unit =
        listed(torrent("a"), torrent("b")) {
            press(RemoteAction.Ask(Request.Pause("a")))
            advanceTimeBy(3.seconds)
            press(RemoteAction.Ask(Request.Pause("b")))
            advanceTimeBy(2.seconds)
            runCurrent()
            assertEquals(listOf("pause b"), waiting())
        }

    @Test
    fun withTheConnectionGoneNothingIsLeftToPress(): Unit =
        listed(torrent("a")) {
            says(Connection.Connecting)
            assertEquals(false, shows<RemoteState.Client>().takesCommands)
            assertNull(shows<RemoteState.Client>().answer, "nothing was asked for")
        }

    @Test
    fun withTheConnectionGoneNothingIsWaitedForAndNothingIsSent(): Unit =
        listed(torrent("a")) {
            press(RemoteAction.Ask(Request.Pause("a")))
            says(Connection.Connecting)
            assertEquals(emptyList(), waiting())
            assertEquals("The computer did not answer.", shows<RemoteState.Client>().answer?.why)
            assertEquals(false, shows<RemoteState.Client>().takesCommands)
            press(RemoteAction.Ask(Request.Pause("a")))
            assertEquals(listOf("pause a"), sent)

            snapshot(torrent("a"))
            assertEquals(true, shows<RemoteState.Client>().takesCommands)
            assertEquals(listOf("pause a"), sent, "it is not sent again by itself")
        }

    @Test
    fun aRequestThatDoesNotGoOutIsNotWaitedFor(): Unit =
        listed(torrent("a")) {
            goesOut = false
            press(RemoteAction.Ask(Request.Pause("a")))
            assertEquals(emptyList(), waiting())
            assertEquals("The computer did not answer.", shows<RemoteState.Client>().answer?.why)
        }

    @Test
    fun fiveSecondsWithoutASnapshotTheListIsNotOfNow(): Unit =
        listed(torrent("a", down = 5)) {
            advanceTimeBy(4_999.milliseconds)
            assertEquals(5, list().totals?.downBytesPerSecond)
            assertEquals(true to false, shows<RemoteState.Client>().run { takesCommands to isOutOfDate })
            advanceTimeBy(1.milliseconds)
            runCurrent()
            assertNull(list().totals)
            assertEquals(listOf("a" to null), list().rows.map { it.name to it.rates })
            assertEquals(false to true, shows<RemoteState.Client>().run { takesCommands to isOutOfDate })
            press(RemoteAction.Ask(Request.Pause("a")))
            assertEquals(emptyList(), sent)

            snapshot(torrent("a", down = 5))
            assertEquals(5, list().totals?.downBytesPerSecond)
            assertEquals(true to false, shows<RemoteState.Client>().run { takesCommands to isOutOfDate })
            advanceTimeBy(4_999.milliseconds)
            assertEquals(false, shows<RemoteState.Client>().isOutOfDate, "counted from the newest")
        }

    /** A connection that has just been made has a way out and nothing to press yet. */
    @Test
    fun aConnectionWithoutASnapshotTakesNoCommands(): Unit =
        phone(paired = DESK) {
            assertEquals(false to false, shows<RemoteState.Client>().run { takesCommands to isOutOfDate })
            says(connected("desk", null))
            assertEquals(false to false, shows<RemoteState.Client>().run { takesCommands to isOutOfDate })
            assertNull(shows<RemoteState.Client>().list)
        }

    @Test
    fun backInSightTheListIsThereAtOnceAndWaitsWithItsCommands(): Unit =
        listed(torrent("a", down = 5)) {
            press(RemoteAction.Ask(Request.Pause("a")))
            model.setInSight(false)
            runCurrent()
            assertEquals("The computer did not answer.", shows<RemoteState.Client>().answer?.why)
            advanceTimeBy(60.seconds)
            model.setInSight(true)
            runCurrent()
            assertEquals(listOf("a" to null), list().rows.map { it.name to it.rates })
            assertEquals(false to false, shows<RemoteState.Client>().run { takesCommands to isOutOfDate })
            advanceTimeBy(1.seconds)
            runCurrent()
            assertEquals(false to true, shows<RemoteState.Client>().run { takesCommands to isOutOfDate })

            snapshot(torrent("a", down = 5, paused = true))
            assertEquals(true to false, shows<RemoteState.Client>().run { takesCommands to isOutOfDate })
            assertNull(shows<RemoteState.Client>().answer, "it was done while nobody looked")
        }

    @Test
    fun anotherComputersListIsNotThisOnes(): Unit =
        listed(torrent("a")) {
            press(RemoteAction.Ask(Request.Pause("a")))
            press(RemoteAction.PairAgain)
            typed("192.168.0.21", "K7Q2M4XD")
            backend.answers(PairingAnswer.Paired(Pairing(listOf("192.168.0.21"), 6890, "phone-2", "secret", "lap")))
            says(Connection.Connecting)
            assertNull(shows<RemoteState.Client>().list)
            assertNull(shows<RemoteState.Client>().answer)
        }

    // ---- what stands over the list (B-207)

    @Test
    fun whatIsOverTheListClosesWithBackAndWithWhatItAskedFor(): Unit =
        listed(torrent("one")) {
            assertEquals(false, model.state.value.goesBack)
            press(RemoteAction.OpenActions("one"))
            assertEquals("actions one", over())
            assertEquals(true, model.state.value.goesBack)
            press(RemoteAction.AskToRemove("one", withData = true))
            assertEquals("removing one with data", over())
            press(RemoteAction.Back)
            assertNull(over())
            assertEquals("desk", shows<RemoteState.Client>().name, "still on the list")

            press(RemoteAction.AskToRemove("one", withData = false))
            assertEquals("removing one", over())
            press(RemoteAction.Ask(Request.Remove("one")))
            assertNull(over(), "it was asked for")
            assertEquals(listOf("remove one"), waiting())
        }

    @Test
    fun itClosesWhenItsTorrentLeavesTheListAndNotWhenAnotherDoes(): Unit =
        listed(torrent("one"), torrent("two")) {
            for (opened in listOf(RemoteAction.OpenActions("one"), RemoteAction.AskToRemove("one", withData = true))) {
                snapshot(torrent("one"), torrent("two"))
                press(opened)
                snapshot(torrent("one"))
                assertNotNull(over(), "another one left")
                snapshot(torrent("two"))
                assertNull(over(), "its own left")
            }
        }

    /** The magnet's torrent has its hash, so what was open over the one is of the other. */
    @Test
    fun itStaysWhenAMagnetBecomesATorrent(): Unit =
        listed {
            says(connected("desk", Snapshot(fetching = listOf(FetchState("one")))))
            press(RemoteAction.OpenActions("one"))
            snapshot(torrent("one"))
            assertEquals("actions one", over())
        }

    @Test
    fun withTheConnectionGoneItStaysAndCannotBeConfirmed(): Unit =
        listed(torrent("one")) {
            press(RemoteAction.AskToRemove("one", withData = true))
            says(Connection.Unanswered)
            assertEquals("removing one with data", over())
            press(RemoteAction.Ask(Request.RemoveWithData("one")))
            assertEquals("removing one with data", over(), "nothing was asked for")
            assertEquals(emptyList(), waiting())
        }

    @Test
    fun thePageSaysWhereTheComputerIs(): Unit =
        phone(paired = Pairing(listOf("192.168.0.20", "10.0.0.7"), 6891, "phone-1", "secret", "desk")) {
            assertEquals("192.168.0.20:6891", shows<RemoteState.Client>().address)
        }

    // ---- one torrent's page (B-208)

    @Test
    fun aTorrentHasAPageAndAMagnetHasNone(): Unit =
        listed {
            says(connected("desk", Snapshot(listOf(torrent("one")), fetching = listOf(FetchState("magnet")))))
            for (hash in listOf("magnet", "nobody's")) {
                press(RemoteAction.Open(hash))
                assertNull(page(), hash)
            }
            press(RemoteAction.Open("one"))
            assertEquals("one FILES", page())
            assertEquals(true, model.state.value.goesBack)
            press(RemoteAction.Show(Tab.PEERS))
            assertEquals("one PEERS", page())
            snapshot(torrent("one"), torrent("two"))
            assertEquals("one PEERS", page(), "a snapshot is no press")
            press(RemoteAction.Back)
            assertNull(page())
            assertEquals(false, model.state.value.goesBack)
            press(RemoteAction.Back)
            press(RemoteAction.Show(Tab.FILES))
            assertNull(page())
            assertEquals("desk", shows<RemoteState.Client>().name, "the list stays")
        }

    /** The sheet over the list is closed by the page, and Back closes what is over the page before the page. */
    @Test
    fun aPageTakesThePlaceOfWhatWasOverTheList(): Unit =
        listed(torrent("one")) {
            press(RemoteAction.OpenActions("one"))
            press(RemoteAction.Open("one"))
            assertEquals(null to "one FILES", over() to page())
            press(RemoteAction.OpenActions("one"))
            press(RemoteAction.Back)
            assertEquals(null to "one FILES", over() to page())
        }

    @Test
    fun aPageWhoseTorrentIsRemovedSaysSoUntilItIsLeft(): Unit =
        listed(torrent("one"), torrent("two")) {
            press(RemoteAction.Open("one"))
            snapshot(torrent("one"))
            assertEquals("one FILES", page(), "another one left")
            snapshot(torrent("two"))
            assertEquals("one FILES gone", page())
            snapshot(torrent("one"), torrent("two"))
            assertEquals("one FILES gone", page(), "it is there again")
            press(RemoteAction.Back)
            press(RemoteAction.Open("one"))
            assertEquals("one FILES", page())
        }

    @Test
    fun aPageStaysWhenTheConnectionGoesAndWhenSomethingIsAskedFor(): Unit =
        listed(torrent("one")) {
            press(RemoteAction.Open("one"))
            press(RemoteAction.Ask(Request.Pause("one")))
            assertEquals(listOf("pause one") to "one FILES", waiting() to page())
            says(Connection.Unanswered)
            assertEquals("one FILES", page())
            assertEquals(false, shows<RemoteState.Client>().takesCommands)
        }

    // ---- the page where a torrent is added (B-209)

    @Test
    fun aLinkIsSentAndThePageLeadsToTheListWhenItIsAdded(): Unit =
        listed {
            press(RemoteAction.Add)
            assertEquals(true, model.state.value.goesBack)
            type(" $MAGNET\n")
            press(RemoteAction.Send)
            assertEquals(listOf("addMagnet $MAGNET"), sent)
            assertEquals(listOf("addMagnet $MAGNET"), waiting())
            snapshot(torrent("another"))
            assertNotNull(adding(), "a snapshot is not the answer")
            press(RemoteAction.Send)
            assertEquals(1, sent.size, "one at a time")
            says(Connection.Answered(Reply.Added("a")))
            assertNull(adding())
            assertEquals(emptyList(), waiting())
        }

    @Test
    fun whatIsNoLinkIsNotSent(): Unit =
        listed {
            press(RemoteAction.Add)
            press(RemoteAction.Send)
            type("https://example.org/file.iso")
            press(RemoteAction.Send)
            assertEquals(emptyList(), sent)
        }

    @Test
    fun aFileIsSentAsItsBytes(): Unit =
        listed(torrent("a")) {
            press(RemoteAction.Ask(Request.Pause("a")))
            sent.clear()
            press(RemoteAction.Add)
            press(RemoteAction.ChooseFile)
            assertEquals(1, pickerOpened)
            model.choose(TorrentFile("a.torrent", "d4:infoe".encodeToByteArray()))
            press(RemoteAction.Send)
            assertEquals(listOf("addTorrent d4:infoe"), sent)
        }

    @Test
    fun aFileThatIsTooLargeOrUnreadableIsNotSent(): Unit =
        listed {
            press(RemoteAction.Add)
            val most = Request.AddTorrent.MAX_BYTES
            for (bytes in listOf(null, ByteArray(most + 1))) {
                model.choose(TorrentFile("a.torrent", bytes))
                press(RemoteAction.Send)
            }
            assertEquals(emptyList(), sent)
            model.choose(TorrentFile("a.torrent", ByteArray(most)))
            press(RemoteAction.Send)
            assertEquals(1, sent.size)
        }

    /** Never both, so nobody has to know which of the two would be sent. */
    @Test
    fun aLinkTakesThePlaceOfAFileAndAFileThatOfALink(): Unit =
        listed {
            press(RemoteAction.Add)
            type(MAGNET)
            model.choose(TorrentFile("a.torrent", ByteArray(1)))
            assertEquals("" to "a.torrent", adding()?.let { "${it.link.text}" to it.file?.name })
            press(RemoteAction.LinkTyped)
            assertEquals("a.torrent", adding()?.file?.name, "the field was emptied by the file itself")
            type("m")
            assertNull(adding()?.file)
            model.choose(TorrentFile("b.torrent", ByteArray(1)))
            type(" ")
            assertEquals("b.torrent", adding()?.file?.name, "a space is not a link")
            press(RemoteAction.TakeFileBack)
            assertNull(adding()?.file)
            assertNotNull(adding())
        }

    @Test
    fun aRefusalIsOfWhatWasSentAndGoesWithIt(): Unit =
        listed {
            press(RemoteAction.Add)
            type(MAGNET)
            press(RemoteAction.Send)
            says(Connection.Answered(Reply.Refused("addMagnet", "this set already has it")))
            assertEquals("this set already has it", saidOfWhatWasSent())
            assertEquals(MAGNET, "${adding()?.link?.text}")
            press(RemoteAction.LinkTyped)
            assertEquals("this set already has it", saidOfWhatWasSent(), "nothing was typed")
            type("$MAGNET&dn=other")
            assertNull(answer())

            press(RemoteAction.Send)
            says(Connection.Answered(Reply.Refused("addMagnet", "nor this")))
            press(RemoteAction.Send)
            assertNull(answer(), "asked again")
            says(Connection.Answered(Reply.Refused("addMagnet", "still not")))
            press(RemoteAction.Back)
            assertNull(adding())
            assertNull(answer(), "it was read")
        }

    /** The page is not there to say it any more, and the list is. */
    @Test
    fun aRefusalAfterThePageWasLeftIsSaidOverTheList(): Unit =
        listed {
            press(RemoteAction.Add)
            type(MAGNET)
            press(RemoteAction.Send)
            press(RemoteAction.Back)
            press(RemoteAction.Add)
            type("$MAGNET&dn=other")
            says(Connection.Answered(Reply.Refused("addMagnet", "this set already has it")))
            assertNull(saidOfWhatWasSent(), "it is of the other one")
            assertEquals("this set already has it", answer()?.why)
        }

    @Test
    fun aWordThatComesForAPageThatWasLeftDoesNotCloseTheNextOne(): Unit =
        listed {
            press(RemoteAction.Add)
            type(MAGNET)
            press(RemoteAction.Send)
            press(RemoteAction.Back)
            press(RemoteAction.Add)
            type("$MAGNET&dn=other")
            says(Connection.Answered(Reply.Added("a")))
            assertNotNull(adding())
            says(Connection.Answered(Reply.Added("b")))
            assertNotNull(adding(), "nobody asked")
        }

    @Test
    fun afterFiveSecondsNothingWasAddedUntilItWas(): Unit =
        listed {
            press(RemoteAction.Add)
            type(MAGNET)
            press(RemoteAction.Send)
            repeat(5) {
                advanceTimeBy(1.seconds)
                snapshot(torrent("a"))
            }
            assertEquals("The computer did not answer.", saidOfWhatWasSent())
            assertEquals(MAGNET, "${adding()?.link?.text}")
            says(Connection.Answered(Reply.Added("a")))
            assertNull(adding(), "it was only late")
            assertNull(answer())
        }

    /** The word is about what was added, and says nothing of another thing that was refused. */
    @Test
    fun aWordDoesNotTakeAwayARefusal(): Unit =
        listed {
            says(Connection.Answered(Reply.Refused("remove", "one.bin was not deleted")))
            press(RemoteAction.Add)
            type(MAGNET)
            assertEquals("one.bin was not deleted", answer()?.why, "the page is not about it")
            press(RemoteAction.Send)
            says(Connection.Answered(Reply.Added("a")))
            assertEquals("one.bin was not deleted", answer()?.why)
            says(Connection.Answered(Reply.Added("b")))
            assertEquals("one.bin was not deleted", answer()?.why)

            press(RemoteAction.Add)
            type(MAGNET)
            press(RemoteAction.Send)
            says(Connection.Answered(Reply.Refused("addMagnet", "this set already has it")))
            says(Connection.Answered(Reply.Added("b")))
            assertEquals("this set already has it", saidOfWhatWasSent(), "nobody waited for it")
        }

    /** The field says that it was left after the page was. */
    @Test
    fun withNoPageThereIsNothingToChange(): Unit =
        listed {
            press(RemoteAction.LinkTyped)
            press(RemoteAction.LinkLeft)
            press(RemoteAction.TakeFileBack)
            press(RemoteAction.Send)
            assertNull(adding())
            assertEquals(emptyList(), sent)
        }

    @Test
    fun whatIsOutOfDateIsNotAddedTo(): Unit =
        listed {
            press(RemoteAction.Add)
            type(MAGNET)
            advanceTimeBy(5.seconds)
            runCurrent()
            assertEquals(true, shows<RemoteState.Client>().isOutOfDate)
            press(RemoteAction.Send)
            assertEquals(emptyList(), sent)
        }

    /** One letter is not yet wrong; a text that was pasted, or left, is whole. */
    @Test
    fun aLinkIsCalledWrongOnceItIsWhole(): Unit =
        listed {
            press(RemoteAction.Add)

            fun isWrong() = adding()?.isJudged
            type("h")
            type("ht")
            assertEquals(false, isWrong())
            press(RemoteAction.LinkLeft)
            assertEquals(true, isWrong())
            type("htt")
            assertEquals(true, isWrong(), "it stays until it is right")
            type("")
            assertEquals(false, isWrong())
            press(RemoteAction.LinkLeft)
            assertEquals(false, isWrong(), "nothing is not wrong")
            type("magnet")
            assertEquals(false, isWrong(), "a keyboard gives whole words")
            type("")
            type("ab")
            assertEquals(true, isWrong(), "no key gives two")
            type("")
            type("https://example.org")
            assertEquals(true, isWrong())
            type(MAGNET)
            assertEquals(false, isWrong())
            press(RemoteAction.LinkLeft)
            assertEquals(false, isWrong())
        }

    @Test
    fun withTheConnectionGoneNothingIsSentAndAllOfItStays(): Unit =
        listed {
            press(RemoteAction.Add)
            type(MAGNET)
            says(Connection.Unanswered)
            press(RemoteAction.Send)
            assertEquals(emptyList(), sent)
            assertEquals(MAGNET, "${adding()?.link?.text}")
            snapshot()
            press(RemoteAction.Send)
            assertEquals(1, sent.size)
        }

    /** Android closes an app it cannot see, and the file picker is another app. */
    @Test
    fun whatWasTypedIsThereInTheNextRunOfTheApp(): Unit =
        phone(paired = DESK, draft = MAGNET) {
            assertEquals(MAGNET, "${adding()?.link?.text}")
            assertEquals(MAGNET, model.draft)
            model.choose(TorrentFile("a.torrent", ByteArray(1)))
            assertEquals("a.torrent", adding()?.file?.name)
            press(RemoteAction.Back)
            assertNull(model.draft)
        }

    @Test
    fun whatWasWrongWithItIsSaidInTheNextRunToo(): Unit =
        phone(paired = DESK, draft = "https://example.org") { assertEquals(true, adding()?.isJudged) }

    @Test
    fun aFileThatIsChosenBeforeThePairingIsReadOpensThePage(): Unit =
        phone(inSight = false) {
            model.choose(TorrentFile("a.torrent", ByteArray(1)))
            typed("192.168.0.20", "K7Q2-M4XD")
            backend.answers(PairingAnswer.Paired(DESK))
            assertEquals("a.torrent", adding()?.file?.name)
        }

    // ---- a link or a file opened elsewhere on the phone (B-238)

    @Test
    fun aLinkOpenedElsewhereIsOnThePageAndNotSent(): Unit =
        listed(torrent("a")) {
            press(RemoteAction.Open("a"))
            press(RemoteAction.OpenActions("a"))
            model.open(MAGNET)
            assertEquals(MAGNET, "${adding()?.link?.text}")
            assertNull(shows<RemoteState.Client>().over)
            assertEquals(emptyList(), sent)
            press(RemoteAction.Back)
            assertNotNull(shows<RemoteState.Client>().details, "it was over the torrent's page")
        }

    @Test
    fun theSecondOneTakesThePlaceOfTheFirst(): Unit =
        listed(torrent("a")) {
            model.open(MAGNET)
            press(RemoteAction.Send)
            says(Connection.Answered(Reply.Refused("addMagnet", "this set already has it")))
            model.open("https://example.org")
            assertEquals("https://example.org", "${adding()?.link?.text}")
            assertEquals(true, adding()?.isJudged)
            assertNull(answer())
            model.choose(TorrentFile("a.torrent", ByteArray(1)))
            assertEquals("a.torrent", adding()?.file?.name)
            model.open(MAGNET)
            assertNull(adding()?.file)

            press(RemoteAction.Back)
            press(RemoteAction.OpenActions("a"))
            model.choose(TorrentFile("b.torrent", ByteArray(1)))
            assertNull(shows<RemoteState.Client>().over)
        }

    @Test
    fun aLinkWaitsForThePairing(): Unit =
        phone(inSight = false) {
            model.open(MAGNET)
            typed("192.168.0.20", "K7Q2-M4XD")
            backend.answers(PairingAnswer.Paired(DESK))
            assertEquals(MAGNET, "${adding()?.link?.text}")
            assertEquals(emptyList(), sent)
        }

    /** The page of the computer itself, with 5 MiB/s down, no limit up and 3 at once. */
    private fun aboutIt(body: suspend Phone.() -> Unit): Unit =
        listed {
            says(connected("desk", limits(5 * MIB.toInt(), 0, 3)))
            press(RemoteAction.OpenClient)
            body()
        }

    @Test
    fun aLimitBeginsWithWhatItIsInWhatItIsTypedIn(): Unit =
        aboutIt {
            val begins =
                Limit.entries.map {
                    press(RemoteAction.Edit(it))
                    "${editing()?.field?.text}".also { press(RemoteAction.Back) }
                }
            assertEquals(listOf("5120", "", "3"), begins)
            assertTrue(shows<RemoteState.Client>().isAboutIt, "each went back to the page")
            press(RemoteAction.Back)
            assertFalse(shows<RemoteState.Client>().isAboutIt)
        }

    @Test
    fun beforeTheComputerSaidAnythingThereIsNothingToEdit(): Unit =
        phone(paired = DESK) {
            press(RemoteAction.OpenClient)
            press(RemoteAction.Edit(Limit.DOWNLOAD))
            assertNull(editing())
        }

    @Test
    fun onlyTheLimitThatWasTypedIsSentAndTheSheetStaysUntilItIsSo(): Unit =
        aboutIt {
            val sets =
                listOf(
                    Triple(Limit.DOWNLOAD, 1L, limits(1, 0, 3)),
                    Triple(Limit.UPLOAD, 2L, limits(1, 2, 3)),
                    Triple(Limit.ACTIVE, 0L, limits(1, 2, 0)),
                )
            var before = limits(5 * MIB.toInt(), 0, 3)
            for ((limit, value, after) in sets) {
                press(RemoteAction.Edit(limit))
                val field = editing()?.field
                press(RemoteAction.SetLimit(value))
                press(RemoteAction.SetLimit(value + 1))
                assertEquals(1, waiting().size)
                says(connected("desk", before))
                assertSame(field, editing()?.field, "still open, with what was typed")
                says(connected("desk", after))
                assertNull(editing())
                before = after
            }
            assertEquals(listOf("setLimits 1 null null", "setLimits null 2 null", "setLimits null null 0"), sent)
            assertTrue(shows<RemoteState.Client>().isAboutIt)
        }

    @Test
    fun whatIsRefusedStaysTypedAndItsSentenceGoesWithTheSheet(): Unit =
        aboutIt {
            press(RemoteAction.Edit(Limit.DOWNLOAD))
            val sheet = assertNotNull(editing())
            sheet.field.setTextAndPlaceCursorAtEnd("7")
            press(RemoteAction.SetLimit(7168))
            says(Connection.Answered(Reply.Refused("setLimits", "no")))
            assertEquals("7", "${editing()?.field?.text}")
            assertSame(editing()?.sent, assertNotNull(answer()).to)

            press(RemoteAction.SetLimit(7168))
            assertNull(answer(), "asked again")
            says(Connection.Answered(Reply.Refused("setLimits", "no")))
            press(RemoteAction.Back)
            assertNull(editing())
            assertNull(answer(), "left")
        }

    @Test
    fun whatIsSaidOfSomethingElseOutlivesTheSheet(): Unit =
        aboutIt {
            says(Connection.Answered(Reply.Refused("removeWithData", "a file could not be deleted")))
            press(RemoteAction.Edit(Limit.DOWNLOAD))
            press(RemoteAction.Back)
            assertEquals("a file could not be deleted", answer()?.why)
        }

    @Test
    fun aLimitThatWasSetAfterAllClosesItsSheetAndNoOther(): Unit =
        aboutIt {
            press(RemoteAction.Edit(Limit.UPLOAD))
            press(RemoteAction.SetLimit(9))
            advanceTimeBy(5.seconds)
            runCurrent()
            assertEquals("The computer did not answer.", answer()?.why)
            says(connected("desk", limits(1, 9, 3)))
            assertNull(editing())
            assertNull(answer())

            press(RemoteAction.Edit(Limit.UPLOAD))
            press(RemoteAction.SetLimit(8))
            press(RemoteAction.Back)
            press(RemoteAction.Edit(Limit.UPLOAD))
            says(connected("desk", limits(1, 8, 3)))
            assertNotNull(editing(), "opened again, and nothing was sent from it")
        }

    @Test
    fun aRefusedLimitIsStillSaidWhenSomebodyElseSetsIt(): Unit =
        aboutIt {
            press(RemoteAction.Edit(Limit.UPLOAD))
            press(RemoteAction.SetLimit(9))
            says(Connection.Answered(Reply.Refused("setLimits", "no")))
            says(connected("desk", limits(1, 9, 3)))
            assertEquals("no", answer()?.why)
            assertNotNull(editing())
        }

    /** What waits for a torrent is nothing to the limits. */
    @Test
    fun aLimitWaitsForNothingButAnotherLimit(): Unit =
        listed(torrent("a")) {
            press(RemoteAction.Ask(Request.Pause("a")))
            press(RemoteAction.OpenClient)
            press(RemoteAction.Edit(Limit.UPLOAD))
            press(RemoteAction.SetLimit(9))
            assertEquals(listOf("pause a", "setLimits null 9 null"), sent)
        }

    /** The connection is still there; what is known of the computer is not of now. */
    @Test
    fun fiveSecondsWithoutASnapshotNothingIsSet(): Unit =
        aboutIt {
            press(RemoteAction.Edit(Limit.DOWNLOAD))
            advanceTimeBy(6.seconds)
            runCurrent()
            press(RemoteAction.SetLimit(1))
            assertEquals(emptyList(), sent)
        }

    @Test
    fun withNobodyToTellNothingIsSet(): Unit =
        aboutIt {
            press(RemoteAction.SetLimit(1))
            press(RemoteAction.Edit(Limit.DOWNLOAD))
            says(Connection.Unanswered)
            advanceTimeBy(6.seconds)
            runCurrent()
            press(RemoteAction.SetLimit(1))
            assertEquals(emptyList(), sent)
            assertNotNull(editing(), "it stays with what was typed")
        }

    @Test
    fun forgettingAsksFirst(): Unit =
        phone(paired = DESK) {
            press(RemoteAction.Forget)
            assertEquals(Over.Forgetting, shows<RemoteState.Client>().over, "asks")
            says(connected("desk", null))
            assertEquals(Over.Forgetting, shows<RemoteState.Client>().over, "asks still, after the computer spoke")
            press(RemoteAction.Back)
            assertNull(shows<RemoteState.Client>().over, "asks after it was kept")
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
        private val picker: () -> Int,
        private val scope: TestScope,
    ) {
        val settingsOpened: Int get() = settings()
        val pickerOpened: Int get() = picker()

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

        /** What went out to the computer, and whether what is sent does. */
        val sent = mutableListOf<String>()
        var goesOut = true

        fun connected(
            name: String,
            snapshot: Snapshot?,
        ) = Connection.Connected(name, snapshot) { request ->
            sent += request.inWords()
            goesOut
        }

        fun snapshot(vararg torrents: TorrentState) = says(connected("desk", Snapshot(torrents.toList())))

        fun list(): TorrentList = assertNotNull(shows<RemoteState.Client>().list)

        fun waiting(): List<String> = shows<RemoteState.Client>().waiting.map { it.inWords() }

        fun adding(): Adding? = shows<RemoteState.Client>().adding

        fun editing(): Over.Editing? = shows<RemoteState.Client>().over as? Over.Editing

        fun answer(): Answer? = shows<RemoteState.Client>().answer

        /** What the page says of what it sent. */
        fun saidOfWhatWasSent(): String? = answer()?.takeIf { it.to != null && it.to === adding()?.sent }?.why

        /** As the field does it: the text first, and then that it is another one. */
        fun type(link: String) {
            assertNotNull(adding()).link.setTextAndPlaceCursorAtEnd(link)
            press(RemoteAction.LinkTyped)
        }

        fun page(): String? =
            shows<RemoteState.Client>().details?.let { "${it.infoHash} ${it.tab}${if (it.isGone) " gone" else ""}" }

        fun over(): String? =
            when (val over = shows<RemoteState.Client>().over) {
                null -> null
                is Over.Actions -> "actions ${over.infoHash}"
                is Over.Removing -> "removing ${over.infoHash}${if (over.withData) " with data" else ""}"
                is Over.Editing -> "editing ${over.limit}"
                Over.Forgetting -> "forgetting"
            }

        private fun Request.inWords(): String {
            val torrent =
                when (this) {
                    is Request.Pause -> infoHash
                    is Request.Resume -> infoHash
                    is Request.Remove -> infoHash
                    is Request.RemoveWithData -> infoHash
                    is Request.AddMagnet -> link
                    is Request.SetLimits -> "$downloadBytesPerSecond $uploadBytesPerSecond $maxActiveDownloads"
                    is Request.AddTorrent -> Base64.decode(base64).decodeToString()
                    else -> ""
                }
            return "$wireName $torrent".trim()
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
        draft: String? = null,
        served: ServedFrom? = null,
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
            var picked = 0
            val model =
                RemoteModel(
                    backend,
                    store,
                    scanner,
                    network,
                    { picked++ },
                    "a phone",
                    backgroundScope,
                    draft = draft,
                    served = served,
                )
            // Said by the activity once it is, so a model nobody told anything is out of sight.
            if (inSight) model.setInSight(true)
            runCurrent()
            Phone(model, backend, store, { opened }, { picked }, this).body()
        }

    /** A phone that is connected and has a list of [torrents] in front of it. */
    private fun listed(
        vararg torrents: TorrentState,
        body: suspend Phone.() -> Unit,
    ): Unit =
        phone(paired = DESK) {
            snapshot(*torrents)
            body()
        }

    private fun torrent(
        name: String,
        paused: Boolean = false,
        down: Long = 0,
    ) = TorrentState(name, name, totalLength = 1, pieceCount = 1, paused = paused, downBytesPerSecond = down)

    private fun limits(
        down: Int,
        up: Int,
        active: Int,
    ) = Snapshot(
        downloadLimitBytesPerSecond = down.toLong(),
        uploadLimitBytesPerSecond = up.toLong(),
        maxActiveDownloads = active,
    )

    private companion object {
        const val MAGNET = "magnet:?xt=urn:btih:e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08"
        const val LINK = "kachok://pair?host=192.168.0.20&host=10.0.0.7&port=6890&code=K7Q2M4XD"

        fun page(afterIt: String) = ServedFrom.of("http://192.168.0.20:6890/$afterIt", "192.168.0.20", 6890)

        val DESK = Pairing(listOf("192.168.0.20"), 6890, "phone-1", "secret", "desk")
    }
}
