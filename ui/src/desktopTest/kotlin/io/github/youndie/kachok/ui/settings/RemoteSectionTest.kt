package io.github.youndie.kachok.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.youndie.kachok.ui.main.MainWindow
import io.github.youndie.kachok.ui.main.MainWindowState
import io.github.youndie.kachok.ui.main.designStatus
import io.github.youndie.kachok.ui.session.Preferences
import io.github.youndie.kachok.ui.session.remoteSectionOf
import io.github.youndie.kachok.ui.session.settingsOf
import io.github.youndie.kachok.ui.theme.KachokKit
import io.github.youndie.kachok.ui.theme.KachokTheme
import io.github.youndie.kachok.ui.theme.material.MaterialKit
import io.github.youndie.kachok.ui.theme.oldge.OldgeKit
import io.github.youndie.oldge.theme.OldgeSkin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Each press of the section, and the code as a phone's camera has it
 * ([B-202](../../../../../../../../../../docs/backlog/B-202-the-window-s-section-remote-control.md)).
 */
@OptIn(ExperimentalTestApi::class)
class RemoteSectionTest {
    private val preferences = Preferences(directory = "~/Downloads", remoteControl = true)
    private val said = mutableListOf<String>()

    private fun note(change: SettingChange) {
        said +=
            when (val action = (change as? SettingChange.Remote)?.action) {
                null -> "a setting"
                is RemoteAction.CodeSeen -> if (action.isSeen) "seen" else "not seen"
                RemoteAction.NewCode -> "new code"
                RemoteAction.PairAnother -> "pair another"
                is RemoteAction.AskToRevoke -> "ask about ${action.id}"
                RemoteAction.KeepDevice -> "keep"
                is RemoteAction.Revoke -> "revoke ${action.id}"
                is RemoteAction.CopyLink -> "copy ${action.link}"
                is RemoteAction.OpenLink -> "open ${action.link}"
            }
    }

    private fun ComposeUiTest.window(remote: () -> RemoteSettings?) =
        setContent {
            KachokTheme {
                MainWindow(
                    MainWindowState(
                        torrents = emptyList(),
                        status = designStatus,
                        settings = remote()?.let { settingsOf(preferences, remote = it) },
                    ),
                    onSetting = ::note,
                )
            }
        }

    private fun sectionAlone(remote: RemoteSettings) =
        SettingsState(listOf(remoteSectionOf(preferences, remote)), "footnote", footnotePlanned = false)

    @Test
    fun theCodeIsSeenWhileItsRowIsOnTheScreen() =
        runComposeUiTest {
            var remote by mutableStateOf<RemoteSettings?>(RemoteSample.devices)
            window { remote }
            waitForIdle()
            assertEquals(emptyList(), said)

            remote = RemoteSample.pairing
            waitForIdle()
            onNodeWithContentDescription("Show a new code").performScrollTo()
            waitForIdle()
            assertEquals(listOf("seen"), said)
            // Another picture of the same row is not the row coming back.
            remote = RemoteSample.pairingAnother
            waitForIdle()
            assertEquals(listOf("seen"), said)

            onNodeWithText("Start torrents when added").performScrollTo()
            waitForIdle()
            assertEquals(listOf("seen", "not seen"), said)
            onNodeWithText("Join the DHT (BEP 5)").performScrollTo()
            waitForIdle()
            assertEquals(listOf("seen", "not seen"), said)
            onNodeWithContentDescription("Show a new code").performScrollTo()
            waitForIdle()
            assertEquals(listOf("seen", "not seen", "seen"), said)

            remote = null
            waitForIdle()
            assertEquals(listOf("seen", "not seen", "seen", "not seen"), said, "the settings were closed")
        }

