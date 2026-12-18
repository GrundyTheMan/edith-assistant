package com.edith.app.code.feed

import com.edith.app.core.time.Clock
import com.edith.app.jarvis.FeedResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.math.min
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** What the Code screen shows: the live session, the messages held for it, and whether this phone may drive. */
data class CodeView(
    val sessionId: String = "",
    val title: String = "",
    val project: String = "",
    val model: String = "",
    val mode: String = CodeModes.ASK,
    val busy: Boolean = false,
    val queued: Int = 0,
    val waiting: WireWaiting? = null,
    val total: Int = 0,
    val messages: List<WireMessage> = emptyList(),
    /** Control as Jarvis last said it (spec 3.1): whether this phone may drive, and whether it has armed itself. */
    val control: CodeControlState = CodeControlState(),
    /** True when the screen has left and come back and nothing newer has arrived yet. */
    val stale: Boolean = false,
)

/** What the Code page is showing (C77). */
sealed interface CodeScreenState {
    data object NoJarvis : CodeScreenState
    data object NotShared : CodeScreenState
    data object Connecting : CodeScreenState

    /** The live session as Jarvis last said it, with the messages [HeldMessages] has merged. */
    data class Live(val view: CodeView) : CodeScreenState

    /** No session is open on the PC's Code page: [sessions] are the saved ones, to read or to open there; [control] is what Jarvis says about driving. */
    data class NoSession(val control: CodeControlState, val sessions: List<CodeSessionRow>) : CodeScreenState

    /** Edith cannot reach Jarvis: the last view (if any) is shown greyed with [why]. */
    data class JarvisAway(val last: CodeView?, val why: String) : CodeScreenState
}

/**
 * Holds a Code session while the Code screen is on screen (C77 spec 3.4). [attach] starts a loop that long-polls Jarvis's
 * `live` route and publishes each change; [detach] stops it. Nothing runs while the screen is away.
 *
 * The loop never spins: an answer with an unchanged revision arrives only after Jarvis's wait, and a failure waits
 * 2, 4, 8 … 30 seconds before asking again. Messages are merged by [HeldMessages], never replaced by accident.
 */
