package io.github.youndie.kachok.remote

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import io.github.youndie.kachok.remote.pairing.ManualScreen
import io.github.youndie.kachok.remote.theme.RemoteTheme
import io.github.youndie.viddik.annotations.ViddikScreenshot

/** One picture for each state of `screen-pairing`, with its sample data. */
@ViddikScreenshot(name = "Welcome", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingWelcome(): Unit = Sheet(RemoteState.Welcome())

@ViddikScreenshot(name = "Manual", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingManual(): Unit = Typed(said = null)

@ViddikScreenshot(name = "Connecting", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingConnecting(): Unit = Sheet(RemoteState.Connecting(WHERE))

@ViddikScreenshot(name = "Refused", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingRefused(): Unit = Sheet(RemoteState.Refused("this code has expired; show a new one"))

@ViddikScreenshot(name = "Unreachable", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingUnreachable(): Unit = Sheet(RemoteState.Unreachable(WHERE))

/** What the canvas describes and does not draw. */
@ViddikScreenshot(name = "Again", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingAgain(): Unit = Sheet(RemoteState.Welcome("this device is no longer paired"))

@ViddikScreenshot(name = "OldKept", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingOldKept(): Unit = Sheet(RemoteState.Welcome(goesBack = true))

@ViddikScreenshot(name = "NotScanned", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingNotScanned(): Unit = Typed("That code is not kachok's. Type in what the computer shows.")

@ViddikScreenshot(name = "NotPermitted", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingNotPermitted(): Unit = Sheet(RemoteState.Unreachable(WHERE, isPermitted = false))

/** The three that only a page in a browser has, and that no canvas draws. */
@ViddikScreenshot(name = "Code", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingCode(): Unit = Sheet(RemoteState.Code())

@ViddikScreenshot(name = "CodeAgain", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingCodeAgain(): Unit = Sheet(RemoteState.Code("this device is no longer paired"))

@ViddikScreenshot(name = "CodeOldKept", group = "Pairing", width = 390, height = 844)
@Composable
internal fun PairingCodeOldKept(): Unit = Sheet(RemoteState.Code(goesBack = true))

private const val WHERE = "192.168.0.20:6890"

@Composable
private fun Sheet(state: RemoteState): Unit = RemoteApp(state) {}

@Composable
private fun Typed(said: String?): Unit =
    RemoteTheme { ManualScreen(RemoteState.Manual(said), TextFieldState(WHERE), TextFieldState("K7Q2-M4XD")) {} }