    /**
     * The whole window at the size it was found in, the switch at its lower edge: one press, and all of
     * the code is there. Off and on again are two more presses at one place.
     */
    @Test
    fun whatTheSwitchBringsIsInSightAndTheSwitchStaysUnderThePointer() {
        for (brought in listOf(RemoteSample.pairing, RemoteSample.devices)) {
            runDesktopComposeUiTest(width = 1200, height = 860) {
                var remote by mutableStateOf(RemoteSettings())
                var isOn by mutableStateOf(false)
                setContent {
                    KachokTheme {
                        MainWindow(
                            MainWindowState(
                                torrents = emptyList(),
                                status = designStatus,
                                settings = settingsOf(preferences.copy(remoteControl = isOn), remote = remote),
                            ),
                            onSetting = { if (it is SettingChange.Toggled) isOn = it.on },
                        )
                    }
                }
                val switch = onNodeWithContentDescription("Allow phones to control this client")

                fun turn(on: Boolean) {
                    val pressedAt = switch.getBoundsInRoot()
                    switch.performClick()
                    waitForIdle()
                    assertEquals(on, isOn)
                    assertEquals(pressedAt.top, switch.getBoundsInRoot().top, "nothing moves before the port answers")
                    remote = if (on) brought else RemoteSettings()
                    waitForIdle()
                }

                switch.performScrollTo()
                val lowest = switch.getBoundsInRoot().top
                turn(on = true)
                val last = if (brought === RemoteSample.pairing) "Show a new code" else "Revoke iPhone 15"
                onNodeWithContentDescription(last).assertIsDisplayed()
                val rest = switch.getBoundsInRoot().top
                assertTrue(rest < lowest, "it was at the edge")
                turn(on = false)
                assertEquals(rest, switch.getBoundsInRoot().top, "off")
                turn(on = true)
                assertEquals(rest, switch.getBoundsInRoot().top, "and on")
            }
        }
    }

    /** The row is there before there is a code: it is what asks for one. */
    @Test
    fun aRowWithoutACodeYetIsSeenToo() =
        runComposeUiTest {
            setContent {
                KachokTheme {
                    val remote = RemoteSettings(RemoteBody.Pairing(listOf("10.0.0.7:6890"), null, emptyList()))
                    SettingsScreen(sectionAlone(remote), onChange = ::note)
                }
            }
            waitForIdle()
            assertEquals(listOf("seen"), said)
        }

    @Test
    fun aRowOfWhichLessThanHalfIsOnTheScreenIsNotSeen() =
        runComposeUiTest {
            var room by mutableStateOf(0.dp)
            setContent {
                KachokTheme {
                    // The address row is 55 dp and the code's 270.
                    Box(Modifier.height(room)) {
                        SettingsScreen(sectionAlone(RemoteSample.pairing), onChange = ::note)
                    }
                }
            }
            for ((height, expected) in listOf(260.dp to emptyList(), 700.dp to listOf("seen"))) {
                room = height
                waitForIdle()
                assertEquals(expected, said, "with $height")
            }
        }

    @Test
    fun everyPressLeavesTheWindow() =
        runComposeUiTest {
            var remote by mutableStateOf(RemoteSample.pairing)
            window { remote }
            onNodeWithContentDescription("Show a new code").performScrollTo().performClick()
            remote = RemoteSample.devices
            waitForIdle()
            said.clear()
            onNodeWithContentDescription("Pair another device").performScrollTo().performClick()
            onNodeWithContentDescription("Revoke Pixel 8").performScrollTo().performClick()
            onNodeWithContentDescription("Revoke iPhone 15").performScrollTo().performClick()
            assertEquals(listOf("pair another", "ask about 1", "ask about 2"), said)
        }

    /** Whoever lost a phone has turned the switch off, and gets no code, address or new phone for it. */
    @Test
    fun withTheSwitchOffAPhoneIsStillThrownOut() =
        runComposeUiTest {
            window { RemoteSample.offWithPhones }
            onNodeWithText("They cannot connect while this is off.").performScrollTo().assertIsDisplayed()
            onNodeWithContentDescription("Revoke iPhone 15").performScrollTo().performClick()
            assertEquals(listOf("ask about 2"), said)
            for (gone in listOf("Address", "Pair another device")) onNodeWithText(gone).assertDoesNotExist()
        }

    @Test
    fun theLinkForABrowserIsCopiedAndOpened() =
        runComposeUiTest {
            var remote by mutableStateOf(RemoteSample.pairing)
            window { remote }
            onNodeWithContentDescription("Copy the link").assertDoesNotExist()
            remote = RemoteSample.pairingBrowser
            waitForIdle()
            onNodeWithContentDescription("Copy the link").performScrollTo().performClick()
            onNodeWithContentDescription("Open the link in this computer's browser").performScrollTo().performClick()
            assertEquals(listOf("copy ${RemoteSample.PAGE}", "open ${RemoteSample.PAGE}"), said.takeLast(2))
        }

