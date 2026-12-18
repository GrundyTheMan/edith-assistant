package com.edith.app.alerts.push

/** Where a tap on a push goes (C77 part 4): decided by the `edith` payload alone, so the routing is tested without a phone. */
sealed interface PushTarget {
    /** A camera push (and anything else): the Home tab's clips. */
    data object Clips : PushTarget

    /** A printer push: the Printer page. */
    data object Printer : PushTarget

    /** A Code push: the Code screen; [session] is the session to open there, when the push named one. */
    data class Code(val session: String?) : PushTarget
}

/**
 * Routes a push tap by its `edith.kind` (`printer:finished`, `code:approval`, …) and `edith.session` (C77: a Code push opens the
 * Code screen, and the session it names when it has one). Unknown kinds go to the clips, as they always have.
 */
fun pushTarget(kind: String, session: String? = null): PushTarget = when {
    kind.startsWith("printer:") -> PushTarget.Printer
    kind.startsWith("code:") -> PushTarget.Code(session?.takeIf { it.isNotBlank() })
    else -> PushTarget.Clips
}