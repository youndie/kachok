package io.github.youndie.kachok.remote

import androidx.compose.foundation.text.input.TextFieldState
import io.github.youndie.kachok.remote.adding.Adding
import io.github.youndie.kachok.remote.client.Limit
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.TorrentList
import io.github.youndie.kachok.wire.Request

/** What the app shows: the five states of `screen-pairing`, and after them the list and what it leads to. */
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

    /** Instead of the two before it, for a page: it knows where its computer is, and needs the code alone. */
    public class Code(
        /** Why the person is here again, or what is wrong with what was typed. */
        public val said: String? = null,
        override val goesBack: Boolean = false,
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

    /** Paired: the computer's torrents. */
    public class Client(
        public val name: String,
        /** Where it is asked for, for whoever has to look why it does not answer. */
        public val address: String,
        public val standing: Standing = Standing.CONNECTING,
        /** The computer's sentence, when it answered and did not let the phone in this time. */
        public val said: String? = null,
        /** It has not answered for so long that its address may be another one by now. */
        public val isLost: Boolean = false,
        /** The torrent whose page is open; null on the list. */
        public val details: Details? = null,
        /** The page of the computer itself is open: its limits, and forgetting it. */
        public val isAboutIt: Boolean = false,
        /** The page where a torrent is added, when it is open: over the list, or over a torrent's page. */
        public val adding: Adding? = null,
        /** What stands over the list. */
        public val over: Over? = null,
        /** What the computer last said, or null before it said anything while this page is open. */
        public val list: TorrentList? = null,
        /** There is somebody to send a command to, and [list] is of now. */
        public val takesCommands: Boolean = false,
        /** To be said beside [list]: it is not of now. False for the second after the app came into sight. */
        public val isOutOfDate: Boolean = false,
        /** What was sent and is not known to be done. Its control waits. */
        public val waiting: List<Request> = emptyList(),
        /** What came of a request, until it is dismissed or another one's takes its place. */
        public val answer: Answer? = null,
    ) : RemoteState {
        override val goesBack: Boolean get() = over != null || adding != null || details != null || isAboutIt
    }

    public enum class Standing { CONNECTED, CONNECTING, UNANSWERED, NOT_PERMITTED }

    /** One torrent's page. */
    public class Details(
        public val infoHash: String,
        public val tab: Tab = Tab.FILES,
        /** It left the list while its page was open, and one that is added again does not bring the page back. */
        public val isGone: Boolean = false,
    )

    public enum class Tab { FILES, PEERS, TRACKERS }

    /** One of these at a time, and the system's back closes it. */
    public sealed interface Over {
        /** What can be done to one torrent, or to a magnet. */
        public class Actions(
            public val infoHash: String,
        ) : Over

        /** Asked before it is sent. */
        public class Removing(
            public val infoHash: String,
            public val withData: Boolean,
        ) : Over

        public data object Forgetting : Over

        /** Where a limit is typed. [field] is one object for as long as this is open. */
        public class Editing internal constructor(
            public val limit: Limit,
            public val field: TextFieldState,
            /** What was last asked for from here. */
            internal val sent: Request? = null,
        ) : Over
    }
}

/** What a person can press. */
public sealed interface RemoteAction {
    public data object Scan : RemoteAction

    public data object TypeInstead : RemoteAction

    public class Pair(
        public val address: String,
        public val code: String,
    ) : RemoteAction

    /** The arrow, Cancel, Try again and the system's own back: each leads to where this was started from, or closes what stands over it. */
    public data object Back : RemoteAction

    public data object PairAgain : RemoteAction

    /** The page of the computer itself. */
    public data object OpenClient : RemoteAction

    public class Edit(
        public val limit: Limit,
    ) : RemoteAction

    /** The limit whose sheet is open, to this. */
    public class SetLimit(
        public val value: Long,
    ) : RemoteAction

    public data object Forget : RemoteAction

    public data object ConfirmForget : RemoteAction

    public data object OpenSettings : RemoteAction

    /** Opens the page for it. */
    public data object Add : RemoteAction

    /** Something else is in the field than was. */
    public data object LinkTyped : RemoteAction

    /** The field has the keyboard no more. */
    public data object LinkLeft : RemoteAction

    public data object ChooseFile : RemoteAction

    public data object TakeFileBack : RemoteAction

    /** What is on that page, to the computer. */
    public data object Send : RemoteAction

    /** A torrent's page. A magnet has none. */
    public class Open(
        public val infoHash: String,
    ) : RemoteAction

    public class Show(
        public val tab: RemoteState.Tab,
    ) : RemoteAction

    public class OpenActions(
        public val infoHash: String,
    ) : RemoteAction

    public class AskToRemove(
        public val infoHash: String,
        public val withData: Boolean,
    ) : RemoteAction

    /** One of the requests a remote may send. Nothing comes of it while the page [RemoteState.Client.takesCommands] not. */
    public class Ask(
        public val request: Request,
    ) : RemoteAction

    /** The sentence of [RemoteState.Client.answer] was read. */
    public data object Dismiss : RemoteAction
}
