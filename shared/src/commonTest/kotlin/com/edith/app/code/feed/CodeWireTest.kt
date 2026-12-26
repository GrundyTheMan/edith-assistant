package com.edith.app.code.feed

import com.edith.app.jarvis.feedJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** C77 spec part 2: what Jarvis sends is read leniently (a field a newer or older Jarvis leaves out gets a default), and the small rules that hang on the types. */
class CodeWireTest {
    private fun live(json: String) = feedJson.decodeFromString(CodeLiveAnswer.serializer(), json)

    @Test fun `a full live answer is read`() {
        val a = live(
            """{"epoch":7,"rev":18,"reset":false,"from":211,"sessionId":"s1","title":"Fix","project":"jarvis","model":"qwen3","mode":"ask","busy":true,"queued":1,"waiting":null,"total":213,"at":1,
            "messages":[{"index":211,"role":"user","text":"run it","at":1},{"index":212,"role":"tool","at":2,"tool":{"name":"run_command","summary":"npm test","status":"running"}}]}"""
        )
        assertEquals(listOf(211, 212), a.messages.map { it.index })
        assertEquals("run_command", a.messages[1].tool?.name)
        assertEquals("", a.messages[1].text)
        assertTrue(a.busy)
        assertEquals(1, a.queued)
    }

    @Test fun `a reply's thinking is read, and is null when not sent`() {
        val a = live("""{"epoch":1,"rev":1,"sessionId":"s","messages":[{"index":0,"role":"assistant","text":"Done.","thinking":"Check first."},{"index":1,"role":"assistant","text":"Ok."}]}""")
        assertEquals("Check first.", a.messages[0].thinking)
        assertNull(a.messages[1].thinking)
    }

    @Test fun `no live session is read`() {
        val a = live("""{"epoch":7,"rev":19,"none":true}""")
        assertTrue(a.none)
        assertEquals(emptyList(), a.messages)
    }

    @Test fun `fields it does not know are ignored`() {
        val a = live("""{"epoch":1,"rev":1,"sessionId":"s","something":{"new":1},"messages":[{"index":0,"role":"user","text":"x","extra":true}]}""")
        assertEquals("x", a.messages.single().text)
    }

    @Test fun `a message with no index cannot be placed`() {
        val a = live("""{"epoch":1,"rev":1,"sessionId":"s","messages":[{"role":"user","text":"x"}]}""")
        assertEquals(-1, a.messages.single().index)
        assertEquals(emptyList(), HeldMessages.merge(HeldMessages.Held.Empty, a.copy(reset = true)).messages)
    }

    @Test fun `an unknown role and an unknown tool status are kept as they are`() {
        val a = live("""{"epoch":1,"rev":1,"sessionId":"s","messages":[{"index":0,"role":"robot","text":"x","tool":{"name":"n","status":"weird"}}]}""")
        assertEquals("robot", a.messages.single().role)
        assertEquals("weird", a.messages.single().tool?.status)
    }

    @Test fun `an approval and a question are read with and without a diff or options`() {
        val a = live("""{"epoch":1,"rev":1,"sessionId":"s","waiting":{"kind":"approval","id":"a1","approval":"edit","tool":"edit_file","summary":"a.ts","diff":"-a\n+b"}}""")
        assertEquals("-a\n+b", a.waiting?.diff)
        val q = live("""{"epoch":1,"rev":1,"sessionId":"s","waiting":{"kind":"question","id":"q1","question":"Which?"}}""")
        assertEquals(emptyList(), q.waiting?.options)
        assertEquals("Which?", q.waiting?.question)
    }

    @Test fun `status with and without a live session`() {
        val s = feedJson.decodeFromString(
            CodeStatusAnswer.serializer(),
            """{"pcName":"BEN-PC","control":{"allowed":true,"armed":false,"until":null,"defaultMinutes":30,"maxMinutes":120},"live":null,"epoch":1,"rev":2}"""
        )
        assertTrue(s.control.allowed)
        assertNull(s.live)
        assertNull(s.control.until)
    }

    @Test fun `only approvals that run something ask a second time`() {
        assertTrue(CodeApprovals.needsConfirm(CodeApprovals.COMMAND))
        assertTrue(CodeApprovals.needsConfirm(CodeApprovals.EXTENSION))
        assertTrue(CodeApprovals.needsConfirm(CodeApprovals.WEB))
        assertFalse(CodeApprovals.needsConfirm(CodeApprovals.EDIT))
        assertFalse(CodeApprovals.needsConfirm(CodeApprovals.PLAN))
    }

    @Test fun `a phone may drive only while allowed and armed and in time`() {
        val on = CodeControlState(allowed = true, armed = true, until = 10_000_000L)
        assertTrue(on.canDrive(9_000_000L))
        assertFalse(on.canDrive(10_000_000L)) // the time ran out
        assertFalse(on.copy(armed = false).canDrive(0))
        assertFalse(on.copy(allowed = false).canDrive(0))
        assertFalse(CodeControlState().canDrive(0))
    }

    @Test fun `minutes left are rounded up and only while armed`() {
        val on = CodeControlState(allowed = true, armed = true, until = 10 * 60_000L)
        assertEquals(10, on.minutesLeft(0))
        assertEquals(1, on.minutesLeft(9 * 60_000L + 30_000L))
        assertNull(on.minutesLeft(10 * 60_000L))
        assertNull(on.copy(armed = false).minutesLeft(0))
        assertNull(CodeControlState(allowed = true, armed = true).minutesLeft(0))
    }

    @Test fun `words for a code Jarvis may add later fall back to Jarvis's own sentence`() {
        val e = com.edith.app.jarvis.FeedResult.Err(409, "SOMETHING_NEW", "A new thing happened.", "")
        assertEquals("A new thing happened.", CodeWords.forError(e))
        assertEquals(CodeWords.UNEXPECTED, CodeWords.forError(e.copy(message = " ")))
        assertEquals(CodeWords.STALE, CodeWords.forError(e.copy(code = "CODE_STALE")))
        assertEquals(CodeWords.NOT_ARMED, CodeWords.forError(e.copy(code = "CODE_NOT_ARMED")))
        assertEquals(CodeWords.UNREACHABLE, CodeWords.forFailure(com.edith.app.jarvis.FeedResult.Unreachable))
        assertEquals(CodeWords.UNAUTHORIZED, CodeWords.forFailure(com.edith.app.jarvis.FeedResult.Unauthorized))
    }
}
