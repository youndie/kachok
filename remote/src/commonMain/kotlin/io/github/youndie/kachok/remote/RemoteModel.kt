package io.github.youndie.kachok.remote

import androidx.compose.foundation.text.input.TextFieldState
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.adding.Adding
import io.github.youndie.kachok.remote.adding.FilePicker
import io.github.youndie.kachok.remote.adding.TorrentFile
import io.github.youndie.kachok.remote.client.Limit
import io.github.youndie.kachok.remote.list.Answer
import io.github.youndie.kachok.remote.list.Asked
import io.github.youndie.kachok.remote.list.Row
import io.github.youndie.kachok.remote.list.TorrentList
import io.github.youndie.kachok.remote.list.isAdding
import io.github.youndie.kachok.remote.list.list
import io.github.youndie.kachok.remote.net.Backend
import io.github.youndie.kachok.remote.net.Connection
import io.github.youndie.kachok.remote.net.Line
import io.github.youndie.kachok.remote.net.LocalNetwork
import io.github.youndie.kachok.remote.net.Pairing
import io.github.youndie.kachok.remote.net.PairingAnswer
import io.github.youndie.kachok.remote.net.PairingRequest
import io.github.youndie.kachok.remote.pairing.Address
import io.github.youndie.kachok.remote.pairing.PairingStore
import io.github.youndie.kachok.remote.pairing.Scanner
import io.github.youndie.kachok.remote.pairing.ServedFrom
import io.github.youndie.kachok.wire.PairingLink
import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * What the phone's app is doing, which is one thing at a time: a new one ends the one before it, and with
 * it whatever it had open to the computer.
 *
 * [scope] has one thread, the one that calls [act].
 */
