package io.github.youndie.kachok.remote

import androidx.compose.runtime.Composable
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.RemoteState.Tab
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.list
import io.github.youndie.kachok.wire.FileState
import io.github.youndie.kachok.wire.PeerState
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.TrackerState
import io.github.youndie.viddik.annotations.ViddikScreenshot

/** One torrent's page. The first five are the canvas's; what it describes and does not draw comes after them. */
@ViddikScreenshot(name = "Files", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsFiles(): Unit = Page(SINTEL)

@ViddikScreenshot(name = "Peers", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsPeers(): Unit = Page(DEBIAN, Tab.PEERS)

@ViddikScreenshot(name = "Trackers", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsTrackers(): Unit = Page(DEBIAN, Tab.TRACKERS)

@ViddikScreenshot(name = "Error", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsError(): Unit = Page(ARCH)

@ViddikScreenshot(name = "Gone", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsGone(): Unit = Page(ARCH, isGone = true)

@ViddikScreenshot(name = "Stale", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsStale(): Unit = Page(DEBIAN, Tab.PEERS, standing = Standing.UNANSWERED)

@ViddikScreenshot(name = "Lost", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsLost(): Unit = Page(ARCH, standing = Standing.UNANSWERED, isLost = true)

@ViddikScreenshot(name = "Refused", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsRefused(): Unit = Page(DEBIAN, answer = Answer("no torrent here has this hash"))

@ViddikScreenshot(name = "NoPeers", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsNoPeers(): Unit = Page(SINTEL, Tab.PEERS)

@ViddikScreenshot(name = "NoTrackers", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsNoTrackers(): Unit = Page(SINTEL, Tab.TRACKERS)

@ViddikScreenshot(name = "Paused", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsPaused(): Unit = Page(LECTURES)

@ViddikScreenshot(name = "Checking", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsChecking(): Unit = Page(FEDORA)

@ViddikScreenshot(name = "Sent", group = "TorrentDetails", width = 390, height = 844)
@Composable
internal fun TorrentDetailsSent(): Unit = Page(DEBIAN, waiting = listOf(Request.Pause(DEBIAN)))

@Composable
private fun Page(
    infoHash: String,
    tab: Tab = Tab.FILES,
    isGone: Boolean = false,
    standing: Standing = Standing.CONNECTED,
    isLost: Boolean = false,
    answer: Answer? = null,
    waiting: List<Request> = emptyList(),
) {
    val isCurrent = standing == Standing.CONNECTED
    RemoteApp(
        RemoteState.Client(
            name = "study-pc",
            address = "192.168.0.20:6890",
            standing = standing,
            isLost = isLost,
            details = RemoteState.Details(infoHash, tab, isGone),
            list = OPENED.list(isCurrent),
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
private const val FEDORA = "fe"

private fun file(
    path: String,
    gibibytes: Double,
    percent: Int,
    wanted: Boolean = true,
) = FileState(path, (gibibytes * GIB).toLong(), (gibibytes * GIB * (percent + 0.1) / 100).toLong(), wanted)

private fun peer(
    address: String,
    client: String,
    mebibytes: Double = 0.0,
) = PeerState(address, client, downBytesPerSecond = (mebibytes * MIB).toLong())

/**
 * The canvas's sample data (B-206). It draws eight of the thirty-one peers, those of no rate in an order that is not by
 * address, which its own note asks for: `Peers` differs there.
 */
private val OPENED =
    Snapshot(
        listOf(
            torrent(
                SINTEL,
                "Sintel-2010-1080p-DCP.tar",
                12.4,
                0,
                up = 1.1,
                downloaded = 8.301,
                isComplete = true,
                files =
                    listOf(
                        file("Sintel/reel_1.mxf", 4.1, 100),
                        file("Sintel/reel_2.mxf", 4.2, 100),
                        file("Sintel/audio.mxf", 4.1, 0, wanted = false),
                    ),
            ),
            torrent(
                DEBIAN,
                "debian-13.1.0-amd64-DVD-1.iso",
                3.9,
                42,
                down = 4.3,
                up = 812 / 1024.0,
                files = listOf(file("debian-13.1.0-amd64-DVD-1.iso", 3.9, 42)),
                peers =
                    listOf(
                        peer("192.0.2.200:40112", "libtorrent 2.0", 0.8),
                        peer("198.51.100.4:6881", "Transmission 4.1", 1.6),
                        peer("203.0.113.17:51413", "qBittorrent 5.1", 1.9),
                        PeerState("[2001:db8:85a3::8a2e:370:7334]:51413", "qBittorrent 5.1"),
                        PeerState("203.0.113.88:6889", ""),
                        PeerState("198.51.100.61:16881", "Deluge 2.2"),
                        PeerState("192.0.2.45:51820", "Transmission 4.0"),
                        PeerState("203.0.113.140:6881", "qBittorrent 5.0"),
                    ) + List(23) { PeerState("203.0.113.${it + 200}:6881", "qBittorrent 5.0") },
                trackers =
                    listOf(
                        TrackerState("udp://tracker.example.org:6969", "Working"),
                        TrackerState("http://tracker.example.net/announce", "Failed", "Connection refused"),
                        TrackerState("udp://open.example.com:1337", "NotTried"),
                    ),
            ),
            torrent(
                LECTURES,
                "Лекции по алгоритмам 2024",
                2.1,
                68,
                paused = true,
                files = listOf(file("Лекции/01 — введение.mp4", 1.1, 100), file("Лекции/02 — сортировки.mp4", 1.0, 33)),
            ),
            torrent(
                ARCH,
                "archlinux-2026.09.01-x86_64.iso",
                1.3,
                17,
                downloaded = 0.2211,
                error = "No space left on device",
                files = listOf(file("archlinux-2026.09.01-x86_64.iso", 1.3, 17)),
            ),
            torrent(
                FEDORA,
                "fedora-workstation-45-x86_64.iso",
                2.4,
                0,
                verified = 310,
                files = listOf(file("fedora-workstation-45-x86_64.iso", 2.4, 26)),
            ),
        ),
    )
