package com.edith.app.code.feed

import com.edith.app.jarvis.FeedResult

/**
 * The routes of the Remote Control feed as the rest of the app uses them (C77 spec 3). [CodeFeedApi] is the real one;
 * tests use fakes, so the session and the screen can be checked without a network. Every function returns a
 * [FeedResult]: none throws for a network or server problem, and a cancelled coroutine cancels the HTTP call.
 *
 * All need the device token and all answer `404 NOT_SHARED` unless the owner shares Code sessions.
 */
interface CodeRoutes {
    /**
     * Spec 3.1. **Asking counts as interest**: for the next 90 seconds the PC's Code page keeps Jarvis up to date, which
     * is what makes the long poll in [live] work while the app is in front.
     */
    suspend fun status(): FeedResult<CodeStatusAnswer>

    /** Spec 3.2: every saved session of every project, newest first. [limit] is 1 to 100. */
    suspend fun sessions(limit: Int = 30): FeedResult<CodeSessionsAnswer>

    /**
     * Spec 3.3: one session's messages, for reading history. [from] is the index of the first message wanted (Jarvis
     * defaults to the last 40); [limit] is at most 100. `more` says there are older ones before [from].
     */
    suspend fun session(id: String, from: Int? = null, limit: Int = 40): FeedResult<CodeSessionAnswer>

    /**
     * Spec 3.4: the long poll that keeps a phone showing the live session. Send the [epoch] and [rev] of the last answer
     * and what the phone holds ([sessionId], [have] messages); Jarvis answers at once when they are out of date, and
     * otherwise waits up to [waitS] seconds (0 to 25) for a change. Omit [epoch] and [rev] to ask now.
     */
    suspend fun live(epoch: Long? = null, after: Long? = null, sessionId: String? = null, have: Int? = null, waitS: Int = 0): FeedResult<CodeLiveAnswer>

    /**
     * Spec 3.5: ask to control Jarvis for [minutes] (5 to 120, default 30). Needs control allowed, else
     * `403 CODE_CONTROL_OFF`. **Every command Jarvis accepts moves `until` on**, and armed ends by itself.
     */
    suspend fun arm(minutes: Int? = null): FeedResult<CodeArmAnswer>

    /** Spec 3.5: end control at once. */
    suspend fun disarm(): FeedResult<CodeArmAnswer>

    /**
     * Spec 3.6: run one command. [requestId] is this phone's own id for it: sending the same id again (a retry after a
     * lost reply) is answered with the first answer and never run twice.
     */
    suspend fun command(command: CodeCommand, requestId: String): FeedResult<CommandAnswer>
}