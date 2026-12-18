package com.edith.app.code.ui

import com.edith.app.code.feed.CodeAccess
import com.edith.app.code.feed.CodeControlState
import com.edith.app.code.feed.CodeCommand
import com.edith.app.code.feed.CodeLiveAnswer
import com.edith.app.code.feed.CodeRoles
import com.edith.app.code.feed.CodeScreenState
import com.edith.app.code.feed.CodeSession
import com.edith.app.code.feed.CodeSessionAnswer
import com.edith.app.code.feed.CodeSessionRow
import com.edith.app.code.feed.CodeSessionsAnswer
import com.edith.app.code.feed.CodeStatusAnswer
import com.edith.app.code.feed.CodeWords
import com.edith.app.code.feed.CommandAnswer
import com.edith.app.code.feed.FakeCodeFeed
import com.edith.app.code.feed.FakeCodeRoutes
import com.edith.app.code.feed.SharedCode
import com.edith.app.code.feed.WireMessage
import com.edith.app.code.feed.WireWaiting
import com.edith.app.jarvis.FeedResult
import com.edith.app.testing.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** C77: what the Code screen's view model does with the owner's taps - the draft, the second tap, arming and the sessions list. */
@OptIn(ExperimentalCoroutinesApi::class)
class CodeViewModelTest {
    private val clock = FakeClock(Instant.parse("2026-11-18T18:00:00Z"), ZoneId.of("UTC"))

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class Rig(val routes: FakeCodeRoutes, val session: CodeSession, val vm: CodeViewModel)

    private fun TestScope.rig(attach: Boolean = true, configure: (FakeCodeRoutes) -> Unit = {}): Rig {
        val routes = FakeCodeRoutes()
        configure(routes)
        val session = CodeSession(FakeCodeFeed(CodeAccess.Ready(routes, SharedCode(shared = true, control = true))), clock, backgroundScope as CoroutineScope)
        val vm = CodeViewModel(session)
        if (attach) { vm.attach(); runCurrent() }
        return Rig(routes, session, vm)
    }

    private fun approval(id: String = "a1", kind: String = "command") = WireWaiting(kind = "approval", id = id, approval = kind, tool = "run_command", summary = "npm test")

    private fun live(rev: Long, waiting: WireWaiting? = null, messages: List<WireMessage> = emptyList(), total: Int = messages.size) =
        CodeLiveAnswer(epoch = 1, rev = rev, reset = true, from = messages.firstOrNull()?.index ?: 0, sessionId = "s1", total = total, waiting = waiting, messages = messages)

    private fun err(code: String) = FeedResult.Err(409, code, code, "")

    // ---- The message box ----

    @Test fun `a sent message leaves the box once Jarvis says it went`() = runTest {
        val r = rig()
        r.vm.draftChanged("hello"); r.vm.send(); runCurrent()
        assertEquals(CodeCommand.Send("hello"), r.routes.commands.single().first)
        assertEquals("", r.vm.ui.value.draft)
        assertEquals("Done.", r.vm.ui.value.message)
    }

    @Test fun `a message Jarvis refuses stays in the box`() = runTest {
        val r = rig { it.commandAnswer = FeedResult.Err(403, "CODE_NOT_ARMED", "no", "") }
        r.vm.draftChanged("hello"); r.vm.send(); runCurrent()
        assertEquals("hello", r.vm.ui.value.draft)
        assertEquals(CodeWords.NOT_ARMED, r.vm.ui.value.message)
        assertFalse(r.vm.ui.value.sending)
    }

    @Test fun `a message Jarvis would refuse is not sent, and says why`() = runTest {
        val r = rig()
        r.vm.draftChanged("/compact"); r.vm.send(); runCurrent()
        assertEquals(CodeWords.SLASH, r.vm.ui.value.message)
        r.vm.draftChanged("x".repeat(8001)); r.vm.send(); runCurrent()
        assertEquals(CodeWords.TOO_LONG, r.vm.ui.value.message)
        r.vm.draftChanged("   "); r.vm.send(); runCurrent()
        assertTrue(r.routes.commands.isEmpty())
    }

