package io.github.youndie.kachok.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import io.github.youndie.kachok.remote.adding.AddScreen
import io.github.youndie.kachok.remote.client.ClientScreen
import io.github.youndie.kachok.remote.details.DetailsScreen
import io.github.youndie.kachok.remote.list.ListScreen
import io.github.youndie.kachok.remote.pairing.CodeScreen
import io.github.youndie.kachok.remote.pairing.ConnectingScreen
import io.github.youndie.kachok.remote.pairing.ManualScreen
import io.github.youndie.kachok.remote.pairing.RefusedScreen
import io.github.youndie.kachok.remote.pairing.UnreachableScreen
import io.github.youndie.kachok.remote.pairing.WelcomeScreen
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.RemoteTheme

/** The phone's app: whichever page [model] is on. [device] is what it calls the thing it runs on. */
@Composable
public fun RemoteApp(
    model: RemoteModel,
    device: String = "phone",
) {
    val state by model.state.collectAsState()
    CompositionLocalProvider(LocalDevice provides device) { RemoteApp(state, model::act) }
}

/** "This phone will have to be paired again": the remote is in a browser too. */
internal val LocalDevice: ProvidableCompositionLocal<String> = staticCompositionLocalOf { "phone" }

@Composable
internal fun RemoteApp(
    state: RemoteState,
    onAction: (RemoteAction) -> Unit,
) {
    // Above the page they are typed on, so that they are still there after an answer that was a refusal.
    val address = rememberTextFieldState()
    val code = rememberTextFieldState()
    if (state is RemoteState.Client) LaunchedEffect(Unit) { code.clearText() }
    RemoteTheme {
        when (state) {
            RemoteState.Starting -> {
                Box(Modifier.fillMaxSize().background(RemoteColours.surface))
            }

            is RemoteState.Welcome -> {
                WelcomeScreen(state, onAction)
            }

            is RemoteState.Manual -> {
                ManualScreen(state, address, code, onAction)
            }

            is RemoteState.Code -> {
                CodeScreen(state, code, onAction)
            }

            is RemoteState.Connecting -> {
                ConnectingScreen(state, onAction)
            }

            is RemoteState.Refused -> {
                RefusedScreen(state, onAction)
            }

            is RemoteState.Unreachable -> {
                UnreachableScreen(state, onAction)
            }

            is RemoteState.Client -> {
                val (adding, details) = state.adding to state.details
                when {
                    adding != null -> AddScreen(state, adding, onAction)
                    details != null -> DetailsScreen(state, details, onAction)
                    state.isAboutIt -> ClientScreen(state, onAction)
                    else -> ListScreen(state, onAction)
                }
            }
        }
    }
}
