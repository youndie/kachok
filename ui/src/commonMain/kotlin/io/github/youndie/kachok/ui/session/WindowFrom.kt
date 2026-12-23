package io.github.youndie.kachok.ui.session

import androidx.compose.ui.unit.Dp
import io.github.youndie.kachok.engine.runtime.SetLimits
import io.github.youndie.kachok.ui.add.AddTorrentState
import io.github.youndie.kachok.ui.details.Details
import io.github.youndie.kachok.ui.details.DetailsState
import io.github.youndie.kachok.ui.list.TorrentRowModel
import io.github.youndie.kachok.ui.list.TorrentState
import io.github.youndie.kachok.ui.main.MainWindowState
import io.github.youndie.kachok.ui.main.SessionStatus
import io.github.youndie.kachok.ui.main.SortOrder
import io.github.youndie.kachok.ui.main.ToolbarState
import io.github.youndie.kachok.ui.remove.RemoveState
import io.github.youndie.kachok.ui.settings.SettingsState

/** The totals the status bar carries, all six of them derived from what is on screen. */
internal fun statusOf(
    rows: List<TorrentRowModel>,
    rates: Rates,
    listenPort: Int,
    // Null is the state every client starts in and most stay in: nothing forwards the port.
    mappedExternalPort: Int? = null,
    dhtNodes: Int?,
    heapUsedBytes: Long,
    heapMaxBytes: Long,
    /** The client's own limits; the status bar says a rate is capped and how many may run (B-151). */
    limits: SetLimits = SetLimits(),
): SessionStatus =
    SessionStatus(
        down = capped(rates.down, limits.downloadBytesPerSecond),
        up = capped(rates.up, limits.uploadBytesPerSecond),
        torrents = torrentsLine(rows, limits.maxActiveDownloads),
        // Null is "not asked for" and zero is "asked for and nothing answered yet"; the status bar
        // draws those differently, so they must not arrive here as the same value.
        dht = dhtNodes?.let { "DHT $it nodes" },
        // **Only the mapped case says more than before, and that is deliberate.** A router that
        // forwards the port has changed something outside this machine and the person running the
        // client is entitled to know; a router that does not is the ordinary case and does not earn
        // a second clause on a line already carrying six figures at 24 dp (B-103).
        port =
            if (mappedExternalPort == null) {
                "port $listenPort listening"
            } else {
                "port $listenPort to $mappedExternalPort"
            },
        heap = Figures.heap(heapUsedBytes, heapMaxBytes),
    )

/**
 * `16 torrents, 7 seeding, 2 paused`.
 *
 * The paused count was always zero while the engine had no paused state; the phrase was kept
 * anyway, because a status line that silently drops a word is one that stops being a promise. It
 * counts something now ([B-57](../../../../../../../../docs/backlog/B-57-a-paused-torrent.md)).
 */
private fun torrentsLine(
    rows: List<TorrentRowModel>,
    maxActive: Int = 0,
): String {
    val seeding = rows.count { it.state == TorrentState.Seeding }
    val paused = rows.count { it.state == TorrentState.Paused }
    val queued = rows.count { it.state == TorrentState.Queued }
    val base = "${rows.size} ${if (rows.size == 1) "torrent" else "torrents"}, $seeding seeding, $paused paused"
    // Said only when there is a queue to speak of, so the line everybody else sees is unchanged.
    return if (maxActive > 0 || queued > 0) "$base, $queued queued, $maxActive at once" else base
}

/** `1.2 MiB/s of 1.19 MiB/s` when the client is capped, the plain rate when it is not (B-151). */
private fun capped(
    rate: Long,
    limit: Long,
): String = if (limit > 0) "${Figures.speed(rate)} of ${Figures.speed(limit)}" else Figures.speed(rate)

/**
 * The whole window, from one running torrent.
 *
 * A list of one for now: the engine is one `Session` per torrent and nothing above it holds
 * several, which is this item's first finding rather than a surprise — the list, the status bar
 * and the counts are all built for many and are given one.
 */
internal fun windowOf(
    rows: List<TorrentRowModel>,
    rates: Rates,
    listenPort: Int,
    // Null is the state every client starts in and most stay in: nothing forwards the port.
    mappedExternalPort: Int? = null,
    dhtNodes: Int?,
    heapUsedBytes: Long,
    heapMaxBytes: Long,
    sessionError: String? = null,
    details: DetailsState? = null,
    adding: AddTorrentState? = null,
    settings: SettingsState? = null,
    removing: RemoveState? = null,
    /**
     * Every torrent, which is not always [rows].
     *
     * The status bar counts these and the table draws those: a filter is a question about the list,
     * and a status line that answered it would tell somebody with sixteen torrents that they have
     * three.
     */
    allRows: List<TorrentRowModel> = rows,
    filter: String = "",
    /** Files hovering over the window right now, by name. Empty means nothing is being dragged. */
    dropping: List<String> = emptyList(),
    /** A magnet noticed on the clipboard when the window came back into focus. */
    clipboardMagnet: String? = null,
    detailsWidth: Dp = Details.width,
    sort: SortOrder = SortOrder(),
    /**
     * A remembered torrent the client could not open, as its name and what is wrong with it.
     *
     * Its row is already in [rows], drawn in `Error`, which is what "says so rather than
     * disappearing" means. This is the other half: *why*. A row that says `Error` and nothing else
     * asks a person to guess between a deleted file, a damaged one and a bug, and the answer is
     * sitting in the exception the read threw
     * ([B-81](../../../../../../../../docs/backlog/B-81-the-torrent-list-survives-a-restart.md)).
     */
    unopenable: Pair<String, String>? = null,
    /** A magnet no torrent came for, and what the swarm said, for the same reason (B-234). */
    unfetched: Pair<String, String>? = null,
    /** The client's own limits, for the status bar (B-151). */
    limits: SetLimits = SetLimits(),
): MainWindowState =
    MainWindowState(
        torrents = rows,
        sort = sort,
        details = details,
        adding = adding,
        settings = settings,
        removing = removing,
        hiddenByFilter = allRows.size - rows.size,
        dropping = dropping,
        clipboardMagnet = clipboardMagnet,
        detailsWidth = detailsWidth,
        status =
            statusOf(
                allRows,
                rates,
                listenPort,
                mappedExternalPort,
                dhtNodes,
                heapUsedBytes,
                heapMaxBytes,
                limits,
            ),
        // What Pause and Resume may do is decided by the row that is selected, so the bar is built
        // from the list rather than defaulted and left.
        toolbar =
            ToolbarState(filter = filter).let { bar ->
                val row = rows.firstOrNull { it.selected }
                bar.forSelection(row?.state, isTorrent = row?.isTorrent != false)
            },
        // A live session that has gone wrong comes first: it is the one still costing bandwidth.
        degradedSummary =
            sessionError?.let {
                if (rows.size == 1) "${rows.first().name} is degraded." else "One session is degraded."
            } ?: unopenable?.let { (name, _) -> "$name could not be opened." }
                ?: unfetched?.let { (name, _) -> "$name could not be fetched." },
        degradedDetail = sessionError ?: (unopenable ?: unfetched)?.second.orEmpty(),
    )
