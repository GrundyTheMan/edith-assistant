package com.edith.app.code.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.code.feed.CodeControlState
import com.edith.app.code.feed.CodeRoles
import com.edith.app.code.feed.CodeScreenState
import com.edith.app.code.feed.CodeSessionRow
import com.edith.app.code.feed.CodeView
import com.edith.app.code.feed.WireMessage
import com.edith.app.code.feed.WireTool
import com.edith.app.code.feed.WireWaiting
import com.edith.app.ui.theme.EdithTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** C77: what the Code screen shows and what each tap asks for. Runs on the desktop (and the iPhone simulator), like the other shared screens. */
@OptIn(ExperimentalTestApi::class)
class CodeContentTest {
    private val now = 1_000_000_000L
    private val watching = CodeControlState(allowed = false)
    private val allowed = CodeControlState(allowed = true)
    private val driving = CodeControlState(allowed = true, armed = true, until = now + 12 * 60_000L)

    /** Everything the screen asked for, in order. */
    private class Taps : CodeActions {
        val log = mutableListOf<String>()
        var draft = ""
        override fun draftChanged(text: String) { draft = text; log += "draft:$text" }
        override fun send() { log += "send" }
        override fun decide(waiting: WireWaiting, approve: Boolean) { log += "decide:${waiting.id}:$approve" }
        override fun confirmApprove() { log += "confirm" }
        override fun cancelConfirm() { log += "cancelConfirm" }
        override fun answer(questionId: String, text: String?) { log += "answer:$questionId:$text" }
        override fun stop() { log += "stop" }
        override fun askArm() { log += "askArm" }
        override fun cancelArm() { log += "cancelArm" }
        override fun arm(minutes: Int?) { log += "arm:$minutes" }
        override fun disarm() { log += "disarm" }
        override fun messageShown() {}
        override fun openSessions() { log += "openSessions" }
        override fun closeSessions() { log += "closeSessions" }
        override fun back() { log += "back" }
        override fun read(row: CodeSessionRow) { log += "read:${row.id}" }
        override fun loadOlder() { log += "loadOlder" }
        override fun openOnPc(id: String) { log += "openOnPc:$id" }
    }

    private fun view(control: CodeControlState, waiting: WireWaiting? = null, busy: Boolean = false, messages: List<WireMessage> = emptyList(), stale: Boolean = false) =
        CodeView(sessionId = "s1", title = "Fix the build", project = "jarvis", model = "qwen3", busy = busy, waiting = waiting, messages = messages, control = control, stale = stale)

    private fun command(summary: String = "npm test") = WireWaiting(kind = "approval", id = "a1", approval = "command", tool = "run_command", summary = summary)
    private fun edit() = WireWaiting(kind = "approval", id = "a2", approval = "edit", tool = "edit_file", summary = "src/a.ts", diff = "-old\n+new")
    private fun asking(options: List<String>) = WireWaiting(kind = "question", id = "q1", question = "Which one?", options = options)

    private fun androidx.compose.ui.test.ComposeUiTest.show(ui: CodeUi, taps: Taps = Taps(), onBack: (() -> Unit)? = null) =
        setContent { EdithTheme { CodeContent(ui, taps, onBack = onBack, nowMs = { now }, tick = false) } }

    private fun live(c: CodeControlState, waiting: WireWaiting? = null, busy: Boolean = false, messages: List<WireMessage> = emptyList(), stale: Boolean = false) =
        CodeUi(screen = CodeScreenState.Live(view(c, waiting, busy, messages, stale)))

    @Test fun `a reply's thinking opens when tapped`() = runComposeUiTest {
        show(live(watching, messages = listOf(WireMessage(index = 0, role = CodeRoles.ASSISTANT, text = "Done.", thinking = "Check the tests first."))))
        onAllNodesWithTag("thinking-text").assertCountEquals(0)
        onNodeWithTag("thinking").performClick()
        onNodeWithTag("thinking-text", useUnmergedTree = true).assertTextContains("Check the tests first.")
    }

