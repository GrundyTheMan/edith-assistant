package com.edith.app.code.feed

import kotlin.test.Test
import kotlin.test.assertEquals

/** C77 spec 3.6: the exact JSON Edith sends, because the `type` discriminator is easy to lose. */
class CodeCommandTest {
    private fun body(command: CodeCommand, requestId: String = "req-00000001") = commandRequestBody(command, requestId)

    @Test fun `a send carries its text and the type`() {
        assertEquals(
            """{"requestId":"req-00000001","command":{"type":"send","text":"hello"}}""",
            body(CodeCommand.Send("hello"))
        )
    }

    @Test fun `an optional sessionId is left out when null and sent when given`() {
        assertEquals("""{"requestId":"req-00000001","command":{"type":"send","text":"hi"}}""", body(CodeCommand.Send("hi")))
        assertEquals(
            """{"requestId":"req-00000001","command":{"type":"send","text":"hi","sessionId":"s1"}}""",
            body(CodeCommand.Send("hi", "s1"))
        )
    }

    @Test fun `an approve carries the id and the decision`() {
        assertEquals(
            """{"requestId":"req-00000001","command":{"type":"approve","approvalId":"a1","decision":"approve"}}""",
            body(CodeCommand.Approve("a1", CodeDecisions.APPROVE))
        )
    }

    @Test fun `an answer sends its text and a skipped question says so`() {
        assertEquals(
            """{"requestId":"req-00000001","command":{"type":"answer","questionId":"q1","answer":"the blue one"}}""",
            body(CodeCommand.Answer("q1", "the blue one"))
        )
        // Skipping is an answer of null, and it must be told apart from not answering at all.
        assertEquals(
            """{"requestId":"req-00000001","command":{"type":"answer","questionId":"q1","answer":null}}""",
            body(CodeCommand.Answer("q1", null))
        )
    }

    @Test fun `stop and open carry what the contract says`() {
        assertEquals("""{"requestId":"req-00000001","command":{"type":"stop"}}""", body(CodeCommand.Stop))
        assertEquals(
            """{"requestId":"req-00000001","command":{"type":"open","sessionId":"s9"}}""",
            body(CodeCommand.Open("s9"))
        )
    }

    @Test fun `an arm request leaves the minutes out when not chosen`() {
        assertEquals("{}", armRequestBody(null))
        assertEquals("""{"minutes":45}""", armRequestBody(45))
    }

    @Test fun `the type of a command is its name for logs that must not carry contents`() {
        assertEquals("send", CodeCommand.Send("a secret message").type)
        assertEquals("approve", CodeCommand.Approve("secret-id", "approve").type)
        assertEquals("stop", CodeCommand.Stop.type)
    }

    // `assert` with a message is experimental on Kotlin/Native (the JVM has no such marker).
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    @Test fun `a request id is within the length Jarvis allows and never repeats`() {
        val seen = mutableSetOf<String>()
        repeat(500) {
            val id = newRequestId()
            // Spec 3.6: 8 to 64 letters, digits, `-` or `_`.
            assert(id.length in 8..64) { "bad length ${id.length}" }
            assert(id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) { "bad character in $id" }
            assert(seen.add(id)) { "repeated id $id" }
        }
    }

    @Test fun `a message Jarvis would refuse is known before asking`() {
        assertEquals(true, CommandLimits.textOk("please do the thing"))
        assertEquals(false, CommandLimits.textOk(""))
        assertEquals(false, CommandLimits.textOk("   "))
        // `/` commands are not in this version.
        assertEquals(false, CommandLimits.textOk("/compact"))
        assertEquals(false, CommandLimits.textOk("x".repeat(CommandLimits.TEXT_MAX + 1)))
        assertEquals(true, CommandLimits.textOk("x".repeat(CommandLimits.TEXT_MAX)))
    }
}