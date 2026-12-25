package io.github.youndie.kachok.engine.runtime

import io.github.youndie.kachok.engine.peer.ConnectionBudget
import kotlin.time.TimeSource

/**
 * The set's [ConnectionBudget]: two counters behind one lock, spent by every session at once (B-152).
 *
 * Zero for either cap is no cap. Lowering one below what is held takes nothing away by itself — the
 * set's share of connections per torrent is what closes the excess — it only stops new ones until
 * the count is under the cap again.
 */
public class SharedConnectionBudget(
    maxConnections: Int,
    maxDials: Int,
    timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : ConnectionBudget {
    // One token per start across all torrents. A larger in-flight window can cover a long
    // TCP timeout without opening the whole window at once on a tracker or PEX response.
    private val starts = SharedRateLimit(30, timeSource)

    @Volatile
    public var maxConnections: Int = maxConnections
        private set

    @Volatile
    public var maxDials: Int = maxDials
        private set

    /** Connections held, dials in flight included. */
    @Volatile
    public var connections: Int = 0
        private set

    @Volatile
    public var dialling: Int = 0
        private set

    override fun tryDial(): Boolean = tryDial(exploring = true)

    @Synchronized
    override fun tryDial(exploring: Boolean): Boolean {
        if (!exploring && maxDials > 0 && dialling >= BACKGROUND_DIALS) return false
        if (maxDials in 1..dialling) return false
        if (maxConnections in 1..connections) return false
        if (maxDials > 0 && !starts.take(1)) return false
        dialling++
        connections++
        return true
    }

    @Synchronized
    override fun dialEnded(connected: Boolean) {
        dialling = (dialling - 1).coerceAtLeast(0)
        if (!connected) connections = (connections - 1).coerceAtLeast(0)
    }

    @Synchronized
    override fun tryAccept(): Boolean {
        if (maxConnections in 1..connections) return false
        connections++
        return true
    }

    @Synchronized
    override fun closed() {
        connections = (connections - 1).coerceAtLeast(0)
    }

    @Synchronized
    public fun retune(
        maxConnections: Int,
        maxDials: Int,
    ) {
        this.maxConnections = maxConnections
        this.maxDials = maxDials
    }

    private companion object {
        // Keep the previous client-wide ceiling for retries and completed torrents.
        const val BACKGROUND_DIALS = 20
    }
}
