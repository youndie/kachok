package io.github.youndie.kachok.remote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteState.Standing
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
                        "$name: ${pressed.map { it::class.simpleName }}"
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
                    listOf("Forget this client: [Forget]"),
                    listOf("Pair again: [PairAgain]", "Forget this client: [Forget]"),
                    listOf("Open the phone's settings: [OpenSettings]"),
                    listOf("Forget: [ConfirmForget]", "Keep it: [KeepClient]"),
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

            for (page in listOf(RemoteState.Client("desk"), RemoteState.Manual())) show(page)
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

    @Test
    fun theTorrentsAreCountedWhileTheComputerIsThere(): Unit =
        app {
            for ((count, words) in listOf(0 to "0 torrents", 1 to "1 torrent", 2 to "2 torrents")) {
                show(RemoteState.Client("desk", Standing.CONNECTED, count))
                onNodeWithText(words).assertIsDisplayed()
            }
            show(RemoteState.Client("desk", Standing.CONNECTING, 2))
            onAllNodesWithText("2 torrents").assertCountEquals(0)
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

    private fun ComposeUiTest.button(name: String): SemanticsNodeInteraction =
        if (name ==
            "Back"
        ) {
            onNodeWithContentDescription(name)
        } else {
            onNode(
                hasClickAction() and
                    androidx.compose.ui.test
                        .hasText(name),
            )
        }

    private fun ComposeUiTest.field(name: String): SemanticsNodeInteraction =
        onNode(hasSetTextAction() and hasContentDescription(name))

    private companion object {
        val PAGES: List<Pair<RemoteState, List<String>>> =
            listOf(
                RemoteState.Welcome() to listOf("Scan the code", "Type it instead"),
                RemoteState.Welcome(goesBack = true) to listOf("Keep the old pairing"),
                RemoteState.Manual() to listOf("Back", "Pair"),
                RemoteState.Connecting("a") to listOf("Cancel"),
                RemoteState.Refused("no") to listOf("Try again"),
                RemoteState.Unreachable("a") to listOf("Try again"),
                RemoteState.Unreachable("a", isPermitted = false) to listOf("Try again", "Open the phone's settings"),
                RemoteState.Client("desk") to listOf("Forget this client"),
                RemoteState.Client("desk", Standing.UNANSWERED, isLost = true) to
                    listOf("Pair again", "Forget this client"),
                RemoteState.Client("desk", Standing.NOT_PERMITTED) to listOf("Open the phone's settings"),
                RemoteState.Client("desk", isForgetting = true) to listOf("Forget", "Keep it"),
            )
    }
}
