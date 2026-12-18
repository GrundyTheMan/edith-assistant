package com.edith.app.code.feed

import com.edith.app.jarvis.FeedResult

/**
 * Plain-English words for everything that can go wrong driving a Code session from the phone (C77 spec 3.6 and 5).
 * These are the strings. Jarvis's own message is used where the contract says the phone may show it, so an error code a
 * newer Jarvis adds is still explained rather than dropped.
 */
object CodeWords {
    const val UNREACHABLE = "Edith can't reach Jarvis. Is the PC on, Jarvis running, and Tailscale connected (away from home)?"
    const val UNAUTHORIZED = "Jarvis removed this phone: pair it again."
    const val NOT_SHARED = "Jarvis isn't sharing Code sessions with this phone."
    const val NO_SESSION = "Jarvis isn't showing a Code session. Open one on the PC."
    const val CODE_UNAVAILABLE = "Jarvis's Code page didn't answer. Is the Code page open on the PC?"
    const val CONTROL_OFF = "Jarvis lets this phone watch Code sessions, not control them. Tick this phone for Code in Jarvis."
    const val NOT_ARMED = "Control is off on this phone. Turn it on to send anything."
    const val STALE = "That has changed on the PC. Edith has fetched the newest."
    const val BUSY = "Jarvis is still working. Wait for it to finish."
    const val NOT_FOUND = "Jarvis doesn't have that session any more."
    const val TOO_MANY = "Too many commands at once. Wait a moment and try again."
    const val BAD_REQUEST = "Jarvis didn't understand that. (It may be an older version.)"
    const val UNEXPECTED = "Jarvis answered something Edith didn't expect."

    const val SLASH = "Commands that start with / only work on the PC."
    const val TOO_LONG = "That message is too long (8000 characters at most)."
    const val ANSWER_TOO_LONG = "That answer is too long (2000 characters at most)."
    const val TURN_ON_CONTROL = "Turn on control to answer."
    const val TURN_ON_CONTROL_TO_SEND = "Turn on control to send a message."
    const val ALREADY_LIVE = "That is the live session on the PC."

    /** The message shown when a phone tries to drive while it is only watching. */
    const val ARM_FIRST = "Let this phone control Jarvis for a while?"

    /** The words for an error answer. */
    fun forError(e: FeedResult.Err): String = when (e.code) {
        "CODE_NOT_SHARED", "NOT_SHARED" -> NOT_SHARED
        "CODE_CONTROL_OFF" -> CONTROL_OFF
        "CODE_NOT_ARMED" -> NOT_ARMED
        "CODE_NO_SESSION" -> NO_SESSION
        "CODE_UNAVAILABLE" -> CODE_UNAVAILABLE
        "CODE_STALE" -> STALE
        "CODE_BUSY" -> BUSY
        "NOT_FOUND" -> NOT_FOUND
        "TOO_MANY" -> TOO_MANY
        "BAD_REQUEST" -> sentence(e.message) ?: BAD_REQUEST
        // An unknown code: Jarvis's own words are better than a guess (spec 5).
        else -> sentence(e.message) ?: UNEXPECTED
    }

    /** The words for any result that isn't `Ok`. */
    fun forFailure(r: FeedResult<*>): String = when (r) {
        is FeedResult.Ok -> ""
        is FeedResult.Err -> forError(r)
        FeedResult.Unreachable -> UNREACHABLE
        FeedResult.Unauthorized -> UNAUTHORIZED
    }

    /** Jarvis's sentence, when it sent one and it isn't blank. */
    private fun sentence(message: String): String? = message.trim().takeIf { it.isNotEmpty() }

    /** What control is on for, in the words the arm prompt uses. */
    fun armPrompt(minutes: Int): String = "Let this phone control Jarvis for $minutes minutes?"
}