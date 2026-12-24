package io.github.youndie.kachok.control

import io.github.youndie.kachok.engine.runtime.TorrentRuntime
import io.github.youndie.kachok.engine.runtime.TorrentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope

/**
 * Looks at the files of a torrent this set has, and starts it.
 *
 * It is in every list by then and can be removed from any of them. That closes the files under whoever reads them,
 * and what breaks then is nobody's failure.
 */
public suspend fun TorrentSet.begin(
    runtime: TorrentRuntime,
    scope: CoroutineScope,
) {
    try {
        runtime.restore()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: Exception) {
        if (runtime in torrents) throw failed
    }
    if (runtime in torrents) runtime.start(scope)
}
