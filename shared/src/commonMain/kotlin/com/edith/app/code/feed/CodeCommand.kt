package com.edith.app.code.feed

import com.edith.app.core.util.systemRandom
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The typed commands Edith sends to Jarvis's `POST /v1/code/command` (C77 spec 3.6). They are Jarvis's own
 * `CodeCommand`: the five kinds below, with exactly these names and fields.
 *
 * Written as `{"requestId":"…","command":{"type":"send","text":"…"}}`: the discriminator is `type`, so this uses its own
 * [codeCommandJson] rather than `feedJson`, which has no discriminator. `encodeDefaults = false` and `explicitNulls =
 * false` mean an optional left null is left out of the JSON, and [CommandLimits] is what Jarvis enforces.
 */
sealed interface CodeCommand {
    /**
     * Sent as a user message in the live session; queued for the agent's next step when it is working (spec 3.6).
     * [text] is 1 to 8000 characters and must not start with `/`. [sessionId], when given, must be the live one.
     */
    data class Send(val text: String, val sessionId: String? = null) : CodeCommand

    /**
     * Answers the waiting approval **once** (spec 3.6). [decision] is `"approve"` or `"deny"` from [CodeDecisions]:
     * `"always"` is refused, because always-allow is for the PC only. [approvalId] must be the `WireWaiting.id` of the
     * approval now waiting.
     */
    data class Approve(val approvalId: String, val decision: String) : CodeCommand

    /**
     * Answers the agent's question (`ask_user`, spec 3.6). [answer] is at most 2000 characters, or null to skip.
     * [questionId] must be the question now waiting.
     */
    data class Answer(val questionId: String, val answer: String? = null) : CodeCommand

    /** Stops the agent as the Stop button does (spec 3.6). With nothing running Jarvis still answers 200. */
    data object Stop : CodeCommand

    /**
     * Opens that saved session on the PC's Code page, changing the PC's screen to it (spec 3.6). Works with no session
     * open; refused with `CODE_BUSY` while the agent is working.
     */
    data class Open(val sessionId: String) : CodeCommand
}

/**
 * Writes a command as `{"type":"send","text":"…"}`.
 *
 * Hand-built rather than `@Serializable`, because the two optional fields need **opposite** settings and no single `Json`
 * can give both. Jarvis checks `send.sessionId` with `!== undefined` and then refuses a `null`, so it must be left out;
 * it checks `answer.answer` with `!== null` and then refuses `undefined`, so a skipped question must send an explicit
 * `null`. (`kotlinx.serialization`'s `explicitNulls = false` drops the second, which would make every "skip" fail with
 * Jarvis's "answer must be text … or null to skip.")
 */
fun commandJson(command: CodeCommand): JsonElement =
    when (command) {
        is CodeCommand.Send ->
            buildJsonObject {
                put("type", "send")
                put("text", command.text)
                command.sessionId?.let { put("sessionId", it) }
            }

        is CodeCommand.Approve ->
            buildJsonObject {
                put("type", "approve")
                put("approvalId", command.approvalId)
                put("decision", command.decision)
            }

        is CodeCommand.Answer ->
            buildJsonObject {
                put("type", "answer")
                put("questionId", command.questionId)
                // Always sent: an answer of null (skip) must be told apart from no answer at all.
                put("answer", command.answer)
            }

        CodeCommand.Stop -> buildJsonObject { put("type", "stop") }

        is CodeCommand.Open ->
            buildJsonObject {
                put("type", "open")
                put("sessionId", command.sessionId)
            }
    }

/** The whole `POST /v1/code/command` body (spec 3.6). */
fun commandRequestBody(command: CodeCommand, requestId: String): String =
    buildJsonObject {
        put("requestId", requestId)
        put("command", commandJson(command))
    }.toString()

/** The command's type ("send", "approve"…), for logs. Contents are never logged (spec 4.5), so this is all that is. */
val CodeCommand.type: String
    get() = (commandJson(this) as JsonObject).getValue("type").jsonPrimitive.content

/** `POST /v1/code/arm`'s body: `{}` when the owner did not choose a length, so Jarvis uses its own default. */
val armRequestBody: (minutes: Int?) -> String = { minutes ->
    buildJsonObject { if (minutes != null) put("minutes", minutes) }.toString()
}

/** The characters a request id may use (spec 3.6): letters, digits, `-` and `_`. */
private const val ID_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

/**
 * A fresh request id for [CodeCommand]: 22 characters from 128 random bits, inside the 8 to 64 the contract allows.
 * Jarvis remembers the last 200 ids per phone for five minutes, so a retry after a lost reply is answered with the first
 * answer instead of running the command twice — which only works if every command gets a new id.
 */
fun newRequestId(): String {
    val bytes = ByteArray(16)
    systemRandom().nextBytes(bytes)
    return buildString { bytes.forEach { append(ID_ALPHABET[(it.toInt() and 0xFF) % ID_ALPHABET.length]) } }
}

/** What Jarvis enforces on a command (spec 3.6), so the app can say so before asking Jarvis. */
object CommandLimits {
    /** 1 to 8000 characters; must not start with `/` (`/` commands are not in this version). */
    const val TEXT_MIN = 1
    const val TEXT_MAX = 8000
    const val ANSWER_MAX = 2000

    /** A request id is 8 to 64 letters, digits, `-` or `_`. */
    const val REQUEST_ID_MIN = 8
    const val REQUEST_ID_MAX = 64

    /** More than five commands a second from one phone is `429 TOO_MANY`. */
    const val MAX_PER_SECOND = 5

    /** True when [text] is a message Jarvis would accept: not empty, not over the limit, and not a `/` command. */
    fun textOk(text: String): Boolean = text.isNotBlank() && text.length <= TEXT_MAX && !text.trimStart().startsWith("/")
}