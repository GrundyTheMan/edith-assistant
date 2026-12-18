package com.edith.app.alerts

import com.edith.app.testing.assertEquals
import com.edith.app.testing.assertNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

/** C77 part 4: the Code alert kinds — the four Jarvis sends, and that an approval and a question are on until switched off. */
class CodeAlertsTest {
    @Test fun `the kinds are the four Jarvis sends in the form it registers them`() {
        assertEquals(listOf("approval", "question", "done", "failed"), CodeAlertKind.entries.map { it.wire })
        assertEquals(listOf("code:approval", "code:question", "code:done", "code:failed"), CodeAlertKind.entries.map { it.pushKind })
        assertEquals(CodeAlertKind.Approval, CodeAlertKind.of("approval"))
        assertNull(CodeAlertKind.of("telepathy"))
    }

    @Test fun `an approval and a question are on until the owner switches them off`() = runTest {
        val prefs = MemoryAlertPrefs()
        assertEquals(CodeAlertKind.defaults, prefs.codeKinds.first())
        prefs.setCode(CodeAlertKind.Done, true)
        prefs.setCode(CodeAlertKind.Approval, false)
        assertEquals(setOf(CodeAlertKind.Question, CodeAlertKind.Done), prefs.codeKinds.first())
    }

    @Test fun `the interface default is the same`() = runTest {
        val prefs = object : AlertPrefs {
            override val choices = flowOf(AlertChoices())
            override suspend fun set(backendId: String, kind: AlertKind, on: Boolean) {}
        }
        assertEquals(CodeAlertKind.defaults, prefs.codeKinds.first())
    }
}