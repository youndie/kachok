package io.github.youndie.kachok.remote.net

import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Snapshot

/** The computer this phone is paired with, and what this phone is to it. */
public class Pairing(
    /** Where it was when they were paired: more than one when it is on more than one network. */
    public val hosts: List<String>,
    public val port: Int,
    public val deviceId: String,
    public val token: String,
)

/** What a phone knows about its computer at this moment. */
public sealed interface Connection {
    /** Asked and not answered yet; also after a connection was lost, while it is tried again. */
    public data object Connecting : Connection

    /** Let in. [snapshot] is null until the first one comes. */
    public class Connected(
        /** What the computer calls itself. */
        public val name: String,
        public val snapshot: Snapshot?,
    ) : Connection

    /** Nobody answered: it is off, or somewhere else, or this phone is. It is tried again. */
    public data object Unanswered : Connection

    /**
     * It answered and did not let this phone in. [why] is its sentence, for the person. Tried again
     * unless [reason] is one that asking again cannot change.
     */
    public class Refused(
        public val reason: Refusal,
        public val why: String,
    ) : Connection

    /** This phone does not let the app reach the local network. A person can change that. */
    public data object NotPermitted : Connection
}

/**
 * Whether the system lets the app reach the local network at all. Without asking, a refused permission
 * and a computer that is switched off look the same to a socket.
 */
public fun interface LocalNetwork {
    public fun isPermitted(): Boolean

    public companion object {
        /** A system that has no such permission. */
        public val Open: LocalNetwork = LocalNetwork { true }
    }
}
