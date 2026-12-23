package io.github.youndie.kachok.remote

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application

/** The phone's app on a desk, at the size its fixtures are drawn: `./gradlew :remote:run`. */
public fun main(): Unit =
    application {
        Window(
            onCloseRequest = ::exitApplication,
            state = WindowState(size = DpSize(390.dp, 844.dp)),
            title = "kachok remote",
        ) {
            RemoteApp()
        }
    }
