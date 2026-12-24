package io.github.youndie.kachok.control

import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.metainfo.MagnetLink
import io.github.youndie.kachok.engine.metainfo.MagnetParser
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.metainfo.MetainfoException
import io.github.youndie.kachok.engine.metainfo.MetainfoParser
import io.github.youndie.kachok.swarm.LocalSwarm
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What is on the list while a swarm is asked, and after it answered or did not (B-216). */
@OptIn(ExperimentalCoroutinesApi::class)
class FetchesTest {
    private val hash = "ab".repeat(20)
    private val link = MagnetParser.parse("magnet:?xt=urn:btih:$hash&dn=arch.iso")
    private val other = MagnetParser.parse("magnet:?xt=urn:btih:${"cd".repeat(20)}")
    private val metainfo: Metainfo by lazy { LocalSwarm.start().use { MetainfoParser.parse(it.torrent) } }

    private fun Fetches.shown() = states.map { Triple(it.infoHash.take(2), it.name, it.failure) }

    private fun TestScope.fetches(fetch: suspend (MagnetLink) -> Metainfo) = Fetches(backgroundScope, fetch = fetch)

    @Test
    fun aMagnetIsOnTheListUntilItsTorrentIsOpen() =
        runTest {
            val came = CompletableDeferred<Metainfo>()
            val opened = CompletableDeferred<Unit>()
            val got = mutableListOf<Metainfo>()
            val fetches = fetches { came.await() }
            val outcome =
                fetches.start(link) {
                    got += it
                    opened.await()
                }
            assertEquals(listOf(Triple("ab", "arch.iso", null)), fetches.shown())

            came.complete(metainfo)
            runCurrent()
            assertEquals(listOf(metainfo), got)
            assertEquals(1, fetches.states.size, "it is being opened, and is in no other list yet")
            assertFalse(outcome.isCompleted)
            opened.complete(Unit)
            runCurrent()
            assertEquals(emptyList(), fetches.states)
            assertEquals(null, outcome.await())
        }

    /** Somebody pastes the magnet of a torrent whose disk is not there: one hash is one row, and both go together. */
    @Test
    fun aTorrentThatIsNotOpenGivesItsRowToItsMagnet() =
        runTest {
            var forgotten = 0
            val fetches = fetches { awaitCancellation() }
            fetches.unopened(hash, "arch", "not there") { forgotten++ }
            assertEquals(listOf(Triple("ab", "arch", "not there")), fetches.shown())
            fetches.start(link) {}
            assertEquals(listOf(Triple("ab", "arch.iso", null)), fetches.shown())

            assertTrue(fetches.remove(hash))
            assertEquals(emptyList(), fetches.states)
            assertEquals(1, forgotten)
            assertFalse(fetches.remove(hash))
        }

    @Test
    fun theyAreInTheOrderTheyWereAskedFor() =
        runTest {
            val fetches = fetches { awaitCancellation() }
            fetches.start(other) {}
            fetches.start(link) {}
            assertEquals(listOf(Triple("cd", null, null), Triple("ab", "arch.iso", null)), fetches.shown())
        }

    @Test
    fun oneThatIsBeingFetchedIsNotFetchedAgainAndOneThatFailedIs() =
        runTest {
            val answers = mutableListOf(CompletableDeferred<Metainfo>(), CompletableDeferred())
            var asked = 0
            val fetches = fetches { answers[asked++].await() }
            val first = fetches.start(link) {}
            runCurrent()
            val again = assertFailsWith<IllegalArgumentException> { fetches.start(link) {} }
            assertEquals("this magnet is being fetched already", again.message)
            runCurrent()
            assertEquals(1, asked)

            answers[0].completeExceptionally(MetainfoException("no peer answered"))
            runCurrent()
            assertEquals(listOf(Triple("ab", "arch.iso", "no peer answered")), fetches.shown())
            assertEquals("no peer answered", first.await(), "whoever asked is told as well")

            fetches.start(link) {}
            assertEquals(
                listOf(Triple("ab", "arch.iso", null)),
                fetches.shown(),
                "the old failure is not the new one's",
            )
            runCurrent()
            assertEquals(2, asked)
        }