    /** The faces of the two kits differ in width by a third, and what is left of the row beside the code is one width. */
    @Test
    fun everyButtonOfTheCodeIsWholeInEveryKit() {
        for (kit in listOf<KachokKit>(MaterialKit.Default, OldgeKit.Default)) {
            runDesktopComposeUiTest(width = 744, height = 912) {
                setContent { Sheet(RemoteSample.pairingBrowser, kit) }
                for (name in listOf("Show a new code", "Copy the link", "Open it here")) {
                    val label = onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
                    assertEquals(label.getUnclippedBoundsInRoot(), label.getBoundsInRoot(), "$name in $kit is cut")
                    val laidOut = mutableListOf<TextLayoutResult>()
                    val layout = label.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
                    assertEquals(true, layout.action?.invoke(laidOut))
                    val missing = laidOut.single().multiParagraph.maxIntrinsicWidth - laidOut.single().size.width
                    assertTrue(missing < 1f, "$name in $kit has $missing px less than it needs")
                    assertEquals(1, laidOut.single().lineCount, "$name in $kit is folded")
                }
            }
        }
    }

    @Test
    fun aNewCodeIsAskedFor() =
        runComposeUiTest {
            window { RemoteSample.pairing }
            onNodeWithContentDescription("Show a new code").performScrollTo().performClick()
            assertEquals("new code", said.last())
        }

    @Test
    fun theQuestionNamesThePhoneAndHasTwoAnswersAndEscape() {
        val answers =
            mapOf<String, ComposeUiTest.() -> Unit>(
                "keep" to { onNodeWithContentDescription("Cancel").performClick() },
                "revoke 2" to { onNodeWithContentDescription("Revoke").performClick() },
            )
        for ((expected, answer) in answers) {
            said.clear()
            runComposeUiTest {
                window { RemoteSample.revoking }
                onNodeWithText("Revoke device").assertIsDisplayed()
                assertEquals(2, onAllNodesWithText("iPhone 15").fetchSemanticsNodes().size, "in the row and here")
                onNodeWithText("paired 2026-12-22, last connected 2026-12-22 21:40").assertIsDisplayed()
                answer()
                assertEquals(listOf(expected), said)
            }
        }
        said.clear()
        runComposeUiTest {
            window { RemoteSample.revoking }
            waitForIdle()
            onRoot().performKeyInput { pressKey(Key.A) }
            assertEquals(emptyList(), said)
            onRoot().performKeyInput { pressKey(Key.Escape) }
            assertEquals(listOf("keep"), said, "once, and not again when the key is let go")
        }
    }

    @Test
    fun aConnectedPhoneIsAskedAboutAsConnected() =
        runComposeUiTest {
            val devices = (RemoteSample.devices.body as RemoteBody.Devices).devices
            window { RemoteSettings(RemoteSample.devices.body, revoking = devices.first()) }
            onNodeWithText("paired 2026-12-20, connected now").assertIsDisplayed()
        }

    /** What tells two phones of one name apart is in that line, so it is not cut where the dialog ends. */
    @Test
    fun theQuestionShowsAllOfWhatTellsAPhoneApart() =
        runComposeUiTest {
            val alike = RemoteDeviceRow("1", "Pixel 8", "2026-12-23 21:50, a2c91da5", "2026-12-23 21:50")
            window { RemoteSettings(RemoteSample.devices.body, revoking = alike) }
            val line =
                onNodeWithText("paired ${alike.paired}, last connected ${alike.lastConnected}").fetchSemanticsNode()
            val laidOut = mutableListOf<TextLayoutResult>()
            assertEquals(true, line.config[SemanticsActions.GetTextLayoutResult].action?.invoke(laidOut))
            assertFalse(laidOut.single().hasVisualOverflow, "cut")
        }

    /**
     * By a decoder that shares nothing with what drew it, from the pixels of the whole window: it has
     * to find the code first, as a camera does. The Material kit is light on dark and so turns its
     * colours around for the code; Crystal is dark on light and does not.
     */
    @Test
    fun aCameraReadsTheCodeInEverySkin() {
        for (kit in listOf<KachokKit>(MaterialKit.Default, OldgeKit.Default, OldgeKit.of(OldgeSkin.Crystal))) {
            for ((sample, text) in listOf(
                RemoteSample.pairing to RemoteSample.LINK,
                RemoteSample.pairingBrowser to RemoteSample.PAGE,
                RemoteSample.pairingAnother to "${RemoteSample.LINK}&host=10.8.0.2&host=172.17.0.1",
            )) {
                runComposeUiTest {
                    setContent { Sheet(sample, kit) }
                    val picture = onRoot().captureToImage()
                    val pixels = IntArray(picture.width * picture.height)
                    picture.readPixels(pixels)
                    val seen = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(picture.width, picture.height, pixels)))
                    assertEquals(text, QRCodeReader().decode(seen).text, "$kit")
                }
            }
        }
    }
}
