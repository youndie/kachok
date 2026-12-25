package io.github.youndie.kachok.ui.session

import io.github.youndie.kachok.engine.InfoHash
import io.github.youndie.kachok.engine.session.SessionState
import io.github.youndie.kachok.ui.list.TorrentState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `SessionState` as a row, and the three places where the design asks for something the engine
 * does not have.
 *
 * This is the half of [B-52](../../../../../../../../docs/backlog/B-52-ui-on-the-real-engine.md)
 * that can be asserted without a swarm; `AppDownloadTest` is the other half.
 */
class SessionRowTest {
    private val mib = 1024L * 1024

    private fun state(
        downloaded: Long = 0,
        uploaded: Long = 0,
        total: Long = 100 * mib,
        complete: Boolean = false,
        verifiedPieces: Int = 0,
        verifyingOf: Int = 0,
        connected: Int = 0,
        unchoked: Int = 0,
        outstanding: Int = 0,
        sessionError: String? = null,
        paused: Boolean = false,
        queued: Boolean = false,
    ) = SessionState(
        infoHash = InfoHash(ByteArray(20)),
        name = "payload.bin",
        totalLength = total,
        pieceCount = 100,
        downloaded = downloaded,
        uploaded = uploaded,
        left = total - downloaded,
        connectedPeers = connected,
        unchokedPeers = unchoked,
        outstandingRequests = outstanding,
        verifiedPieces = verifiedPieces,
        verifyingOf = verifyingOf,
        sessionError = sessionError,
        isComplete = complete,
        paused = paused,
        queued = queued,
    )

    @Test
    fun aRunningDownloadIsTheDesignsDownloadingRow() {
        val row =
            rowOf(
                state(downloaded = 78 * mib, uploaded = 8 * mib, connected = 24, unchoked = 4, outstanding = 61),
                Rates(down = 4312 * 1024, up = 812 * 1024),
            )
        assertEquals(TorrentState.Downloading, row.state)
        assertEquals("100 MiB", row.size)
        assertEquals("78%", row.percent)
        assertEquals("4.21 MiB/s", row.down)
        assertEquals("812 KiB/s", row.up)
        assertEquals("0.10", row.ratio)
        assertEquals(24, row.connected)
        assertEquals(4, row.unchoked)
        assertEquals(61, row.outstanding)
    }

    /** *Checking* shows its own progress: pieces verified, not bytes downloaded. */
    @Test
    fun aCheckingRowCountsPiecesAndNotBytes() {
        val samples =
            listOf(
                state(downloaded = 41 * mib, verifiedPieces = 27, verifyingOf = 100),
                state(downloaded = 41 * mib, verifiedPieces = 27, verifyingOf = 100, paused = true),
                state(downloaded = 41 * mib, verifiedPieces = 27, verifyingOf = 100, queued = true),
            )
        for (sample in samples) {
            val row = rowOf(sample, Rates())
            assertEquals(TorrentState.Checking, row.state)
            assertEquals("27%", row.percent)
            assertEquals(0.27f, row.progress)
        }
    }

    @Test
    fun aFinishedTorrentSeedsForEver() {
        val row = rowOf(state(downloaded = 100 * mib, complete = true, connected = 31, unchoked = 4), Rates())
        assertEquals(TorrentState.Seeding, row.state)
        assertEquals("100%", row.percent)
        assertEquals(Figures.FOREVER, row.eta)
    }

    /**
     * A degraded session outranks everything: it is the one thing on the screen a person has to
     * act on, so it cannot be hidden behind "but it is also still downloading".
     */
    @Test
    fun aDegradedSessionIsAnErrorRowWhateverElseIsTrue() {
        val row =
            rowOf(
                state(downloaded = 50 * mib, connected = 24, sessionError = "writer loop failed"),
                Rates(down = 1024),
            )
        assertEquals(TorrentState.Error, row.state)
    }

    /** The two states the surface owns, because the engine has nothing to observe them by. */
    @Test
    fun theLifecycleSuppliesMetadataAndStopping() {
        assertEquals(TorrentState.Metadata, stateOf(state(), Lifecycle.Fetching))
        assertEquals(TorrentState.Stopping, stateOf(state(), Lifecycle.Stopping))
        val fetching = rowOf(state(), Rates(), Lifecycle.Fetching)
        assertEquals(Figures.DASH, fetching.size)
        assertEquals(Figures.DASH, fetching.ratio)
        assertEquals(Figures.DASH, fetching.eta)
        assertNull(fetching.progress, "a magnet has no percentage to draw")
    }

