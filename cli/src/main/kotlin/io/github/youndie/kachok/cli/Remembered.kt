package io.github.youndie.kachok.cli

import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.SingleInstance
import io.github.youndie.kachok.control.addOrSayWhy
import io.github.youndie.kachok.control.expectItsFiles
import io.github.youndie.kachok.control.mcp.McpKeeper
import io.github.youndie.kachok.control.store.StoredTorrentsKeeper
import io.github.youndie.kachok.control.store.firstRunLimits
import io.github.youndie.kachok.control.store.keepLimits
import io.github.youndie.kachok.control.store.limitsFile
import io.github.youndie.kachok.control.store.loadLimits
import io.github.youndie.kachok.control.store.loadStoredTorrents
import io.github.youndie.kachok.control.store.reopenStored
import io.github.youndie.kachok.engine.runtime.RuntimeOptions
import io.github.youndie.kachok.engine.runtime.SetOptions
import io.github.youndie.kachok.engine.runtime.TorrentSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Path

/**
 * What a command without a window reads at its start and writes as it goes, when it is this
 * machine's one client: the torrent list, the limits and where each torrent had got to, in the
 * files the window has them in
 * ([B-136](../../../../../../../docs/backlog/B-136-one-engine-that-remembers.md),
 * [B-217](../../../../../../../docs/backlog/B-217-serve-remote-is-the-machine-s-one-client.md)).
 *
 * Only for a process that holds the [SingleInstance]: two engines sharing one list would open the
 * same files twice.
 */
internal class Remembered(
    config: Path,
    private val err: Appendable,
) {
    /** Where the list is: the window's own (B-81). */
    val torrents: Path = config.resolve("torrents")
    val keeper: McpKeeper = StoredTorrentsKeeper(torrents)

    fun options(
        port: Int?,
        dht: Boolean,
    ): SetOptions =
        SetOptions(
            port = port,
            dht = dht,
            // Next to the remembered torrents, not in the download folder (B-150).
            resumeDirectory = torrents.resolveSibling("resume"),
            // The limits the window or the last run left, in the file both share (B-151).
            limits = loadLimits(limitsFile(torrents), ::report) ?: firstRunLimits,
        )

    /**
     * From here on a changed limit is written down, and the list is being opened: in the background,
     * like the window's, because opening a torrent checks its files and nobody waits for a hundred
     * gigabytes to be looked at before the first answer.
     */
    fun open(
        set: TorrentSet,
        scope: CoroutineScope,
        fetches: Fetches,
    ) {
        scope.keepLimits(set, limitsFile(torrents), ::report)
        scope.launch { reopen(set, scope, fetches) }
    }

    /**
     * Every torrent the list remembers, opened the way it was left — and the ones that cannot be
     * opened yet, tried again until they can (B-138).
     */
    private suspend fun reopen(
        set: TorrentSet,
        scope: CoroutineScope,
        fetches: Fetches,
    ) {
        val stored = loadStoredTorrents(torrents)
        stored.filter { it.metainfo == null }.forEach { report("${it.name} ${it.problem}") }
        reopenStored(
            stored,
            torrents,
            fetches,
            open = { entry, metainfo ->
                set.expectItsFiles(metainfo, Path.of(entry.directory))
                val runtime =
                    set.addOrSayWhy(
                        metainfo,
                        RuntimeOptions(
                            directory = Path.of(entry.directory),
                            unwantedFiles = entry.unwanted,
                            highFiles = entry.high,
                            sequential = entry.sequential,
                        ),
                    )
                try {
                    runtime.restore()
                    runtime.start(scope, paused = entry.paused)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failed: Exception) {
                    // Nothing left behind: an opened-but-unchecked torrent would turn every retry
                    // into "this set already has it".
                    set.remove(runtime)
                    throw failed
                }
            },
            report = ::report,
        )
    }

    private fun report(problem: String) {
        err.appendLine("kachok: $problem")
    }

    companion object {
        /**
         * Every torrent stopped, so that each writes its record: the next engine, which is this
         * command again or the window, opens the list and trusts them. Before the set is closed.
         */
        suspend fun stop(set: TorrentSet) {
            withTimeoutOrNull(SingleInstance.GOODBYE_MILLIS) {
                set.torrents.forEach { it.stop() }
                set.torrents.forEach { it.awaitStopped() }
            }
        }
    }
}
