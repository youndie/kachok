package io.github.youndie.kachok.ui.session

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import io.github.youndie.kachok.control.store.loadStoredTorrents
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.metainfo.MagnetParser
import io.github.youndie.kachok.swarm.LocalSwarm
import io.github.youndie.kachok.ui.Client
import io.github.youndie.kachok.ui.Pending
import io.github.youndie.kachok.ui.theme.KachokTheme
import io.github.youndie.kachok.ui.torrentAt
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * *Add*, and the disk or the set says no: the dialog is back with the reason and the client goes on
 * ([B-247](../../../../../../../../../docs/backlog/B-247-an-add-the-disk-refuses-closes-the-window.md)).
 *
 * The disk's refusal is a folder in the file's place, which every system refuses alike.
 */
@OptIn(ExperimentalTestApi::class)
class AnAddThatIsRefusedTest {
    private val root: Path = Files.createTempDirectory("kachok-refused")
    private val downloads: Path = Files.createDirectories(root.resolve("downloads"))
    private val torrents: Path = root.resolve("torrents")
    private val swarm = LocalSwarm.start(serveMetadata = true)
    private val file: Path = Files.write(root.resolve("fixture.torrent"), swarm.torrent)
    private val inTheWay: Path = downloads.resolve("payload.bin")
    private val model = ClientModel(Preferences(directory = downloads.toString()))
    private var stopped = false

    @AfterTest
    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    fun cleanUp() {
        model.close()
        swarm.close()
        root.deleteRecursively()
    }

    private fun asked(): Pending = assertNotNull(torrentAt(file, downloads.toString(), downloads.toString()))

    private fun ComposeUiTest.client(initial: Path? = null) {
        setContent {
            KachokTheme {
                Client(
                    initial = initial,
                    directory = downloads,
                    onStopped = { stopped = true },
                    settingsFile = root.resolve("settings.properties"),
                    torrents = torrents,
                    model = model,
                )
            }
        }
        waitUntil(timeoutMillis = TIMEOUT) { model.set != null }
    }

    private fun ComposeUiTest.returned(): String {
        waitUntil(timeoutMillis = TIMEOUT) { model.pending.value != null || stopped }
        assertFalse(stopped, "the client ended")
        return assertNotNull(
            model.pending.value
                ?.shown
                ?.whyNot,
        )
    }

    @Test
    fun theDiskRefusesAndTheNextTryWorks(): Unit =
        runComposeUiTest {
            Files.createDirectories(inTheWay)
            client()
            model.accepted.trySend(asked())

            val why = returned()
            assertEquals("payload.bin cannot be saved in $downloads: ", why.substringBefore(inTheWay.toString()))
            onNodeWithText(why).assertExists()
            onNodeWithText("Add").assertIsEnabled()
            assertEquals(emptyList(), loadStoredTorrents(torrents), "it would be tried again at every start")

            Files.delete(inTheWay)
            val again = assertNotNull(model.pending.value)
            model.pending.value = null
            model.accepted.trySend(again)
            waitUntil(timeoutMillis = TIMEOUT) { model.set?.torrents?.size == 1 }
            waitUntil(timeoutMillis = TIMEOUT) { loadStoredTorrents(torrents).size == 1 }
            assertNull(model.pending.value)
        }

    /** The dialog had asked, and somebody else added it before *Add* was pressed. */
    @Test
    fun theSetRefusesAndTheClientGoesOn(): Unit =
        runComposeUiTest {
            client()
            model.accepted.trySend(asked())
            waitUntil(timeoutMillis = TIMEOUT) { model.set?.torrents?.size == 1 }

            model.accepted.trySend(asked())
            returned()
            assertEquals(1, model.set?.torrents?.size)
        }

    /** A file opened with kachok, which nobody has seen a dialog of. */
    @Test
    fun aTorrentKachokWasStartedWithIsReturnedToo(): Unit =
        runComposeUiTest {
            Files.createDirectories(inTheWay)
            client(initial = file)
            returned()
            assertEquals(
                asked().shown.source,
                model.pending.value
                    ?.shown
                    ?.source,
            )
        }

    /** Two that failed are two dialogs, one after the other. */
    @Test
    fun oneThatFailedDoesNotTakeTheDialogOfAnother(): Unit =
        runComposeUiTest {
            Files.createDirectories(inTheWay)
            client()
            val open = asked()
            model.pending.value = open
            model.accepted.trySend(asked())
            // Tried when the next one, which can be saved, is in the list.
            model.accepted.trySend(asked().savingTo(root.resolve("elsewhere").toString()))
            waitUntil(timeoutMillis = TIMEOUT) {
                model.engine.value
                    ?.samples
                    ?.size == 1
            }
            // And one round of the loop after that, which begins with what is waiting for the dialog.
            val before = model.engine.value
            waitUntil(timeoutMillis = TIMEOUT) { model.engine.value !== before }
            assertEquals(open, model.pending.value)
            model.pending.value = null
            returned()
        }

    /** A magnet is refused when its torrent has come, long after its dialog: its row says it. */
    @Test
    fun aMagnetSaysItInItsRow(): Unit =
        runComposeUiTest {
            Files.createDirectories(inTheWay)
            client()
            val hash = swarm.metainfo.infoHash.hex()
            val link = MagnetParser.parse("magnet:?xt=urn:btih:$hash&dn=payload.bin&tr=${swarm.trackerUrl}")
            model.accepted.trySend(Pending(null, link, addFrom(link, downloads.toString(), downloads.toString())))

            fun why() =
                model.engine.value
                    ?.fetching
                    ?.singleOrNull()
                    ?.failure
            waitUntil(timeoutMillis = TIMEOUT) { why() != null || stopped }
            assertEquals("payload.bin cannot be saved in $downloads: ", why()?.substringBefore(inTheWay.toString()))
        }

    /** What was wrong with one folder is not said of the next. */
    @Test
    fun anotherFolderTakesTheSentenceAway() {
        val failed = asked().failed("no room")
        assertEquals("no room", failed.shown.whyNot)
        assertNull(failed.savingTo("elsewhere").shown.whyNot)
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