public class RemoteModel(
    private val backend: Backend,
    private val store: PairingStore,
    private val scanner: Scanner,
    private val localNetwork: LocalNetwork,
    private val picker: FilePicker,
    /** What the computer lists this phone as. */
    private val phone: String,
    private val scope: CoroutineScope,
    /** Without an answer for this long, the address the phone remembers may be another computer's. */
    private val lostAfter: Duration = 30.seconds,
    /** The [draft] of the app that Android closed. */
    draft: String? = null,
    /** Of a page, the computer that it came from; null for an app, which is told where to look. */
    private val served: ServedFrom? = null,
) {
    private val shown = MutableStateFlow<RemoteState>(RemoteState.Starting)
    public val state: StateFlow<RemoteState> = shown.asStateFlow()

    private val inSight = MutableStateFlow(false)
    private var pairing: Pairing? = null
    private var doing: Job? = null

    /** The newest snapshot, whether it is of now, and where to send what is asked for. */
    private var snapshot: Snapshot? = null
    private var isCurrent = false
    private var isOutOfDate = false
    private var line: Line? = null
    private val asked = Asked(scope) { showList() }

    /** Not only while it is shown: the person may have to pair first. */
    private var adding: Adding? = draft?.let { Adding(TextFieldState(it)).left() }

    /** What is typed on the page where a torrent is added, or null while it is not open. A chosen file is not kept: it may be large. */
    public val draft: String? get() = adding?.link?.text?.toString()

    /** Whether the scanner was asked for already and had not come: after that nobody knows when it will. */
    private var isScannerLate = false

    /** Where Cancel, Try again and the system's back lead. */
    private var back: () -> Unit = ::welcome

    init {
        instead {
            pairing = store.read()
            val code = served?.code
            when {
                code != null -> pair(served.link(code), startedFrom = ::welcome, isFromLink = true)
                pairing == null -> welcome()
                else -> follow()
            }
        }
    }

    /** Whether somebody can see the app. Connected while they can and not after. */
    public fun setInSight(isInSight: Boolean) {
        inSight.value = isInSight
    }

    public fun act(action: RemoteAction) {
        when (action) {
            RemoteAction.Scan -> scan()
            RemoteAction.TypeInstead -> type()
            is RemoteAction.Pair -> pairTyped(action)
            RemoteAction.Back -> if (shown.value is RemoteState.Client) closeWhatIsOpen() else back()
            RemoteAction.PairAgain -> welcome()
            RemoteAction.OpenClient -> client { it.but(isAboutIt = true) }
            is RemoteAction.Edit -> edit(action.limit)
            is RemoteAction.SetLimit -> set(action.value)
            RemoteAction.Forget -> open(Over.Forgetting)
            RemoteAction.ConfirmForget -> forget(said = null)
            RemoteAction.OpenSettings -> localNetwork.openSettings()
            RemoteAction.Add -> add(Adding())
            RemoteAction.LinkTyped -> adding?.let { change(it, it.typed()) }
            RemoteAction.LinkLeft -> adding?.let { add(it.left()) }
            RemoteAction.ChooseFile -> picker.open()
            RemoteAction.TakeFileBack -> adding?.let { change(it, it.chose(null)) }
            RemoteAction.Send -> adding?.let(::send)
            is RemoteAction.Open -> visit(action.infoHash)
            is RemoteAction.Show -> client { it.but(details = it.details?.on(action.tab)) }
            is RemoteAction.OpenActions -> open(Over.Actions(action.infoHash))
            is RemoteAction.AskToRemove -> open(Over.Removing(action.infoHash, action.withData))
            is RemoteAction.Ask -> ask(action.request)
            RemoteAction.Dismiss -> asked.dismiss()
        }
    }

    /** Opened elsewhere on the phone. Any page in a browser can do that, so it is only put into the field. */
    public fun open(link: String) {
        open(null)
        change(adding ?: Adding(), Adding(TextFieldState(link)).left())
    }

    /** What came of [FilePicker.open], if anything was chosen, or a file opened elsewhere on the phone. */
    public fun choose(file: TorrentFile) {
        open(null)
        val before = adding ?: Adding()
        change(before, before.chose(file))
    }

    private fun instead(what: suspend CoroutineScope.() -> Unit) {
        doing?.cancel()
        doing = scope.launch(block = what)
    }

    private fun show(state: RemoteState) {
        doing?.cancel()
        shown.value = state
    }

    private fun welcome(said: String? = null) {
        val isPaired = pairing != null
        back = { if (isPaired) follow() }
        show(if (served == null) RemoteState.Welcome(said, isPaired) else RemoteState.Code(said, isPaired))
    }

    private fun welcome(): Unit = welcome(said = null)

    private fun type(said: String? = null) {
        if (served != null) return welcome(said)
        back = ::welcome
        show(RemoteState.Manual(said))
    }

    private fun scan() {
        // The scanner is over the app and the first press is not answered yet.
        if (doing?.isActive == true) return
        instead {
            when (val scan = scanner.scan()) {
                is Scanner.Scan.Read -> {
                    val link = PairingLink.parse(scan.text)
                    if (link == null) type("That code is not kachok's. $TYPE_IT") else pair(link, ::welcome)
                }

                Scanner.Scan.Cancelled -> {
                    // They are on the page they were on.
                }

                Scanner.Scan.NoScanner -> {
                    type("This phone has no scanner for such codes. $TYPE_IT")
                }

                Scanner.Scan.NotYet -> {
                    val said =
                        if (isScannerLate) {
                            "The scanner has still not arrived. $TYPE_IT"
                        } else {
                            "The phone is still fetching its scanner. $TYPE_IT Or go back and scan in a minute."
                        }
                    isScannerLate = true
                    type(said)
                }

                Scanner.Scan.NoCamera -> {
                    type("The scanner may not use the camera. $TYPE_IT")
                }
            }
        }
    }

    private fun pairTyped(typed: RemoteAction.Pair) {
        val address = served?.address ?: Address.parse(typed.address)
        when {
            address == null -> type("This is not an address. It looks like 192.168.0.20 or 192.168.0.20:6890.")
            typed.code.isBlank() -> type("The code is missing. The computer shows it beside the address.")
            else -> pair(PairingLink(listOf(address.host), address.port, typed.code), ::type)
        }
    }

    private fun pair(
        link: PairingLink,
        startedFrom: () -> Unit,
        /** Nobody pressed anything, so a pairing that is there is good enough when the code is not. */
        isFromLink: Boolean = false,
    ) {
        val others = link.hosts.size - 1
        val where = "${Address(link.hosts.first(), link.port)}${if (others > 0) " and $others more" else ""}"
        back = startedFrom
        show(RemoteState.Connecting(where))
        instead {
            val request = PairingRequest(link.hosts, link.port, link.code, phone, pairing?.deviceId)
            val answer = backend.pair(request)
            if (isFromLink && pairing != null && answer !is PairingAnswer.Paired) return@instead follow()
            when (answer) {
                is PairingAnswer.Paired -> {
                    // The computer has forgotten the pairing before this one. Cancelled between the two
                    // lines, the phone would hold a token that opens nothing.
                    withContext(NonCancellable) {
                        pairing = answer.pairing
                        store.write(answer.pairing)
                    }
                    follow()
                }

                is PairingAnswer.Refused -> {
                    show(RemoteState.Refused(answer.why))
                }

                PairingAnswer.Unanswered -> {
                    show(RemoteState.Unreachable(where))
                }

                PairingAnswer.NotPermitted -> {
                    show(RemoteState.Unreachable(where, isPermitted = false))
                }
            }
        }
    }

    private fun type(): Unit = type(said = null)

    private fun ServedFrom.link(code: String) = PairingLink(listOf(host), port, code)

    /** The page of the computer this phone is paired with, connected while somebody looks at it. */
    private fun follow() {
        val paired = pairing ?: return welcome()
        snapshot = null
        asked.dismiss()
        show(RemoteState.Client(paired.name, "${Address(paired.hosts.first(), paired.port)}", adding = adding))
        instead {
            inSight.collectLatest { if (it) watch(paired) }
        }
    }

    private suspend fun watch(paired: Pairing): Unit =
        coroutineScope {
            var losing: Job? = null
            var aging = launch { outOfDateIn(1.seconds) }
            try {
                backend.connection(paired).collect { connection ->
                    if (connection is Connection.Answered) return@collect hear(connection.reply)
                    line = (connection as? Connection.Connected)?.line
                    if (connection is Connection.Connected) {
                        losing?.cancel()
                        losing = null
                        connection.snapshot?.let {
                            aging.cancel()
                            aging = launch { outOfDateIn(5.seconds) }
                            see(it)
                        }
                    } else {
                        asked.end()
                        if (losing == null) {
                            losing =
                                launch {
                                    delay(lostAfter)
                                    client { it.but(isLost = true) }
                                }
                        }
                    }
                    tell(connection)
                    showList()
                }
            } finally {
                // Out of sight, or on another page. What is shown stays, for whoever comes back to it.
                line = null
                isCurrent = false
                isOutOfDate = false
                asked.end()
                showList()
            }
        }

    private suspend fun outOfDateIn(time: Duration) {
        delay(time)
        isCurrent = false
        isOutOfDate = true
        showList()
    }

    private fun see(newest: Snapshot) {
        snapshot = newest
        isCurrent = true
        isOutOfDate = false
        val done = asked.see(newest)
        // Not one that was sent before the sheet was opened again.
        editing()?.let { if (it.sent in done) open(null) }
    }

    private fun hear(reply: Reply) {
        when (reply) {
            is Reply.Added -> {
                val done = asked.hearAdded()
                if (done != null && done === adding?.sent) add(null)
            }

            is Reply.Refused -> {
                asked.hear(reply)
            }

            else -> {
                // A connection passes on nothing else.
            }
        }
    }

    private fun ask(request: Request) {
        val line = line.takeIf { isCurrent } ?: return
        asked.ask(line, request)
        open(null)
    }

    private fun add(page: Adding?) {
        adding = page
        client { it.but(adding = page) }
    }

    /** What was said to the page as it was is not about the page as it is. */
    private fun change(
        from: Adding,
        to: Adding?,
    ) {
        if (from === to) return
        if (from.sent != null && asked.answer?.to === from.sent) asked.dismiss()
        add(to)
    }

    private fun send(page: Adding) {
        val line = line.takeIf { isCurrent } ?: return
        val request = page.request() ?: return
        if (asked.waiting.any { it.isAdding }) return
        change(page, page.sent(request))
        asked.ask(line, request)
    }

    private fun editing() = (shown.value as? RemoteState.Client)?.over as? Over.Editing

    private fun edit(limit: Limit): Unit =
        client {
            val value = it.list?.limits?.get(limit) ?: return@client it
            it.but(over = Over.Editing(limit, TextFieldState(limit.typed(value))))
        }

    /** The sheet stays until the computer shows that it was done. */
    private fun set(value: Long) {
        val line = line.takeIf { isCurrent } ?: return
        val sheet = editing() ?: return
        if (asked.waiting.any { it is Request.SetLimits }) return
        dismissWhatIsSaidIn(sheet)
        val request = sheet.limit.request(value)
        open(Over.Editing(sheet.limit, sheet.field, request))
        asked.ask(line, request)
    }

    private fun dismissWhatIsSaidIn(sheet: Over.Editing) {
        if (sheet.sent != null && asked.answer?.to === sheet.sent) asked.dismiss()
    }

    /** What stands over the page before the page itself. The list is left by the system: a second press in a hurry changes nothing. */
    private fun closeWhatIsOpen() {
        val shown = shown.value as? RemoteState.Client ?: return
        val page = shown.adding
        when {
            shown.over != null -> {
                editing()?.let(::dismissWhatIsSaidIn)
                open(null)
            }

            page != null -> {
                change(page, null)
            }

            else -> {
                client { it.but(details = null, isAboutIt = false) }
            }
        }
    }

    private fun visit(infoHash: String): Unit =
        client {
            val isThere = it.list.has(infoHash) { row -> row.torrent != null }
            if (isThere) it.but(over = null, details = RemoteState.Details(infoHash)) else it
        }

    private fun RemoteState.Details.on(tab: RemoteState.Tab) = RemoteState.Details(infoHash, tab, isGone)

    private fun RemoteState.Details.stillIn(list: TorrentList?) =
        RemoteState.Details(infoHash, tab, isGone || !list.has(infoHash))

    private fun open(over: Over?): Unit = client { it.but(over = over) }

    private fun showList() {
        client {
            val list = snapshot?.list(isCurrent)
            it.but(
                details = it.details?.stillIn(list),
                over = it.over?.takeIf { over -> over.isOf(list) },
                list = list,
                takesCommands = isCurrent && line != null,
                isOutOfDate = isOutOfDate,
                waiting = asked.waiting,
                answer = asked.answer,
            )
        }
    }

    /** False once the torrent it is about has gone. */
    private fun Over.isOf(list: TorrentList?): Boolean {
        val infoHash =
            when (this) {
                is Over.Actions -> infoHash
                is Over.Removing -> infoHash
                Over.Forgetting, is Over.Editing -> return true
            }
        return list.has(infoHash)
    }

    private fun TorrentList?.has(
        infoHash: String,
        and: (Row) -> Boolean = { true },
    ) = this?.rows.orEmpty().any { it.infoHash == infoHash && and(it) }

    private fun tell(connection: Connection) {
        when (connection) {
            is Connection.Connected -> {
                client {
                    it.but(
                        name = connection.name,
                        standing = RemoteState.Standing.CONNECTED,
                        said = null,
                        isLost = false,
                    )
                }
            }

            is Connection.Answered -> {
                // It changes nothing about the connection.
            }

            Connection.Connecting -> {
                client { it.but(standing = RemoteState.Standing.CONNECTING, said = null) }
            }

            Connection.Unanswered -> {
                client { it.but(standing = RemoteState.Standing.UNANSWERED, said = null) }
            }

            Connection.NotPermitted -> {
                client { it.but(standing = RemoteState.Standing.NOT_PERMITTED, said = null) }
            }

            is Connection.Refused -> {
                when (connection.reason) {
                    Refusal.NOT_PAIRED -> {
                        forget(connection.why)
                    }

                    Refusal.VERSION -> {
                        back = ::follow
                        show(RemoteState.Refused(connection.why))
                    }

                    else -> {
                        client { it.but(standing = RemoteState.Standing.UNANSWERED, said = connection.why) }
                    }
                }
            }
        }
    }

    private fun forget(said: String?) {
        instead {
            withContext(NonCancellable) {
                pairing = null
                store.forget()
            }
            welcome(said)
        }
    }

    /** Only while it is what is shown: what a connection still says after that is nobody's to read. */
    private fun client(change: (RemoteState.Client) -> RemoteState.Client) {
        (shown.value as? RemoteState.Client)?.let { shown.value = change(it) }
    }

    private fun RemoteState.Client.but(
        name: String = this.name,
        standing: RemoteState.Standing = this.standing,
        said: String? = this.said,
        isLost: Boolean = this.isLost,
        details: RemoteState.Details? = this.details,
        isAboutIt: Boolean = this.isAboutIt,
        adding: Adding? = this.adding,
        over: Over? = this.over,
        list: TorrentList? = this.list,
        takesCommands: Boolean = this.takesCommands,
        isOutOfDate: Boolean = this.isOutOfDate,
        waiting: List<Request> = this.waiting,
        answer: Answer? = this.answer,
    ) = RemoteState.Client(
        name,
        address,
        standing,
        said,
        isLost,
        details,
        isAboutIt,
        adding,
        over,
        list,
        takesCommands,
        isOutOfDate,
        waiting,
        answer,
    )

    private companion object {
        const val TYPE_IT = "Type in what the computer shows."
    }
}
