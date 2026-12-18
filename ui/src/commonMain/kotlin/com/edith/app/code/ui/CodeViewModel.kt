package com.edith.app.code.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.edith.app.code.feed.CodeArmOutcome
import com.edith.app.code.feed.CodeApprovals
import com.edith.app.code.feed.CodeCommand
import com.edith.app.code.feed.CodeControlState
import com.edith.app.code.feed.CodeDecisions
import com.edith.app.code.feed.CodeScreenState
import com.edith.app.code.feed.CodeSession
import com.edith.app.code.feed.CodeSessionRow
import com.edith.app.code.feed.CodeWords
import com.edith.app.code.feed.CommandLimits
import com.edith.app.code.feed.HeldMessages
import com.edith.app.code.feed.WireMessage
import com.edith.app.code.feed.WireWaiting
import com.edith.app.jarvis.FeedResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** An approval the owner is about to confirm with a second tap (it runs something on the PC). */
data class ApprovalConfirm(val approvalId: String, val kind: String, val tool: String, val summary: String, val diff: String?)

/** A saved session being read (not the live one): what the phone holds of it, and whether there are older messages. */
data class Reading(
    val id: String,
    val title: String,
    val project: String,
    val model: String,
    val live: Boolean,
    val messages: List<WireMessage>,
    val total: Int,
    val more: Boolean,
    val loading: Boolean = false,
)

/** The sessions list and the session open in it. */
data class Browsing(val sessions: List<CodeSessionRow>, val loading: Boolean = false, val reading: Reading? = null)

/** What the Code screen shows on top of the session: the message box, the last command's answer, and the sheets. */
data class CodeUi(
    val screen: CodeScreenState = CodeScreenState.Connecting,
    /** What the owner has typed but not sent. */
    val draft: String = "",
    /** Jarvis's answer to the last command, or why it did not happen; shown once and cleared. */
    val message: String? = null,
    /** True while a command is on its way, so the buttons wait rather than send twice. */
    val sending: Boolean = false,
    /** An approval waiting for its second tap, or null. */
    val confirm: ApprovalConfirm? = null,
    /** True while the "Let this phone control Jarvis for N minutes?" question is up. */
    val askingArm: Boolean = false,
    /** The sessions list (and a session open in it), or null for the live view. */
    val browsing: Browsing? = null,
)

/** The control the screen shows, whatever state it is in. */
fun CodeScreenState.control(): CodeControlState =
    when (this) {
        is CodeScreenState.Live -> view.control
        is CodeScreenState.NoSession -> control
        is CodeScreenState.JarvisAway -> last?.control ?: CodeControlState()
        else -> CodeControlState()
    }

/** The approval or question the agent is waiting on now, or null. */
fun CodeScreenState.waitingNow(): WireWaiting? = (this as? CodeScreenState.Live)?.view?.waiting

/**
 * The Code screen's view model (C77). It owns the draft, the sheets and the sessions list; the session itself holds the
 * long poll and the messages. Jarvis is asked only while the screen is on it.
 */
