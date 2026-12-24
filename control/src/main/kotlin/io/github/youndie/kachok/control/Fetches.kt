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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext

/**
 * The magnets that are not torrents yet, and the ones that never became one
 * ([B-216](../../../../../../../../../docs/backlog/B-216-the-backend-fetches-a-magnet.md)). And the torrents of the
 * list that cannot be opened ([B-242](../../../../../../../../../docs/backlog/B-242-a-torrent-that-waits-for-its-disk-is-in-no-list.md)):
 * every row that has no torrent, for every surface alike.
 *
 * Beside the [TorrentSet] and not in it: a fetch has no session, no files and no port.
 *
 * **One that failed stays, with its sentence,** until somebody removes it or asks for it again. A swarm
 * takes minutes to say nothing, and whoever asked may be a phone that is back in a pocket.
 */
public class Fetches(
    private val scope: CoroutineScope,
    /** What the torrent of this hash is called, when there is one already. */
    private val here: (String) -> String? = { null },
    private val fetch: suspend (MagnetLink) -> Metainfo,
) {
    private class Fetch(
        val link: MagnetLink,
        val job: Deferred<String?>,
        val failure: String? = null,
    )

    /** A torrent of the list without its files. */
    private class Unopened(
        val name: String,
        val why: String,
        val forget: () -> Unit,
    )

    private val lock = Any()
    private val byInfoHash = LinkedHashMap<String, Fetch>()
    private val unopened = LinkedHashMap<String, Unopened>()

    /**
     * In the order they were asked for, without those whose torrent is here: it is in the other list then, and one
     * hash is one row. A failed one goes for good when its torrent comes another way, from a file say. So does one
     * that could not be opened.
     */
    public val states: List<FetchState>
        get() =
            synchronized(lock) {
                byInfoHash.entries.removeAll { (hash, fetch) -> fetch.failure != null && here(hash) != null }
                unopened.keys.removeAll { here(it) != null }
                byInfoHash
                    .filterKeys { here(it) == null }
                    .map { (hash, fetch) -> FetchState(hash, fetch.link.displayName, fetch.failure) } +
                    unopened
                        .filterKeys { it !in byInfoHash }
                        .map { (hash, torrent) -> FetchState(hash, torrent.name, torrent.why, isRemembered = true) }
            }

    /**
     * A torrent of the list is not open, and [why]. It is a row until its torrent is here or somebody removes it, which
     * is when [forget] is called.
     */
    public fun unopened(
        infoHash: String,
        name: String,
        why: String,
        forget: () -> Unit,
    ) {
        synchronized(lock) { unopened[infoHash] = Unopened(name, why, forget) }
    }

    /**
     * Starts fetching [link]. What it returns ends with null when the torrent is open and with the sentence when
     * there will be none; it is cancelled when somebody takes the magnet off the list.
     *
     * [open] makes the torrent of what came. The magnet is on this list until [open] is through, so there
     * is no moment at which neither list has it. What it throws is the fetch's failure.
     *
     * @throws IllegalArgumentException with a sentence for the person, when there is nothing to fetch: its torrent is
     * here, or it is being fetched already, whoever asked for that.
     */
    public fun start(
        link: MagnetLink,
        open: suspend (Metainfo) -> Unit,
    ): Deferred<String?> {
        val hash = link.infoHash.hex()
        here(hash)?.let { throw IllegalArgumentException("this set already has $it") }
        val job = scope.async(start = CoroutineStart.LAZY) { run(hash, link, open) }
        synchronized(lock) {
            val before = byInfoHash[hash]
            if (before != null && before.failure == null) {
                job.cancel()
                throw IllegalArgumentException("this magnet is being fetched already")
            }
            byInfoHash[hash] = Fetch(link, job)
        }
        job.start()
        return job
    }

    private suspend fun run(
        hash: String,
        link: MagnetLink,
        open: suspend (Metainfo) -> Unit,
    ): String? =
        try {
            val metainfo = fetch(link)
            // Not half of it: somebody who removes the magnet now finds a torrent or finds nothing.
            withContext(NonCancellable) { open(metainfo) }
            synchronized(lock) { byInfoHash.remove(hash) }
            null
        } catch (removed: CancellationException) {
            throw removed
        } catch (failed: Exception) {
            // Broad on purpose: one that ended without a word would be "being fetched" for ever.
            val sentence = failed.message ?: failed.toString()
            synchronized(lock) {
                byInfoHash[hash]?.let { byInfoHash[hash] = Fetch(link, it.job, sentence) }
            }
            sentence
        }

    /** Takes it off the list, and ends the fetch. Whatever it was opening is open when this returns. */
    public suspend fun remove(infoHash: String): Boolean {
        val (fetch, torrent) = synchronized(lock) { byInfoHash.remove(infoHash) to unopened.remove(infoHash) }
        torrent?.forget?.invoke()
        fetch?.job?.cancelAndJoin()
        return fetch != null || torrent != null
    }

    public companion object {
        /** The ones the swarm of [set] is asked for. */
        public fun of(
            set: TorrentSet,
            scope: CoroutineScope,
            dispatchers: EngineDispatchers,
            /** Asked as well, for every magnet; none unless the host names some (B-135). */
            extraTrackers: List<String> = emptyList(),
        ): Fetches =
            Fetches(
                scope,
                here = { hash ->
                    set.torrents
                        .firstOrNull { it.metainfo.infoHash.hex() == hash }
                        ?.metainfo
                        ?.name
                },
            ) { link ->
                fetchMetainfo(link, scope, dispatchers, set.listenPort, set.dhtForLookups, extraTrackers)
            }
    }
}
