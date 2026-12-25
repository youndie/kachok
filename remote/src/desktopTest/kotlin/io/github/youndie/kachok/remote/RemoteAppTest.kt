package io.github.youndie.kachok.remote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.RemoteState.Tab
import io.github.youndie.kachok.remote.adding.Adding
import io.github.youndie.kachok.remote.adding.TorrentFile
import io.github.youndie.kachok.remote.client.Limit
import io.github.youndie.kachok.remote.details.fastestFirst
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.Row
import io.github.youndie.kachok.remote.list.RowState
import io.github.youndie.kachok.remote.list.TorrentList
import io.github.youndie.kachok.remote.list.list
import io.github.youndie.kachok.remote.theme.LineInput
import io.github.youndie.kachok.remote.theme.LocalLineInput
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
    private var theirs: LineInput? by mutableStateOf(null)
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
                    listOf("desk: its limits, and forgetting it: [OpenClient]", "Add a torrent: [Add]"),
                    listOf("Pair again: [PairAgain]", "desk: its limits, and forgetting it: [OpenClient]"),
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
                        "Download limit: [Edit DOWNLOAD]",
                        "Upload limit: [Edit UPLOAD]",
                        "Active downloads: [Edit ACTIVE]",
                        "Forget this client: [Forget]",
                    ),
                    listOf("Set: [SetLimit 7168]", "No limit: [SetLimit 0]"),
                    listOf("Set: [SetLimit 7]"),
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
                pressed.map { it.ofATorrent() },
            )
        }

    /** Nobody holds a mouse's button down on a row to see what comes. */
    @Test
    fun theRightButtonOpensWhatCanBeDoneAndNothingElse(): Unit =
        app {
            show(client(list = LISTED))
            onNodeWithText("one.iso").performMouseInput { rightClick() }
            waitForIdle()
            // Held as long as a long press and moved, it is still one press.
            onNodeWithText("ab12…cd34").performMouseInput {
                moveTo(center)
                press(MouseButton.Secondary)
                advanceEventTime(2_000)
                moveBy(Offset(4f, 0f))
                release(MouseButton.Secondary)
            }
            waitForIdle()
            onNodeWithText("one.iso").performMouseInput { click() }
            waitForIdle()
            assertEquals(listOf("OpenActions one", "OpenActions $MAGNET", "Open one"), pressed.map { it.ofATorrent() })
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
                    client(isAboutIt = true, list = LIMITED, takesCommands = false) to "Download limit",
                    limited("7", takesCommands = false) to "Set",
                    limited("7", takesCommands = false) to "No limit",
                    limited("") to "Set",
                    limited("7", waiting = listOf(Request.SetLimits(0))) to "Sending",
                    limited("7", waiting = listOf(Request.SetLimits(0))) to "No limit",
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

    /** Zero in words, a rate in the unit that suits it, a count as it is. */
    @Test
    fun aLimitIsReadInWhatSuitsIt(): Unit =
        app {
            show(client(isAboutIt = true, list = LIMITED))
            for (words in listOf("5.00 KiB/s", "No limit", "3")) onNodeWithText(words).assertIsDisplayed()
            show(client(isAboutIt = true, list = null, takesCommands = false))
            onAllNodesWithText("limit", substring = true).assertCountEquals(0)
            onAllNodesWithContentDescription("Connecting").assertCountEquals(1)
            for (page in listOf(
                client(isAboutIt = true, list = null, takesCommands = false, isLost = true),
                client(isAboutIt = true, list = null, takesCommands = false, standing = Standing.NOT_PERMITTED),
            )) {
                show(page)
                onAllNodesWithContentDescription("Connecting").assertCountEquals(0)
            }
            button("Forget this client").assertIsEnabled()
        }

    @Test
    fun whatIsTypedIsSaidInTheOtherUnitToo(): Unit =
        app {
            val said =
                listOf(
                    limited("5120") to "5120 KiB/s = 5.00 MiB/s",
                    // The same unit again would be the same words again (B-245).
                    limited("1023") to null,
                    limited("1024") to "1024 KiB/s = 1.00 MiB/s",
                    limited("0") to "No limit",
                    limited("") to null,
                    limited("5120", Limit.ACTIVE) to null,
                )
            for ((page, words) in said) {
                show(page)
                onAllNodesWithText("=", substring = true).assertCountEquals(if (words?.contains("=") == true) 1 else 0)
                // Its own button says so too.
                if (words != null) onAllNodesWithText(words).assertCountEquals(if (words == "No limit") 2 else 1)
            }
        }

    /** Whatever is pasted, a count has to go into an `Int`. */
    @Test
    fun aLimitIsDigitsAndNotTooManyOfThem(): Unit =
        app {
            show(limited("", Limit.ACTIVE))
            for (typed in listOf("-1", "1.5", "1234567890", "٣")) {
                field("Active downloads").performTextInput(typed)
                button("Set").assertIsNotEnabled()
            }
            field("Active downloads").performTextInput("109200300")
            pressed.clear()
            field("Active downloads").performImeAction()
            assertEquals(listOf("SetLimit 109200300"), pressed.map { it.inWords() })
        }

    @Test
    fun theKeyboardSetsNothingThatTheButtonWouldNot(): Unit =
        app {
            for (page in listOf(limited(""), limited("7", takesCommands = false))) {
                show(page)
                field("Download limit, KiB/s").performImeAction()
            }
            assertEquals(emptyList(), pressed)
        }

    /** It answered and did not let the phone in: that is said before there is a list, and without five seconds of silence. */
    @Test
    fun whatTheComputerSaidInTheDoorIsSaidAtOnce(): Unit =
        app {
            for (isAboutIt in listOf(false, true)) {
                show(client(isAboutIt = isAboutIt, list = null, takesCommands = false, said = "not ready yet"))
                onNodeWithText("not ready yet").assertIsDisplayed()
            }
        }

    /** In the sheet what is about it, and on the page what is not. */
    @Test
    fun aRefusedLimitIsSaidInItsSheet(): Unit =
        app {
            show(limited("7", answer = Answer("not now", SET)))
            onNodeWithText("not now").assertIsDisplayed()
            show(limited("7", answer = Answer("a file is left", Request.SetLimits(downloadBytesPerSecond = 7))))
            onAllNodesWithText("a file is left").assertCountEquals(0)
            show(client(isAboutIt = true, list = LIMITED, answer = Answer("a file is left")))
            onNodeWithText("a file is left").assertIsDisplayed()
        }

    /** Four digits have the other unit under them, three have nothing, and the button is not moved by that. */
    @Test
    fun theSheetDoesNotJumpWhileANumberIsTyped(): Unit =
        app {
            fun top(typed: String): Dp {
                show(limited(typed))
                return button("Set").getUnclippedBoundsInRoot().top
            }
            assertEquals(top("1024"), top("102"))
        }

    /** Words, and a bar beside them: whoever listens to the row hears them once (B-245). */
    @Test
    fun aMagnetBeingFetchedIsSaidOnce(): Unit =
        app {
            show(
                client(
                    list =
                        TorrentList(
                            listOf(Row("one", "one.iso", true, RowState.METADATA, null, null, null, null, false)),
                            null,
                        ),
                ),
            )
            val row = onNode(hasClickAction() and hasText("one.iso")).fetchSemanticsNode().config
            val heard =
                row[SemanticsProperties.Text].map { it.text } +
                    row.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
            assertEquals(listOf("one.iso", "Getting the metadata"), heard)
            assertEquals(ProgressBarRangeInfo.Indeterminate, row[SemanticsProperties.ProgressBarRangeInfo])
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
                val row = Row("one", "one.iso", true, state, 42, null, null, null, true)
                show(client(list = TorrentList(listOf(row), null)))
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
            val checking =
                TorrentState("one", "one.iso", 10, 100, paused = true, verifiedPieces = 31, verifyingOf = 100)
            show(page("one", list = Snapshot(listOf(checking)).list(isCurrent = true)))
            onNodeWithText("31 of 100 pieces").assertIsDisplayed()
            onNodeWithText("Resume").assertIsNotEnabled()
            show(page("one"))
            onNodeWithText("0 B of 10 B").assertIsDisplayed()
        }

    /** The check at start-up holds no transfers yet: a pause pressed then waits for its end (B-267). */
    @Test
    fun aTorrentCheckedAtStartUpCanBePausedAndARecheckedOneCannot(): Unit =
        app {
            fun checking(
                paused: Boolean = false,
                queued: Boolean = false,
            ): TorrentList {
                val torrent =
                    TorrentState(
                        "one",
                        "one.iso",
                        10,
                        100,
                        paused = paused,
                        queued = queued,
                        verifiedPieces = 31,
                        verifyingOf = 100,
                    )
                return Snapshot(listOf(torrent)).list(isCurrent = true)
            }
            show(page("one", list = checking()))
            onNodeWithText("Pause").assertIsEnabled()
            show(client(Over.Actions("one"), list = checking()))
            onNodeWithText("Pause").assertIsEnabled()

            for (held in listOf(checking(paused = true), checking(queued = true))) {
                show(client(Over.Actions("one"), list = held))
                onAllNodesWithText("Pause").assertCountEquals(0)
                onAllNodesWithText("Resume").assertCountEquals(0)
            }
            show(page("one", list = checking(queued = true)))
            onNodeWithText("Pause").assertIsNotEnabled()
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

    /** As in a browser, whose own field is in the place of Compose's: the page hears the same of it. */
    @Test
    fun aFieldThatSomebodyElseEditsSaysTheSame(): Unit =
        app {
            val adding = Adding()
            var given: LineInput.Line? = null
            theirs =
                LineInput { line, modifier ->
                    given = line
                    Box(modifier.testTag("theirs"))
                }
            show(client(adding = adding))
            pressed.clear()
            val line = given!!
            assertEquals("Magnet link", line.name)
            // All that is inside the frame of 52.
            onNodeWithTag("theirs").assertHeightIsEqualTo(50.dp)

            line.onFocus(true)
            waitForIdle()
            line.state.setTextAndPlaceCursorAtEnd("magnet")
            waitForIdle()
            assertEquals("magnet", "${adding.link.text}")
            assertEquals(listOf<RemoteAction>(RemoteAction.LinkTyped), pressed.toList())
            line.onFocus(false)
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
            setContent {
                CompositionLocalProvider(LocalLineInput provides theirs) { RemoteApp(state) { pressed += it } }
            }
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

    private fun RemoteAction.ofATorrent(): String =
        "${inWords()} ${(this as? RemoteAction.Open)?.infoHash ?: (this as RemoteAction.OpenActions).infoHash}"

    private fun RemoteAction.inWords(): String =
        listOfNotNull(
            this::class.simpleName,
            (this as? RemoteAction.Ask)?.request?.let { it::class.simpleName },
            (this as? RemoteAction.AskToRemove)?.let { "withData".takeIf { withData } },
            (this as? RemoteAction.Show)?.tab,
            (this as? RemoteAction.Edit)?.limit,
            (this as? RemoteAction.SetLimit)?.value,
        ).joinToString(" ")

    /** Nothing came of a magnet. Of a torrent that is not open something did (B-242). */
    @Test
    fun aRemovalSaysWhatBecomesOfTheFiles() {
        val rows =
            Snapshot(
                listOf(TorrentState("three", "three.iso", totalLength = 10, pieceCount = 1)),
                fetching =
                    listOf(
                        FetchState("one", "arch", failure = "no peer answered"),
                        FetchState("two", "game", failure = "D: is not there", isRemembered = true),
                    ),
            ).list(isCurrent = true)
        val stay = "Its files stay on desk."
        val says = listOf("one" to "Nothing of it has been downloaded yet.", "two" to stay, "three" to stay)
        for ((hash, sentence) in says) {
            runComposeUiTest {
                setContent { RemoteApp(client(Over.Removing(hash, withData = false), list = rows)) {} }
                onNodeWithText(sentence).assertExists()
            }
        }
    }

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
            isAboutIt: Boolean = false,
            adding: Adding? = null,
            list: TorrentList? = LISTED,
            takesCommands: Boolean = true,
            isOutOfDate: Boolean = false,
            waiting: List<Request> = emptyList(),
            answer: Answer? = null,
            said: String? = null,
        ) = RemoteState.Client(
            "desk",
            "192.168.0.20:6890",
            standing,
            said,
            isLost,
            details,
            isAboutIt,
            adding,
            over,
            list,
            takesCommands,
            isOutOfDate,
            waiting,
            answer,
        )

        val LIMITED: TorrentList =
            Snapshot(downloadLimitBytesPerSecond = 5120, maxActiveDownloads = 3).list(isCurrent = true)

        fun editing(
            limit: Limit,
            typed: String,
        ) = Over.Editing(limit, TextFieldState(typed), SET)

        val SET = Request.SetLimits(downloadBytesPerSecond = 7)

        fun limited(
            typed: String,
            limit: Limit = Limit.DOWNLOAD,
            takesCommands: Boolean = true,
            waiting: List<Request> = emptyList(),
            answer: Answer? = null,
        ) = client(
            editing(limit, typed),
            isAboutIt = true,
            list = LIMITED,
            takesCommands = takesCommands,
            waiting = waiting,
            answer = answer,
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
                client(list = LISTED) to listOf("desk: its limits, and forgetting it", "Add a torrent"),
                client(standing = Standing.UNANSWERED, isLost = true) to
                    listOf("Pair again", "desk: its limits, and forgetting it"),
                client(standing = Standing.NOT_PERMITTED) to listOf("Open settings"),
                client(answer = Answer("no torrent here")) to listOf("Dismiss"),
                client(Over.Actions("one")) to listOf("Pause", "Remove", "Remove with data"),
                client(Over.Actions("two")) to listOf("Resume"),
                client(Over.Actions(MAGNET)) to listOf("Remove"),
                client(Over.Removing("one", withData = true)) to listOf("Remove and delete", "Cancel"),
                client(Over.Removing("one", withData = false)) to listOf("Remove"),
                client(Over.Forgetting, isAboutIt = true) to listOf("Forget", "Keep it"),
                client(isAboutIt = true, list = LIMITED) to
                    listOf("Back", "Download limit", "Upload limit", "Active downloads", "Forget this client"),
                limited("7") to listOf("Set", "No limit"),
                limited("7", Limit.ACTIVE) to listOf("Set"),
                page("one") to listOf("Back", "Pause", "Files", "Peers", "Trackers"),
                page("two") to listOf("Resume"),
                page("one", isGone = true) to listOf("Back to the list"),
                client(adding = Adding()) to listOf("Choose a .torrent file"),
                client(adding = adding(LINK)) to listOf("Back", "Add"),
                client(adding = Adding(file = FILE)) to listOf("Take the file back", "Add"),
            )
    }
}
