package io.github.youndie.kachok.cli.serve

import io.github.youndie.kachok.control.configDirectory
import io.github.youndie.kachok.control.remote.HomeNetwork
import io.github.youndie.kachok.control.remote.RemoteAccess
import io.github.youndie.kachok.control.remote.RemoteListener
import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.control.socket.WebSocketServer
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.runtime.SetOptions
import io.github.youndie.kachok.engine.runtime.TorrentSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.nio.file.Path

/**
 * The headless client as a backend: an engine with a socket on it and no window
 * ([B-40](../../../../../../../../docs/backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md)).
 *
 * A browser cannot be a BitTorrent peer — no TCP, no UDP, research Risk 4 — so the browser build of
 * the UI is a client of *this*, and the desktop build runs the same engine in-process. One engine,
 * two front ends, and the difference between them is a socket.
 *
 * The socket is on loopback with no authentication, which is the owner's decision; the `--origin`
 * option is what makes "loopback" mean "not any page on the internet", and it is spelled out in
 * [WebSocketServer].
 *
 * `--remote` opens a second socket beside it for the phones of the home network, which asks everybody
 * who they are ([B-200](../../../../../../../../../docs/backlog/B-200-serve-remote-prints-how-to-pair.md)).
 */
internal object Serve {
    const val EXIT_FAILED: Int = 1

    fun run(
        options: ServeOptions,
        out: Appendable,
        err: Appendable,
        config: Path = configDirectory(),
        isTerminal: Boolean = System.console()?.isTerminal == true,
        addresses: () -> List<String> = HomeNetwork::addresses,
    ): Int =
        runBlocking {
            val dispatchers = EngineDispatchers()
            val scope = CoroutineScope(coroutineContext + dispatchers.io + SupervisorJob())
            val set =
                TorrentSet(
                    dispatchers = dispatchers,
                    scope = scope,
                    options = SetOptions(port = options.peerPort, dht = options.dht),
                    onBindFailure = { err.appendLine("kachok: $it") },
                )
            val backend = Backend(set = set, scope = scope, directory = options.directory)
            val server =
                WebSocketServer(
                    port = options.port,
                    allowedOrigins = options.allowedOrigins,
                    onConnection = backend::connected,
                )
            var remotes: RemoteListener? = null
            try {
                server.start()
                backend.start()
                out.appendLine("kachok: serving ws://127.0.0.1:${server.port}")
                out.appendLine("kachok: peers on port ${set.listenPort}, saving to ${options.directory}")
                if (options.allowedOrigins.isEmpty()) {
                    out.appendLine(
                        "kachok: no --origin given, so no browser page may connect; " +
                            "non-browser clients still can",
                    )
                } else {
                    out.appendLine("kachok: pages may connect from ${options.allowedOrigins.joinToString(", ")}")
                }
                if (options.remote) {
                    val access = RemoteAccess(config)
                    remotes =
                        try {
                            access.listen(scope) { backend }
                        } catch (taken: java.io.IOException) {
                            err
                                .appendLine(
                                    "kachok: remotes cannot connect to port ${access.identity.port}: ${taken.message}",
                                )
                            return@runBlocking EXIT_FAILED
                        }
                    printHowToPair(access, addresses(), out, isTerminal)
                }
                // Until it is killed. A backend has no completion condition — that is the whole
                // difference between it and `download`.
                awaitCancellation()
            } catch (failed: java.io.IOException) {
                err.appendLine("kachok: cannot serve: ${failed.message}")
                EXIT_FAILED
            } finally {
                backend.stop()
                remotes?.close()
                server.close()
                set.close()
                scope.cancel()
                dispatchers.close()
            }
        }

    private fun printHowToPair(
        access: RemoteAccess,
        addresses: List<String>,
        out: Appendable,
        isTerminal: Boolean,
    ) {
        if (addresses.isEmpty()) {
            out
                .appendLine(
                    "kachok: this computer is on no network a phone could reach it by, so there is no code to show",
                )
            return
        }
        val code = access.codes.show()
        PairingPrint
            .into(out)
            .append(PairingPrint.text(addresses, access.link(code, addresses), code, inColour = isTerminal))
    }
}

class ServeOptions(
    val directory: Path,
    /** The WebSocket port. Zero asks the operating system, and the line it prints says which. */
    val port: Int,
    val peerPort: Int?,
    val dht: Boolean,
    /**
     * Origins a *page* may connect from, and nothing else changes with it.
     *
     * Empty means no page at all, which is the safe default for a socket with no authentication:
     * somebody who wants the browser build says which address they are serving it from.
     */
    val allowedOrigins: Set<String>,
    /** Whether the phones of the home network may connect too, at a port of their own ([RemoteAccess]). */
    val remote: Boolean = false,
)

/** `mcp`'s options ([B-108](../../../../../../../../docs/backlog/B-108-an-mcp-server-for-agents.md)). */
class McpOptions(
    val directory: Path,
    val peerPort: Int?,
    val dht: Boolean,
    /**
     * Build an engine in this process even where a client is already running
     * ([B-117](../../../../../../../../docs/backlog/B-117-one-client-for-the-window-and-the-agent.md)).
     *
     * The default is to attach to that client instead, which is what makes an agent and a person
     * one client. This is the way back to a second engine, and it is asked for by name because
     * every reason to want one — a test that must not touch the developer's own window, a
     * download directory that has to be this one — is a reason somebody knows and the command
     * cannot guess.
     */
    val standalone: Boolean = false,
    /**
     * Trackers added to every magnet this server fetches, from `--extra-tracker` (B-135). Kept on a
     * torrent only when it turns out not to be private.
     */
    val extraTrackers: List<String> = emptyList(),
    /**
     * The options named on this command line that the running client decides instead, in the
     * spelling they were given.
     *
     * Kept so the relay can say which words it is ignoring. Empty in `--standalone`, where every
     * one of them is obeyed.
     */
    val overridden: Set<String> = emptySet(),
)
