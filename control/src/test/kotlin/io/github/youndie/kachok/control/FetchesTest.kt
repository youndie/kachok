package io.github.youndie.kachok.control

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

    private fun TestScope.fetches(fetch: suspend (MagnetLink) -> Metainfo) = Fetches(backgroundScope, fetch)

    @Test
    fun aMagnetIsOnTheListUntilItsTorrentIsOpen() =
        runTest {
            val came = CompletableDeferred<Metainfo>()
            val opened = CompletableDeferred<Unit>()
            val got = mutableListOf<Metainfo>()
            val fetches = fetches { came.await() }
            assertTrue(
                fetches.start(link) {
                    got += it
                    opened.await()
                },
            )
            assertEquals(listOf(Triple("ab", "arch.iso", null)), fetches.shown())

            came.complete(metainfo)
            runCurrent()
            assertEquals(listOf(metainfo), got)
            assertEquals(1, fetches.states.size, "it is being opened, and is in no other list yet")
            opened.complete(Unit)
            runCurrent()
            assertEquals(emptyList(), fetches.states)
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
            assertTrue(fetches.start(link) {})
            runCurrent()
            assertFalse(fetches.start(link) {})
            runCurrent()
            assertEquals(1, asked)

            answers[0].completeExceptionally(MetainfoException("no peer answered"))
            runCurrent()
            assertEquals(listOf(Triple("ab", "arch.iso", "no peer answered")), fetches.shown())

            assertTrue(fetches.start(link) {})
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
            fetches.start(link) {}
            runCurrent()
            assertTrue(fetches.remove(hash))
            assertEquals(1, ended)
            assertEquals(emptyList(), fetches.states)
            assertFalse(fetches.remove(hash))
            assertTrue(fetches.start(link) {})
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
