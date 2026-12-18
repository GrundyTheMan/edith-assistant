package com.edith.app.code.feed

import com.edith.app.jarvis.FeedResult
import com.edith.app.jarvis.JarvisApi

/**
 * One function per route of the Remote Control feed (C77 spec 3), over the paired Jarvis's pinned client. See [CodeRoutes]
 * for what each function means; the rules that are easy to get wrong are in [HeldMessages] and [CodeWords].
 */
class CodeFeedApi(private val api: JarvisApi) : CodeRoutes {
    private fun code(vararg more: String) = listOf("code") + more

    override suspend fun status() = api.getJson(code("status"), serializer = CodeStatusAnswer.serializer())

    override suspend fun sessions(limit: Int): com.edith.app.jarvis.FeedResult<CodeSessionsAnswer> =
        api.getJson(code("sessions"), mapOf("limit" to limit.coerceIn(1, 100).toString()), CodeSessionsAnswer.serializer())

    override suspend fun session(id: String, from: Int?, limit: Int) =
        api.getJson(
            code("session"),
            buildMap {
                put("id", id)
                if (from != null) put("from", from.toString())
                put("limit", limit.coerceIn(1, 100).toString())
            },
            CodeSessionAnswer.serializer()
        )

    /**
     * The long poll. [waitS] is at most [MAX_WAIT_S]; the read timeout is the wait plus a margin, because the timeouts
     * belong to the client and this call gets one of its own (Jarvis's own request limit is 60 s).
     */
    override suspend fun live(epoch: Long?, after: Long?, sessionId: String?, have: Int?, waitS: Int) =
        api.getJson(
            code("live"),
            buildMap {
                if (epoch != null) put("epoch", epoch.toString())
                if (after != null) put("after", after.toString())
                if (sessionId != null) put("session", sessionId)
                if (have != null) put("have", have.toString())
                if (waitS > 0) put("wait", waitS.coerceIn(0, MAX_WAIT_S).toString())
            },
            CodeLiveAnswer.serializer(),
            readTimeoutS = if (waitS > 0) (waitS.coerceAtMost(MAX_WAIT_S) + WAIT_MARGIN_S) else null
        )

    override suspend fun arm(minutes: Int?) =
        api.postJson(code("arm"), armRequestBody(minutes), CodeArmAnswer.serializer())

    override suspend fun disarm() = api.postJson(code("disarm"), "{}", CodeArmAnswer.serializer())

    override suspend fun command(command: CodeCommand, requestId: String) =
        api.postJson(code("command"), commandRequestBody(command, requestId), CommandAnswer.serializer())

    companion object {
        /** Spec 3.4: `wait` is 0 to 25. */
        const val MAX_WAIT_S = 25

        /** The margin over the wait before the call gives up: Jarvis answers the wait itself, then sends. */
        private const val WAIT_MARGIN_S = 15L
    }
}