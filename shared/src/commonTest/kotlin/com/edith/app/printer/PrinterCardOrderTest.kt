package com.edith.app.printer

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A3: the order of the Printer page's cards. */
class PrinterCardOrderTest {
    @Test fun `a saved order drops unknown cards and keeps the rest in their default places after it`() {
        val order = PrinterCards.normalise(listOf("history", "nonsense", "status", "history"))
        assertEquals(listOf("history", "status"), order.take(2))
        assertEquals(PrinterCards.ALL.toSet(), order.toSet())
        assertEquals(PrinterCards.ALL.size, order.size)
    }

    @Test fun `an empty saved order is the default order`() = assertEquals(PrinterCards.ALL, PrinterCards.normalise(emptyList()))

    @Test fun `the memory prefs keep a set order`() = runTest {
        val p = MemoryPrinterPrefs()
        p.setCardOrder(listOf("console", "camera"))
        assertEquals(listOf("console", "camera"), p.cardOrder.first().take(2))
    }
}
