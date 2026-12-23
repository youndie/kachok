package io.github.youndie.kachok.remote.net

import android.util.Log
import io.github.youndie.kachok.wire.Reply
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach

/**
 * Says what became of the connection, and each snapshot's number, to the phone's log. Only for who asks:
 * `adb shell setprop log.tag.kachok DEBUG`. No name and no address of anybody is in it.
 */
public class LoggedBackend(
    private val backend: Backend,
) : Backend by backend {
    override fun connection(pairing: Pairing): Flow<Connection> =
        backend.connection(pairing).onEach { if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, it.inWords()) }

    private fun Connection.inWords(): String =
        when (this) {
            is Connection.Connected -> {
                snapshot?.let { "snapshot ${it.sequence}" } ?: "connected"
            }

            is Connection.Answered -> {
                (reply as? Reply.Refused)?.let { "${it.request} refused: ${it.reason}" }
                    ?: "added"
            }

            is Connection.Refused -> {
                "refused: $reason"
            }

            Connection.Connecting -> {
                "connecting"
            }

            Connection.Unanswered -> {
                "unanswered"
            }

            Connection.NotPermitted -> {
                "not permitted"
            }
        }

    private companion object {
        const val TAG = "kachok"
    }
}
