package com.edith.app.today

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** K8.2: the Today cards' order. */
class TodayOrderTest {
    @Test fun `an unknown or repeated id is dropped and a missing card is added at the end`() {
        assertEquals(listOf("mail", "calendar", "todos", "cameras", "home"), TodayOrder.normalise(listOf("mail", "bogus", "calendar", "mail")))
        assertEquals(TodayOrder.DEFAULT, TodayOrder.normalise(emptyList()))
    }

    @Test fun `a card moves past its visible neighbour even when a hidden card sits between`() {
        val order = listOf("calendar", "todos", "mail", "cameras", "home")
        val visible = listOf("calendar", "mail", "cameras", "home")   // to-dos has nothing to say
        assertEquals(listOf("calendar", "todos", "cameras", "mail", "home"), TodayOrder.move(order, visible, "mail", 1))
        assertEquals(listOf("mail", "todos", "calendar", "cameras", "home"), TodayOrder.move(order, visible, "mail", -1))
    }

    @Test fun `the first card cannot go up and the last cannot go down`() {
        val order = TodayOrder.DEFAULT
        assertEquals(order, TodayOrder.move(order, order, "calendar", -1))
        assertEquals(order, TodayOrder.move(order, order, "home", 1))
        assertEquals(order, TodayOrder.move(order, order, "nothing", 1))
    }

    @Test fun `the order is written as text and read back whole`() {
        val moved = listOf("home", "calendar", "todos", "mail", "cameras")
        assertEquals(moved, TodayOrder.decode(TodayOrder.encode(moved)))
        assertEquals(TodayOrder.DEFAULT, TodayOrder.decode(null))
    }

    @Test fun `the memory prefs keep what was set`() = runTest {
        val p = MemoryTodayPrefs()
        p.setOrder(listOf("home"))
        assertEquals(listOf("home", "calendar", "todos", "mail", "cameras"), p.order.first())
    }
}
