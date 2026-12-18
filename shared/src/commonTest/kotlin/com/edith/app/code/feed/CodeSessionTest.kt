package com.edith.app.code.feed

import com.edith.app.jarvis.FeedResult
import com.edith.app.testing.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** C77: the long poll keeps the screen showing the live session, and a command is sent once with a fresh id. */
@OptIn(ExperimentalCoroutinesApi::class)
class CodeSessionTest {
    private val clock = FakeClock()

    private class Rig(val routes: FakeCodeRoutes, val session: CodeSession)

    private fun TestScope.rig(access: CodeAccess? = null, configure: (FakeCodeRoutes) -> Unit = {}): Rig {
        val routes = FakeCodeRoutes()
        configure(routes)
        val a = access ?: CodeAccess.Ready(routes, SharedCode(shared = true, control = true))
        val session = CodeSession(FakeCodeFeed(a), clock, backgroundScope as CoroutineScope)
        session.attach(); runCurrent()
        return Rig(routes, session)
    }

    private fun live(rev: Long, index: Int, text: String, total: Int = 5, reset: Boolean = false) =
        CodeLiveAnswer(epoch = 1, rev = rev, reset = reset, from = index, sessionId = "s1", total = total, at = 0, messages = listOf(WireMessage(index, CodeRoles.ASSISTANT, text)))

    @Test fun `a session Jarvis shares is shown once the first answer arrives`() = runTest {
        val rig = rig()
        rig.routes.statusAnswer = FeedResult.Ok(CodeStatusAnswer(pcName = "PC", epoch = 1, rev = 1))
        rig.routes.sayLive(live(1, 0, "hello", reset = true))
        runCurrent()
        val state = rig.session.state.value
        assertTrue(state is CodeScreenState.Live)
        val view = (state as CodeScreenState.Live).view
        assertEquals(listOf("hello"), view.messages.map { it.text })
        assertEquals("s1", view.sessionId)
    }

    @Test fun `the next poll carries the revision the phone holds, and asks to be held`() = runTest {
        val rig = rig()
        rig.routes.statusAnswer = FeedResult.Ok(CodeStatusAnswer(epoch = 1, rev = 1))
        rig.routes.sayLive(live(4, 0, "hello", reset = true))
        runCurrent()
        // The first ask has nothing to compare, so it is answered at once (wait 0); the next one asks to be held.
        assertEquals(listOf(0, CodeSession.WAIT_S), rig.routes.waits)

        // That held ask (the second) carries the epoch and revision the phone holds, and how many messages it has.
        val held = rig.routes.asks[1]
        assertEquals(CodeSession.WAIT_S, held.wait)
        assertEquals(1L, held.epoch)
        assertEquals(4L, held.after)
        assertEquals(1, held.have)
    }

    @Test fun `messages accumulate across polls instead of being replaced`() = runTest {
        val rig = rig()
        rig.routes.statusAnswer = FeedResult.Ok(CodeStatusAnswer(epoch = 1, rev = 1))
        rig.routes.sayLive(live(1, 0, "one", total = 2, reset = true))
        runCurrent()
        // Jarvis repeats the last message and adds the next: the phone keeps both.
        rig.routes.sayLive(CodeLiveAnswer(epoch = 1, rev = 2, from = 1, sessionId = "s1", total = 2, at = 0, messages = listOf(WireMessage(0, CodeRoles.ASSISTANT, "one"), WireMessage(1, CodeRoles.ASSISTANT, "two"))))
        runCurrent()
        val view = (rig.session.state.value as CodeScreenState.Live).view
        assertEquals(listOf("one", "two"), view.messages.map { it.text })
    }

    @Test fun `each new command gets its own request id`() = runTest {
        val rig = rig()
        rig.routes.statusAnswer = FeedResult.Ok(CodeStatusAnswer(epoch = 1, rev = 1))
        runCurrent()
        rig.routes.commandAnswer = FeedResult.Ok(CommandAnswer(true, "Sent."))
        val first = rig.session.command(CodeCommand.Send("hello"))
        runCurrent()
        rig.routes.commandAnswer = FeedResult.Ok(CommandAnswer(true, "Sent.", repeat = true))
        val second = rig.session.command(CodeCommand.Send("hello"))
        runCurrent()
        assertEquals(2, rig.routes.commands.size)
        val ids = rig.routes.commands.map { it.second }
        assertTrue(ids.all { it.length in 8..64 })
        assertEquals(2, ids.toSet().size)
        assertEquals("Sent.", first.getOrThrow().message)
        assertTrue(second.getOrThrow().repeat)
    }

