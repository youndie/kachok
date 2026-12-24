package io.github.youndie.kachok.remote.net

import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** The computer this phone is paired with, and what this phone is to it. The whole of it is a secret: [token] is. */
@Serializable
public class Pairing(
    /** Where it was when they were paired: more than one when it is on more than one network. */
    public val hosts: List<String>,
    public val port: Int,
    public val deviceId: String,
    public val token: String,
    /** What the computer called itself when they were paired: what the phone says before it is connected. */
    public val name: String,
)

/** What this phone says to be let in, and where. */
public class PairingRequest(
    /** Asked all at once: the computer does not know which of its addresses the phone can reach. */
    public val hosts: List<String>,
    public val port: Int,
    /** As it was typed: capitals, spaces and the dash are the computer's to ignore. */
    public val code: String,
    /** What the person will see in the computer's list. */
    public val phone: String,
    /** Which device this phone was, so that the computer has one row for it and not two. */
    public val deviceId: String?,
)

/** What came of a [PairingRequest]. */
public sealed interface PairingAnswer {
    public class Paired(
        public val pairing: Pairing,
    ) : PairingAnswer

    /** [why] is the computer's sentence, for the person. */
    public class Refused(
        public val why: String,
    ) : PairingAnswer

    public data object Unanswered : PairingAnswer

    public data object NotPermitted : PairingAnswer
}

/** The kachok on a computer, as a phone reaches it. */
public interface Backend {
    /**
     * Connected for as long as this is collected, and tried again whenever it is not. It ends by itself
     * only after a refusal that asking again cannot change.
     */
    public fun connection(pairing: Pairing): Flow<Connection>

    /** Asks to be let in, and says who it is straight after: until then the computer has not let it in. */
    public suspend fun pair(request: PairingRequest): PairingAnswer
}

/** One connection's way to the computer. */
public fun interface Line {
    /** False when it did not go out. True says only that it did: whether it was done is in what comes back. */
    public suspend fun send(request: Request): Boolean
}

/** What a phone knows about its computer at this moment. */
public sealed interface Connection {
    /** Asked and not answered yet; also after a connection was lost, while it is tried again. */
    public data object Connecting : Connection

    /** Let in. [snapshot] is null until the first one comes. */
    public class Connected(
        /** What the computer calls itself. */
        public val name: String,
        public val snapshot: Snapshot?,
        /** Where what this phone asks for goes, for as long as this connection is one. */
        public val line: Line,
    ) : Connection

    /**
     * What the computer said to something this phone asked for: `added` or `refused`. The connection is what it
     * was before it.
     */
    public class Answered(
        public val reply: Reply,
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

    /** The same, once the person was asked, where the system lets an app ask. */
    public suspend fun ask(): Boolean = isPermitted()

    /** Where a person changes the answer. */
    public fun openSettings() {}

    public companion object {
        /** A system that has no such permission. */
        public val Open: LocalNetwork = LocalNetwork { true }
    }
}
