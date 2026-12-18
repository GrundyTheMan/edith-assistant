package com.edith.app.code.feed

import com.edith.app.jarvis.FeedResult

/**
 * A [CodeRoutes] a test drives, so the session can be checked without a network.
 *
 * `live` is a [Channel] and **suspends when it is empty**, which is what Jarvis does when it holds a poll open: without
 * that the session's loop would spin, answering instantly forever, and no test could say what the screen shows.
 */
class FakeCodeRoutes : CodeRoutes {
    /** What `live` answers, in order. Empty means "hold the poll open", as Jarvis does. */
    val live = kotlinx.coroutines.channels.Channel<FeedResult<CodeLiveAnswer>>(kotlinx.coroutines.channels.Channel.UNLIMITED)

    /** What `status` answers; asked once when the screen attaches and after a command. */
    var statusAnswer: FeedResult<CodeStatusAnswer> = FeedResult.Ok(CodeStatusAnswer(epoch = 1, rev = 0))

    /** What `command` answers. */
    var commandAnswer: FeedResult<CommandAnswer> = FeedResult.Ok(CommandAnswer(true, "Done."))

    /** Answers for the next commands, used before [commandAnswer] (a lost reply, then success). */
    val commandAnswers = ArrayDeque<FeedResult<CommandAnswer>>()

    /** What `sessions` answers (the saved sessions), and what `session(id)` answers by id. */
    var sessionsAnswer: FeedResult<CodeSessionsAnswer> = FeedResult.Ok(CodeSessionsAnswer())
    val transcripts = mutableMapOf<String, CodeSessionAnswer>()

    /** How many times `status` was asked. */
    var statusCalls = 0
        private set

    /** The `from` of every `session` ask. */
    val transcriptAsks = mutableListOf<Int?>()

    /** What `arm` answers. */
    var armAnswer: FeedResult<CodeArmAnswer> = FeedResult.Ok(CodeArmAnswer(true, 1_000_000_000_000L, 30))

    /** Every command the session sent, in order, with its request id. */
    val commands = mutableListOf<Pair<CodeCommand, String>>()

    /** How many times `live` was asked, so a test can tell a poll from an at-once ask. */
    var liveCalls = 0
        private set

    /** The `wait` of every `live` ask, in order: 0 means "answer now", anything else means a held poll. */
    val waits = mutableListOf<Int>()

    /**
     * What every `live` ask carried: the wait, and the epoch, revision and message count the phone said it holds.
     * A test checks the ask it means by index, because the session polls again as soon as an answer lands.
     */
    data class Ask(val wait: Int, val epoch: Long?, val after: Long?, val have: Int?)

    val asks = mutableListOf<Ask>()

    /** Puts an answer for `live`; the session picks it up on its next poll. */
    fun sayLive(a: CodeLiveAnswer) {
        live.trySend(FeedResult.Ok(a))
    }

    /** Makes the next `live` answer this, for the away and error cases. */
    fun failLive(r: FeedResult<CodeLiveAnswer>) {
        live.trySend(r)
    }

    override suspend fun status(): FeedResult<CodeStatusAnswer> {
        statusCalls++
        return statusAnswer
    }

    override suspend fun sessions(limit: Int): FeedResult<CodeSessionsAnswer> = sessionsAnswer

    override suspend fun session(id: String, from: Int?, limit: Int): FeedResult<CodeSessionAnswer> {
        transcriptAsks += from
        return FeedResult.Ok(transcripts[id] ?: CodeSessionAnswer(id = id))
    }

    override suspend fun live(epoch: Long?, after: Long?, sessionId: String?, have: Int?, waitS: Int): FeedResult<CodeLiveAnswer> {
        liveCalls++
        waits += waitS
        asks += Ask(waitS, epoch, after, have)
        return live.receive()
    }

    override suspend fun arm(minutes: Int?): FeedResult<CodeArmAnswer> = armAnswer

    override suspend fun disarm(): FeedResult<CodeArmAnswer> = FeedResult.Ok(CodeArmAnswer(armed = false))

    override suspend fun command(command: CodeCommand, requestId: String): FeedResult<CommandAnswer> {
        commands += command to requestId
        return commandAnswers.removeFirstOrNull() ?: commandAnswer
    }
}

/** A [CodeFeedSource] that always says the same thing about access. */
class FakeCodeFeed(private val access: CodeAccess) : CodeFeedSource {
    var calls = 0
        private set

    override suspend fun access(): CodeAccess {
        calls++
        return access
    }
}