package io.github.youndie.kachok.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import io.github.youndie.kachok.remote.adding.chooseFile
import io.github.youndie.kachok.remote.net.BackendClient
import io.github.youndie.kachok.remote.net.LocalNetwork
import io.github.youndie.kachok.remote.pairing.BrowserPairingStore
import io.github.youndie.kachok.remote.pairing.Scanner
import io.github.youndie.kachok.remote.pairing.ServedFrom
import io.github.youndie.kachok.remote.pairing.browserName
import io.github.youndie.kachok.remote.theme.RemoteColours
import kotlinx.coroutines.MainScope

/** The page that the computer serves: the phone's app, for the computer it came from (research D22). */
@OptIn(ExperimentalComposeUiApi::class)
public fun main() {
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
    ComposeViewport {
        Box(Modifier.fillMaxSize().background(RemoteColours.surface), Alignment.TopCenter) {
            Box(Modifier.widthIn(max = WIDEST).fillMaxHeight()) { RemoteApp(model, device = "browser") }
        }
    }
}

/** The screens are drawn for a phone. Wider than this, a name and its figures are too far apart to be read as one row. */
private val WIDEST = 640.dp
