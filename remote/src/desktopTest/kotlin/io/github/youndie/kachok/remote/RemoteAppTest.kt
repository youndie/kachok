package io.github.youndie.kachok.remote

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.RemoteState.Tab
import io.github.youndie.kachok.remote.adding.Adding
import io.github.youndie.kachok.remote.adding.TorrentFile
import io.github.youndie.kachok.remote.details.fastestFirst
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.Row
import io.github.youndie.kachok.remote.list.RowState
import io.github.youndie.kachok.remote.list.TorrentList
import io.github.youndie.kachok.remote.list.list
import io.github.youndie.kachok.wire.FetchState
import io.github.youndie.kachok.wire.FileState
import io.github.youndie.kachok.wire.PeerState
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.TorrentState
import io.github.youndie.kachok.wire.TrackerState
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a page has to press, and what each press asks for. */
@OptIn(ExperimentalTestApi::class)
class RemoteAppTest {
    private var state: RemoteState by mutableStateOf(RemoteState.Starting)
    private val pressed = mutableListOf<RemoteAction>()

    @Test
    fun everythingThatCanBePressedIsHighEnoughForAFinger(): Unit =
        app {
            for ((page, names) in PAGES) {
                state = page
                for (name in names) button(name).assertHeightIsAtLeast(48.dp)
            }
        }

    @Test
    fun everyButtonAsksForItsOwn(): Unit =
        app {
            val asked =
                PAGES.map { (page, names) ->
                    state = page
                    names.map { name ->
                        pressed.clear()
                        button(name).performClick()
                        waitForIdle()
                        "$name: ${pressed.map { it.inWords() }}"
                    }
                }
            assertEquals(
                listOf(
                    listOf("Scan the code: [Scan]", "Type it instead: [TypeInstead]"),
                    listOf("Keep the old pairing: [Back]"),
                    listOf("Back: [Back]", "Pair: [Pair]"),
                    listOf("Cancel: [Back]"),
                    listOf("Try again: [Back]"),
                    listOf("Try again: [Back]"),
                    listOf("Try again: [Back]", "Open the phone's settings: [OpenSettings]"),
                    listOf("desk: forgetting it: [Forget]", "Add a torrent: [Add]"),
                    listOf("Pair again: [PairAgain]", "desk: forgetting it: [Forget]"),
                    listOf("Open settings: [OpenSettings]"),
                    listOf("Dismiss: [Dismiss]"),
                    listOf("Pause: [Ask Pause]", "Remove: [AskToRemove]", "Remove with data: [AskToRemove withData]"),
                    listOf("Resume: [Ask Resume]"),
                    listOf("Remove: [AskToRemove]"),
                    listOf("Remove and delete: [Ask RemoveWithData]", "Cancel: [Back]"),
                    listOf("Remove: [Ask Remove]"),
                    listOf("Forget: [ConfirmForget]", "Keep it: [Back]"),
                    listOf(
                        "Back: [Back]",
                        "Pause: [Ask Pause]",
                        "Files: [Show FILES]",
                        "Peers: [Show PEERS]",
                        "Trackers: [Show TRACKERS]",
                    ),
                    listOf("Resume: [Ask Resume]"),
                    listOf("Back to the list: [Back]"),
                    listOf("Choose a .torrent file: [ChooseFile]"),
                    listOf("Back: [Back]", "Add: [Send]"),
                    listOf("Take the file back: [TakeFileBack]", "Add: [Send]"),
                ),
                asked,
            )
        }

    @Test
    fun whatWasTypedIsStillThereAfterARefusalAndTheCodeIsNotAfterAPairing(): Unit =
        app {
            state = RemoteState.Manual()
            field("Address").performTextInput("192.168.0.20")
            field("Code").performTextInput("k7q2m4xd")
            field("Code").performImeAction()
            val pair = pressed.single() as RemoteAction.Pair
            assertEquals("192.168.0.20" to "k7q2m4xd", pair.address to pair.code)

            for (page in listOf(RemoteState.Connecting("a"), RemoteState.Refused("no"), RemoteState.Manual())) {
                show(
                    page,
                )
            }
            field("Address").assertTextEquals("192.168.0.20")
            field("Code").assertTextEquals("k7q2m4xd")

            for (page in listOf(client(), RemoteState.Manual())) show(page)
            field("Address").assertTextEquals("192.168.0.20")
            field("Code").assertTextEquals("")
        }