    // ---- Approvals ----

    @Test fun `an edit is approved with one tap, and a denial never needs a second`() = runTest {
        val r = rig()
        r.vm.decide(approval(kind = "edit"), true); runCurrent()
        r.vm.decide(approval(id = "a2", kind = "command"), false); runCurrent()
        assertEquals(listOf(CodeCommand.Approve("a1", "approve"), CodeCommand.Approve("a2", "deny")), r.routes.commands.map { it.first })
        assertNull(r.vm.ui.value.confirm)
    }

    @Test fun `a command, an extension and a web request wait for a second tap`() = runTest {
        for (kind in listOf("command", "extension", "web")) {
            val r = rig()
            r.vm.decide(approval(kind = kind), true); runCurrent()
            assertTrue(r.routes.commands.isEmpty())
            assertEquals(kind, r.vm.ui.value.confirm?.kind)
            r.vm.confirmApprove(); runCurrent()
            assertEquals(CodeCommand.Approve("a1", "approve"), r.routes.commands.single().first)
            assertNull(r.vm.ui.value.confirm)
        }
    }

    @Test fun `cancelling the second tap sends nothing, and confirming again does nothing`() = runTest {
        val r = rig()
        r.vm.decide(approval(), true); r.vm.cancelConfirm(); r.vm.confirmApprove(); runCurrent()
        assertTrue(r.routes.commands.isEmpty())
    }

    @Test fun `the second tap closes when the PC moves on to another approval`() = runTest {
        val r = rig()
        r.routes.sayLive(live(1, waiting = approval("a1")))
        runCurrent()
        r.vm.decide(approval("a1"), true)
        assertNotNull(r.vm.ui.value.confirm)
        r.routes.sayLive(live(2, waiting = approval("a2")))
        runCurrent()
        assertNull(r.vm.ui.value.confirm)
    }

    @Test fun `a question is answered, skipped, and a too long answer is refused here`() = runTest {
        val r = rig()
        r.vm.answer("q1", "yes"); runCurrent()
        r.vm.answer("q1", null); runCurrent()
        r.vm.answer("q1", "x".repeat(2001)); runCurrent()
        assertEquals(listOf(CodeCommand.Answer("q1", "yes"), CodeCommand.Answer("q1", null)), r.routes.commands.map { it.first })
        assertEquals(CodeWords.ANSWER_TOO_LONG, r.vm.ui.value.message)
    }

    @Test fun `stop sends a stop`() = runTest {
        val r = rig()
        r.vm.stop(); runCurrent()
        assertEquals(CodeCommand.Stop, r.routes.commands.single().first)
    }

    // ---- Arming ----

    @Test fun `arming asks first, and turns on only when the owner says yes`() = runTest {
        val r = rig {
            it.armAnswer = FeedResult.Ok(com.edith.app.code.feed.CodeArmAnswer(true, 5_000_000_000_000L, 30))
            it.statusAnswer = FeedResult.Ok(CodeStatusAnswer(control = CodeControlState(allowed = true, armed = false)))
        }
        r.vm.askArm()
        assertTrue(r.vm.ui.value.askingArm)
        r.vm.cancelArm()
        assertFalse(r.vm.ui.value.askingArm)
        assertFalse(r.session.control.armed)
        r.routes.statusAnswer = FeedResult.Ok(CodeStatusAnswer(control = CodeControlState(allowed = true, armed = true, until = 5_000_000_000_000L)))
        r.vm.askArm(); r.vm.arm(null); runCurrent()
        assertFalse(r.vm.ui.value.askingArm)
        assertTrue(r.session.control.armed)
    }

    @Test fun `a refused arm is said in words`() = runTest {
        val r = rig { it.armAnswer = FeedResult.Err(403, "CODE_CONTROL_OFF", "off", "") }
        r.vm.arm(null); runCurrent()
        assertEquals(CodeWords.CONTROL_OFF, r.vm.ui.value.message)
    }

