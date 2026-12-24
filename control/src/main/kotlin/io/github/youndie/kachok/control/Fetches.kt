package io.github.youndie.kachok.control

import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.metainfo.MagnetLink
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.engine.runtime.fetchMetainfo
import io.github.youndie.kachok.wire.FetchState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The magnets that are not torrents yet, and the ones that never became one
 * ([B-216](../../../../../../../../../docs/backlog/B-216-the-backend-fetches-a-magnet.md)).
 *
 * Beside the [TorrentSet] and not in it: a fetch has no session, no files and no port.
 *
 * **One that failed stays, with its sentence,** until somebody removes it or asks for it again. A swarm
 * takes minutes to say nothing, and whoever asked may be a phone that is back in a pocket.
 */
public class Fetches(
    private val scope: CoroutineScope,
    private val fetch: suspend (MagnetLink) -> Metainfo,
) {
    private class Fetch(
        val link: MagnetLink,
        val job: Job,
        val failure: String? = null,
    )

    private val lock = Any()
    private val byInfoHash = LinkedHashMap<String, Fetch>()

    /** In the order they were asked for. */
    public val states: List<FetchState>
        get() =
            synchronized(lock) {
                byInfoHash.map { (hash, fetch) -> FetchState(hash, fetch.link.displayName, fetch.failure) }
            }

    /**
     * Starts fetching [link], or says no when it is being fetched already.
     *
     * [open] makes the torrent of what came. The magnet is on this list until [open] is through, so there
     * is no moment at which neither list has it. What it throws is the fetch's failure.
     */
    public fun start(
        link: MagnetLink,
        open: suspend (Metainfo) -> Unit,
    ): Boolean {
        val hash = link.infoHash.hex()
        val job = scope.launch(start = CoroutineStart.LAZY) { run(hash, link, open) }
        synchronized(lock) {
            val before = byInfoHash[hash]
            if (before != null && before.failure == null) {
                job.cancel()
                return false
            }
            byInfoHash[hash] = Fetch(link, job)
        }
        job.start()
        return true
    }

    private suspend fun run(
        hash: String,
        link: MagnetLink,
        open: suspend (Metainfo) -> Unit,
    ) {
        try {
            val metainfo = fetch(link)
            // Not half of it: somebody who removes the magnet now finds a torrent or finds nothing.
            withContext(NonCancellable) { open(metainfo) }
            synchronized(lock) { byInfoHash.remove(hash) }
        } catch (removed: CancellationException) {
            throw removed
        } catch (failed: Exception) {
            // Broad on purpose: one that ended without a word would be "being fetched" for ever.
            synchronized(lock) {
                byInfoHash[hash]?.let { byInfoHash[hash] = Fetch(link, it.job, failed.message ?: failed.toString()) }
            }
        }
    }

    /** Takes it off the list, and ends the fetch. Whatever it was opening is open when this returns. */
    public suspend fun remove(infoHash: String): Boolean {
        val fetch = synchronized(lock) { byInfoHash.remove(infoHash) } ?: return false
        fetch.job.cancelAndJoin()
        return true
    }

    public companion object {
        /** The ones the swarm of [set] is asked for. */
        public fun of(
            set: TorrentSet,
            scope: CoroutineScope,
            dispatchers: EngineDispatchers,
        ): Fetches =
            Fetches(scope) { link ->
                fetchMetainfo(link, scope, dispatchers, set.listenPort, dht = set.dhtForLookups)
            }
    }
}
