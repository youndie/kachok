package io.github.youndie.kachok.ui.session

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.SingleInstance
import io.github.youndie.kachok.control.addOrSayWhy
import io.github.youndie.kachok.control.begin
import io.github.youndie.kachok.control.expectItsFiles
import io.github.youndie.kachok.control.mcp.McpServer
import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.control.store.StoredTorrent
import io.github.youndie.kachok.control.store.StoredTorrentsKeeper
import io.github.youndie.kachok.control.store.forgetTorrent
import io.github.youndie.kachok.control.store.keepLimits
import io.github.youndie.kachok.control.store.limitsFile
import io.github.youndie.kachok.control.store.loadLimits
import io.github.youndie.kachok.control.store.loadStoredTorrents
import io.github.youndie.kachok.control.store.rememberDirectory
import io.github.youndie.kachok.control.store.rememberPaused
import io.github.youndie.kachok.control.store.rememberPriorities
import io.github.youndie.kachok.control.store.rememberSequential
import io.github.youndie.kachok.control.store.rememberTorrent
import io.github.youndie.kachok.control.store.reopenStored
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.runtime.RuntimeOptions
import io.github.youndie.kachok.engine.runtime.SetLimits
import io.github.youndie.kachok.engine.runtime.SetOptions
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.engine.runtime.fetchMetainfo
import io.github.youndie.kachok.engine.session.FilePriority
import io.github.youndie.kachok.ui.EngineSnapshot
import io.github.youndie.kachok.ui.Pending
import io.github.youndie.kachok.ui.STOP_TICKS
import io.github.youndie.kachok.ui.TICK
import io.github.youndie.kachok.ui.TorrentCommand
import io.github.youndie.kachok.ui.add.AddTorrentState
import io.github.youndie.kachok.ui.allStopped
import io.github.youndie.kachok.ui.deleteQuietly
import io.github.youndie.kachok.ui.details.DetailsTab
import io.github.youndie.kachok.ui.heapUsed
import io.github.youndie.kachok.ui.main.SortOrder
import io.github.youndie.kachok.ui.open
import io.github.youndie.kachok.ui.remove.RemoveState
import io.github.youndie.kachok.ui.torrentAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.nio.file.Path
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration.Companion.seconds

/**
 * Everything the window *is*, held where a window is not.
 *
 * `Client` was 770 lines of composable holding twenty `mutableStateOf` values, ten `LaunchedEffect`s
 * and the engine's whole lifetime. On this desktop that is correct and free — a window's lifetime
 * *is* the process's, so `remember` is exactly the right lifetime — and on Android it is not: a
 * configuration change destroys the composition, and with it the selected row, the open panel, the
 * filter, the sort and the `TorrentSet`
 * ([B-79](../../../../../../../../docs/backlog/B-79-the-windows-state-outlives-its-composition.md)).
 *
 * **The state is kept as `MutableState` objects rather than as `var`s with backing fields**, and
 * that is what makes the composable's body the same text it was: `var selected by model.selected`
 * reads and writes exactly as `var selected by remember { mutableStateOf(…) }` did, so the six
 * hundred lines that use these names did not have to be re-read to be moved. Snapshot state is
 * readable and writable from any thread, so nothing here needs the composition to exist.
 *
 * **What is deliberately not here**: the mapping layer. `windowOf`, `rowOf`, `detailsOf`,
 * `settingsOf`, `addFrom`, `inOrder`, `matches` and `ratesOf` are pure functions of a state and a
 * click, tested without a holder, a dispatcher or a lifetime, and most of this module's tests rest
 * on that. Making them methods would have bought nothing and cost it.
 */

