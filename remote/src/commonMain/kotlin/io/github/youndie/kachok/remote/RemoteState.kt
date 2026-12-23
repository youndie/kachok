package io.github.youndie.kachok.remote

/** What the app shows: the five states of `screen-pairing`, and what comes after them. */
public sealed interface RemoteState {
    /** Whether the system's back is the app's here, or leaves it. */
    public val goesBack: Boolean get() = true

    /** The phone is looking whether it is paired. Nothing is drawn: it takes no time a person would notice. */
    public data object Starting : RemoteState {
        override val goesBack: Boolean get() = false
    }

    public class Welcome(
        /** Why the person is here again, when it was not their doing. */
        public val said: String? = null,
        /** There is a pairing still, and a way back to it. */
        override val goesBack: Boolean = false,
    ) : RemoteState

    public class Manual(
        /** Why this and not the scanner, or what is wrong with what was typed. */
        public val said: String? = null,
    ) : RemoteState

    public class Connecting(
        public val where: String,
    ) : RemoteState

    public class Refused(
        /** The computer's sentence, word for word. */
        public val why: String,
    ) : RemoteState

    public class Unreachable(
        public val where: String,
        /** False when it was this phone that kept the app from asking. */
        public val isPermitted: Boolean = true,
    ) : RemoteState

    /**
     * Paired. It stands in for the list of torrents, which is the next stage
     * ([B-207](../../../../../../../../../docs/backlog/B-207-the-list-on-the-phone.md)).
     */
    public class Client(
        public val name: String,
        public val standing: Standing = Standing.CONNECTING,
        /** Null until the computer has said. */
        public val torrents: Int? = null,
        /** The computer's sentence, when it answered and did not let the phone in this time. */
        public val said: String? = null,
        /** It has not answered for so long that its address may be another one by now. */
        public val isLost: Boolean = false,
        public val isForgetting: Boolean = false,
    ) : RemoteState {
        override val goesBack: Boolean get() = false
    }

    public enum class Standing { CONNECTED, CONNECTING, UNANSWERED, NOT_PERMITTED }
}

/** What a person can press. */
public sealed interface RemoteAction {
    public data object Scan : RemoteAction

    public data object TypeInstead : RemoteAction

    public class Pair(
        public val address: String,
        public val code: String,
    ) : RemoteAction

    /** The arrow, Cancel, Try again and the system's own back: each leads to where this was started from. */
    public data object Back : RemoteAction

    public data object PairAgain : RemoteAction

    public data object Forget : RemoteAction

    public data object ConfirmForget : RemoteAction

    public data object KeepClient : RemoteAction

    public data object OpenSettings : RemoteAction
}
