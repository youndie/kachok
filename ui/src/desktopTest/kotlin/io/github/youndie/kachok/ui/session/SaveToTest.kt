package io.github.youndie.kachok.ui.session

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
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
import kotlin.io.path.listDirectoryEntries
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The folder chosen in the add dialog is where the torrent goes, whatever the settings say
 * ([B-259](../../../../../../../../../docs/backlog/B-259-a-magnet-ignores-its-dialog-s-folder.md)).
 *
 * v0.1.248 obeyed it for a file and dropped it for a magnet, whose torrent is opened long after its
 * dialog has closed. The settings' folder is a different one here: with one folder for both, as the
 * other tests of the window have it, the defect cannot be seen.
 */
@OptIn(ExperimentalTestApi::class)
class SaveToTest {
    private val root: Path = Files.createTempDirectory("kachok-save-to")
    private val setting: Path = Files.createDirectories(root.resolve("setting"))
    private val chosen: Path = Files.createDirectories(root.resolve("chosen"))
    private val torrents: Path = root.resolve("torrents")
    private val swarm = LocalSwarm.start(serveMetadata = true)
    private val file: Path = Files.write(root.resolve("fixture.torrent"), swarm.torrent)
    private val model = ClientModel(Preferences(directory = setting.toString()))

    @AfterTest
    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    fun cleanUp() {
        model.close()
        swarm.close()
        root.deleteRecursively()
    }

    @Test
    fun aFileGoesWhereItsDialogSaid(): Unit =
        runComposeUiTest {
            goesWhereItsDialogSaid(assertNotNull(torrentAt(file, setting.toString(), setting.toString())))
        }

    @Test
    fun aMagnetGoesWhereItsDialogSaid(): Unit =
        runComposeUiTest {
            val hash = swarm.metainfo.infoHash.hex()
            val link = MagnetParser.parse("magnet:?xt=urn:btih:$hash&dn=payload.bin&tr=${swarm.trackerUrl}")
            goesWhereItsDialogSaid(Pending(null, link, addFrom(link, setting.toString(), setting.toString())))
        }

    /** The dialog opens where the last one ended, and that folder is not the one from Settings. */
    @Test
    fun theNoteNamesTheSettingAndNotTheLastFolder() {
        val shown = assertNotNull(torrentAt(file, chosen.toString(), setting.toString())).shown
        assertEquals(chosen.toString(), shown.saveTo)
        assertEquals("Default: the folder from Settings — $setting", shown.defaultNote)
    }

    private fun ComposeUiTest.goesWhereItsDialogSaid(asked: Pending) {
        setContent {
            KachokTheme {
                Client(
                    initial = null,
                    directory = setting,
                    settingsFile = root.resolve("settings.properties"),
                    torrents = torrents,
                    model = model,
                )
            }
        }
        waitUntil(timeoutMillis = TIMEOUT) { model.set != null }
        model.accepted.trySend(asked.savingTo(chosen.toString()))

        waitUntil(timeoutMillis = TIMEOUT) {
            model.set
                ?.torrents
                ?.singleOrNull()
                ?.state
                ?.value
                ?.isComplete == true
        }
        assertContentEquals(swarm.content, Files.readAllBytes(chosen.resolve("payload.bin")))
        assertEquals(emptyList(), setting.listDirectoryEntries(), "something went to the folder from the settings")
        waitUntil(timeoutMillis = TIMEOUT) { loadStoredTorrents(torrents).size == 1 }
        val remembered = loadStoredTorrents(torrents).single().directory
        assertEquals(chosen.toString(), remembered, "the next start would look elsewhere")
        waitUntil(timeoutMillis = TIMEOUT) { model.preferences.value.addFrom == chosen.toString() }
        assertEquals(setting.toString(), model.preferences.value.directory, "browsing once rewrote the setting")
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
