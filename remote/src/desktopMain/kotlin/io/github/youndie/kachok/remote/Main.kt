package io.github.youndie.kachok.remote

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import io.github.youndie.kachok.remote.net.BackendClient
import io.github.youndie.kachok.remote.net.LocalNetwork
import io.github.youndie.kachok.remote.pairing.PairingStore
import io.github.youndie.kachok.remote.pairing.Scanner

/** The phone's app on a desk, at the size its fixtures are drawn: `./gradlew :remote:run`. It forgets when it is closed. */
public fun main(): Unit =
    application {
        val scope = rememberCoroutineScope()
        val model =
            remember {
                RemoteModel(
                    BackendClient(),
                    PairingStore.InMemory(),
                    Scanner { Scanner.Scan.NoScanner },
                    LocalNetwork.Open,
                    picker = {},
                    phone = "kachok on a desk",
                    scope = scope,
                ).apply { setInSight(true) }
            }
        Window(
            onCloseRequest = ::exitApplication,
            state = WindowState(size = DpSize(390.dp, 844.dp)),
            title = "kachok remote",
        ) {
            RemoteApp(model)
        }
    }
