package io.github.youndie.kachok.remote

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.client.Limit
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.list
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.viddik.annotations.ViddikScreenshot

/** The page of the computer itself: the three states of the canvas, and what it only describes. */
@ViddikScreenshot(name = "Content", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientContent(): Unit = Client()

@ViddikScreenshot(name = "Editing", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientEditing(): Unit = Client(editing(Limit.DOWNLOAD, "5120"))

@ViddikScreenshot(name = "ForgetDialog", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientForgetDialog(): Unit = Client(Over.Forgetting)

@ViddikScreenshot(name = "EditingNone", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientEditingNone(): Unit = Client(editing(Limit.UPLOAD, ""))

@ViddikScreenshot(name = "EditingActive", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientEditingActive(): Unit = Client(editing(Limit.ACTIVE, "3"))

@ViddikScreenshot(name = "Sending", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientSending(): Unit = Client(editing(Limit.DOWNLOAD, "10240"), waiting = listOf(SENT))

@ViddikScreenshot(name = "Refused", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientRefused(): Unit =
    Client(
        editing(Limit.DOWNLOAD, "10240"),
        answer = Answer("this client is not ready yet; try again in a moment", SENT),
    )

@ViddikScreenshot(name = "Unanswered", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientUnanswered(): Unit =
    Client(
        editing(Limit.DOWNLOAD, "10240"),
        standing = Standing.UNANSWERED,
        answer = Answer("The computer did not answer.", SENT, isNone = true),
    )

@ViddikScreenshot(name = "Stale", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientStale(): Unit = Client(standing = Standing.UNANSWERED)

@ViddikScreenshot(name = "Lost", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientLost(): Unit = Client(standing = Standing.UNANSWERED, isLost = true)

@ViddikScreenshot(name = "NotHeardYet", group = "RemoteClient", width = 390, height = 844)
@Composable
internal fun RemoteClientNotHeardYet(): Unit = Client(snapshot = null, standing = Standing.CONNECTING)

@Composable
private fun Client(
    over: Over? = null,
    snapshot: Snapshot? = SAMPLE,
    standing: Standing = Standing.CONNECTED,
    isLost: Boolean = false,
    waiting: List<Request> = emptyList(),
    answer: Answer? = null,
) {
    val isCurrent = standing == Standing.CONNECTED
    RemoteApp(
        RemoteState.Client(
            name = "study-pc",
            address = "192.168.0.20:6890",
            standing = standing,
            isLost = isLost,
            isAboutIt = true,
            over = over,
            list = snapshot?.list(isCurrent),
            takesCommands = isCurrent,
            isOutOfDate = !isCurrent,
            waiting = waiting,
            answer = answer,
        ),
    ) {}
}

private fun editing(
    limit: Limit,
    typed: String,
) = Over.Editing(limit, TextFieldState(typed), SENT)

private val SENT = Request.SetLimits(downloadBytesPerSecond = 10 * MIB)
private val SAMPLE = Snapshot(downloadLimitBytesPerSecond = 5 * MIB, maxActiveDownloads = 3)