    @Test
    fun theComputersSentenceIsShownAsItIs(): Unit =
        app {
            show(RemoteState.Refused("this code has expired; show a new one"))
            onNodeWithText("this code has expired; show a new one").assertIsDisplayed()
            show(RemoteState.Welcome("this device is no longer paired"))
            onNodeWithText("this device is no longer paired").assertIsDisplayed()
        }

    @Test
    fun aPhoneThatMayNotAskSaysThatInsteadOfWhatToLookAtOnTheComputer(): Unit =
        app {
            show(RemoteState.Unreachable("192.168.0.20:6890"))
            onNodeWithText("Firewall").assertIsDisplayed()
            onAllNodesWithText("This app may not use the local network", substring = true).assertCountEquals(0)
            show(RemoteState.Unreachable("192.168.0.20:6890", isPermitted = false))
            onAllNodesWithText("Firewall").assertCountEquals(0)
            onNodeWithText("This app may not use the local network", substring = true).assertIsDisplayed()
        }

    /** A tap opens a torrent's page and a long press its sheet; a magnet has no page. */
    @Test
    fun aRowOpensItsTorrentAndWhatCanBeDoneToIt(): Unit =
        app {
            show(client(list = LISTED))
            for (name in listOf("one.iso", "ab12…cd34")) {
                onNodeWithText(name).performClick()
                waitForIdle()
                onNodeWithText(name).performTouchInput { longClick() }
                waitForIdle()
            }
            assertEquals(
                listOf("Open one", "OpenActions one", "OpenActions $MAGNET", "OpenActions $MAGNET"),
                pressed.map {
                    "${it.inWords()} ${(it as? RemoteAction.Open)?.infoHash ?: (it as RemoteAction.OpenActions).infoHash}"
                },
            )
        }

    /** Nothing is asked for that cannot be sent, and nothing twice. */
    @Test
    fun whatCannotBeAskedForCannotBePressed(): Unit =
        app {
            val removing = Over.Removing("one", withData = true)
            val pages =
                listOf(
                    client(takesCommands = false) to "Add a torrent",
                    client(Over.Actions("one"), takesCommands = false) to "Pause",
                    client(Over.Actions("one"), takesCommands = false) to "Remove with data",
                    client(Over.Actions("one"), waiting = listOf(Request.Pause("one"))) to "Pause",
                    client(Over.Actions("one"), waiting = listOf(Request.Pause("one"))) to "Remove",
                    page("one", takesCommands = false) to "Pause",
                    client(adding = Adding()) to "Add",
                    client(adding = adding("https://example.org")) to "Add",
                    client(adding = Adding(file = TorrentFile("a", null))) to "Add",
                    client(adding = adding(LINK), takesCommands = false) to "Add",
                    client(adding = adding(LINK), waiting = listOf(Request.AddMagnet("another"))) to "Sending",
                    client(adding = adding(LINK), waiting = listOf(Request.AddTorrent(""))) to "Choose a .torrent file",
                    page("one", waiting = listOf(Request.Pause("one"))) to "Pause sent",
                    page("two", waiting = listOf(Request.Resume("two"))) to "Resume sent",
                    client(removing, takesCommands = false) to "Remove and delete",
                    client(removing, waiting = listOf(Request.Remove("one"))) to "Remove and delete",
                )
            for ((page, name) in pages) {
                show(page)
                button(name).assertIsNotEnabled()
            }
            show(client(Over.Actions("one"), waiting = listOf(Request.Pause("two"))))
            button("Pause").assertIsEnabled()
        }