    @Test fun `a reply without thinking has no thinking row`() = runComposeUiTest {
        show(live(watching, messages = listOf(WireMessage(index = 0, role = CodeRoles.ASSISTANT, text = "Done."))))
        onAllNodesWithTag("thinking").assertCountEquals(0)
    }

    // ---- The states that have nothing to show ----

    @Test fun `no Jarvis and not shared say so`() = runComposeUiTest {
        show(CodeUi(screen = CodeScreenState.NoJarvis))
        onNodeWithTag("code-top-bar").assertIsDisplayed()
    }

    @Test fun `connecting shows a spinner and its words`() = runComposeUiTest {
        show(CodeUi(screen = CodeScreenState.Connecting))
        onNodeWithTag("connecting").assertIsDisplayed()
    }

    @Test fun `away shows why and the last messages`() = runComposeUiTest {
        show(CodeUi(screen = CodeScreenState.JarvisAway(view(watching, messages = listOf(WireMessage(0, CodeRoles.USER, "hello"))), "Edith can't reach Jarvis.")))
        onNodeWithTag("jarvis-away").assertTextContains("can't reach", substring = true)
        onNodeWithTag("user-message").assertTextContains("hello", substring = true)
    }

    // ---- Watching and driving ----

    @Test fun `a phone that may only watch gets no arm button and no message box`() = runComposeUiTest {
        show(live(watching))
        onNodeWithTag("watch-only").assertIsDisplayed()
        onAllNodesWithTag("arm").assertCountEquals(0)
        onAllNodesWithTag("message-box").assertCountEquals(0)
        onNodeWithTag("send-hint").assertIsDisplayed()
    }

    @Test fun `a phone that is allowed but not armed is offered control and asked first`() = runComposeUiTest {
        val taps = Taps()
        show(live(allowed), taps)
        onAllNodesWithTag("message-box").assertCountEquals(0)
        onNodeWithTag("arm").performClick()
        assertEquals(listOf("askArm"), taps.log)
    }

    @Test fun `the question says how long control lasts and yes or no is the owner's`() = runComposeUiTest {
        val taps = Taps()
        show(live(allowed).copy(askingArm = true), taps)
        onNodeWithTag("arm-question").assertTextContains("30 minutes", substring = true)
        onNodeWithTag("arm-confirm").performClick()
        onNodeWithTag("arm-cancel").performClick()
        assertEquals(listOf("arm:null", "cancelArm"), taps.log)
    }

