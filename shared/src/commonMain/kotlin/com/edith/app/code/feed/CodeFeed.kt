package com.edith.app.code.feed

import com.edith.app.core.error.AppError
import com.edith.app.core.error.Outcome
import com.edith.app.jarvis.JarvisApi
import com.edith.app.jarvis.JarvisConnection

/**
 * Finds the paired Jarvis (C38) and its Code sessions (C77). It owns no state: the one [CodeSession] holds that. Network goes
 * through the Jarvis connection's pinned client, so nothing here makes an HTTP client of its own.
 */
class CodeFeed(private val jarvis: () -> JarvisConnection?) : CodeFeedSource {
    override suspend fun access(): CodeAccess {
        val connection = jarvis() ?: return CodeAccess.NoJarvis
        return codeAccessOf(connection.refreshSharedCode()) { CodeFeedApi(connection.feedApi) }
    }
}

/**
 * What Jarvis's answer about sharing means for the app. An absent or unshared `code` part means this Jarvis has no Remote
 * Control, or the owner hasn't switched sharing on: the app hides the feature. Kept apart from [CodeFeed] so it is tested
 * without a network.
 */
internal fun codeAccessOf(shared: Outcome<SharedCode?>, api: () -> CodeRoutes): CodeAccess =
    when (shared) {
        is Outcome.Success -> shared.value?.takeIf { it.shared }?.let { CodeAccess.Ready(api(), it) } ?: CodeAccess.NotShared
        is Outcome.Failure ->
            if (shared.error == JarvisApi.UNAUTHORIZED) CodeAccess.Away(CodeWords.UNAUTHORIZED, removed = true)
            else CodeAccess.Away((shared.error as? AppError.ToolFailed)?.detail?.takeIf { it == JarvisApi.MOVED } ?: CodeWords.UNREACHABLE)
    }