    @Test
    fun theStateOfARowIsSaidInWords(): Unit =
        app {
            val said =
                mapOf(
                    RowState.METADATA to "Getting the metadata",
                    RowState.DOWNLOADING to "Downloading",
                    RowState.CHECKING to "Checking",
                    RowState.SEEDING to "Seeding",
                    RowState.QUEUED to "Waiting for its turn",
                    RowState.PAUSED to "Paused",
                    RowState.ERROR to "Error",
                )
            assertEquals(RowState.entries.toSet(), said.keys)
            for ((state, words) in said) {
                show(client(list = TorrentList(listOf(Row("one", "one.iso", true, state, 42, null, null, null)), null)))
                // A row that failed has its sentence there, and the word is its glyph's.
                val name = if (state == RowState.ERROR) hasContentDescription(words) else hasText(words)
                onNode(name, useUnmergedTree = true).assertExists()
            }
        }

    @Test
    fun aRequestOnItsWayIsSaidInThePlaceOfTheState(): Unit =
        app {
            val said =
                listOf(
                    Request.Pause("one") to "Pause sent",
                    Request.Resume("one") to "Resume sent",
                    Request.Remove("one") to "Removal sent",
                    Request.RemoveWithData("one") to "Removal sent",
                )
            show(client(list = LISTED))
            onNodeWithText("Downloading").assertIsDisplayed()
            for ((request, words) in said) {
                show(client(list = LISTED, waiting = listOf(request)))
                onNodeWithText(words).assertIsDisplayed()
                onAllNodesWithText("Downloading").assertCountEquals(0)
            }
        }

    /** The one place where all of a magnet's hash and all of its sentence are. */
    @Test
    fun aMagnetsSheetHasItsWholeHashAndSentence(): Unit =
        app {
            show(client(Over.Actions(MAGNET)))
            onNodeWithText(MAGNET).assertIsDisplayed()
            onNodeWithText("no peer answered").assertIsDisplayed()
            onAllNodesWithText("Pause").assertCountEquals(0)
            onAllNodesWithText("Remove with data").assertCountEquals(0)
        }

    @Test
    fun whatIsSaidOverTheListIsWhatIsSo(): Unit =
        app {
            val unanswered = client(standing = Standing.UNANSWERED, isOutOfDate = true)
            val pages =
                listOf(
                    client() to null,
                    client(isOutOfDate = true) to "Not connected",
                    client(list = null, isOutOfDate = true) to null,
                    unanswered to "Not connected",
                    client(standing = Standing.NOT_PERMITTED, isOutOfDate = true) to "This phone may not reach",
                    client(list = null, standing = Standing.NOT_PERMITTED) to "This phone may not reach",
                    client(isLost = true, isOutOfDate = true) to "has not answered for a while",
                )
            for ((page, words) in pages) {
                show(page)
                for (band in listOf("Not connected", "This phone may not reach", "has not answered for a while")) {
                    onAllNodesWithText(band, substring = true).assertCountEquals(if (band == words) 1 else 0)
                }
            }
        }

    /** Where trying again is of no use, nothing says that it is being tried. */
    @Test
    fun beforeThereIsAListABarSaysThatItIsOnItsWay(): Unit =
        app {
            val pages =
                listOf(
                    client(list = null) to 1,
                    client(list = null, standing = Standing.UNANSWERED) to 1,
                    client(list = null, standing = Standing.NOT_PERMITTED) to 0,
                    client(list = null, standing = Standing.UNANSWERED, isLost = true) to 0,
                    client(list = LISTED) to 0,
                )
            for ((page, bars) in pages) {
                show(page)
                onAllNodesWithContentDescription("Connecting").assertCountEquals(bars)
            }
        }

