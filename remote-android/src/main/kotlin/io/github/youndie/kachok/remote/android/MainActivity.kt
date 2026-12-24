package io.github.youndie.kachok.remote.android

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteApp
import io.github.youndie.kachok.remote.RemoteModel
import io.github.youndie.kachok.remote.adding.readTorrentFile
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
import kotlinx.coroutines.launch

/**
 * The phone's app in an activity, edge to edge. What the phone is doing lives as long as this does: turning
 * it, or changing its language, does not make another one (the manifest says so).
 */
class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var answer = CompletableDeferred<Boolean>()
    private val question = registerForActivityResult(RequestPermission()) { answer.complete(it) }

    /** Every kind of file: not every app that keeps them says `application/x-bittorrent`. */
    private val files =
        registerForActivityResult(OpenDocument()) { uri ->
            if (uri != null) read(uri)
        }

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
                { files.launch(arrayOf("*/*")) },
                phoneName(),
                scope,
                draft = savedInstanceState?.getString(DRAFT),
            )
        // Made anew, it has been taken already.
        if (savedInstanceState == null) take(intent)
        setContent {
            val state by model.state.collectAsState()
            BackHandler(state.goesBack) { model.act(RemoteAction.Back) }
            RemoteApp(model)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** A link or a file that was opened elsewhere on the phone. From the list of recent apps the last one comes once more. */
    private fun take(intent: Intent) {
        val uri = intent.data ?: return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (uri.scheme == "magnet") model.open("$uri") else read(uri)
    }

    private fun read(file: Uri) {
        scope.launch { model.choose(contentResolver.readTorrentFile(file)) }
    }

    override fun onStart() {
        super.onStart()
        model.setInSight(true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        model.draft?.let { outState.putString(DRAFT, it) }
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

    private companion object {
        const val DRAFT = "draft"
    }
}