    // ---- The sessions list ----

    private fun row(id: String, live: Boolean = false) = CodeSessionRow(id = id, title = "Title $id", project = "p", model = "m", live = live)
    private fun msg(i: Int) = WireMessage(index = i, role = CodeRoles.ASSISTANT, text = "m$i")

    @Test fun `the sessions list is fetched when opened`() = runTest {
        val r = rig { it.sessionsAnswer = FeedResult.Ok(CodeSessionsAnswer(items = listOf(row("a"), row("b")))) }
        r.routes.sayLive(live(1, messages = listOf(msg(0)))); runCurrent()
        r.vm.openSessions(); runCurrent()
        assertEquals(listOf("a", "b"), r.vm.ui.value.browsing?.sessions?.map { it.id })
        assertFalse(r.vm.ui.value.browsing!!.loading)
        r.vm.closeSessions()
        assertNull(r.vm.ui.value.browsing)
    }

    @Test fun `reading a session shows its newest messages and back goes up one step at a time`() = runTest {
        val r = rig {
            it.sessionsAnswer = FeedResult.Ok(CodeSessionsAnswer(items = listOf(row("a"))))
            it.transcripts["a"] = CodeSessionAnswer(id = "a", title = "Title a", total = 100, from = 60, messages = (60..99).map(::msg), more = true)
        }
        r.vm.openSessions(); runCurrent()
        r.vm.read(row("a")); runCurrent()
        val reading = r.vm.ui.value.browsing?.reading!!
        assertEquals(40, reading.messages.size)
        assertTrue(reading.more)
        r.vm.back()
        assertNull(r.vm.ui.value.browsing?.reading)
        assertNotNull(r.vm.ui.value.browsing)
        r.vm.back()
        assertNull(r.vm.ui.value.browsing)
    }

    @Test fun `older messages are fetched before the first one shown, without repeats`() = runTest {
        val r = rig {
            it.transcripts["a"] = CodeSessionAnswer(id = "a", total = 100, from = 60, messages = (60..99).map(::msg), more = true)
        }
        r.vm.read(row("a")); runCurrent()
        // The next ask is for the 40 before index 60: from 20.
        r.routes.transcripts["a"] = CodeSessionAnswer(id = "a", total = 100, from = 20, messages = (20..65).map(::msg), more = true)
        r.vm.loadOlder(); runCurrent()
        assertEquals(20, r.routes.transcriptAsks.last { it != null })
        val reading = r.vm.ui.value.browsing?.reading!!
        assertEquals((20..99).toList(), reading.messages.map { it.index })
        assertTrue(reading.more)
    }

    @Test fun `there is nothing older to load once the first message is shown`() = runTest {
        val r = rig { it.transcripts["a"] = CodeSessionAnswer(id = "a", total = 3, from = 0, messages = (0..2).map(::msg), more = false) }
        r.vm.read(row("a")); runCurrent()
        val asks = r.routes.transcriptAsks.size
        r.vm.loadOlder(); runCurrent()
        assertEquals(asks, r.routes.transcriptAsks.size)
    }

    @Test fun `opening a session on the PC sends the command and leaves the list`() = runTest {
        val r = rig { it.transcripts["a"] = CodeSessionAnswer(id = "a", total = 1, messages = listOf(msg(0))) }
        r.vm.read(row("a")); runCurrent()
        r.vm.openOnPc("a"); runCurrent()
        assertEquals(CodeCommand.Open("a"), r.routes.commands.single().first)
        assertNull(r.vm.ui.value.browsing)
    }

    @Test fun `a refused open stays in the list and says why`() = runTest {
        val r = rig {
            it.transcripts["a"] = CodeSessionAnswer(id = "a", total = 1, messages = listOf(msg(0)))
            it.commandAnswer = FeedResult.Err(409, "CODE_BUSY", "busy", "")
        }
        r.vm.read(row("a")); runCurrent()
        r.vm.openOnPc("a"); runCurrent()
        assertNotNull(r.vm.ui.value.browsing)
        assertEquals(CodeWords.BUSY, r.vm.ui.value.message)
    }