@OptIn(ExperimentalAtomicApi::class)
class CodeSession(
    private val feed: CodeFeedSource,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<CodeScreenState>(CodeScreenState.Connecting)
    val state: StateFlow<CodeScreenState> = _state.asStateFlow()

    /** The last good view, kept while Jarvis is away and between visits to the screen. */
    @Volatile var lastView: CodeView? = null
        private set

    /** What the phone holds for the live session, so the next poll can ask for everything after it. */
    @Volatile private var held = HeldMessages.Held.Empty

    @Volatile private var routes: CodeRoutes? = null

    /**
     * Control as Jarvis last said it (spec 3.1). Kept apart from the view, so it survives a moment with no session open
     * and the screen never offers the wrong arm button.
     */
    @Volatile var control: CodeControlState = CodeControlState()
        private set

    private var statusAt: Instant? = null

    /**
     * The request id of each command that has not been answered yet, by the command's own JSON. A retry after a lost
     * reply (the first answer never came) sends the **same** id, so Jarvis answers with the first answer instead of
     * running it twice; once any answer arrives the id is dropped and the next command is a new one.
     */
    private val pendingIds = HashMap<String, String>()

    /** The routes of the Jarvis sharing Code sessions, once found: the screen asks them for a session's history. */
    fun routes(): CodeRoutes? = routes

    private val jobRef = AtomicReference<Job?>(null)

    /** The screen came on screen. */
    fun attach() {
        jobRef.exchange(null)?.cancel()
        val last = lastView
        _state.value = if (last != null) CodeScreenState.Live(last.copy(stale = true)) else CodeScreenState.Connecting
        jobRef.store(scope.launch { run() })
    }

    /** The screen left: stop asking. Control is left to end on Jarvis's own timer; disarming is the owner's choice. */
    fun detach() {
        jobRef.exchange(null)?.cancel()
        lastView?.let { _state.value = CodeScreenState.Live(it.copy(stale = true)) }
    }

    /** Asks again at once, without the wait (after a command, so the screen updates without waiting for the next change). */
    fun refreshNow() {
        if (jobRef.load() == null) return
        jobRef.exchange(null)?.cancel()
        jobRef.store(scope.launch { run() })
    }

    /**
     * Runs one command (spec 3.6) and then asks again at once. The failure's message is the plain-English words for why
     * it did not happen; the request id is this phone's, so a retry never runs the command twice.
     */
    suspend fun command(command: CodeCommand): Result<CommandAnswer> {
        val r = routes ?: return Result.failure(IllegalStateException(CodeWords.UNREACHABLE))
        val key = commandJson(command).toString()
        val requestId = pendingIds.getOrPut(key) { newRequestId() }
        val answer = r.command(command, requestId)
        // Anything but "no answer reached us" settles the id.
        if (answer !is FeedResult.Unreachable) pendingIds.remove(key)
        return when (answer) {
            is FeedResult.Ok -> {
                refreshStatus()
                refreshNow()
                Result.success(answer.value)
            }
            is FeedResult.Err -> {
                // A stale approval means the screen is showing something the PC has moved on from.
                if (answer.code == "CODE_STALE" || answer.code == "CODE_NO_SESSION") refreshNow()
                // Not armed or control switched off: the screen's arm button must follow at once.
                if (answer.code == "CODE_NOT_ARMED" || answer.code == "CODE_CONTROL_OFF") refreshStatus()
                Result.failure(IllegalStateException(CodeWords.forError(answer)))
            }
            FeedResult.Unreachable -> Result.failure(IllegalStateException(CodeWords.UNREACHABLE))
            FeedResult.Unauthorized -> {
                pendingIds.remove(key)
                Result.failure(IllegalStateException(CodeWords.UNAUTHORIZED))
            }
        }
    }

    /** Asks to control Jarvis for [minutes] (spec 3.5). */
    suspend fun arm(minutes: Int? = null): CodeArmOutcome {
        val r = routes ?: return CodeArmOutcome.Failed(CodeWords.UNREACHABLE)
        return when (val answer = r.arm(minutes)) {
            is FeedResult.Ok -> {
                refreshStatus()
                CodeArmOutcome.Armed(answer.value)
            }
            is FeedResult.Err -> {
                // Control was switched off in Jarvis: the screen must stop offering to arm.
                if (answer.code == "CODE_CONTROL_OFF") refreshStatus()
                CodeArmOutcome.Failed(CodeWords.forError(answer))
            }
            FeedResult.Unreachable -> CodeArmOutcome.Failed(CodeWords.UNREACHABLE)
            FeedResult.Unauthorized -> CodeArmOutcome.Failed(CodeWords.UNAUTHORIZED)
        }
    }

    /** Ends control at once (spec 3.5). */
    suspend fun disarm() {
        val r = routes ?: return
        when (r.disarm()) {
            is FeedResult.Ok -> Unit
            else -> Unit
        }
        refreshStatus()
    }

    /** Reads what Jarvis says about control (spec 3.1) and puts it on the screen. Asking also counts as interest. */
    private suspend fun refreshStatus() {
        val r = routes ?: return
        when (val answer = r.status()) {
            is FeedResult.Ok -> {
                control = answer.value.control
                statusAt = clock.now()
                lastView = lastView?.copy(control = control)
                when (val now = _state.value) {
                    is CodeScreenState.Live -> _state.value = CodeScreenState.Live(now.view.copy(control = control))
                    is CodeScreenState.NoSession -> _state.value = now.copy(control = control)
                    else -> Unit
                }
            }
            else -> Unit
        }
    }

    /** Control is read again when the screen attaches, after a command, and about every minute while it is on screen (the owner may change it on the PC). */
    private fun statusDue(): Boolean {
        val at = statusAt ?: return true
        return clock.now() - at >= STATUS_EVERY_S.seconds
    }

    private fun publish(view: CodeView) {
        lastView = view
        _state.value = CodeScreenState.Live(view)
    }

    private fun away(why: String) {
        _state.value = CodeScreenState.JarvisAway(lastView, why)
    }

    private suspend fun run() {
        var failures = 0
        var access: CodeAccess? = null
        while (scope.isActive) {
            if (access == null) access = feed.access()
            when (val a = access) {
                CodeAccess.NoJarvis -> { _state.value = CodeScreenState.NoJarvis; return }
                CodeAccess.NotShared -> { _state.value = CodeScreenState.NotShared; return }
                is CodeAccess.Away -> {
                    away(a.why)
                    if (a.removed) return
                    failures++
                    delay(backoff(failures))
                    access = null
                }
                is CodeAccess.Ready -> {
                    routes = a.api
                    // `live` carries no control state, so without this the screen would never learn whether this
                    // phone may drive and would offer the wrong arm button (spec 3.1).
                    if (statusDue()) refreshStatus()
                    val have = held
                    when (val r = a.api.live(epoch = if (have.epoch > 0) have.epoch else null, after = if (have.rev > 0) have.rev else null, sessionId = have.sessionId, have = if (have.sessionId != null) have.have else null, waitS = if (held.rev > 0) WAIT_S else 0)) {
                        is FeedResult.Ok -> {
                            failures = 0
                            val answer = r.value
                            if (answer.none) {
                                held = HeldMessages.Held.Empty
                                lastView = null
                                val saved = (a.api.sessions() as? FeedResult.Ok)?.value?.items.orEmpty()
                                _state.value = CodeScreenState.NoSession(control, saved)
                            } else {
                                held = HeldMessages.merge(held, answer)
                                publish(
                                    CodeView(
                                        sessionId = answer.sessionId,
                                        title = answer.title,
                                        project = answer.project,
                                        model = answer.model,
                                        mode = answer.mode,
                                        busy = answer.busy,
                                        queued = answer.queued,
                                        // A waiting kind this app does not know is left out, not drawn as an empty card.
                                        waiting = answer.waiting?.takeIf { it.kind == CodeWaitingKinds.APPROVAL || it.kind == CodeWaitingKinds.QUESTION },
                                        total = answer.total,
                                        messages = held.messages,
                                        control = control
                                    )
                                )
                            }
                        }
                        is FeedResult.Err -> when {
                            r.code == "CODE_NOT_SHARED" || r.code == "NOT_SHARED" -> { _state.value = CodeScreenState.NotShared; return }
                            r.status == 429 -> delay(TOO_MANY_WAIT_MS)
                            else -> {
                                failures++
                                away(CodeWords.forError(r))
                                held = HeldMessages.Held.Empty
                                delay(backoff(failures))
                            }
                        }
                        FeedResult.Unauthorized -> { away(CodeWords.UNAUTHORIZED); return }
                        FeedResult.Unreachable -> {
                            failures++
                            away(CodeWords.UNREACHABLE)
                            held = HeldMessages.Held.Empty
                            access = null
                            delay(backoff(failures))
                        }
                    }
                }
                null -> return
            }
        }
    }

    companion object {
        /** Jarvis holds a poll up to 25 s (spec 3.4); 20 leaves room for the network. */
        const val WAIT_S = 20
        const val TOO_MANY_WAIT_MS = 3_000L

        /** Control is read again this often while the screen is on (seconds). */
        const val STATUS_EVERY_S = 60

        /** After the n-th failure in a row: 2 s, 4 s, 8 s … at most 30 s. */
        fun backoff(failures: Int): Long = min(2_000L shl (failures - 1).coerceIn(0, 10), 30_000L)
    }
}

/** What asking to control came to (spec 3.5). */
sealed interface CodeArmOutcome {
    data class Armed(val answer: CodeArmAnswer) : CodeArmOutcome

    /** Jarvis refused: [why] is in plain words. */
    data class Failed(val why: String) : CodeArmOutcome
}