    /** The set refuses a torrent whose files another one owns, and by then only the magnet can say so. */
    @Test
    fun whatStoppedTheTorrentFromBeingOpenedIsTheMagnetsFailure() =
        runTest {
            val fetches = fetches { metainfo }
            fetches.start(link) { throw IllegalArgumentException("payload.bin already belongs to another") }
            runCurrent()
            assertEquals("payload.bin already belongs to another", fetches.states.single().failure)
        }

    /** Whatever it is: a fetch that ended without a word would be on the list as going on. */
    @Test
    fun anExceptionWithoutWordsIsAFailureAllTheSame() =
        runTest {
            val fetches = fetches { throw IllegalStateException() }
            fetches.start(link) {}
            runCurrent()
            assertEquals("java.lang.IllegalStateException", fetches.states.single().failure)
        }

    @Test
    fun removedIsEndedAndCanBeAskedForAgain() =
        runTest {
            var ended = 0
            val fetches =
                fetches {
                    try {
                        awaitCancellation()
                    } finally {
                        ended++
                    }
                }
            val outcome = fetches.start(link) {}
            runCurrent()
            assertTrue(fetches.remove(hash))
            assertTrue(outcome.isCancelled)
            assertEquals(1, ended)
            assertEquals(emptyList(), fetches.states)
            assertFalse(fetches.remove(hash))
            fetches.start(link) {}
            assertEquals(null, fetches.states.single().failure)
        }

    /** Its end is a failure of its own, and there is nobody left to tell. */
    @Test
    fun oneThatFailsWhileItIsRemovedStaysRemoved() =
        runTest {
            val fetches =
                fetches {
                    try {
                        awaitCancellation()
                    } finally {
                        throw MetainfoException("the connection broke")
                    }
                }
            fetches.start(link) {}
            runCurrent()
            assertTrue(fetches.remove(hash))
            assertEquals(emptyList(), fetches.states)
        }

    /** From a file, while the swarm was asked or after it had nothing: one hash is one row, and it is the torrent's. */
    @Test
    fun aTorrentThatCameAnotherWayIsNotListedAsAMagnetToo() =
        runTest {
            val names = mutableMapOf<String, String>()
            val fetches =
                Fetches(backgroundScope, here = names::get) {
                    if (it === link) awaitCancellation() else throw MetainfoException("no peer answered")
                }
            fetches.start(link) {}
            fetches.start(other) {}
            runCurrent()
            assertEquals(listOf("ab", "cd"), fetches.shown().map { it.first })
            names[hash] = "arch.iso"
            assertEquals(listOf("cd"), fetches.shown().map { it.first })
            names[other.infoHash.hex()] = "another"
            assertEquals(emptyList(), fetches.states)

            val here = assertFailsWith<IllegalArgumentException> { fetches.start(link) {} }
            assertEquals("this set already has arch.iso", here.message)

            // Taken off the list, they leave what is not over yet and nothing of what is.
            names.clear()
            assertEquals(listOf("ab"), fetches.shown().map { it.first })
        }

    @Test
    fun aFailureIsRemovedToo() =
        runTest {
            val fetches = fetches { throw MetainfoException("no peer answered") }
            fetches.start(link) {}
            runCurrent()
            assertTrue(fetches.remove(hash))
            assertEquals(emptyList(), fetches.states)
        }

    /** Between "it came" and "it is in the client": whoever removes it then has to find the torrent. */
    @Test
    fun removedWhileItIsBeingOpenedWaitsForTheTorrent() =
        runTest {
            val opening = CompletableDeferred<Unit>()
            var isOpen = false
            val fetches = fetches { metainfo }
            fetches.start(link) {
                opening.await()
                isOpen = true
            }
            runCurrent()
            val removed = async { fetches.remove(hash) }
            runCurrent()
            assertFalse(removed.isCompleted)
            opening.complete(Unit)
            assertTrue(removed.await())
            assertTrue(isOpen)
        }
}
