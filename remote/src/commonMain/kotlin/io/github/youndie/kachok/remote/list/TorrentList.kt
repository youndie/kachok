package io.github.youndie.kachok.remote.list

import io.github.youndie.kachok.remote.client.Limit
import io.github.youndie.kachok.wire.FetchState
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.TorrentState

/**
 * A snapshot as the phone shows it
 * ([B-232](../../../../../../../../../../docs/backlog/B-232-what-the-phone-knows-and-says.md)).
 */
public class TorrentList(
    /** By name, as the window has them until somebody presses a column; the magnets are among them. */
    public val rows: List<Row>,
    /** Of all the torrents together, or null when [rows] are not of now. */
    public val totals: Rates?,
    /** What the computer keeps to. */
    public val limits: Map<Limit, Long> = emptyMap(),
)

public class Rates(
    public val downBytesPerSecond: Long,
    public val upBytesPerSecond: Long,
)

public class Row(
    public val infoHash: String,
    public val name: String,
    /** False when [name] is the two ends of [infoHash], for want of another. */
    public val isNamed: Boolean,
    public val state: RowState,
    /** Rounded down, so that a hundred is all of it. Of the pieces while it is being checked. Null when there is no whole. */
    public val percent: Int?,
    /** Null for what was so and may not be any more, and for a magnet. */
    public val rates: Rates?,
    /** The sentence of [RowState.ERROR]. */
    public val why: String?,
    /** Null for a magnet, of which nothing is known but its row, and for a torrent that is not open. */
    public val torrent: TorrentState?,
    /** On the computer, or on a disk that is not in it just now (B-242). False for a magnet. */
    public val hasFiles: Boolean,
)

public enum class RowState {
    /** A magnet whose torrent is not here yet. */
    METADATA,
    DOWNLOADING,
    CHECKING,
    SEEDING,

    /** It waits for a turn, and nobody paused it. */
    QUEUED,
    PAUSED,
    ERROR,
}

/**
 * Two torrents of one name stand by their hashes: in the order of the snapshot they would change places when the
 * computer's list does.
 */
private val byName = compareBy<Row, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.infoHash }

/** [isCurrent] is false for a snapshot that is no longer of now: a rate is, and nothing else in it. */
internal fun Snapshot.list(isCurrent: Boolean): TorrentList =
    TorrentList(
        rows = (torrents.map { it.row(isCurrent) } + fetching.map { it.row() }).sortedWith(byName),
        totals =
            Rates(torrents.sumOf { it.downBytesPerSecond }, torrents.sumOf { it.upBytesPerSecond })
                .takeIf { isCurrent },
        limits = Limit.entries.associateWith { it.of(this) },
    )

private fun TorrentState.row(isCurrent: Boolean): Row {
    val state = rowState()
    return Row(
        infoHash = infoHash,
        name = name,
        isNamed = true,
        state = state,
        percent =
            if (state == RowState.CHECKING) {
                percent(verifiedPieces.toLong(), verifyingOf.toLong())
            } else {
                percent(downloaded, totalLength)
            },
        rates = Rates(downBytesPerSecond, upBytesPerSecond).takeIf { isCurrent },
        why = sessionError,
        torrent = this,
        hasFiles = true,
    )
}

private fun FetchState.row(): Row =
    Row(
        infoHash = infoHash,
        // The window's: the two ends of the hash, where the link gave no name.
        name = name ?: "${infoHash.take(ENDS)}…${infoHash.takeLast(ENDS)}",
        isNamed = name != null,
        state = if (failure == null) RowState.METADATA else RowState.ERROR,
        percent = null,
        rates = null,
        why = failure,
        torrent = null,
        hasFiles = isRemembered,
    )

/**
 * The window's precedence, held to it by `wire/src/tables/resources/torrent-states.tsv`: one torrent is not two
 * things on two screens.
 */
private fun TorrentState.rowState(): RowState =
    when {
        sessionError != null -> RowState.ERROR
        verifiedPieces < verifyingOf -> RowState.CHECKING
        paused -> RowState.PAUSED
        queued -> RowState.QUEUED
        isComplete -> RowState.SEEDING
        else -> RowState.DOWNLOADING
    }

/**
 * A check somebody asked for, which holds the transfers itself. The one at start-up does not, and a pause pressed then
 * is carried out when it ends.
 */
internal val Row.isRecheck: Boolean
    get() = state == RowState.CHECKING && torrent != null && (torrent.paused || torrent.queued)

internal fun percent(
    part: Long,
    whole: Long,
): Int? = if (whole <= 0) null else (part * 100 / whole).toInt()

private const val ENDS = 4
