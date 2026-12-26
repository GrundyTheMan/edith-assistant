package com.edith.app.code.feed

import kotlinx.serialization.Serializable

/**
 * The wire types of the Remote Control part of Jarvis's feed (C77; contract: `docs/design/jarvis-code-remote-spec.md`).
 * The shapes are Jarvis's own TypeScript (`src/shared/codeRemote.ts`), with the same field names. Every field has a
 * default so a field a newer or older Jarvis leaves out never breaks the parse, and every value Jarvis keeps as a
 * string union (a role, a tool status, what is waiting, the mode) stays a `String` here: compare with [CodeRoles],
 * [ToolStatuses], [CodeWaitingKinds] and [CodeModes], so a new value is shown, not thrown on. Parse with `feedJson`
 * (unknown fields ignored).
 */

/** Values of the string unions, so a typo can't compile into a wrong comparison. */
object CodeRoles {
    const val USER = "user"
    const val ASSISTANT = "assistant"
    const val TOOL = "tool"

    /** A message Jarvis added itself: a hook's output, a finished background job. Never typed by anyone. */
    const val NOTE = "note"
}

object ToolStatuses {
    const val AWAITING = "awaiting"
    const val RUNNING = "running"
    const val DONE = "done"
    const val ERROR = "error"
    const val DENIED = "denied"
}

object CodeWaitingKinds {
    const val APPROVAL = "approval"
    const val QUESTION = "question"
}

object CodeModes {
    const val ASK = "ask"
    const val ACCEPT_EDITS = "acceptEdits"
    const val ACCEPT_SAFE = "acceptSafe"
    const val PLAN = "plan"
    const val AUTO = "auto"
}

/** The decisions a phone may answer an approval with. `"always"` is refused by Jarvis: always-allow is for the PC only. */
object CodeDecisions {
    const val APPROVE = "approve"
    const val DENY = "deny"
}

/** The kinds of tool an approval is about, as Jarvis names them. */
object CodeApprovals {
    /** Approvals that run something on the PC (spec 3.6 and the design's second tap): the phone asks twice before sending these. */
    fun needsConfirm(kind: String): Boolean = kind == COMMAND || kind == EXTENSION || kind == WEB

    const val EDIT = "edit"
    const val COMMAND = "command"
    const val EXTENSION = "extension"
    const val PLAN = "plan"
    const val WEB = "web"
}

/**
 * One message of a session (spec part 2). Pictures are never sent: [images] says how many there are. [text] is at most
 * 6000 characters (500 for a note), [tool]?.diff 5000 and [tool]?.output 1500, cut with `…` at the cut.
 */
@Serializable
data class WireMessage(
    /** Its position in the session, from 0. [CodeLiveAnswer.messages] always start at the answer's `from`. */
    val index: Int = -1,
    val role: String = CodeRoles.USER,
    val text: String = "",
    /**
     * What the model thought before an assistant reply. Jarvis sends it with its newest few replies only, at most 4000
     * characters (the latest part); null otherwise, and from an older Jarvis.
     */
    val thinking: String? = null,
    /** Milliseconds since 1970; the PC's clock (spec 4.7). */
    val at: Long = 0,
    /** Set when the model call failed: at most 500 characters. */
    val error: String? = null,
    /** The reply was stopped by the user. */
    val stopped: Boolean = false,
    /** How many pictures the message has; the pictures themselves are never sent. */
    val images: Int = 0,
    /** Set when [role] is [CodeRoles.TOOL]. */
    val tool: WireTool? = null,
)

/** What a tool message acted on (spec part 2). [summary] is one short piece of text: the file, the command, the address. */
@Serializable
data class WireTool(
    /** `'edit_file'`, `'run_command'`, … */
    val name: String = "",
    val summary: String = "",
    val status: String = ToolStatuses.DONE,
    /** The change for an edit; at most 5000 characters. */
    val diff: String? = null,
    /** What the tool printed; at most 1500 characters. */
    val output: String? = null,
)

/**
 * What the agent is waiting for, or null when it is not waiting (spec part 2). [id] changes every time the agent starts
 * waiting: it is how a phone answers **the thing it is looking at** and not a later one (spec 4.2).
 */
@Serializable
data class WireWaiting(
    val kind: String = CodeWaitingKinds.APPROVAL,
    val id: String = "",
    /** An approval: which kind of thing is waiting. */
    val approval: String = CodeApprovals.COMMAND,
    /** An approval: the tool's name, and what it acts on in one short piece of text. */
    val tool: String = "",
    val summary: String = "",
    /** An edit's change. */
    val diff: String? = null,
    /** A command's text, or for [CodeApprovals.PLAN] the plan (at most 4000 characters). */
    val text: String? = null,
    /** A question: what the agent asked. */
    val question: String = "",
    /** A question: the choices offered; empty means a free-text answer. */
    val options: List<String> = emptyList(),
)

/**
 * The live session (spec part 2): what Jarvis last heard from the PC's Code page. [project] is the project folder's
 * name only, never its path. [busy] means the agent is working; [queued] counts messages sent while it works.
 */
