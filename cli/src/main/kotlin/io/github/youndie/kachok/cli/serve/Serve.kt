package io.github.youndie.kachok.cli.serve

import io.github.youndie.kachok.cli.Remembered
import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.SingleInstance
import io.github.youndie.kachok.control.configDirectory
import io.github.youndie.kachok.control.mcp.McpKeeper
import io.github.youndie.kachok.control.mcp.McpServer
import io.github.youndie.kachok.control.remote.HomeNetwork
import io.github.youndie.kachok.control.remote.RemoteAccess
import io.github.youndie.kachok.control.remote.RemoteAnswer
import io.github.youndie.kachok.control.remote.RemoteDesk
import io.github.youndie.kachok.control.remote.RemoteListener
import io.github.youndie.kachok.control.remote.RemoteQuestion
import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.control.socket.WebSocketServer
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.runtime.SetOptions
import io.github.youndie.kachok.engine.runtime.TorrentSet
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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
 * With it this process is the machine's one client, as `kachok mcp` is: a phone that is still paired
 * after a restart finds its torrents and its limits there too, and a window that starts gets both
 * ([B-217](../../../../../../../../../docs/backlog/B-217-serve-remote-is-the-machine-s-one-client.md)).
 * Without it, it is a second engine that keeps nothing, and may run beside a window.
 */
internal object Serve {
    const val EXIT_OK: Int = 0
    const val EXIT_FAILED: Int = 1

    fun run(
        options: ServeOptions,
        out: Appendable,
        err: Appendable,
        config: Path = configDirectory(),
        isTerminal: Boolean = System.console()?.isTerminal == true,
        addresses: () -> List<String> = HomeNetwork::addresses,
    ): Int {
        if (!options.remote) return engine(options, out, err, remotes = null)
        val instance = SingleInstance.claim(config, emptyList())
        if (instance == null) {
            err.appendLine(
                "kachok: another kachok is running here, and remotes would see its torrents: " +
                    "turn on Remote control in its window, or stop it first",
            )
            return EXIT_FAILED
        }
        return engine(options, out, err, Remotes(instance, config, isTerminal, addresses))
    }

    /** What `--remote` adds: this process is the machine's client, and phones may ask to be let in. */
    private class Remotes(
        val instance: SingleInstance,
        val config: Path,
        val isTerminal: Boolean,
        val addresses: () -> List<String>,
    )

    private fun engine(
        options: ServeOptions,
        out: Appendable,
        err: Appendable,
        remotes: Remotes?,
    ): Int =
        runBlocking {
            val remembered = remotes?.let { Remembered(it.config, err) }
            val dispatchers = EngineDispatchers()
            val scope = CoroutineScope(coroutineContext + dispatchers.io + SupervisorJob())
            val set =
                TorrentSet(
                    dispatchers = dispatchers,
                    scope = scope,
                    options =
                        remembered?.options(options.peerPort, options.dht)
                            ?: SetOptions(port = options.peerPort, dht = options.dht),
                    onBindFailure = { err.appendLine("kachok: $it") },
                )
            val keeper = remembered?.keeper ?: McpKeeper.NOTHING
            val fetches = Fetches.of(set, scope, dispatchers)
            val backend =
                Backend(
                    set = set,
                    scope = scope,
                    fetches = fetches,
                    directory = { options.directory },
                    keeper = keeper,
                )
            var server: WebSocketServer? = null
            var listener: RemoteListener? = null
            val ended = CompletableDeferred<Unit>()
            val stopped = CountDownLatch(1)
            // A signal is the only end this command has, and there is something to write down now.
            val hook =
                Thread {
                    ended.complete(Unit)
                    stopped.await(STOP_SECONDS, TimeUnit.SECONDS)
                }
            // First of all: a window that asks before this is told that nobody gives way.
            remotes?.instance?.onYield = {
                out.appendLine("kachok: a window was opened and has the torrents now")
                ended.complete(Unit)
            }
            remotes?.instance?.agents =
                SingleInstance.McpSessions { write ->
                    McpServer(set, scope, options.directory, fetches, keeper = keeper, write = write)
                }
            try {
                // The port is taken here, and it may be somebody else's.
                server =
                    WebSocketServer(
                        port = options.port,
                        allowedOrigins = options.allowedOrigins,
                        onConnection = backend::connected,
                    )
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
                if (remotes == null) awaitCancellation()
                val access = RemoteAccess(remotes.config)
                listener =
                    try {
                        access.listen(scope) { backend }
                    } catch (taken: java.io.IOException) {
                        err
                            .appendLine(
                                "kachok: remotes cannot connect to port ${access.identity.port}: ${taken.message}",
                            )
                        return@runBlocking EXIT_FAILED
                    }
                Runtime.getRuntime().addShutdownHook(hook)
                remembered?.open(set, scope, fetches)
                val desk = RemoteDesk(access, listener, remotes.addresses)
                remotes.instance.remotes = desk
                when (val answer = desk.answer(RemoteQuestion.Code)) {
                    is RemoteAnswer.Code -> {
                        PairingPrint.into(out).append(PairingPrint.text(answer, inColour = remotes.isTerminal))
                    }

                    // On no network. The loopback socket has its clients still.
                    is RemoteAnswer.Refused -> {
                        out.appendLine("kachok: ${answer.why}")
                    }

                    else -> {
                        error("a code was asked for")
                    }
                }
                ended.await()
                EXIT_OK
            } catch (failed: java.io.IOException) {
                err.appendLine("kachok: cannot serve: ${failed.message}")
                EXIT_FAILED
            } finally {
                backend.stop()
                listener?.close()
                server?.close()
                if (remotes != null) withContext(NonCancellable) { Remembered.stop(set) }
                set.close()
                // After the port and the list: a window that waits for this takes both.
                remotes?.instance?.close()
                scope.cancel()
                dispatchers.close()
                stopped.countDown()
                dropHook(hook)
            }
        }

    /** Refused when the process is already going down, which is when the hook is what ended this. */
    private fun dropHook(hook: Thread) {
        try {
            Runtime.getRuntime().removeShutdownHook(hook)
        } catch (goingDown: IllegalStateException) {
            // It is running, it has been told, and there is nothing to remove.
        }
    }

    /** Longer than the torrents are given to stop, so what comes after them is done too. */
    private const val STOP_SECONDS = 15L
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
    val remote: Boolean,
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
