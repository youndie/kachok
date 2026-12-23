package io.github.youndie.kachok.ui.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import io.github.youndie.kachok.ui.Client
import io.github.youndie.kachok.ui.settings.RemoteAction
import io.github.youndie.kachok.ui.settings.RemoteBody
import io.github.youndie.kachok.ui.theme.KachokTheme
import io.github.youndie.kachok.wire.Reply
import java.net.Socket
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The switch, the window and the engine together: who may connect while which of them is there (B-202). */
@OptIn(ExperimentalTestApi::class)
class RemoteClientTest {
    private val root = Files.createTempDirectory("kachok-remote-client")
    private val port = freePort()
    private val remote =
        root.resolve("remote").createDirectories().let { directory ->
            directory.resolve("instance.properties").writeText("instanceId=${"ab".repeat(16)}\nport=$port\n")
            RemoteControl(root, addresses = { listOf("192.168.0.20") })
        }
    private val settings = root.resolve("settings.properties")
    private var model: ClientModel? = null

    @AfterTest
    fun clean() {
        model?.close()
        await("the port is free again") { !answers() }
        root.toFile().deleteRecursively()
    }

    private fun client(isOn: Boolean) =
        ClientModel(Preferences(directory = root.toString(), remoteControl = isOn), remote = remote)
            .also { model = it }

    private fun answers(): Boolean = runCatching { Socket("127.0.0.1", port).close() }.isSuccess

    private fun await(
        what: String,
        until: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (!until()) {
            assertTrue(System.nanoTime() < deadline, "not within ten seconds: $what")
            Thread.sleep(10)
        }
    }

    /** Started with the computer and hidden in the tray, it has drawn nothing yet, and a phone gets in. */
    @Test
    fun aClientWithoutAWindowLetsAPhoneIn() {
        val client = client(isOn = true)
        val stopped = mutableListOf<String>()
        client.start(initial = null, torrents = root.resolve("torrents"), onStopped = { stopped += "stopped" })
        await("it answers") { answers() }
        remote.shown()
        remote.act(RemoteAction.CodeSeen(true))
        await("a code") { (remote.settings.value.body as? RemoteBody.Pairing)?.code != null }
        val code = assertNotNull((remote.settings.value.body as RemoteBody.Pairing).code)
        PhoneSocket(port).use { phone ->
            phone.pair(code.text)
            client.close()
            await("the phone is hung up on") { phone.isOver }
        }
        await("the engine is closed") { stopped.isNotEmpty() }
        assertTrue(!answers(), "the port is free before anybody is told that the client is gone")
    }

    @Test
    fun theSwitchOpensAndClosesThePortAndTheTrayEndsTheCode() =
        runComposeUiTest {
            val client = client(isOn = false)
            var isOnScreen by mutableStateOf(true)
            setContent {
                KachokTheme {
                    Client(
                        initial = null,
                        directory = root,
                        settingsFile = settings,
                        torrents = root.resolve("torrents"),
                        model = client,
                        isOnScreen = isOnScreen,
                    )
                }
            }
            waitUntil(timeoutMillis = TIMEOUT) { client.set != null }
            assertTrue(!answers(), "off is off")

            fun code() = (remote.settings.value.body as? RemoteBody.Pairing)?.code?.text

            client.settingsOpen.value = true
            // The window draws nothing before the engine's first snapshot.
            waitUntil(timeoutMillis = TIMEOUT) {
                onAllNodesWithContentDescription(SWITCH).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithContentDescription(SWITCH).performScrollTo().performClick()
            waitUntil(timeoutMillis = TIMEOUT) { answers() }
            assertEquals(true, client.preferences.value.remoteControl)
            waitUntil(timeoutMillis = TIMEOUT) { loadPreferences(settings, Preferences("")).remoteControl }
            onNodeWithContentDescription("Show a new code").performScrollTo()
            waitUntil(timeoutMillis = TIMEOUT) { code() != null }

            val hidden = assertNotNull(code())
            isOnScreen = false
            waitUntil(timeoutMillis = TIMEOUT) { code() == null }
            assertIs<Reply.Refused>(PhoneSocket(port).use { it.offer(hidden) })
            isOnScreen = true
            waitUntil(timeoutMillis = TIMEOUT) { code() != null }

            val closed = assertNotNull(code())
            client.settingsOpen.value = false
            waitUntil(timeoutMillis = TIMEOUT) { code() == null }
            assertIs<Reply.Refused>(PhoneSocket(port).use { it.offer(closed) })

            client.settingsOpen.value = true
            waitForIdle()
            onNodeWithContentDescription("Show a new code").performScrollTo()
            waitUntil(timeoutMillis = TIMEOUT) { code() != null }
            PhoneSocket(port).use { phone ->
                phone.pair(assertNotNull(code()))
                waitUntil(timeoutMillis = TIMEOUT) { remote.settings.value.body is RemoteBody.Devices }
                onNodeWithContentDescription("Revoke Pixel 8").performScrollTo().performClick()
                waitUntil(timeoutMillis = TIMEOUT) { remote.settings.value.revoking != null }
                waitForIdle()
                onNodeWithContentDescription("Revoke").performClick()
                waitUntil(timeoutMillis = TIMEOUT) { phone.isOver }
            }

            onNodeWithContentDescription(SWITCH).performScrollTo().performClick()
            waitUntil(timeoutMillis = TIMEOUT) { !answers() }
        }

    private companion object {
        const val TIMEOUT = 10_000L
        const val SWITCH = "Allow phones to control this client"
    }
}