    /** Each tab is the snapshot's own list, and a file that is not wanted says so where its share would be. */
    @Test
    fun theTabsAreTheSnapshots(): Unit =
        app {
            val torrent =
                TorrentState(
                    "one",
                    "one.iso",
                    totalLength = 10,
                    pieceCount = 1,
                    files =
                        listOf(
                            FileState("a", length = 200, verifiedBytes = 199),
                            FileState("b", length = 2048, verifiedBytes = 2048, wanted = false),
                            FileState("empty", length = 0, verifiedBytes = 0),
                        ),
                    peers =
                        listOf(
                            PeerState("192.0.2.1:1", "Deluge 2.2", downBytesPerSecond = 2048),
                            PeerState("192.0.2.2:2", ""),
                        ),
                    trackers =
                        listOf(
                            TrackerState("udp://a", "Working"),
                            TrackerState("udp://b", "Failed", "Connection refused"),
                            TrackerState("udp://c", "NotTried"),
                            TrackerState("udp://d", "Asleep"),
                        ),
                )
            val said =
                mapOf(
                    Tab.FILES to listOf("a", "200 B", "99%", "b", "2.00 KiB", "Not wanted", "empty", "0 B", "100%"),
                    Tab.PEERS to
                        listOf(
                            "2 connected, the fastest first",
                            "192.0.2.1:1",
                            "Deluge 2.2",
                            "2.00 KiB/s",
                            "192.0.2.2:2",
                            "—",
                            "0 B/s",
                        ),
                    Tab.TRACKERS to
                        listOf(
                            "udp://a",
                            "Working",
                            "udp://b",
                            "Failed",
                            "Connection refused",
                            "udp://c",
                            "Not tried",
                            "udp://d",
                            "Asleep",
                        ),
                )
            for ((tab, words) in said) {
                show(page("one", tab, list = Snapshot(listOf(torrent)).list(isCurrent = true)))
                assertEquals(words, wordsIn(onNode(hasScrollToIndexAction())), "$tab")
            }
            // Of a computer that does not answer, nothing is known that is a rate.
            show(
                page("one", Tab.PEERS, list = Snapshot(listOf(torrent)).list(isCurrent = false), takesCommands = false),
            )
            onAllNodesWithText("B/s", substring = true).assertCountEquals(0)
            onNodeWithText("192.0.2.1:1").assertIsDisplayed()
        }

    @Test
    fun theFastestPeerIsFirstAndEqualOnesAreByAddress(): Unit =
        assertEquals(
            listOf("c", "a", "b", "d"),
            listOf("d" to 0L, "b" to 0L, "c" to 5L, "a" to 1L)
                .map { (address, rate) -> PeerState(address, "", downBytesPerSecond = rate) }
                .fastestFirst()
                .map { it.address },
        )

    @Test
    fun ofATorrentThatIsBeingCheckedItSaysThePieces(): Unit =
        app {
            val checking = TorrentState("one", "one.iso", 10, 100, verifiedPieces = 31, verifyingOf = 100)
            show(page("one", list = Snapshot(listOf(checking)).list(isCurrent = true)))
            onNodeWithText("31 of 100 pieces").assertIsDisplayed()
            show(page("one"))
            onNodeWithText("0 B of 10 B").assertIsDisplayed()
        }

    /** A torrent's own sentence is whole here, however long, and leaves something for what is under the tabs. */
    @Test
    fun aLongSentenceDoesNotTakeThePage(): Unit =
        app {
            val failed =
                TorrentState(
                    "one",
                    "one.iso",
                    10,
                    1,
                    sessionError = "the disk is full ".repeat(200),
                    files = listOf(FileState("a", 1, 1)),
                )
            show(page("one", list = Snapshot(listOf(failed)).list(isCurrent = true)))
            onNodeWithText("Files").assertIsDisplayed()
            onNodeWithText("a").assertIsDisplayed()
        }

    /** What is typed is said to the model as it is typed, and that it is done when the field is left. */
    @Test
    fun theFieldSaysWhenSomethingIsTypedAndWhenItIsLeft(): Unit =
        app {
            val adding = Adding()
            show(client(adding = adding))
            pressed.clear()
            field("Magnet link").performTextInput("magnet:?")
            waitForIdle()
            assertEquals("magnet:?", "${adding.link.text}")
            assertEquals(listOf<RemoteAction>(RemoteAction.LinkTyped), pressed.toList())
            field("Magnet link").performImeAction()
            waitForIdle()
            assertEquals(listOf(RemoteAction.LinkTyped, RemoteAction.LinkLeft), pressed.toList())
        }

