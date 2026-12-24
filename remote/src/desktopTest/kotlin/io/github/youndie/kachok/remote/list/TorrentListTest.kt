package io.github.youndie.kachok.remote.list

import io.github.youndie.kachok.wire.FetchState
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.TorrentState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A snapshot as rows. */
class TorrentListTest {
    /** The window's rows go through the same table: `SessionRowTest`. */
    @Test
    fun aRowSaysWhatTheWindowsRowSays() {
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
                Snapshot(
                    listOf(
                        TorrentState(
                            infoHash = "ab",
                            name = "a",
                            totalLength = bytes.substringAfter('/').toLong(),
                            pieceCount = 9,
                            downloaded = bytes.substringBefore('/').toLong(),
                            verifiedPieces = pieces.substringBefore('/').toInt(),
                            verifyingOf = pieces.substringAfter('/').toInt(),
                            paused = paused == "yes",
                            queued = queued == "yes",
                            isComplete = complete == "yes",
                            sessionError = "writer loop failed".takeIf { error == "yes" },
                        ),
                    ),
                ).list(isCurrent = true).rows.single()
            assertEquals(says to percent, row.state.name.lowercase() to (row.percent?.toString() ?: "-"), line)
            assertEquals("writer loop failed".takeIf { error == "yes" }, row.why, line)
            assertTrue(row.isNamed, line)
        }
    }

    @Test
    fun rowsAreByNameWhateverTheOrderAndTheCaseAndTwoOfOneNameKeepTheirPlaces() {
        val torrents = listOf(torrent("02", "sintel"), torrent("01", "Sintel"), torrent("03", "alpine"))
        val fetching = listOf(FetchState("04", "Debian"), FetchState("05", "zorin"))
        for (order in listOf(torrents, torrents.reversed())) {
            assertEquals(
                listOf("03", "04", "01", "02", "05"),
                Snapshot(order, fetching = fetching).list(isCurrent = true).rows.map { it.infoHash },
            )
        }
    }

    @Test
    fun theTotalsAreOfAllTheTorrentsAndRatesAreOnlyOfNow() {
        val snapshot = Snapshot(listOf(torrent("01", "a", down = 5, up = 7), torrent("02", "b", down = 100, up = 200)))
        val now = snapshot.list(isCurrent = true)
        assertEquals(105L to 207L, now.totals?.run { downBytesPerSecond to upBytesPerSecond })
        assertEquals(5L to 7L, now.rows[0].rates?.run { downBytesPerSecond to upBytesPerSecond })

        val then = snapshot.list(isCurrent = false)
        assertNull(then.totals)
        assertEquals(listOf(null, null), then.rows.map { it.rates })
        assertEquals(now.rows.map { it.name to it.percent }, then.rows.map { it.name to it.percent })
    }

    @Test
    fun aMagnetIsARowWithNothingInItThatNobodyKnows() {
        val hash = "ab12" + "0".repeat(32) + "cd34"
        val fetching = listOf(FetchState(hash), FetchState("01", "arch", failure = "no peer answered"))
        val (nameless, failed) = Snapshot(fetching = fetching).list(isCurrent = true).rows
        assertEquals(listOf("ab12…cd34", RowState.METADATA, null), listOf(nameless.name, nameless.state, nameless.why))
        assertEquals(listOf(null, null, null), listOf(nameless.percent, nameless.rates, nameless.torrent))
        assertEquals(false to true, nameless.isNamed to failed.isNamed)
        assertEquals(listOf("arch", RowState.ERROR, "no peer answered"), listOf(failed.name, failed.state, failed.why))
    }

    private fun torrent(
        hash: String,
        name: String,
        down: Long = 0,
        up: Long = 0,
    ) = TorrentState(hash, name, totalLength = 10, pieceCount = 1, downBytesPerSecond = down, upBytesPerSecond = up)
}
