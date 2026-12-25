package io.github.youndie.kachok.ui.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import io.github.youndie.kachok.control.socket.WebPage
import io.github.youndie.kachok.control.store.loadStoredTorrents
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.metainfo.MagnetLink
import io.github.youndie.kachok.engine.metainfo.MagnetParser
import io.github.youndie.kachok.swarm.LocalSwarm
import io.github.youndie.kachok.ui.Client
import io.github.youndie.kachok.ui.Pending
import io.github.youndie.kachok.ui.TorrentCommand
import io.github.youndie.kachok.ui.settings.RemoteAction
import io.github.youndie.kachok.ui.settings.RemoteBody
import io.github.youndie.kachok.ui.theme.KachokTheme
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The switch, the window and the engine together: who may connect while which of them is there (B-202). */
@OptIn(ExperimentalTestApi::class)
class RemoteClientTest {
    private val root = Files.createTempDirectory("kachok-remote-client")
    private val port = freePort()
    private val remote =
        root.resolve("remote").createDirectories().let { directory ->
            directory.resolve("instance.properties").writeText("instanceId=${"ab".repeat(16)}\nport=$port\n")
            RemoteControl(root, addresses = { listOf("192.168.0.20") }, page = ::page)
        }
    private val settings = root.resolve("settings.properties")
    private var model: ClientModel? = null

    @AfterTest
    fun clean() {
        model?.close()
        await("the port is free again") { !answers() }
        root.toFile().deleteRecursively()
    }

    private fun page() =
        root.resolve("page").createDirectories().let {
            it.resolve("index.html").writeText("the page")
            WebPage.at(it)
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
    fun startedAgainItGivesBrowsersThePageAsItDidBefore() {
        val kept = Preferences(directory = root.toString(), remoteControl = true, remotePage = true)
        val client = ClientModel(kept, remote = remote).also { model = it }
        client.start(initial = null, torrents = root.resolve("torrents"), onStopped = {})
        await("it answers") { answers() }
        assertEquals("the page", URI("http://127.0.0.1:$port/").toURL().readText())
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

    // ---- a magnet is in one list, whoever asked for it (B-234)

    private fun LocalSwarm.magnet(): MagnetLink {
        val tracker = URLEncoder.encode(trackerUrl, Charsets.UTF_8)
        return MagnetParser.parse("magnet:?xt=urn:btih:${metainfo.infoHash.hex()}&dn=from-the-link&tr=$tracker")
    }

    /** The window's *Add*, with a folder and an order of this torrent's own. */
    private fun ClientModel.add(
        link: MagnetLink,
        into: Path,
    ) {
        val shown = addFrom(link, into.toString(), root.toString()).sequentially(true)
        accepted.trySend(Pending(metainfo = null, magnet = link, shown = shown))
    }

    private fun withAPhone(body: (ClientModel, PhoneSocket) -> Unit) {
        val client = client(isOn = true)
        client.start(initial = null, torrents = root.resolve("torrents"), onStopped = {})
        await("it answers") { answers() }
        remote.shown()
        remote.act(RemoteAction.CodeSeen(true))
        await("a code") { (remote.settings.value.body as? RemoteBody.Pairing)?.code != null }
        PhoneSocket(port).use { phone ->
            phone.pair(assertNotNull((remote.settings.value.body as RemoteBody.Pairing).code).text)
            body(client, phone)
        }
    }

    @Test
    fun aMagnetOfTheWindowIsOnThePhoneAndEitherTakesItOff(): Unit =
        LocalSwarm.start().use { local ->
            withAPhone { client, phone ->
                val hash = local.metainfo.infoHash.hex()
                for (remove in listOf<() -> Unit>(
                    { phone.send(Request.Remove(hash)) },
                    { client.commanded.trySend(TorrentCommand(hash, TorrentCommand.Kind.Remove)) },
                )) {
                    client.add(local.magnet(), root)
                    assertEquals(
                        "from-the-link",
                        phone
                            .awaitSnapshot { it.fetching.isNotEmpty() }
                            .fetching
                            .single()
                            .name,
                    )
                    await("the window lists it") {
                        client.engine.value
                            ?.fetching
                            ?.map { it.infoHash } == listOf(hash)
                    }
                    // Once more is not twice, and shows which one it is.
                    client.selected.value = null
                    client.add(local.magnet(), root)
                    await("it is selected") { client.selected.value == hash }
                    assertEquals(
                        1,
                        client.engine.value
                            ?.fetching
                            ?.size,
                    )
                    remove()
                    phone.awaitSnapshot { it.fetching.isEmpty() }
                    await("the window has it no more") {
                        client.engine.value
                            ?.fetching
                            ?.isEmpty() == true
                    }
                }
                assertEquals(emptyList(), client.set?.torrents)
            }
        }

    /** Without a tracker and without the DHT it is given up at once. */
    @Test
    fun aMagnetThatWasGivenUpSaysWhyAndIsRemovedWithoutAQuestion() =
        runComposeUiTest {
            val client = ClientModel(Preferences(directory = root.toString(), dht = false), remote = remote)
            model = client
            setContent {
                KachokTheme {
                    Client(
                        initial = null,
                        directory = root,
                        settingsFile = settings,
                        torrents = root.resolve("torrents"),
                        model = client,
                    )
                }
            }
            client.add(MagnetParser.parse("magnet:?xt=urn:btih:${"ab".repeat(20)}&dn=nobody-has-it"), root)
            waitUntil(timeoutMillis = TIMEOUT) {
                onAllNodesWithText("nobody-has-it could not be fetched.").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("no peers to ask for the metadata", substring = true).assertExists()
            onNodeWithContentDescription("Remove…").performClick()
            waitUntil(timeoutMillis = TIMEOUT) {
                onAllNodesWithText("nobody-has-it", substring = true).fetchSemanticsNodes().isEmpty()
            }
            assertNull(client.removing.value, "nothing is on the disk to ask about")
        }

    /** It was the folder of the settings before, whatever the dialog said. */
    @Test
    fun theTorrentOfAMagnetGoesWhereItsDialogSaid(): Unit =
        LocalSwarm.start(serveMetadata = true).use { local ->
            withAPhone { client, phone ->
                val into = root.resolve("elsewhere").createDirectories()
                client.add(local.magnet(), into)
                val here = phone.awaitSnapshot { it.torrents.singleOrNull()?.isComplete == true }
                assertEquals(emptyList(), here.fetching)
                assertEquals(true, here.torrents.single().sequential)
                assertContentEquals(local.content, Files.readAllBytes(into.resolve("payload.bin")))
                val kept = loadStoredTorrents(root.resolve("torrents")).single()
                assertEquals(into.toString() to true, kept.directory to kept.sequential)
            }
        }

    private companion object {
        const val TIMEOUT = 10_000L
        const val SWITCH = "Allow phones to control this client"
    }
}
