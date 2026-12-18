package com.edith.app.code.feed

/** What the app can do about Code sessions right now (C77 spec parts 1 and 3). */
sealed interface CodeAccess {
    /** No Jarvis is paired. */
    data object NoJarvis : CodeAccess

    /** Paired, but Code sessions are not shared (or this Jarvis is too old to know Remote Control). The app hides the feature. */
    data object NotShared : CodeAccess

    /** Shared: [api] asks Jarvis and [shared] is what Jarvis says about Code ([shared].control is whether this phone may drive). */
    data class Ready(val api: CodeRoutes, val shared: SharedCode) : CodeAccess

    /** Jarvis could not be asked: [why] is in plain words; [removed] when it does not know this phone any more. */
    data class Away(val why: String, val removed: Boolean = false) : CodeAccess
}

/** Where the Code screen gets the feed from. */
interface CodeFeedSource {
    /** Reads what Jarvis shares (asks Jarvis once) and says what the app can do. */
    suspend fun access(): CodeAccess
}