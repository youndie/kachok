package io.github.youndie.kachok.control

import io.github.youndie.kachok.control.remote.PrivateFiles
import io.github.youndie.kachok.control.store.loadStoredTorrents
import io.github.youndie.kachok.control.store.rememberPaused
import io.github.youndie.kachok.control.store.rememberTorrent
import io.github.youndie.kachok.control.store.saveLimits
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.runtime.SetLimits
import io.github.youndie.kachok.swarm.LocalSwarm
import org.junit.jupiter.api.io.TempDir
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * What is written while somebody reads the old file is written (B-237).
 *
 * The tests with a reader bite on Windows alone, where the rename is refused under an open handle. Elsewhere it
 * succeeds at once, and what is done about a refusal is held by the two without one.
 */
class ReplaceTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun aRefusedRenameIsTriedAgainUntilItIsNot() {
        var tried = 0
        waitingOutReaders(waitMillis = 60_000) { if (++tried < 3) throw AccessDeniedException("held") }
        assertEquals(3, tried)
    }

    @Test
    fun aRefusalThatDoesNotEndIsSaid() {
        var tried = 0
        assertFailsWith<AccessDeniedException> {
            waitingOutReaders(waitMillis = 50) {
                tried++
                throw AccessDeniedException("read-only")
            }
        }
        assertEquals(true, tried in 2..6, "tried $tried times in 50 ms")
    }

    @Test
    fun aPauseIsWrittenDownThoughTheListIsBeingRead() {
        LocalSwarm.start().use { local ->
            rememberTorrent(root, local.metainfo, saveTo = "somewhere")
            val hash = local.metainfo.infoHash.hex()
            whileItIsRead(root.resolve("$hash.properties")) { rememberPaused(root, hash, paused = true) }
            assertEquals(true, loadStoredTorrents(root).single().paused)
        }
    }

    @Test
    fun soAreTheLimitsAndWhatIsPrivate() {
        val limits = root.resolve("limits.properties")
        saveLimits(limits, SetLimits())
        whileItIsRead(limits) { saveLimits(limits, SetLimits(downloadBytesPerSecond = 12_345)) }
        assertContains(Files.readString(limits), "12345")

        val secret = root.resolve("private").resolve("secret.properties")
        PrivateFiles.store(secret, mapOf("token" to "old"))
        whileItIsRead(secret) { PrivateFiles.store(secret, mapOf("token" to "new")) }
        assertEquals("new", PrivateFiles.load(secret).getProperty("token"))
    }

    private fun whileItIsRead(
        file: Path,
        write: () -> Unit,
    ) {
        val reader = FileChannel.open(file, StandardOpenOption.READ)
        val letGo =
            thread(isDaemon = true) {
                Thread.sleep(200)
                reader.close()
            }
        try {
            write()
        } finally {
            letGo.join()
        }
    }
}