internal class ClientModel(
    /** What the settings file said when the window opened, which is this run's starting point. */
    initialPreferences: Preferences,
    /** Whether the system says this client starts with the computer; the file is not the authority. */
    autostartProblem: String? = null,
    /** Lets paired phones in, or null in a window that never does — which is every test's but its own. */
    val remote: RemoteControl? = null,
) {
    // ---- what the person decided, which is most of what has to survive ----

    val panelOpen: MutableState<Boolean> = mutableStateOf(true)
    val tab: MutableState<DetailsTab> = mutableStateOf(DetailsTab.Overview)
    val pending: MutableState<Pending?> = mutableStateOf(null)

    /**
     * The torrent that is selected, by info hash — not the row it is in.
     *
     * Sorting reorders the rows under the selection, and an index would leave the highlight on a
     * different torrent than the one the person clicked.
     */
    val selected: MutableState<String?> = mutableStateOf(null)
    val removing: MutableState<RemoveState?> = mutableStateOf(null)
    val filter: MutableState<String> = mutableStateOf("")
    val sort: MutableState<SortOrder> = mutableStateOf(SortOrder())
    val settingsOpen: MutableState<Boolean> = mutableStateOf(false)
    val dropping: MutableState<List<String>> = mutableStateOf(emptyList())
    val clipboardMagnet: MutableState<String?> = mutableStateOf(null)

    /**
     * The last magnet this window offered, so returning to it ten times does not offer it ten
     * times. Cleared by dismissing, which is a person saying no to *this* link.
     */
    val offeredMagnet: MutableState<String?> = mutableStateOf(null)
    val pendingDrop: MutableState<Path?> = mutableStateOf(null)
    val preferences: MutableState<Preferences> = mutableStateOf(initialPreferences)
    val autostartProblem: MutableState<String?> = mutableStateOf(autostartProblem)

    // ---- what the engine says ----

    /**
     * What the engine says, sampled on the tick — and nothing else.
     *
     * Everything the *person* decides is above and is read in composition, not folded into this. It
     * used to be otherwise: the whole window state was rebuilt inside the sampling loop, so every
     * click waited up to a second to appear
     * ([B-64](../../../../../../../../docs/backlog/B-64-a-click-waited-for-the-tick.md)).
     */
    val engine: MutableState<EngineSnapshot?> = mutableStateOf(null)

    /**
     * Remembered torrents the client could not open.
     *
     * Not a session and not a magnet, so it is not in [engine]; it is decided once, when the list
     * is read, and never changes after.
     */
    val broken: MutableState<List<StoredTorrent>> = mutableStateOf(emptyList())

    /**
     * Why the last move of a torrent's files did not happen, by info hash, until its next move
     * succeeds. Drawn as a complaint in that torrent's *Overview* (B-134).
     */
    val moveProblems: MutableState<Map<String, String>> = mutableStateOf(emptyMap())

    // ---- the seams between the composition and the engine ----

    /**
     * A dialog runs on the composition and the engine on its own dispatcher, so every one of these
     * is a channel: a click never blocks a frame on a torrent being opened and hashed.
     */
    val accepted: Channel<Pending> = Channel(Channel.UNLIMITED)
    val dhtWanted: Channel<Boolean> = Channel(Channel.CONFLATED)

    /**
     * Conflated: a person dragging a number through 1, 12, 120, 1200 is one final answer, and the
     * three on the way are worth nothing to a running session.
     */
    val retuned: Channel<RuntimeOptions> = Channel(Channel.CONFLATED)

    /** The client's own limits as the settings screen last left them (B-151); conflated likewise. */
    val limited: Channel<SetLimits> = Channel(Channel.CONFLATED)
    val commanded: Channel<TorrentCommand> = Channel(Channel.UNLIMITED)

    /**
     * What could not be added, on its way back into the dialog with the reason
     * ([B-247](../../../../../../../../docs/backlog/B-247-an-add-the-disk-refuses-closes-the-window.md)).
     */
    private val returned: Channel<Pending> = Channel(Channel.UNLIMITED)

    /** Where the last torrent actually went, back from the engine loop. Only the latest is the answer. */
    val saved: Channel<String> = Channel(Channel.CONFLATED)

    /** What the window is being asked to do: stop, and tell whoever asked when it has. */
    val stopping: MutableState<Boolean> = mutableStateOf(false)

    /**
     * **The engine runs in the holder's own scope and not in the window's**, which is the half of
     * this that actually moves the lifetime.
     *
     * Lifting the loop's *body* out of the composable changes nothing on its own: a
     * `LaunchedEffect` in the window is cancelled when the window leaves the composition, so the
     * `TorrentSet` would still die with it. What survives a composition is a scope that is not the
     * composition's (B-79).
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var running: Job? = null

    /**
     * The set this holder is running, or null before [start].
     *
     * Exposed so that the thing the item promises can be *asserted* — that this is the same set
     * after a window has been thrown away and rebuilt — rather than inferred from the rows.
     */
    @Volatile
    var set: TorrentSet? = null
        private set

    /**
     * Whether the window built this holder, and must therefore close it.
     *
     * **Whoever builds the holder closes it.** A window that made its own — which is every test of
     * the window, and a desktop that has no use for the seam yet — takes it down with it, or 209
     * tests would each leak an engine. A window handed one by an application that outlives it
     * leaves it alone, which is the case the item is for.
     */
    var ownedByTheWindow: Boolean = false

    /** Starts the engine once. Calling it again while it runs is what a recomposition does. */
    fun start(
        initial: Path?,
        torrents: Path,
        agents: ((SingleInstance.McpSessions?) -> Unit)? = null,
        onStopped: () -> Unit = {},
    ) {
        if (running?.isActive == true) return
        running = scope.launch { run(initial, torrents, agents, onStopped) }
    }

    /** Takes the engine down. Only the owner calls this; see [ownedByTheWindow]. */
    fun close() {
        running?.cancel()
        running = null
    }

    /**
     * The engine, for as long as this holder lives.
     *
     * **This used to be a `LaunchedEffect` in the window**, which is why the window could not be
     * thrown away: the dispatchers, the `TorrentSet`, the three command loops and the sampling tick
     * were all keyed on a composition. Here they are keyed on the holder, and a composition that
     * goes away — a rotation, a window closed to the tray on a platform that destroys it — leaves
     * the torrents downloading (B-79).
     *
     * Suspends until it is cancelled or [stopping] has been honoured, and closes everything it
     * opened on the way out.
     */
    internal suspend fun run(
        initial: Path?,
        torrents: Path,
        agents: ((SingleInstance.McpSessions?) -> Unit)? = null,
        onStopped: () -> Unit = {},
    ) {
        val dispatchers = EngineDispatchers()
        val scope = CoroutineScope(coroutineContext + dispatchers.io + SupervisorJob())
        // The DHT is asked for *here* rather than through `dhtWanted`, because a setting restored
        // from the file was never toggled: the first version of this shipped a window whose status
        // bar said "DHT off" beside a settings screen whose toggle was on.
        val set =
            TorrentSet(
                dispatchers = dispatchers,
                scope = scope,
                // The records next to the remembered torrents, not in the download folder (B-150).
                options =
                    SetOptions(
                        dht = preferences.value.dht,
                        resumeDirectory = torrents.resolveSibling("resume"),
                        // The file the CLI's engine writes too, so a limit set there holds here; the
                        // screen's own figures only when nobody has set one yet (B-151).
                        limits =
                            loadLimits(limitsFile(torrents)) { System.err.println("kachok: $it") }
                                ?: preferences.value.setLimits(),
                    ),
            )
        // One list for the window, its agents and its phones: a magnet any of them asks for is in it (B-234).
        val fetches = Fetches.of(set, scope, dispatchers)
        scope.keepLimits(set, limitsFile(torrents)) { System.err.println("kachok: $it") }
        // And the screen follows the set, so a limit an agent sets is the one the settings show.
        scope.launch { set.limits.collect { limits -> preferences.value = preferences.value.withLimits(limits) } }
        // **An agent drives this engine, not one of its own** (B-117). Registered here and not in
        // `main`, because the set is built on this effect: a socket that answered before there was
        // one would hand an agent a client whose torrent list is empty and whose `add_torrent` has
        // nowhere to go. One server per connected agent, each writing back down its own socket.
        agents?.invoke(
            SingleInstance.McpSessions { write ->
                McpServer(
                    set,
                    scope,
                    Path.of(preferences.value.directory),
                    fetches,
                    keeper = StoredTorrentsKeeper(torrents),
                    write = write,
                )
            },
        )
        this.set = set
        val phones =
            remote?.let { remote ->
                val backend =
                    Backend(
                        set,
                        scope,
                        fetches,
                        directory = { Path.of(preferences.value.directory) },
                        keeper = StoredTorrentsKeeper(torrents),
                    )
                backend.start()
                remote.turnPage(preferences.value.remotePage)
                remote.turn(preferences.value.remoteControl)
                Phones(backend, scope.launch { remote.run(scope, backend) })
            }
        try {
            // **The remembered list first, the command line second.** A torrent named in `argv[0]`
            // that the client already has is not a second torrent; opening it again would be
            // refused by `add`, which throws — so a `.torrent` double-clicked while it is already
            // in the list re-selects nothing and breaks nothing.
            //
            // **Started here and not awaited here, because opening a torrent reads the disk.**
            // `open` checks what is already on the drive before a peer is dialled, and for the
            // torrents somebody actually keeps that is minutes of reading and hashing. This effect
            // runs on the composition's dispatcher — the AWT event thread — so awaiting it held the
            // window: the title bar was drawn, nothing under it ever was, and no click was answered
            // until the last torrent had been checked
            // ([B-115](../../../../../../../docs/backlog/B-115-the-startup-check-runs-on-the-window-s-thread.md)).
            // The sampling loop below starts at once now, and the rows appear as the torrents open,
            // each showing its own check — which is what the verifier's progress was always for.
            scope.launch {
                val remembered = loadStoredTorrents(torrents)
                broken.value = remembered.filter { it.metainfo == null }
                // One at a time, and one failure is that torrent's: a drive that has not woken up yet
                // used to cost the whole list (B-138). The ones that wait are tried again in the
                // background, so the command line below is not held up by them.
                launch {
                    reopenStored(
                        remembered,
                        torrents,
                        fetches,
                        open = { stored, metainfo ->
                            set.expectItsFiles(metainfo, Path.of(stored.directory))
                            open(
                                set,
                                metainfo,
                                preferences.value.withDirectory(stored.directory),
                                scope,
                                unwanted = stored.unwanted,
                                sequential = stored.sequential,
                                paused = stored.paused,
                                high = stored.high,
                            )
                        },
                        report = { System.err.println("kachok: $it") },
                    )
                }
                val setting = preferences.value.directory
                initial?.let { torrentAt(it, saveTo = setting, defaultDirectory = setting) }?.let { named ->
                    if (set.torrents.none { it.metainfo.infoHash == named.metainfo?.infoHash }) {
                        open(set, named, scope, torrents)?.let { returned.send(it) }
                    }
                }
            }
            scope.launch {
                for (options in retuned) {
                    set.torrents.forEach { it.reconfigure(options) }
                }
            }
            scope.launch {
                for (limits in limited) set.limit(limits)
            }
            scope.launch {
                for (command in commanded) {
                    // A magnet has no torrent to do anything to. One that has just got it is removed as a torrent.
                    if (command.kind == TorrentCommand.Kind.Remove ||
                        command.kind == TorrentCommand.Kind.RemoveWithData
                    ) {
                        fetches.remove(command.infoHash)
                    }
                    val runtime =
                        set.torrents.firstOrNull { it.metainfo.infoHash.hex() == command.infoHash }
                            ?: continue
                    when (command.kind) {
                        TorrentCommand.Kind.Pause -> {
                            runtime.pause()
                            rememberPaused(torrents, command.infoHash, paused = true)
                        }

                        TorrentCommand.Kind.Resume -> {
                            runtime.resume()
                            rememberPaused(torrents, command.infoHash, paused = false)
                        }

                        TorrentCommand.Kind.Recheck -> {
                            runtime.recheck()
                        }

                        TorrentCommand.Kind.Sequential -> {
                            runtime.sequential(command.on)
                            // Written down as well as sent: the order is a decision about this
                            // torrent, and one that does not survive a restart is one somebody has
                            // to take again every time (B-89).
                            rememberSequential(torrents, command.infoHash, command.on)
                        }

                        TorrentCommand.Kind.Priority -> {
                            runtime.prioritise(command.file, command.priority)
                            // Written down as well as sent, like the order: the sets are derived
                            // from what the engine last reported *with this click applied*, rather
                            // than awaited from the next sample, so a window closed a second after
                            // the click still remembers it.
                            val files = runtime.state.value.files
                            val tierOf = { at: Int -> if (at == command.file) command.priority else files[at].priority }
                            rememberPriorities(
                                torrents,
                                command.infoHash,
                                unwanted = files.indices.filter { tierOf(it) == FilePriority.SKIP }.toSet(),
                                high = files.indices.filter { tierOf(it) == FilePriority.HIGH }.toSet(),
                            )
                        }

                        TorrentCommand.Kind.Announce -> {
                            runtime.announce()
                        }

                        TorrentCommand.Kind.Remove -> {
                            set.remove(runtime)
                            forgetTorrent(torrents, command.infoHash)
                        }

                        TorrentCommand.Kind.Move -> {
                            val to = command.directory ?: continue
                            val moved =
                                try {
                                    set.move(runtime, Path.of(to))
                                } catch (refused: IllegalArgumentException) {
                                    moveProblems.value += command.infoHash to refused.message.orEmpty()
                                    continue
                                } catch (unmovable: IOException) {
                                    moveProblems.value += command.infoHash to "cannot move to $to: ${unmovable.message}"
                                    continue
                                }
                            moved.runtime.restore()
                            moved.runtime.start(scope, paused = moved.paused)
                            val failure = moved.failure
                            if (failure == null) {
                                // Written down as well as done, like every other decision about a
                                // torrent: the next start opens it where the files now are.
                                rememberDirectory(torrents, command.infoHash, moved.runtime.directory.toString())
                                moveProblems.value -= command.infoHash
                            } else {
                                moveProblems.value += command.infoHash to failure
                            }
                        }

                        TorrentCommand.Kind.RemoveWithData -> {
                            // The paths are read *before* the remove: `remove` closes the files,
                            // and a `FileSet` that has been closed is not somewhere to ask what it
                            // was writing.
                            val paths = runtime.paths
                            set.remove(runtime, forgetProgress = true)
                            forgetTorrent(torrents, command.infoHash)
                            deleteQuietly(paths, runtime.directory)
                        }
                    }
                }
            }
            var asked = false
            var stopTicks = 0
            while (true) {
                // One at a time, and never over a dialog somebody has open.
                if (pending.value == null) returned.tryReceive().getOrNull()?.let { pending.value = it }
                dhtWanted.tryReceive().getOrNull()?.let { set.useDht(it) }
                while (true) {
                    val next = accepted.tryReceive().getOrNull() ?: break
                    // Where *this* torrent goes was decided in its own dialog; everything else
                    // about it comes from the settings.
                    if (next.metainfo != null) {
                        val failed = open(set, next, scope, torrents)
                        // So the next add dialog opens where this one ended. The *setting* is left
                        // alone: browsing elsewhere once is not a person changing their default.
                        if (failed == null) saved.trySend(next.shown.saveTo) else returned.send(failed)
                    }
                    next.magnet?.let { link ->
                        saved.trySend(next.shown.saveTo)
                        try {
                            fetches.start(link) { metainfo ->
                                if (!stopping.value) fetched(set, metainfo, next.shown, scope, torrents)
                            }
                        } catch (refused: IllegalArgumentException) {
                            // It is here, or on its way. The row that says so is the answer.
                            System.err.println("kachok: ${refused.message}")
                            selected.value = link.infoHash.hex()
                        }
                    }
                }
                if (stopping.value && !asked) {
                    asked = true
                    set.torrents.forEach { it.stop() }
                }
                // Before the torrents: one that is opened in between is in both and is drawn once, and not in neither.
                val asking = fetches.states
                val running = set.torrents
                // **Built off the composition's thread.** This runs in a `LaunchedEffect`, which is
                // the UI thread, and everything below reads a state flow per torrent and walks
                // every file of every one of them. At a second a tick that was invisible; at 300 ms
                // it is the difference between a click that lands and a click that waits for the
                // sampler to finish. Only the assignment happens back here, and snapshot state is
                // safe to write from anywhere anyway.
                engine.value =
                    withContext(dispatchers.io) {
                        // Once per torrent, not twice. `paths` walks the `FileSet` and builds a list on
                        // every call, and two maps below wanted it — which is a hundred strings per
                        // torrent per tick, thrown away.
                        val paths = running.associateWith { runtime -> runtime.paths.map { it.toString() } }
                        EngineSnapshot(
                            samples =
                                running.map { runtime ->
                                    val state = runtime.state.value
                                    Sample(state, ratesOf(state))
                                },
                            fetching =
                                asking.filter { magnet ->
                                    running.none { it.metainfo.infoHash.hex() == magnet.infoHash }
                                },
                            pieceLengths =
                                running.associate {
                                    it.metainfo.infoHash.hex() to it.metainfo.pieceLength.toLong()
                                },
                            // Every file a running torrent owns, so the add dialog can refuse *before*
                            // the button rather than throwing out of `add` after it.
                            occupied =
                                paths
                                    .flatMap { (runtime, files) -> files.map { it to runtime.metainfo.name } }
                                    .toMap(),
                            // Asked of the torrent rather than computed from the settings: the layout
                            // of a multi-file torrent is the `FileSet`'s decision, and a second
                            // implementation of it here would be a second chance to open the wrong
                            // file.
                            filePaths =
                                paths.entries.associate { (runtime, files) ->
                                    runtime.metainfo.infoHash.hex() to
                                        files
                                },
                            directories =
                                running.associate { it.metainfo.infoHash.hex() to it.directory.toString() },
                            listenPort = set.listenPort,
                            mappedExternalPort = set.mappedExternalPort,
                            // The routing table's own size, not the first torrent's last report of
                            // it, which a paused torrent never updates (B-140).
                            dhtNodes = set.dhtForLookups?.table?.size,
                            heapUsedBytes = heapUsed(),
                            heapMaxBytes = Runtime.getRuntime().maxMemory(),
                            lifecycle = if (asked) Lifecycle.Stopping else Lifecycle.Running,
                        )
                    }
                if (!asked) {
                    delay(TICK)
                } else if (allStopped(set) || ++stopTicks >= STOP_TICKS) {
                    break
                }
            }
        } finally {
            // Before the set is closed, not after: an agent that connects in between is told there
            // is no engine, which is true, rather than handed one that is being torn down.
            agents?.invoke(null)
            this.set = null
            // The same for the phones, whose port the next kachok on this computer will want.
            phones?.let {
                it.backend.stop()
                withContext(NonCancellable) { withTimeoutOrNull(PHONES_STOP) { it.listening.cancelAndJoin() } }
            }
            set.close()
            dispatchers.close()
            onStopped()
        }
    }

    /**
     * The torrent of a dialog, open and remembered; or the dialog again, with why not.
     *
     * The disk refuses, and so does the set: the dialog asked it before *Add* was pressed, and an agent or a phone
     * may have been quicker since.
     */
    private suspend fun open(
        set: TorrentSet,
        wanted: Pending,
        scope: CoroutineScope,
        torrents: Path,
    ): Pending? {
        val metainfo = wanted.metainfo ?: return null
        val shown = wanted.shown
        val unwanted = wanted.unwanted()
        val sequential = shown.sequential
        try {
            open(set, metainfo, preferences.value.withDirectory(shown.saveTo), scope, unwanted, sequential)
        } catch (refused: IllegalArgumentException) {
            return wanted.failed(refused.message ?: "$refused")
        } catch (disk: IOException) {
            return wanted.failed(disk.message ?: "$disk")
        }
        // Written after the session opened, not before: `add` refuses a torrent whose files another one owns, and a
        // list that remembered the refusal would reopen the collision on every start.
        rememberTorrent(torrents, metainfo, shown.saveTo, unwanted = unwanted, sequential = sequential)
        return null
    }

    /**
     * The torrent of a magnet, into the folder and the order its dialog said. It is in the list before its files are
     * looked at: that can take minutes, and nobody could take it off while it did.
     */
    private fun fetched(
        set: TorrentSet,
        metainfo: Metainfo,
        shown: AddTorrentState,
        scope: CoroutineScope,
        torrents: Path,
    ) {
        val options = preferences.value.withDirectory(shown.saveTo).runtimeOptions(sequential = shown.sequential)
        val runtime = set.addOrSayWhy(metainfo, options)
        rememberTorrent(torrents, metainfo, saveTo = shown.saveTo, sequential = shown.sequential)
        scope.launch { set.begin(runtime, scope) }
    }
}

private class Phones(
    val backend: Backend,
    val listening: Job,
)

/** It ends at once, unless it is asking the network for this computer's name. */
private val PHONES_STOP = 2.seconds

/**
 * The holder a window starts from: the settings file read, the system asked about autostart.
 *
 * One function so that the window's default and the application that outlives the window build the
 * same thing. The two reads are here rather than inside [ClientModel] because a holder a test can
 * build is a holder that touches neither.
 */
internal fun clientModelFor(
    directory: Path,
    settingsFile: Path,
    directoryOverrides: Boolean,
    remote: RemoteControl? = null,
): ClientModel {
    val here = directory.toAbsolutePath().toString()
    val autostart = autostartFor()
    val stored = loadPreferences(settingsFile, Preferences(directory = here))
    return ClientModel(
        initialPreferences =
            (if (directoryOverrides) stored.withDirectory(here) else stored)
                // The system is the authority on this one. The file is where the *rest* of the
                // settings live, and it is also where this one is written, but an entry somebody
                // removed by hand means the checkbox is off however the file reads.
                .copy(autostart = autostart.isEnabled()),
        autostartProblem = autostart.refusal,
        remote = remote,
    )
}
