package com.edith.app.code.feed

import com.edith.app.core.error.AppError
import com.edith.app.core.error.Outcome
import com.edith.app.jarvis.JarvisApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** C77 spec part 1: what Jarvis says it shares decides whether the app offers Code at all. */
class CodeAccessTest {
    private val routes = FakeCodeRoutes()
    private fun access(r: Outcome<SharedCode?>) = codeAccessOf(r) { routes }

    @Test fun `no code part means this Jarvis has no Remote Control - the feature is hidden`() {
        assertEquals(CodeAccess.NotShared, access(Outcome.Success(null)))
    }

    @Test fun `a code part that is not shared hides the feature`() {
        assertEquals(CodeAccess.NotShared, access(Outcome.Success(SharedCode(shared = false, control = true))))
    }

    @Test fun `a shared code part is ready, with whether this phone may drive`() {
        val a = access(Outcome.Success(SharedCode(shared = true, control = true))) as CodeAccess.Ready
        assertTrue(a.shared.control)
        assertEquals(false, (access(Outcome.Success(SharedCode(shared = true, control = false))) as CodeAccess.Ready).shared.control)
    }

    @Test fun `a Jarvis that forgot the phone is away and removed`() {
        val a = access(Outcome.Failure(JarvisApi.UNAUTHORIZED)) as CodeAccess.Away
        assertTrue(a.removed)
        assertEquals(CodeWords.UNAUTHORIZED, a.why)
    }

    @Test fun `an unreachable Jarvis is away, not removed`() {
        val a = access(Outcome.Failure(AppError.ToolFailed("jarvis", "timeout"))) as CodeAccess.Away
        assertEquals(false, a.removed)
        assertEquals(CodeWords.UNREACHABLE, a.why)
    }

    @Test fun `a Jarvis whose certificate changed says so`() {
        val a = access(Outcome.Failure(AppError.ToolFailed("jarvis", JarvisApi.MOVED))) as CodeAccess.Away
        assertEquals(JarvisApi.MOVED, a.why)
    }
}
