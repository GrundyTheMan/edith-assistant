package com.edith.app.alerts.push

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** C77 part 4: where a tap on a push goes, decided by the `edith` payload alone. */
class PushTapTest {
    @Test fun `a code push opens the Code screen on the session it names`() {
        assertEquals(PushTarget.Code("s1"), pushTarget("code:approval", "s1"))
        assertEquals(PushTarget.Code("s1"), pushTarget("code:done", "s1"))
    }

    @Test fun `a code push without a session opens the Code screen without one`() {
        assertEquals(PushTarget.Code(null), pushTarget("code:question"))
        assertEquals(PushTarget.Code(null), pushTarget("code:failed", ""))
        assertEquals(PushTarget.Code(null), pushTarget("code:failed", "   "))
    }

    @Test fun `a printer push opens the Printer page`() {
        assertIs<PushTarget.Printer>(pushTarget("printer:finished"))
        assertIs<PushTarget.Printer>(pushTarget("printer:queue-reminder", "ignored"))
    }

    @Test fun `everything else opens the clips`() {
        assertIs<PushTarget.Clips>(pushTarget("ring:doorbell"))
        assertIs<PushTarget.Clips>(pushTarget("test"))
        assertIs<PushTarget.Clips>(pushTarget(""))
    }
}