package io.github.youndie.kachok.remote.android

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteApp
import io.github.youndie.kachok.remote.RemoteModel
import io.github.youndie.kachok.remote.net.AndroidLocalNetwork
import io.github.youndie.kachok.remote.net.BackendClient
import io.github.youndie.kachok.remote.net.LoggedBackend
import io.github.youndie.kachok.remote.pairing.AndroidPairingStore
import io.github.youndie.kachok.remote.pairing.SystemScanner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * The phone's app in an activity, edge to edge. What the phone is doing lives as long as this does: turning
 * it, or changing its language, does not make another one (the manifest says so).
 */
class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var answer = CompletableDeferred<Boolean>()
    private val question = registerForActivityResult(RequestPermission()) { answer.complete(it) }

    private lateinit var client: BackendClient
    private lateinit var model: RemoteModel

    override fun onCreate(savedInstanceState: Bundle?) {
        // Said and not left to the phone's own light or dark: the app is dark on both, and the default
        // draws the clock in black on it.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        val localNetwork =
            AndroidLocalNetwork(this) { permission ->
                answer = CompletableDeferred()
                question.launch(permission)
                answer.await()
            }
        client = BackendClient(localNetwork)
        model =
            RemoteModel(
                LoggedBackend(client),
                AndroidPairingStore(this),
                SystemScanner(this).apply { fetch() },
                localNetwork,
                phoneName(),
                scope,
            )
        setContent {
            val state by model.state.collectAsState()
            BackHandler(state.goesBack) { model.act(RemoteAction.Back) }
            RemoteApp(model)
        }
    }

    override fun onStart() {
        super.onStart()
        model.setInSight(true)
    }

    override fun onStop() {
        model.setInSight(false)
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        client.close()
        super.onDestroy()
    }

    /** What its owner called it, and the model where nobody did. */
    private fun phoneName(): String =
        Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL
}