    @Test fun `a Jarvis that is not sharing hides the feature rather than showing an error`() = runTest {
        val rig = rig(CodeAccess.NotShared)
        runCurrent()
        assertEquals(CodeScreenState.NotShared, rig.session.state.value)
        assertEquals(0, rig.routes.liveCalls)
    }

    @Test fun `an unreachable Jarvis leaves the last view on screen with a reason`() = runTest {
        val rig = rig()
        rig.routes.statusAnswer = FeedResult.Ok(CodeStatusAnswer(epoch = 1, rev = 1))
        rig.routes.sayLive(live(1, 0, "hello", reset = true))
        runCurrent()
        rig.routes.failLive(FeedResult.Unreachable)
        runCurrent()
        val state = rig.session.state.value
        assertTrue(state is CodeScreenState.JarvisAway)
        assertEquals(listOf("hello"), (state as CodeScreenState.JarvisAway).last?.messages?.map { it.text })
    }

    private fun err(code: String, status: Int = 409) = FeedResult.Err(status, code, code, "")

    @Test fun `a retry after a lost reply carries the same request id, and the next command a new one`() = runTest {
        val rig = rig()
        runCurrent()
        rig.routes.commandAnswers.add(FeedResult.Unreachable)
        rig.routes.commandAnswers.add(FeedResult.Ok(CommandAnswer(true, "Sent.", repeat = true)))
        assertTrue(rig.session.command(CodeCommand.Send("hello")).isFailure)
        assertTrue(rig.session.command(CodeCommand.Send("hello")).isSuccess)
        rig.routes.commandAnswers.add(FeedResult.Ok(CommandAnswer(true, "Sent.")))
        rig.session.command(CodeCommand.Send("hello"))
        val ids = rig.routes.commands.map { it.second }
        assertEquals(3, ids.size)
        assertEquals(ids[0], ids[1])
        assertTrue(ids[2] != ids[1])
    }

    @Test fun `a different command never borrows the id of one still unanswered`() = runTest {
        val rig = rig()
        runCurrent()
        rig.routes.commandAnswers.add(FeedResult.Unreachable)
        rig.session.command(CodeCommand.Send("hello"))
        rig.session.command(CodeCommand.Send("something else"))
        val ids = rig.routes.commands.map { it.second }
        assertTrue(ids[0] != ids[1])
    }

    @Test fun `a refused command does not keep its id (the owner may try again on purpose)`() = runTest {
        val rig = rig()
        runCurrent()
        rig.routes.commandAnswers.add(err("CODE_NOT_ARMED", 403))
        rig.session.command(CodeCommand.Stop)
        rig.session.command(CodeCommand.Stop)
        val ids = rig.routes.commands.map { it.second }
        assertTrue(ids[0] != ids[1])
    }

    @Test fun `the poll sends the index after the last message as have, even when the session is long`() = runTest {
        val rig = rig()
        rig.routes.sayLive(CodeLiveAnswer(epoch = 1, rev = 1, reset = true, from = 40, sessionId = "s1", total = 100, messages = (40..99).map { WireMessage(it, CodeRoles.ASSISTANT, "m$it") }))
        runCurrent()
        assertEquals(100, rig.routes.asks[1].have)
        // The next answer repeats the last message and adds one: nothing is repeated on screen.
        rig.routes.sayLive(CodeLiveAnswer(epoch = 1, rev = 2, from = 99, sessionId = "s1", total = 101, messages = listOf(WireMessage(99, CodeRoles.ASSISTANT, "m99"), WireMessage(100, CodeRoles.ASSISTANT, "m100"))))
        runCurrent()
        val view = (rig.session.state.value as CodeScreenState.Live).view
        assertEquals((40..100).toList(), view.messages.map { it.index })
        assertEquals(101, rig.routes.asks[2].have)
    }

    @Test fun `control is read when the screen attaches, and reaches the view`() = runTest {
        val rig = rig { it.statusAnswer = FeedResult.Ok(CodeStatusAnswer(control = CodeControlState(allowed = true, armed = true, until = 5_000_000_000_000L))) }
        rig.routes.sayLive(live(1, 0, "hi", reset = true))
        runCurrent()
        val view = (rig.session.state.value as CodeScreenState.Live).view
        assertTrue(view.control.allowed && view.control.armed)
    }

