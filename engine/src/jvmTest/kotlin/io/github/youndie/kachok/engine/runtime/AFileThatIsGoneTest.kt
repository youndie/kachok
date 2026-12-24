package io.github.youndie.kachok.engine.runtime

import io.github.youndie.kachok.engine.bencode.BDictionary
import io.github.youndie.kachok.engine.bencode.BInteger
import io.github.youndie.kachok.engine.bencode.BList
import io.github.youndie.kachok.engine.bencode.BString
import io.github.youndie.kachok.engine.bencode.Bencode
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.metainfo.MetainfoParser
import io.github.youndie.kachok.engine.resume.ResumeRecord
import io.github.youndie.kachok.engine.wire.PeerWire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What a torrent claims after somebody deleted one of its files, or cut it short, while kachok was not
 * looking ([B-240](../../../../../../../../../docs/backlog/B-240-a-file-that-is-gone-is-seeded-as-zeros.md)).
 *
 * Three pieces of 16 384 bytes over two files of 20 000: the first is in `one`, the second in both, the
 * third in `two`.
 */
class AFileThatIsGoneTest {
    private val root: Path = Files.createTempDirectory("kachok-gone")
    private val downloads: Path = root.resolve("downloads")
    private val one: Path = downloads.resolve("both/one")
    private val two: Path = downloads.resolve("both/two")
    private val content = ByteArray(2 * FILE) { (it * 13 and 0xFF).toByte() }
    private val metainfo = metainfo()

    /** Downloaded, recorded, and closed. */
    @BeforeTest
    fun downloaded() {
        Files.createDirectories(one.parent)
        Files.write(one, content.copyOfRange(0, FILE))
        Files.write(two, content.copyOfRange(FILE, 2 * FILE))
        assertEquals(listOf(0, 1, 2), claimed(stop = true))
        // Told from a piece that is read again: it is wrong on the disk now, and right in the record.
        damage(one)
    }

    @AfterTest
    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun aDeletedFileTakesItsPiecesAndNoOthers() {
        Files.delete(two)
        assertEquals(listOf(0), claimed())
    }

    /** Everything up to the cut is where it was: the second piece ends exactly at it. */
    @Test
    fun aShortFileTakesWhatReachesPastItsEnd() {
        cut(two, 2 * PeerWire.BLOCK_SIZE - FILE)
        assertEquals(listOf(0, 1), claimed())
    }

    @Test
    fun oneByteLessAndTheSecondPieceIsGoneToo() {
        cut(two, 2 * PeerWire.BLOCK_SIZE - FILE - 1)
        assertEquals(listOf(0), claimed())
    }

    /** The first opening gives the file its length back, so only the record can tell the second one. */
    @Test
    fun aClientThatEndedRightAfterDoesNotForget() {
        Files.delete(two)
        claimed()
        assertEquals(FILE.toLong(), Files.size(two))
        assertEquals(listOf(0), claimed())
    }

    @Test
    fun filesThatAreThereAreNotReadAgain() {
        assertEquals(listOf(0, 1, 2), claimed())
    }

    /** What the torrent says it has when it is opened. Without [stop] it ends as a client that was killed. */
    private fun claimed(stop: Boolean = false): List<Int> =
        runBlocking {
            val dispatchers = EngineDispatchers()
            val job = SupervisorJob()
            val scope = CoroutineScope(coroutineContext + dispatchers.io + job)
            val set = TorrentSet(dispatchers, scope, SetOptions(resumeDirectory = root.resolve("resume")))
            try {
                val runtime = set.add(metainfo, RuntimeOptions(directory = downloads, port = 0))
                runtime.restore()
                if (stop) {
                    runtime.start(scope, paused = true)
                    withTimeout(TIMEOUT) { runtime.state.first { it.paused } }
                    runtime.stop()
                    withTimeout(TIMEOUT) { runtime.awaitStopped() }
                }
                runtime.close()
                val written = Files.readAllBytes(runtime.resumePath)
                val record = ResumeRecord.decode(written, metainfo.infoHash, metainfo.pieceCount).verified
                assertEquals(record.cardinality, runtime.state.value.completedPieces, "the record says something else")
                assertEquals(record.isComplete, runtime.state.value.isComplete)
                (0 until metainfo.pieceCount).filter { record[it] }
            } finally {
                set.close()
                job.cancelAndJoin()
                dispatchers.close()
            }
        }

    private fun damage(file: Path) {
        val bytes = Files.readAllBytes(file)
        bytes[0] = (bytes[0] + 1).toByte()
        Files.write(file, bytes)
    }

    private fun cut(
        file: Path,
        length: Int,
    ) {
        FileChannel.open(file, StandardOpenOption.WRITE).use { it.truncate(length.toLong()) }
    }

    private fun metainfo(): Metainfo {
        val hashes =
            (content.indices step PeerWire.BLOCK_SIZE)
                .map { content.copyOfRange(it, minOf(it + PeerWire.BLOCK_SIZE, content.size)) }
                .map { MessageDigest.getInstance("SHA-1").digest(it) }
                .reduce(ByteArray::plus)

        fun file(name: String) =
            BDictionary(
                mapOf(BString("length") to BInteger(FILE.toLong()), BString("path") to BList(listOf(BString(name)))),
            )
        val info =
            BDictionary(
                mapOf(
                    BString("files") to BList(listOf(file("one"), file("two"))),
                    BString("name") to BString("both"),
                    BString("piece length") to BInteger(PeerWire.BLOCK_SIZE.toLong()),
                    BString("pieces") to BString(hashes),
                ),
            )
        val torrent = mapOf(BString("announce") to BString("http://127.0.0.1:1/annc"), BString("info") to info)
        return MetainfoParser.parse(Bencode.encode(BDictionary(torrent)))
    }

    private companion object {
        const val FILE = 20_000
        const val TIMEOUT = 10_000L
    }
}