    /** The phone's rows go through the same table (B-232), in `:remote`'s `TorrentListTest`. */
    @Test
    fun aRowSaysWhatThePhonesRowSays() {
        val table =
            checkNotNull(javaClass.getResource("/torrent-states.tsv"))
                .readText()
                .lines()
                .filter { it.isNotEmpty() && !it.startsWith("#") }
        assertTrue(table.size > 20, "rows")
        for (line in table) {
            val (error, paused, queued, pieces, complete) = line.split('\t')
            val (bytes, says, percent) = line.split('\t').drop(5)
            val row =
                rowOf(
                    state(
                        downloaded = bytes.substringBefore('/').toLong(),
                        total = bytes.substringAfter('/').toLong(),
                        complete = complete == "yes",
                        verifiedPieces = pieces.substringBefore('/').toInt(),
                        verifyingOf = pieces.substringAfter('/').toInt(),
                        sessionError = "writer loop failed".takeIf { error == "yes" },
                        paused = paused == "yes",
                        queued = queued == "yes",
                    ),
                    Rates(),
                )
            assertEquals(
                says to if (percent == "-") Figures.DASH else "$percent%",
                row.state.name.lowercase() to row.percent,
                line,
            )
        }
    }

    /** B-151: a torrent waiting for a turn is drawn as waiting, not as downloading at 0 B/s. */
    @Test
    fun aHeldTorrentIsQueued() {
        assertEquals(TorrentState.Queued, stateOf(state(queued = true), Lifecycle.Running))
    }

    /** The window offers *Pause* by it, and a re-check is the one that holds the transfers itself. */
    @Test
    fun aRowTellsARecheckFromTheCheckAtStartUp() {
        fun isRecheck(
            verified: Int,
            paused: Boolean = false,
            queued: Boolean = false,
        ): Boolean {
            val state = state(verifiedPieces = verified, verifyingOf = 100, paused = paused, queued = queued)
            val row = rowOf(state, Rates(), selected = true)
            val pause = windowOf(listOf(row), Rates(), 6881, null, null, 0, 0).toolbar.pause
            assertEquals(row.isRecheck || row.state == TorrentState.Paused, pause.command == null)
            return row.isRecheck
        }
        assertEquals(false, isRecheck(verified = 27))
        assertEquals(true, isRecheck(verified = 27, paused = true))
        assertEquals(true, isRecheck(verified = 27, queued = true))
        assertEquals(false, isRecheck(verified = 100, paused = true))
    }

    /** A finished check gives the row back to the pause, even on a complete torrent. */
    @Test
    fun aPausedTorrentReturnsToPausedWhenTheCheckFinishes() {
        assertEquals(TorrentState.Paused, stateOf(state(paused = true), Lifecycle.Running))
        assertEquals(
            TorrentState.Paused,
            stateOf(state(paused = true, complete = true), Lifecycle.Running),
            "a paused seed is not seeding",
        )
        assertEquals(
            TorrentState.Paused,
            stateOf(state(paused = true, verifiedPieces = 2, verifyingOf = 2), Lifecycle.Running),
        )
        assertEquals(
            TorrentState.Error,
            stateOf(state(paused = true, sessionError = "x"), Lifecycle.Running),
            "a degraded session is Error whether or not it is paused",
        )
        assertEquals(
            TorrentState.Stopping,
            stateOf(state(paused = true), Lifecycle.Stopping),
            "leaving outranks waiting",
        )
    }

    /**
     * A remembered torrent that will not open is a row in `Error` and nothing else.
     *
     * Every figure on it is a dash rather than a zero: there is no session, so `0 KiB/s` and `0%`
     * would be measurements of a torrent this client cannot even read
     * ([B-81](../../../../../../../../docs/backlog/B-81-the-torrent-list-survives-a-restart.md)).
     */
    @Test
    fun aTorrentThatCannotBeOpenedIsAnErrorRowOfDashes() {
        val row = brokenRow("alpha.bin")
        assertEquals("alpha.bin", row.name)
        assertEquals(TorrentState.Error, row.state)
        assertEquals(
            listOf(Figures.DASH, Figures.DASH, Figures.DASH, Figures.DASH),
            listOf(row.size, row.percent, row.ratio, row.eta),
        )
        assertEquals(null, row.progress, "a bar would claim a fraction of something nobody read")
    }

    /** An ETA divided by a rate of zero is infinity; the design draws a dash instead of claiming it. */
    @Test
    fun anEtaWithNoRateIsADashRatherThanForever() {
        assertEquals(Figures.DASH, rowOf(state(downloaded = mib, connected = 1), Rates()).eta)
        assertEquals(
            "1m 39s",
            rowOf(state(downloaded = mib, connected = 1), Rates(down = mib)).eta,
        )
    }
}
