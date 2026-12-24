package io.github.youndie.kachok.remote

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.adding.Adding
import io.github.youndie.kachok.remote.adding.TorrentFile
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.list
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.viddik.annotations.ViddikScreenshot

/** The page where a torrent is added. The first five are the canvas's; what it describes and does not draw comes after them. */
@ViddikScreenshot(name = "Empty", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentEmpty(): Unit = Page(Adding())

@ViddikScreenshot(name = "Magnet", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentMagnet(): Unit = Page(typed(LINK))

@ViddikScreenshot(name = "File", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentFile(): Unit = Page(Adding(file = DEBIAN))

@ViddikScreenshot(name = "Invalid", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentInvalid(): Unit = Page(typed("https://example.org/file.iso").left())

@ViddikScreenshot(name = "Refused", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentRefused(): Unit =
    Page(Adding(file = DEBIAN), Answer("this set already has debian-13.1.0-amd64-DVD-1.iso", SENT))

@ViddikScreenshot(name = "Sending", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentSending(): Unit = Page(typed(LINK), waiting = listOf(Request.AddMagnet(LINK)))

@ViddikScreenshot(name = "Unanswered", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentUnanswered(): Unit =
    Page(typed(LINK), Answer("The computer did not answer.", SENT, isNone = true))

@ViddikScreenshot(name = "TooLarge", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentTooLarge(): Unit =
    Page(
        Adding(
            file = TorrentFile("Большой архив (1994).torrent", ByteArray(Request.AddTorrent.MAX_BYTES + 1), 7 shl 20),
        ),
    )

@ViddikScreenshot(name = "Unreadable", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentUnreadable(): Unit = Page(Adding(file = TorrentFile("holiday-photos.torrent", null)))

@ViddikScreenshot(name = "NoHash", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentNoHash(): Unit = Page(typed("magnet:?dn=debian").left())

@ViddikScreenshot(name = "Stale", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentStale(): Unit = Page(Adding(file = DEBIAN), standing = Standing.UNANSWERED)

@ViddikScreenshot(name = "Lost", group = "AddTorrent", width = 390, height = 844)
@Composable
internal fun AddTorrentLost(): Unit = Page(typed(LINK), standing = Standing.UNANSWERED, isLost = true)

@Composable
private fun Page(
    adding: Adding,
    answer: Answer? = null,
    waiting: List<Request> = emptyList(),
    standing: Standing = Standing.CONNECTED,
    isLost: Boolean = false,
) {
    val isCurrent = standing == Standing.CONNECTED
    RemoteApp(
        RemoteState.Client(
            name = "study-pc",
            address = "192.168.0.20:6890",
            standing = standing,
            isLost = isLost,
            adding = adding.sent(SENT),
            list = Snapshot().list(isCurrent),
            takesCommands = isCurrent,
            isOutOfDate = !isCurrent,
            waiting = waiting,
            answer = answer,
        ),
    ) {}
}

private fun typed(link: String) = Adding(TextFieldState(link))

private const val LINK =
    "magnet:?xt=urn:btih:e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08&tr=udp%3A%2F%2Ftracker.example.org%3A6969"
private val SENT = Request.AddMagnet(LINK)
private val DEBIAN = TorrentFile("debian-13.1.0-amd64-DVD-1.iso.torrent", ByteArray(148 * 1024))
