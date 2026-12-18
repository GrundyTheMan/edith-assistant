package com.edith.app.code.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** C77 spec 3.4: folding a `live` answer into what a phone holds. The rules that are easy to get wrong. */
class HeldMessagesTest {
    private fun msg(index: Int, text: String = "m$index") = WireMessage(index = index, role = CodeRoles.ASSISTANT, text = text)

    private fun answer(
        session: String = "s1",
        reset: Boolean = false,
        from: Int = 0,
        total: Int = 10,
        none: Boolean = false,
        messages: List<WireMessage> = emptyList(),
    ) = CodeLiveAnswer(epoch = 7, rev = 8, reset = reset, from = from, none = none, sessionId = session, total = total, messages = messages)

    @Test fun `the first answer with a reset keeps exactly what Jarvis sent`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, messages = listOf(msg(0), msg(1))))
        assertEquals(listOf("m0", "m1"), held.messages.map { it.text })
        assertEquals("s1", held.sessionId)
        assertEquals(7, held.epoch)
        assertEquals(8, held.rev)
    }

    @Test fun `an answer with no live session leaves the phone holding nothing`() {
        val before = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, messages = listOf(msg(0))))
        val after = HeldMessages.merge(before, answer(none = true))
        assertEquals(emptyList(), after.messages)
        assertEquals(null, after.sessionId)
    }

    @Test fun `a streaming reply grows, and the answer's copy of the last message replaces it`() {
        val start = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 0, messages = listOf(msg(0, "Hel"), msg(1, "done"))))
        // Jarvis answers from `have - 1`: it repeats message 1, now longer, and adds message 2.
        val grown = HeldMessages.merge(start, answer(from = 1, messages = listOf(msg(1, "done and a half"), msg(2))))
        assertEquals(listOf("Hel", "done and a half", "m2"), grown.messages.map { it.text })
        assertEquals(3, grown.messages.size)
    }

    @Test fun `messages are never duplicated or reordered as the session grows`() {
        var held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 0, messages = listOf(msg(0), msg(1))))
        // Each answer repeats the last message held and adds the next one.
        held = HeldMessages.merge(held, answer(from = 1, messages = listOf(msg(1), msg(2))))
        held = HeldMessages.merge(held, answer(from = 2, messages = listOf(msg(2), msg(3))))
        assertEquals(listOf(0, 1, 2, 3), held.messages.map { it.index })
    }

    @Test fun `a different session replaces what is held`() {
        val first = HeldMessages.merge(HeldMessages.Held.Empty, answer(session = "s1", reset = true, messages = listOf(msg(0))))
        val second = HeldMessages.merge(first, answer(session = "s2", from = 0, messages = listOf(msg(5))))
        assertEquals("s2", second.sessionId)
        assertEquals(listOf(5), second.messages.map { it.index })
    }

    @Test fun `a rewound session (more held than there are) replaces what is held`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, messages = List(10) { msg(it) }))
        assertEquals(10, held.messages.size)
        // Jarvis rewound the session to three messages: the phone's tail is past the end.
        val after = HeldMessages.merge(held, answer(from = 0, messages = listOf(msg(0), msg(1), msg(2)), total = 3))
        assertEquals(listOf(0, 1, 2), after.messages.map { it.index })
    }

    @Test fun `a gap replaces what is held rather than showing the wrong order`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 0, messages = listOf(msg(0), msg(1))))
        // The phone holds 2, so an answer must start at 1 to join; starting at 9 means messages 2..8 were never seen.
        val after = HeldMessages.merge(held, answer(from = 9, messages = listOf(msg(9), msg(10))))
        assertEquals(listOf(9, 10), after.messages.map { it.index })
    }

    @Test fun `an answer that starts before the phone's last message replaces rather than overlapping`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 5, messages = listOf(msg(5), msg(6))))
        val after = HeldMessages.merge(held, answer(from = 3, messages = listOf(msg(3), msg(4), msg(5))))
        assertEquals(listOf(3, 4, 5), after.messages.map { it.index })
    }

    @Test fun `an empty answer leaves what is held alone`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, messages = listOf(msg(0), msg(1))))
        val after = HeldMessages.merge(held, answer(from = 1, messages = emptyList()))
        assertEquals(listOf("m0", "m1"), after.messages.map { it.text })
    }

    @Test fun `older messages can be fetched after a reset that did not start at the beginning`() {
        val start = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 0, messages = listOf(msg(0))))
        val cut = answer(reset = true, from = 172, messages = listOf(msg(172)))
        assertTrue(HeldMessages.hasOlder(start, cut))
        // A reset from the beginning, and an ordinary update, have nothing older to fetch.
        assertEquals(false, HeldMessages.hasOlder(start, answer(reset = true, from = 0, messages = listOf(msg(0)))))
        assertEquals(false, HeldMessages.hasOlder(start, answer(from = 1, messages = listOf(msg(1)))))
    }

    // ---- A long session: Jarvis holds only the last 60 messages, so what the phone holds starts above index 0 ----

    @Test fun `a long session is held by index, and have is the index after the last message, not the count`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 40, total = 100, messages = (40..99).map { msg(it) }))
        assertEquals(60, held.messages.size)
        assertEquals(100, held.have)
        assertEquals(40, held.firstIndex)
        assertTrue(held.hasOlder)
    }

    @Test fun `a long session grows by one message without repeating any`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 40, total = 100, messages = (40..99).map { msg(it) }))
        // have = 100, so Jarvis answers from index 99: the phone's last message again, and the new one.
        val next = HeldMessages.merge(held, answer(from = 99, total = 101, messages = listOf(msg(99), msg(100))))
        assertEquals((40..100).toList(), next.messages.map { it.index })
        assertEquals(101, next.have)
    }

    @Test fun `a long session's last message can grow`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 40, total = 100, messages = (40..98).map { msg(it) } + msg(99, "Hel")))
        val next = HeldMessages.merge(held, answer(from = 99, total = 100, messages = listOf(msg(99, "Hello there"))))
        assertEquals((40..99).toList(), next.messages.map { it.index })
        assertEquals("Hello there", next.messages.last().text)
    }

    @Test fun `a session that starts at the beginning has nothing older`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, from = 0, messages = listOf(msg(0), msg(1))))
        assertEquals(false, held.hasOlder)
        assertEquals(false, HeldMessages.Held.Empty.hasOlder)
        assertEquals(0, HeldMessages.Held.Empty.have)
    }

    @Test fun `a message without an index is dropped, and messages are put in order`() {
        val held = HeldMessages.merge(HeldMessages.Held.Empty, answer(reset = true, messages = listOf(msg(2), WireMessage(role = CodeRoles.USER, text = "no index"), msg(1))))
        assertEquals(listOf(1, 2), held.messages.map { it.index })
    }

    @Test fun `older messages go in front without repeating what is held`() {
        val held = (40..99).map { msg(it) }
        val older = (0..45).map { msg(it) }
        assertEquals((0..99).toList(), HeldMessages.prepend(older, held).map { it.index })
        // Nothing held: the older ones are all there is.
        assertEquals(listOf(0, 1), HeldMessages.prepend(listOf(msg(1), msg(0)), emptyList()).map { it.index })
    }
}