    @Test
    fun whileItIsSentNothingOfItCanBeChanged(): Unit =
        app {
            show(client(adding = Adding(file = FILE), waiting = listOf(Request.AddTorrent(""))))
            onAllNodesWithContentDescription("Take the file back").assertCountEquals(0)
            onNode(hasSetTextAction()).assertDoesNotExist()
        }

    /** The computer's sentence only where it is of what was sent from here, and its own of the file before it. */
    @Test
    fun whatIsWrongIsSaidOverTheButton(): Unit =
        app {
            val sent = Request.AddMagnet(LINK)
            val page = adding(LINK).sent(sent)
            val tooLarge = TorrentFile("a", ByteArray(Request.AddTorrent.MAX_BYTES + 1))
            val pages =
                listOf(
                    client(adding = page, answer = Answer("this set has it", sent)) to "this set has it",
                    client(adding = page, answer = Answer("this set has it", Request.AddMagnet(LINK))) to null,
                    client(adding = adding(LINK), answer = Answer("one.bin was not deleted")) to null,
                    client(adding = page, answer = Answer("The computer did not answer.", sent, isNone = true)) to
                        "The computer did not answer.",
                    client(adding = Adding(file = tooLarge)) to "The file is too large.",
                    client(adding = Adding(file = TorrentFile("a", null))) to "The file cannot be read.",
                    client(adding = adding("magnet:?dn=a").left()) to
                        "The link does not say which torrent it is of. It has no urn:btih: in it.",
                    client(adding = adding("a").left()) to "This is not a magnet link. One begins with magnet:?",
                    client(adding = adding("a")) to null,
                )
            for ((shown, words) in pages) {
                show(shown)
                val said =
                    pages.mapNotNull { it.second }.toSet().filter {
                        onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty()
                    }
                assertEquals(listOfNotNull(words), said)
            }
        }

    @Test
    fun aLinkSaysItsHashAndAFileItsNameAndSize(): Unit =
        app {
            show(client(adding = adding("$LINK&dn=a")))
            onNodeWithText("e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08").assertIsDisplayed()
            show(client(adding = Adding(file = FILE)))
            onNodeWithText("a.torrent").assertIsDisplayed()
            onNodeWithText("2.00 KiB").assertIsDisplayed()
            onNodeWithText("A link pasted here takes the place of the file.").assertIsDisplayed()
        }

    /** Pressed beside a sheet, it closes; pressed on it, nothing happens. */
    @Test
    fun aPressBesideASheetClosesIt(): Unit =
        app {
            show(client(Over.Actions("one")))
            onNodeWithText("Downloading").performTouchInput { click() }
            waitForIdle()
            assertEquals(emptyList(), pressed.toList())
            onRoot().performTouchInput { click(Offset(20f, 20f)) }
            waitForIdle()
            assertEquals(listOf<RemoteAction>(RemoteAction.Back), pressed.toList())
        }

    private fun app(body: suspend ComposeUiTest.() -> Unit): Unit =
        runComposeUiTest {
            setContent { RemoteApp(state) { pressed += it } }
            body()
        }

    private fun ComposeUiTest.show(page: RemoteState) {
        state = page
        waitForIdle()
    }

    /** By what it says, or by what is said of its glyph. */
    private fun ComposeUiTest.button(name: String): SemanticsNodeInteraction =
        onNode(hasClickAction() and (hasText(name) or hasContentDescription(name)))