@Serializable
data class LiveSession(
    val sessionId: String = "",
    val title: String = "",
    val project: String = "",
    val model: String = "",
    val mode: String = CodeModes.ASK,
    val busy: Boolean = false,
    val queued: Int = 0,
    val waiting: WireWaiting? = null,
    /** How many messages the session has. */
    val total: Int = 0,
    /** When the PC's Code page made this snapshot. */
    val at: Long = 0,
)

// ---- The routes' answers ---------------------------------------------------------------------------------------------

/** `GET /v1/shared`'s `code` field (spec part 1). Absent means this Jarvis has no Remote Control: the app hides the feature. */
@Serializable
data class SharedCode(
    /** The owner switched on sharing of Code sessions. */
    val shared: Boolean = false,
    /** The global control switch is on **and** this phone is ticked. */
    val control: Boolean = false,
)

/** `GET /v1/code/status`'s `control` (spec 3.1). [allowed] is the same as `code.control` in part 1. */
@Serializable
data class CodeControlState(
    val allowed: Boolean = false,
    val armed: Boolean = false,
    /** While armed: when control ends by itself. Every command Jarvis accepts moves it on. */
    val until: Long? = null,
    val defaultMinutes: Int = 30,
    val maxMinutes: Int = 120,
) {
    /** Whether this phone may send commands now (spec 3.5): Jarvis allows it, the phone has armed itself, and the time has not run out. */
    fun canDrive(nowMs: Long): Boolean = allowed && armed && (until == null || until > nowMs)

    /** Whole minutes of control left (at least 1 while it lasts), or null when not armed or no end is known. */
    fun minutesLeft(nowMs: Long): Int? = until?.takeIf { armed && it > nowMs }?.let { ((it - nowMs) + 59_999L).div(60_000L).toInt() }
}

/** `GET /v1/code/status`'s `live`, the short form: null when no session is open or the page has not reported. */
@Serializable
data class CodeStatusLive(
    val sessionId: String = "",
    val title: String = "",
    val busy: Boolean = false,
    /** `"approval"`, `"question"` or null (spec 3.1). */
    val waiting: String? = null,
)

/** `GET /v1/code/status` (spec 3.1). Asking counts as interest: the PC's Code page keeps Jarvis up to date for 90 seconds. */
@Serializable
data class CodeStatusAnswer(
    val pcName: String = "",
    val control: CodeControlState = CodeControlState(),
    val live: CodeStatusLive? = null,
    /** Chosen when Jarvis started: a phone with an old one starts over. */
    val epoch: Long = 0,
    /** Counts every change to the snapshot, not message counts (spec 4.4). */
    val rev: Long = 0,
)

/** One row of `GET /v1/code/sessions` (spec 3.2). */
@Serializable
data class CodeSessionRow(
    val id: String = "",
    val title: String = "",
    val project: String = "",
    val model: String = "",
    val updatedAt: Long = 0,
    /** Whether this is the session open on the PC's Code page. */
    val live: Boolean = false,
    val busy: Boolean = false,
    val waiting: String? = null,
)

/** `GET /v1/code/sessions` (spec 3.2): every saved session of every project, newest first. */
@Serializable
data class CodeSessionsAnswer(val items: List<CodeSessionRow> = emptyList(), val more: Boolean = false)

/** `GET /v1/code/session` (spec 3.3): one session's messages, for reading history. */
@Serializable
data class CodeSessionAnswer(
    val id: String = "",
    val title: String = "",
    val project: String = "",
    val model: String = "",
    val total: Int = 0,
    /** The index of the first message in [messages]. */
    val from: Int = 0,
    val live: Boolean = false,
    val messages: List<WireMessage> = emptyList(),
    /** True when there are older messages before [from]. */
    val more: Boolean = false,
)

/**
 * `GET /v1/code/live` (spec 3.4): the long poll that keeps a phone showing the live session.
 *
 * [none] is true when no session is open; the other fields are then not sent. [reset] means "throw away what you hold
 * for this session and use [messages] as they are" (spec 3.4): no session, a different session, more messages than
 * there are, a gap, or the answer had to be cut. After a reset with [from] above 0 the phone can fetch older messages
 * with `GET /v1/code/session`.
 */
@Serializable
data class CodeLiveAnswer(
    val epoch: Long = 0,
    val rev: Long = 0,
    val reset: Boolean = false,
    /** `messages[0].index` equals this (spec 3.4). */
    val from: Int = 0,
    val none: Boolean = false,
    val sessionId: String = "",
    val title: String = "",
    val project: String = "",
    val model: String = "",
    val mode: String = CodeModes.ASK,
    val busy: Boolean = false,
    val queued: Int = 0,
    val waiting: WireWaiting? = null,
    val total: Int = 0,
    val at: Long = 0,
    val messages: List<WireMessage> = emptyList(),
)

/** `POST /v1/code/arm` and `disarm` (spec 3.5). */
@Serializable
data class CodeArmAnswer(val armed: Boolean = false, val until: Long? = null, val minutes: Int = 0)

/** `POST /v1/code/command` (spec 3.6). [repeat] is true when this request id was already done: a retry never runs it twice. */
@Serializable
data class CommandAnswer(val ok: Boolean = false, val message: String = "", val repeat: Boolean = false)