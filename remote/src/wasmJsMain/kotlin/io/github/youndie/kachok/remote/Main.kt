package io.github.youndie.kachok.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import io.github.youndie.kachok.remote.adding.BrowserLine
import io.github.youndie.kachok.remote.adding.chooseFile
import io.github.youndie.kachok.remote.net.BackendClient
import io.github.youndie.kachok.remote.net.LocalNetwork
import io.github.youndie.kachok.remote.pairing.BrowserPairingStore
import io.github.youndie.kachok.remote.pairing.Scanner
import io.github.youndie.kachok.remote.pairing.ServedFrom
import io.github.youndie.kachok.remote.pairing.browserName
import io.github.youndie.kachok.remote.theme.BrowserWords
import io.github.youndie.kachok.remote.theme.LocalForeignWords
import io.github.youndie.kachok.remote.theme.LocalLineInput
import io.github.youndie.kachok.remote.theme.RemoteColours
import kotlinx.coroutines.MainScope

/** The page that the computer serves: the phone's app, for the computer it came from (research D22). */
public fun main() {
    // Safari lets a page run behind a question of its own, freezes it, and loads it again: the code was out of the address by
    // then and spent. A tab opened behind the others has the same time to lose it.
    whenFirstSeen(::start)
}

@OptIn(ExperimentalComposeUiApi::class)
private fun start() {
    val served = ServedFrom.of(takeAddress(), hostname(), port())
    lateinit var model: RemoteModel
    val scope = MainScope()
    model =
        RemoteModel(
            BackendClient(),
            BrowserPairingStore(),
            Scanner { Scanner.Scan.NoScanner },
            LocalNetwork.Open,
            picker = { chooseFile { model.choose(it) } },
            phone = browserName(userAgent()),
            scope = scope,
            served = served,
        )
    whenSeen { model.setInSight(it) }
    BrowserBack(model, scope)
    val words = BrowserWords()
    ComposeViewport {
        Box(Modifier.fillMaxSize().background(RemoteColours.surface).withoutTextMenu(), Alignment.TopCenter) {
            Box(Modifier.widthIn(max = WIDEST).fillMaxHeight()) {
                CompositionLocalProvider(LocalLineInput provides BrowserLine, LocalForeignWords provides words) {
                    RemoteApp(model, device = "browser")
                }
            }
        }
    }
}

/** The screens are drawn for a phone. Wider than this, a name and its figures are too far apart to be read as one row. */
private val WIDEST = 640.dp

/**
 * A right click on a text field is not Compose's: over a cleartext address its menu has no *Paste*, and *Escape* would close it and
 * the page under it at once. A row still hears the click, because it does not ask whether somebody has used it.
 */
private fun Modifier.withoutTextMenu(): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.buttons.isSecondaryPressed) event.changes.forEach { it.consume() }
            }
        }
    }