    private fun wordsIn(list: SemanticsNodeInteraction): List<String> =
        list
            .fetchSemanticsNode()
            .children
            .flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() } }
            .map { it.text }

    private fun ComposeUiTest.field(name: String): SemanticsNodeInteraction =
        onNode(hasSetTextAction() and hasContentDescription(name))

    private fun RemoteAction.inWords(): String =
        listOfNotNull(
            this::class.simpleName,
            (this as? RemoteAction.Ask)?.request?.let { it::class.simpleName },
            (this as? RemoteAction.AskToRemove)?.let { "withData".takeIf { withData } },
            (this as? RemoteAction.Show)?.tab,
        ).joinToString(" ")

    private companion object {
        const val LINK = "magnet:?xt=urn:btih:e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08"
        val FILE = TorrentFile("a.torrent", ByteArray(2048))

        fun adding(link: String) = Adding(TextFieldState(link))

        const val MAGNET = "ab1200000000000000000000000000000000cd34"

        val LISTED: TorrentList =
            Snapshot(
                listOf(
                    TorrentState("one", "one.iso", totalLength = 10, pieceCount = 1),
                    TorrentState("two", "two.iso", totalLength = 10, pieceCount = 1, paused = true),
                ),
                fetching = listOf(FetchState(MAGNET, failure = "no peer answered")),
            ).list(isCurrent = true)

        fun client(
            over: Over? = null,
            standing: Standing = Standing.CONNECTED,
            isLost: Boolean = false,
            details: RemoteState.Details? = null,
            adding: Adding? = null,
            list: TorrentList? = LISTED,
            takesCommands: Boolean = true,
            isOutOfDate: Boolean = false,
            waiting: List<Request> = emptyList(),
            answer: Answer? = null,
        ) = RemoteState.Client(
            "desk",
            "192.168.0.20:6890",
            standing,
            said = null,
            isLost,
            details,
            adding,
            over,
            list,
            takesCommands,
            isOutOfDate,
            waiting,
            answer,
        )

        fun page(
            infoHash: String,
            tab: Tab = Tab.FILES,
            isGone: Boolean = false,
            list: TorrentList? = LISTED,
            takesCommands: Boolean = true,
            waiting: List<Request> = emptyList(),
        ) = client(
            details = RemoteState.Details(infoHash, tab, isGone),
            list = list,
            takesCommands = takesCommands,
            isOutOfDate = !takesCommands,
            waiting = waiting,
        )

        val PAGES: List<Pair<RemoteState, List<String>>> =
            listOf(
                RemoteState.Welcome() to listOf("Scan the code", "Type it instead"),
                RemoteState.Welcome(goesBack = true) to listOf("Keep the old pairing"),
                RemoteState.Manual() to listOf("Back", "Pair"),
                RemoteState.Connecting("a") to listOf("Cancel"),
                RemoteState.Refused("no") to listOf("Try again"),
                RemoteState.Unreachable("a") to listOf("Try again"),
                RemoteState.Unreachable("a", isPermitted = false) to listOf("Try again", "Open the phone's settings"),
                client(list = LISTED) to listOf("desk: forgetting it", "Add a torrent"),
                client(standing = Standing.UNANSWERED, isLost = true) to listOf("Pair again", "desk: forgetting it"),
                client(standing = Standing.NOT_PERMITTED) to listOf("Open settings"),
                client(answer = Answer("no torrent here")) to listOf("Dismiss"),
                client(Over.Actions("one")) to listOf("Pause", "Remove", "Remove with data"),
                client(Over.Actions("two")) to listOf("Resume"),
                client(Over.Actions(MAGNET)) to listOf("Remove"),
                client(Over.Removing("one", withData = true)) to listOf("Remove and delete", "Cancel"),
                client(Over.Removing("one", withData = false)) to listOf("Remove"),
                client(Over.Forgetting) to listOf("Forget", "Keep it"),
                page("one") to listOf("Back", "Pause", "Files", "Peers", "Trackers"),
                page("two") to listOf("Resume"),
                page("one", isGone = true) to listOf("Back to the list"),
                client(adding = Adding()) to listOf("Choose a .torrent file"),
                client(adding = adding(LINK)) to listOf("Back", "Add"),
                client(adding = Adding(file = FILE)) to listOf("Take the file back", "Add"),
            )
    }
}
