package com.edith.app.ui

/** What Swift does when Kotlin asks to allow or forbid landscape: it answers the system's "which orientations now?" and turns the screen. Implemented in `iosApp/`. */
interface SwiftOrientationRequester {
    fun allowLandscape(allowed: Boolean)
}

/**
 * Edith is portrait only, except while a camera is open full screen: then the phone may be tilted. Swift owns the answer to the system
 * (`IosOrientation.shared.requester`); Kotlin says when landscape is allowed. A plain object so Swift reaches it without any Kotlin coroutines.
 */
object IosOrientation {
    var requester: SwiftOrientationRequester? = null

    fun allowLandscape(allowed: Boolean) { requester?.allowLandscape(allowed) }
}