    @Test fun `with no session open the saved ones are listed and control is kept`() = runTest {
        val rig = rig {
            it.statusAnswer = FeedResult.Ok(CodeStatusAnswer(control = CodeControlState(allowed = true)))
            it.sessionsAnswer = FeedResult.Ok(CodeSessionsAnswer(items = listOf(CodeSessionRow(id = "old", title = "Old one"))))
        }
        rig.routes.sayLive(CodeLiveAnswer(epoch = 1, rev = 1, none = true))
        runCurrent()
        val state = rig.session.state.value as CodeScreenState.NoSession
        assertEquals(listOf("old"), state.sessions.map { it.id })
        assertTrue(state.control.allowed)
    }

    @Test fun `control is read again about every minute, not on every poll`() = runTest {
        val rig = rig()
        val first = rig.routes.statusCalls
        rig.routes.sayLive(live(1, 0, "a", reset = true)); runCurrent()
        assertEquals(first, rig.routes.statusCalls)
        clock.advance(61.seconds)
        rig.routes.sayLive(live(2, 0, "a", reset = true)); runCurrent()
        assertTrue(rig.routes.statusCalls > first)
    }

    @Test fun `a refusal because control is off makes the screen read control again`() = runTest {
        val rig = rig()
        runCurrent()
        val before = rig.routes.statusCalls
        rig.routes.commandAnswers.add(err("CODE_NOT_ARMED", 403))
        rig.session.command(CodeCommand.Stop)
        assertTrue(rig.routes.statusCalls > before)
    }

    @Test fun `a waiting kind this app does not know is left out rather than drawn empty`() = runTest {
        val rig = rig()
        rig.routes.sayLive(
            CodeLiveAnswer(epoch = 1, rev = 1, reset = true, sessionId = "s1", total = 0, waiting = WireWaiting(kind = "telepathy", id = "x"))
        )
        runCurrent()
        assertEquals(null, (rig.session.state.value as CodeScreenState.Live).view.waiting)
    }

    @Test fun `no Jarvis paired shows that`() = runTest {
        val rig = rig(CodeAccess.NoJarvis)
        runCurrent()
        assertEquals(CodeScreenState.NoJarvis, rig.session.state.value)
    }

    @Test fun `a Jarvis that forgot the phone stops the loop for good`() = runTest {
        val rig = rig(CodeAccess.Away("gone", removed = true))
        runCurrent()
        assertTrue(rig.session.state.value is CodeScreenState.JarvisAway)
        assertEquals(0, rig.routes.liveCalls)
    }

    @Test fun `sharing switched off while the screen is open hides the feature`() = runTest {
        val rig = rig()
        rig.routes.failLive(err("NOT_SHARED", 404))
        runCurrent()
        assertEquals(CodeScreenState.NotShared, rig.session.state.value)
    }

    @Test fun `detach stops asking`() = runTest {
        val rig = rig()
        rig.routes.sayLive(live(1, 0, "a", reset = true)); runCurrent()
        rig.session.detach(); runCurrent()
        val calls = rig.routes.liveCalls
        rig.routes.sayLive(live(2, 0, "a", reset = true)); runCurrent()
        assertEquals(calls, rig.routes.liveCalls)
    }

    @Test fun `coming back to the screen shows the last view as stale until something newer arrives`() = runTest {
        val rig = rig()
        rig.routes.sayLive(live(1, 0, "a", reset = true)); runCurrent()
        rig.session.detach()
        assertTrue((rig.session.state.value as CodeScreenState.Live).view.stale)
        rig.session.attach(); runCurrent()
        assertTrue((rig.session.state.value as CodeScreenState.Live).view.stale)
        rig.routes.sayLive(live(2, 0, "a", reset = true)); runCurrent()
        assertEquals(false, (rig.session.state.value as CodeScreenState.Live).view.stale)
    }

    @Test fun `arming reads control, and a refusal because control is off is said in words`() = runTest {
        val rig = rig()
        runCurrent()
        rig.routes.statusAnswer = FeedResult.Ok(CodeStatusAnswer(control = CodeControlState(allowed = true, armed = true, until = 9_000_000_000_000L)))
        assertTrue(rig.session.arm() is CodeArmOutcome.Armed)
        assertTrue(rig.session.control.armed)
        rig.routes.armAnswer = err("CODE_CONTROL_OFF", 403)
        val refused = rig.session.arm() as CodeArmOutcome.Failed
        assertEquals(CodeWords.CONTROL_OFF, refused.why)
    }
}