class CodeViewModel(private val session: CodeSession) : ViewModel(), CodeActions {
    private val _ui = MutableStateFlow(CodeUi())
    val ui: StateFlow<CodeUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            session.state.collect { screen ->
                val current = _ui.value
                // A sheet about an approval the PC has moved on from is closed: answering it would only be refused.
                val stale = current.confirm != null && screen.waitingNow()?.id != current.confirm.approvalId
                _ui.value = current.copy(screen = screen, confirm = if (stale) null else current.confirm)
                attemptOpen()
            }
        }
    }

    /** The screen came on screen: start asking Jarvis. */
    fun attach() = session.attach()

    /** The screen left: stop asking. A push tap that has not been carried out is forgotten: it must not fire on a later visit. */
    fun detach() {
        pendingOpen = null
        session.detach()
    }

    override fun draftChanged(text: String) {
        _ui.value = _ui.value.copy(draft = text)
    }

    /** Sends what is typed as a message in the live session (spec 3.6). The text stays in the box until Jarvis says it went, so a refusal loses nothing. */
    override fun send() {
        val text = _ui.value.draft.trim()
        if (text.isEmpty() || _ui.value.sending) return
        // What Jarvis would refuse is said here, without asking it.
        if (text.startsWith("/")) return say(CodeWords.SLASH)
        if (text.length > CommandLimits.TEXT_MAX) return say(CodeWords.TOO_LONG)
        _ui.value = _ui.value.copy(sending = true)
        viewModelScope.launch {
            val outcome = session.command(CodeCommand.Send(text))
            val now = _ui.value
            _ui.value = now.copy(
                sending = false,
                draft = if (outcome.isSuccess && now.draft.trim() == text) "" else now.draft,
                message = outcome.getOrNull()?.message ?: outcome.exceptionOrNull()?.message
            )
        }
    }

    /**
     * Answers the approval now waiting (spec 3.6). `"always"` is never offered: it is for the PC only. An approval that
     * runs something (a command, an extension, the web) asks for a second tap first.
     */
    override fun decide(waiting: WireWaiting, approve: Boolean) {
        if (approve && CodeApprovals.needsConfirm(waiting.approval)) {
            _ui.value = _ui.value.copy(confirm = ApprovalConfirm(waiting.id, waiting.approval, waiting.tool, waiting.summary, waiting.diff))
            return
        }
        runCommand(CodeCommand.Approve(waiting.id, if (approve) CodeDecisions.APPROVE else CodeDecisions.DENY))
    }

    override fun confirmApprove() {
        val confirm = _ui.value.confirm ?: return
        _ui.value = _ui.value.copy(confirm = null)
        runCommand(CodeCommand.Approve(confirm.approvalId, CodeDecisions.APPROVE))
    }

    override fun cancelConfirm() {
        _ui.value = _ui.value.copy(confirm = null)
    }

    /** Answers the question now waiting; a null answer skips it (spec 3.6). */
    override fun answer(questionId: String, text: String?) {
        if (text != null && text.length > CommandLimits.ANSWER_MAX) return say(CodeWords.ANSWER_TOO_LONG)
        runCommand(CodeCommand.Answer(questionId, text))
    }

    /** Stops the agent as the Stop button on the PC does (spec 3.6). */
    override fun stop() = runCommand(CodeCommand.Stop)

    override fun askArm() {
        _ui.value = _ui.value.copy(askingArm = true)
    }

    override fun cancelArm() {
        _ui.value = _ui.value.copy(askingArm = false)
    }

    /** Asks to control Jarvis for [minutes] (null: Jarvis's default); the screen has asked the owner first (spec 3.5). */
    override fun arm(minutes: Int?) {
        _ui.value = _ui.value.copy(askingArm = false)
        viewModelScope.launch {
            when (val outcome = session.arm(minutes)) {
                is CodeArmOutcome.Armed -> _ui.value = _ui.value.copy(message = null)
                is CodeArmOutcome.Failed -> _ui.value = _ui.value.copy(message = outcome.why)
            }
        }
    }

    override fun disarm() {
        viewModelScope.launch {
            session.disarm()
            _ui.value = _ui.value.copy(message = "Control turned off.")
        }
    }

    override fun messageShown() {
        _ui.value = _ui.value.copy(message = null)
    }

    // ---- The sessions list, and reading a saved session ----

    override fun openSessions() {
        val known = (_ui.value.screen as? CodeScreenState.NoSession)?.sessions.orEmpty()
        _ui.value = _ui.value.copy(browsing = Browsing(known, loading = true))
        viewModelScope.launch {
            val routes = session.routes() ?: return@launch say(CodeWords.UNREACHABLE).also { closeSessions() }
            when (val r = routes.sessions()) {
                is FeedResult.Ok -> update { it.copy(sessions = r.value.items, loading = false) }
                else -> {
                    update { it.copy(loading = false) }
                    say(CodeWords.forFailure(r))
                }
            }
        }
    }

    override fun closeSessions() {
        _ui.value = _ui.value.copy(browsing = null)
    }

    /** Back inside the sessions pane: out of the session being read, then out of the list. */
    override fun back() {
        val b = _ui.value.browsing ?: return
        _ui.value = _ui.value.copy(browsing = if (b.reading != null) b.copy(reading = null) else null)
    }

    override fun read(row: CodeSessionRow) {
        val from = _ui.value.browsing ?: Browsing(emptyList())
        _ui.value = _ui.value.copy(
            browsing = from.copy(reading = Reading(row.id, row.title, row.project, row.model, row.live, emptyList(), 0, more = false, loading = true))
        )
        viewModelScope.launch {
            val routes = session.routes() ?: return@launch say(CodeWords.UNREACHABLE)
            when (val r = routes.session(row.id, null, PAGE)) {
                is FeedResult.Ok -> updateReading(row.id) {
                    val a = r.value
                    it.copy(title = a.title.ifBlank { it.title }, project = a.project.ifBlank { it.project }, model = a.model.ifBlank { it.model }, live = a.live, messages = a.messages.filter { m -> m.index >= 0 }.sortedBy { m -> m.index }, total = a.total, more = a.more, loading = false)
                }
                else -> {
                    updateReading(row.id) { it.copy(loading = false) }
                    say(CodeWords.forFailure(r))
                }
            }
        }
    }

    /** Fetches the messages before the first one shown (spec 3.3: `more`). */
    override fun loadOlder() {
        val reading = _ui.value.browsing?.reading ?: return
        if (reading.loading || !reading.more) return
        val first = reading.messages.firstOrNull()?.index ?: return
        if (first <= 0) return
        updateReading(reading.id) { it.copy(loading = true) }
        viewModelScope.launch {
            val routes = session.routes() ?: return@launch say(CodeWords.UNREACHABLE)
            val from = (first - PAGE).coerceAtLeast(0)
            when (val r = routes.session(reading.id, from, first - from)) {
                is FeedResult.Ok -> updateReading(reading.id) {
                    val merged = HeldMessages.prepend(r.value.messages, it.messages)
                    it.copy(messages = merged, more = (merged.firstOrNull()?.index ?: 0) > 0, loading = false)
                }
                else -> {
                    updateReading(reading.id) { it.copy(loading = false) }
                    say(CodeWords.forFailure(r))
                }
            }
        }
    }

    /** Opens a saved session on the PC's Code page (spec 3.6); the PC's screen changes to it. Needs control. */
    override fun openOnPc(id: String) {
        if (_ui.value.sending) return
        _ui.value = _ui.value.copy(sending = true)
        viewModelScope.launch {
            val outcome = session.command(CodeCommand.Open(id))
            _ui.value = _ui.value.copy(
                sending = false,
                browsing = if (outcome.isSuccess) null else _ui.value.browsing,
                message = outcome.exceptionOrNull()?.message ?: outcome.getOrNull()?.message
            )
        }
    }

    // ---- A push tap (C77 part 4) ----

    /**
     * A tap on a Code push: open [id] on the PC's Code page. A tap that arrives before the screen could ask (a cold
     * launch, when Jarvis has not answered yet) waits for the first answer; when the named session is already the
     * live one, nothing is sent.
     */
    fun openSession(id: String) {
        if (id.isBlank()) return
        pendingOpen = id
        attemptOpen()
    }

    private var pendingOpen: String? = null

    private fun attemptOpen() {
        val id = pendingOpen ?: return
        // No Jarvis to ask (not paired, or not sharing Code): the tap is dropped, not kept for whenever one appears.
        val screen = _ui.value.screen
        if (screen is CodeScreenState.NoJarvis || screen is CodeScreenState.NotShared) { pendingOpen = null; return }
        if (session.routes() == null) return   // Jarvis has not answered yet: the collector tries again when the screen settles
        pendingOpen = null
        if ((session.state.value as? CodeScreenState.Live)?.view?.sessionId == id) return
        viewModelScope.launch {
            val outcome = session.command(CodeCommand.Open(id))
            _ui.value = _ui.value.copy(message = outcome.exceptionOrNull()?.message ?: outcome.getOrNull()?.message)
        }
    }

    private fun update(change: (Browsing) -> Browsing) {
        val b = _ui.value.browsing ?: return
        _ui.value = _ui.value.copy(browsing = change(b))
    }

    private fun updateReading(id: String, change: (Reading) -> Reading) = update { b ->
        val r = b.reading
        if (r != null && r.id == id) b.copy(reading = change(r)) else b
    }

    private fun say(message: String) {
        _ui.value = _ui.value.copy(message = message)
    }

    private fun runCommand(command: CodeCommand) {
        if (_ui.value.sending) return
        _ui.value = _ui.value.copy(sending = true)
        viewModelScope.launch {
            val outcome = session.command(command)
            _ui.value = _ui.value.copy(sending = false, message = outcome.getOrNull()?.message ?: outcome.exceptionOrNull()?.message)
        }
    }

    private companion object {
        /** How many messages a page of history holds (spec 3.3: at most 100). */
        const val PAGE = 40
    }
}
