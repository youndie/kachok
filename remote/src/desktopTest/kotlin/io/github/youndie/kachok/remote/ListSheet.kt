package io.github.youndie.kachok.remote

import androidx.compose.runtime.Composable
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.list
import io.github.youndie.kachok.wire.FetchState
import io.github.youndie.kachok.wire.FileState
import io.github.youndie.kachok.wire.PeerState
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.TorrentState
import io.github.youndie.kachok.wire.TrackerState
import io.github.youndie.viddik.annotations.ViddikScreenshot

/** One picture for each state of `screen-torrents`, with its sample data. */
@ViddikScreenshot(name = "Connecting", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsConnecting(): Unit = Sheet(snapshot = null)

@ViddikScreenshot(name = "Empty", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsEmpty(): Unit = Sheet(Snapshot())

@ViddikScreenshot(name = "Content", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsContent(): Unit = Sheet()

@ViddikScreenshot(name = "Stale", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsStale(): Unit = Sheet(standing = Standing.UNANSWERED)

@ViddikScreenshot(name = "NotPermitted", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsNotPermitted(): Unit = Sheet(standing = Standing.NOT_PERMITTED)

@ViddikScreenshot(name = "Lost", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsLost(): Unit = Sheet(standing = Standing.UNANSWERED, isLost = true)

@ViddikScreenshot(name = "RowActions", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsRowActions(): Unit = Sheet(over = Over.Actions(SINTEL))

@ViddikScreenshot(name = "RemoveDialog", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsRemoveDialog(): Unit = Sheet(over = Over.Removing(SINTEL, withData = true))

@ViddikScreenshot(name = "Refused", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsRefused(): Unit = Sheet(answer = Answer("this set already has debian-13.1.0-amd64-DVD-1.iso"))

// What the canvas describes and does not draw.

@ViddikScreenshot(name = "MagnetFailed", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsMagnetFailed(): Unit = Sheet(over = Over.Actions(FAILED))

@ViddikScreenshot(name = "MagnetNamed", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsMagnetNamed(): Unit =
    Sheet(
        Snapshot(fetching = listOf(FetchState(FETCHED, name = "Большой архив (1994)"))),
        over = Over.Actions(FETCHED),
    )

@ViddikScreenshot(name = "PausedActions", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsPausedActions(): Unit = Sheet(over = Over.Actions(LECTURES))

@ViddikScreenshot(name = "RemoveKeeping", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsRemoveKeeping(): Unit = Sheet(over = Over.Removing(LECTURES, withData = false))

@ViddikScreenshot(name = "RemoveMagnet", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsRemoveMagnet(): Unit =
    Sheet(standing = Standing.UNANSWERED, over = Over.Removing(FETCHED, withData = false))

@ViddikScreenshot(name = "Forgetting", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsForgetting(): Unit = Sheet(over = Over.Forgetting)

@ViddikScreenshot(name = "Sent", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsSent(): Unit =
    Sheet(
        waiting =
            listOf(Request.Pause(DEBIAN), Request.Resume(LECTURES), Request.Remove(FAILED), Request.Pause(ARCH)),
    )

@ViddikScreenshot(name = "Unanswered", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsUnanswered(): Unit =
    Sheet(
        standing = Standing.UNANSWERED,
        answer = Answer("The computer did not answer.", Request.Pause(DEBIAN), isNone = true),
    )

@ViddikScreenshot(name = "NotPermittedYet", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsNotPermittedYet(): Unit = Sheet(snapshot = null, standing = Standing.NOT_PERMITTED)

@ViddikScreenshot(name = "NotReady", group = "Torrents", width = 390, height = 844)
@Composable
internal fun TorrentsNotReady(): Unit =
    Sheet(snapshot = null, standing = Standing.UNANSWERED, said = "this client is not ready yet; try again in a moment")

@Composable
private fun Sheet(
    snapshot: Snapshot? = SAMPLE,
    standing: Standing = Standing.CONNECTED,
    isLost: Boolean = false,
    over: Over? = null,
    answer: Answer? = null,
    waiting: List<Request> = emptyList(),
    said: String? = null,
) {
    val isCurrent = snapshot != null && standing == Standing.CONNECTED
    RemoteApp(
        RemoteState.Client(
            name = "study-pc",
            address = "192.168.0.20:6890",
            standing = standing,
            said = said,
            isLost = isLost,
            over = over,
            list = snapshot?.list(isCurrent),
            takesCommands = isCurrent,
            isOutOfDate = !isCurrent,
            waiting = waiting,
            answer = answer,
        ),
    ) {}
}

private const val SINTEL = "51"
private const val DEBIAN = "de"
private const val LECTURES = "1e"
private const val ARCH = "a4"
private const val FETCHED = "e4f2c1a9d3b75a08e6614fbd2709c83a11f76f08"
private const val FAILED = "7c1d09b2e88f43a6150cd97e3bb42f6a58d1a93e"
internal const val MIB = 1024L * 1024
internal const val GIB = 1024 * MIB

/** The rows of the canvas, which has its sample data from B-206. */
private val SAMPLE =
    Snapshot(
        torrents =
            listOf(
                torrent(DEBIAN, "debian-13.1.0-amd64-DVD-1.iso", 3.9, 42, down = 4.3, up = 812 / 1024.0),
                torrent(SINTEL, "Sintel-2010-1080p-DCP.tar", 12.4, 0, up = 1.1, downloaded = 8.301, isComplete = true),
                torrent(LECTURES, "Лекции по алгоритмам 2024", 2.1, 68, paused = true),
                torrent("fe", "fedora-workstation-45-x86_64.iso", 2.4, 0, verified = 310),
                torrent(ARCH, "archlinux-2026.09.01-x86_64.iso", 1.3, 17, error = "No space left on device"),
                torrent("0b", "ubuntu-26.10-desktop-amd64.iso", 5.8, 0, queued = true),
            ),
        fetching =
            listOf(
                FetchState(FETCHED),
                FetchState(
                    FAILED,
                    failure =
                        "no peer answered with the metadata within 1m: 0 of 0 tracker(s) answered, the DHT found " +
                            "14 peer(s); 14 peer(s) dialled, 14 unreachable",
                ),
            ),
    )

internal fun torrent(
    infoHash: String,
    name: String,
    gibibytes: Double,
    percent: Int,
    down: Double = 0.0,
    up: Double = 0.0,
    downloaded: Double = gibibytes * (percent + 0.1) / 100,
    verified: Int = 0,
    paused: Boolean = false,
    queued: Boolean = false,
    isComplete: Boolean = false,
    error: String? = null,
    files: List<FileState> = emptyList(),
    peers: List<PeerState> = emptyList(),
    trackers: List<TrackerState> = emptyList(),
) = TorrentState(
    infoHash,
    name,
    totalLength = (gibibytes * GIB).toLong(),
    pieceCount = 1150,
    downloaded = (downloaded * GIB).toLong(),
    verifiedPieces = verified,
    verifyingOf = if (verified == 0) 0 else 1150,
    downBytesPerSecond = (down * MIB).toLong(),
    upBytesPerSecond = (up * MIB).toLong(),
    paused = paused,
    queued = queued,
    isComplete = isComplete,
    sessionError = error,
    files = files,
    peers = peers,
    trackers = trackers,
)