    @Test fun `armed shows the time left the message box and Turn off`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving), taps)
        onNodeWithTag("armed").assertTextContains("12 min left", substring = true)
        onNodeWithTag("message-box").assertIsDisplayed()
        onNodeWithTag("disarm").performClick()
        assertEquals(listOf("disarm"), taps.log)
    }

    @Test fun `control that has run out is offered again`() = runComposeUiTest {
        show(live(CodeControlState(allowed = true, armed = true, until = now - 1)))
        onNodeWithTag("arm").assertIsDisplayed()
        onAllNodesWithTag("message-box").assertCountEquals(0)
    }

    @Test fun `typing and sending go to the actions and Send waits for text`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving), taps)
        onNodeWithTag("send").assertIsNotEnabled()
        onNodeWithTag("message-box").performTextInput("hi")
        assertTrue("draft:hi" in taps.log)
    }

    @Test fun `with a draft Send is enabled and asks to send`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving).copy(draft = "hi"), taps)
        onNodeWithTag("send").assertIsEnabled().performClick()
        assertEquals(listOf("send"), taps.log)
    }

    @Test fun `Stop is offered only while working and driving`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving, busy = true), taps)
        onNodeWithTag("busy").assertIsDisplayed()
        onNodeWithTag("stop").performClick()
        assertEquals(listOf("stop"), taps.log)
    }

    @Test fun `Stop is not offered when control is off`() = runComposeUiTest {
        show(live(allowed, busy = true))
        onAllNodesWithTag("stop").assertCountEquals(0)
    }

    // ---- What the agent waits for ----

    @Test fun `an approval cannot be answered until control is on and says so`() = runComposeUiTest {
        show(live(allowed, waiting = command()))
        onNodeWithTag("approve").assertIsNotEnabled()
        onNodeWithTag("deny").assertIsNotEnabled()
        onNodeWithTag("control-hint").assertTextContains("Turn on control", substring = true)
    }

    @Test fun `with control on Approve and Deny ask for the approval they were shown`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving, waiting = command()), taps)
        onNodeWithTag("approve").assertIsEnabled().performClick()
        onNodeWithTag("deny").performClick()
        assertEquals(listOf("decide:a1:true", "decide:a1:false"), taps.log)
    }

    @Test fun `an approval shows the command and a diff for an edit`() = runComposeUiTest {
        show(live(driving, waiting = edit()))
        onNodeWithTag("approval-summary").assertTextContains("src/a.ts", substring = true)
        onNodeWithTag("approval-diff").assertTextContains("+new", substring = true)
    }

    @Test fun `a command Jarvis cut short says the rest is on the PC`() = runComposeUiTest {
        show(live(driving, waiting = command("x".repeat(80))))
        onNodeWithTag("approval-cut").assertIsDisplayed()
        // A short one has no such note.
    }

    @Test fun `a short command has no cut note`() = runComposeUiTest {
        show(live(driving, waiting = command()))
        onAllNodesWithTag("approval-cut").assertCountEquals(0)
    }

    @Test fun `the second tap shows what will run and sends only on Approve`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving, waiting = command()).copy(confirm = ApprovalConfirm("a1", "command", "run_command", "npm test", null)), taps)
        onNodeWithTag("confirm-title").assertTextContains("command", substring = true)
        onNodeWithTag("confirm-summary").assertTextContains("npm test", substring = true)
        onNodeWithTag("confirm-cancel").performClick()
        onNodeWithTag("confirm-approve").performClick()
        assertEquals(listOf("cancelConfirm", "confirm"), taps.log)
    }

    @Test fun `a question with choices offers each and Skip`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving, waiting = asking(listOf("a", "b"))), taps)
        onAllNodesWithTag("option").assertCountEquals(2)
        onAllNodesWithTag("option")[1].performClick()
        onNodeWithTag("skip").performClick()
        assertEquals(listOf("answer:q1:b", "answer:q1:null"), taps.log)
    }

    @Test fun `a question with no choices takes typed text`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving, waiting = asking(emptyList())), taps)
        onNodeWithTag("answer-send").assertIsNotEnabled()
        onNodeWithTag("answer-box").performTextInput("  because  ")
        onNodeWithTag("answer-send").assertIsEnabled().performClick()
        assertEquals(listOf("answer:q1:because"), taps.log)
    }

    @Test fun `a question cannot be answered without control`() = runComposeUiTest {
        show(live(allowed, waiting = asking(listOf("a"))))
        onNodeWithTag("option").assertIsNotEnabled()
        onNodeWithTag("skip").assertIsNotEnabled()
    }

    // ---- Messages ----

    @Test fun `a tool call opens to show its change or output`() = runComposeUiTest {
        val tool = WireMessage(1, CodeRoles.TOOL, tool = WireTool("edit_file", "src/a.ts", "done", diff = "-a\n+b", output = "ok"))
        show(live(driving, messages = listOf(tool)))
        onAllNodesWithTag("tool-diff", useUnmergedTree = true).assertCountEquals(0)
        onNodeWithTag("tool").performClick()
        onNodeWithTag("tool-diff", useUnmergedTree = true).assertTextContains("+b", substring = true)
        onNodeWithTag("tool-output", useUnmergedTree = true).assertTextContains("ok", substring = true)
    }

    @Test fun `a note and a role Jarvis added later are shown quietly not dropped`() = runComposeUiTest {
        show(live(driving, messages = listOf(WireMessage(0, CodeRoles.NOTE, "a hook said hi"), WireMessage(1, "robot", "from the future"))))
        onAllNodesWithTag("note").assertCountEquals(2)
    }

    @Test fun `a stale screen says so`() = runComposeUiTest {
        show(live(driving, stale = true))
        onNodeWithTag("stale").assertIsDisplayed()
    }

    @Test fun `a fresh screen has no stale line`() = runComposeUiTest {
        show(live(driving))
        onAllNodesWithTag("stale").assertCountEquals(0)
    }

    // ---- No session open, and the sessions list ----

    private val rows = listOf(CodeSessionRow(id = "a", title = "Old one", project = "jarvis", model = "qwen3"), CodeSessionRow(id = "b", title = "Live one", live = true, busy = true))

    @Test fun `with no session open the saved ones are listed to read`() = runComposeUiTest {
        val taps = Taps()
        show(CodeUi(screen = CodeScreenState.NoSession(allowed, rows)), taps)
        onNodeWithTag("no-session").assertIsDisplayed()
        onAllNodesWithTag("session-row").assertCountEquals(2)
        onAllNodesWithTag("session-row")[0].performClick()
        assertEquals(listOf("read:a"), taps.log)
    }

    @Test fun `the Sessions button opens the list and is not offered while browsing`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving), taps)
        onNodeWithTag("sessions").performClick()
        assertEquals(listOf("openSessions"), taps.log)
    }

    @Test fun `browsing shows the list and the back arrow goes up`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving).copy(browsing = Browsing(rows)), taps)
        onAllNodesWithTag("session-row").assertCountEquals(2)
        onAllNodesWithTag("sessions").assertCountEquals(0)
        onNodeWithTag("back").performClick()
        assertEquals(listOf("back"), taps.log)
    }

    @Test fun `an empty list says so`() = runComposeUiTest {
        show(live(driving).copy(browsing = Browsing(emptyList())))
        onNodeWithTag("no-sessions").assertIsDisplayed()
    }

    private fun reading(live: Boolean = false, more: Boolean = false) =
        Reading("a", "Old one", "jarvis", "qwen3", live, listOf(WireMessage(5, CodeRoles.USER, "earlier")), 6, more)

    @Test fun `reading a session shows its messages and older ones on request`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving).copy(browsing = Browsing(rows, reading = reading(more = true))), taps)
        onNodeWithTag("user-message").assertTextContains("earlier", substring = true)
        onNodeWithTag("load-older").performClick()
        assertEquals(listOf("loadOlder"), taps.log)
    }

    @Test fun `nothing older means no Load older`() = runComposeUiTest {
        show(live(driving).copy(browsing = Browsing(rows, reading = reading(more = false))))
        onAllNodesWithTag("load-older").assertCountEquals(0)
    }

    @Test fun `Open on PC needs control and says so without it`() = runComposeUiTest {
        show(live(allowed).copy(browsing = Browsing(rows, reading = reading())))
        onNodeWithTag("open-on-pc").assertIsNotEnabled()
        onNodeWithTag("open-hint").assertIsDisplayed()
    }

    @Test fun `Open on PC with control sends the open`() = runComposeUiTest {
        val taps = Taps()
        show(live(driving).copy(browsing = Browsing(rows, reading = reading())), taps)
        onNodeWithTag("open-on-pc").assertIsEnabled().performClick()
        assertEquals(listOf("openOnPc:a"), taps.log)
    }

    @Test fun `the live session cannot be opened again it says it is live`() = runComposeUiTest {
        show(live(driving).copy(browsing = Browsing(rows, reading = reading(live = true))))
        onNodeWithTag("already-live").assertIsDisplayed()
        onAllNodesWithTag("open-on-pc").assertCountEquals(0)
    }

    @Test fun `the host's own back arrow shows when it has one`() = runComposeUiTest {
        var left = false
        show(live(driving), onBack = { left = true })
        onNodeWithTag("back").performClick()
        assertTrue(left)
    }
}
