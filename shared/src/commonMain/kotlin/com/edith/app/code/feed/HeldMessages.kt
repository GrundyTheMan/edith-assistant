package com.edith.app.code.feed

/**
 * Merges what Jarvis's `GET /v1/code/live` answers into the messages a phone holds (C77 spec 3.4). Pure, so the rules
 * that are easy to get wrong are tested without a network.
 *
 * The rules are the contract's, in the contract's order:
 * - **`reset: true`** means throw away what is held and use the answer's messages as they are. Jarvis sends it when the
 *   phone has no session, a different session, more messages than there are (the session was rewound), a gap, or the
 *   answer had to be cut.
 * - Otherwise the answer carries the message the phone already has **last** (a streaming reply grows, so it is replaced)
 *   and everything after it.
 * - `messages[0].index` equals the answer's `from`.
 *
 * Nothing here draws or stores: [merge] returns what the screen should show.
 */
object HeldMessages {
    /**
     * The messages a phone holds for one session, with the epoch and revision they came from and the session they belong
     * to. `null` session means the phone holds nothing yet.
     *
     * Jarvis keeps only the last 60 messages of a long session, so what is held may start at an index above 0: the
     * messages are placed by their own `index`, never by their position in the list.
     */
    data class Held(
        val sessionId: String?,
        val messages: List<WireMessage>,
        val epoch: Long,
        val rev: Long,
    ) {
        /**
         * What the phone sends as `have` (spec 3.4): the index after the last message it holds, which is how many messages the
         * session has as far as the phone knows. **Not** the number of messages held: with a session of 100 messages the phone
         * holds indexes 40 to 99, and `have` is 100.
         */
        val have: Int get() = (messages.lastOrNull()?.index ?: -1) + 1

        /** The index of the first message held; 0 when nothing is held. */
        val firstIndex: Int get() = messages.firstOrNull()?.index ?: 0

        /** Whether the session has older messages than the phone holds (fetch them with `GET /v1/code/session`). */
        val hasOlder: Boolean get() = messages.isNotEmpty() && firstIndex > 0

        companion object {
            val Empty = Held(null, emptyList(), 0, 0)
        }
    }

    /**
     * Folds one `live` answer into [held]. Returns [Held.Empty] when the answer says there is no live session (spec 3.4:
     * `{ "epoch":…, "rev":…, "none": true }`) — the phone keeps nothing, and asks again.
     *
     * The session's message count is read from the answer's `total`, which is what decides whether what the phone holds
     * is still valid. A message without a usable `index` (a field a newer or older Jarvis left out) cannot be placed and is
     * dropped.
     */
    fun merge(held: Held, answer: CodeLiveAnswer): Held {
        if (answer.none) return Held.Empty
        val came = answer.messages.filter { it.index >= 0 }.sortedBy { it.index }
        // A reset replaces everything (spec 3.4). So does a different session, and so does holding more than there are:
        // the session was rewound, and the phone's tail is past the end.
        val replace = answer.reset || held.sessionId != answer.sessionId || held.have > answer.total
        val merged: List<WireMessage> = if (replace) came else append(held.messages, came)
        return Held(answer.sessionId, merged, answer.epoch, answer.rev)
    }

    /**
     * Adds [came] to [held] where they meet, by index.
     *
     * Jarvis answers with everything from `have - 1` (`codeRemote.ts` `liveReply`): **the phone's last message again**,
     * which may have grown, and then the new ones. So an answer starting at a message the phone holds replaces it and what
     * follows; one starting right after the last held message is added; anything else is a gap and cannot be merged, so
     * everything is replaced instead: a wrong order is worse than a reload.
     */
    private fun append(held: List<WireMessage>, came: List<WireMessage>): List<WireMessage> {
        if (came.isEmpty()) return held
        if (held.isEmpty()) return came
        val first = came.first().index
        val at = held.indexOfFirst { it.index == first }
        if (at >= 0) return held.take(at) + came
        if (first == held.last().index + 1) return held + came
        return came
    }

    /**
     * Whether the phone must fetch older messages with `GET /v1/code/session` (spec 3.4): after a reset that did not
     * start at the beginning of the session.
     */
    fun hasOlder(held: Held, answer: CodeLiveAnswer): Boolean = (answer.reset || held.sessionId != answer.sessionId) && answer.from > 0

    /** Puts older messages (from `GET /v1/code/session`) before what is held, without repeating any. */
    fun prepend(older: List<WireMessage>, held: List<WireMessage>): List<WireMessage> {
        val firstHeld = held.firstOrNull()?.index ?: Int.MAX_VALUE
        return older.filter { it.index in 0 until firstHeld }.sortedBy { it.index } + held
    }
}