    // ---- A push tap (C77 part 4) ----

    @Test fun `a tap on a push opens the session it names when another is live`() = runTest {
        val r = rig()
        r.routes.sayLive(live(1, messages = listOf(msg(0)))); runCurrent()
        r.vm.openSession("s2"); runCurrent()
        assertEquals(CodeCommand.Open("s2"), r.routes.commands.single().first)
    }

    @Test fun `a tap on the live session itself, or on nothing, sends nothing`() = runTest {
        val r = rig()
        r.routes.sayLive(live(1, messages = listOf(msg(0)))); runCurrent()
        r.vm.openSession("s1"); r.vm.openSession(""); runCurrent()
        assertTrue(r.routes.commands.isEmpty())
    }

    @Test fun `a tap that was waiting is forgotten when the screen leaves`() = runTest {
        val r = rig(attach = false)
        r.vm.openSession("s9"); r.vm.attach(); runCurrent()
        r.vm.detach(); r.vm.attach(); runCurrent()
        r.routes.sayLive(live(1, messages = listOf(msg(0)))); runCurrent()
        assertTrue(r.routes.commands.isEmpty())
    }

    @Test fun `a tap with no Jarvis to ask is dropped, not kept for a later one`() = runTest {
        val session = CodeSession(FakeCodeFeed(CodeAccess.NotShared), clock, backgroundScope as CoroutineScope)
        val vm = CodeViewModel(session)
        vm.openSession("s9"); vm.attach(); runCurrent()
        assertEquals(CodeScreenState.NotShared, vm.ui.value.screen)
        val routes = FakeCodeRoutes()
        val later = CodeSession(FakeCodeFeed(CodeAccess.Ready(routes, SharedCode(shared = true, control = true))), clock, backgroundScope as CoroutineScope)
        val vm2 = CodeViewModel(later)
        vm2.attach(); routes.sayLive(live(1, messages = listOf(msg(0)))); runCurrent()
        assertTrue(routes.commands.isEmpty())
    }

    @Test fun `a tap on another session without control says why and changes nothing`() = runTest {
        val r = rig { it.commandAnswers.add(err("CODE_NOT_ARMED")) }
        r.routes.sayLive(live(1, messages = listOf(msg(0)))); runCurrent()
        r.vm.openSession("s2"); runCurrent()
        assertEquals(CodeWords.NOT_ARMED, r.vm.ui.value.message)
        assertEquals("s1", (r.vm.ui.value.screen as CodeScreenState.Live).view.sessionId)
    }

    @Test fun `a tap before Jarvis has answered waits for the first answer, then opens the session it names`() = runTest {
        val r = rig(attach = false)   // a cold launch: the tap arrives while the first live poll is still open
        r.vm.openSession("s9"); runCurrent()
        assertTrue(r.routes.commands.isEmpty())
        r.vm.attach(); runCurrent()
        r.routes.sayLive(live(1, messages = listOf(msg(0)))); runCurrent()
        assertEquals(CodeCommand.Open("s9"), r.routes.commands.single().first)
    }

    // ---- What the screen shows of control ----

    @Test fun `control is found in every state the screen can be in`() {
        val on = CodeControlState(allowed = true, armed = true)
        assertEquals(on, CodeScreenState.NoSession(on, emptyList()).control())
        assertEquals(on, CodeScreenState.Live(com.edith.app.code.feed.CodeView(control = on)).control())
        assertEquals(on, CodeScreenState.JarvisAway(com.edith.app.code.feed.CodeView(control = on), "x").control())
        assertEquals(CodeControlState(), CodeScreenState.JarvisAway(null, "x").control())
        assertEquals(CodeControlState(), CodeScreenState.NotShared.control())
    }
}
