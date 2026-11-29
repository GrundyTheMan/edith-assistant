package com.edith.app.printer.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Plan B3: what the owner types for prices and intervals is checked with Jarvis's limits, and amounts read like the PC page. */
class TrackingInputTest {
    private fun ok(f: TrackingInput.CostsForm) = (TrackingInput.costs(f) as TrackingInput.Parsed.Ok).value

    @Test fun `blank prices are unset and the sign is trimmed`() {
        val c = ok(TrackingInput.CostsForm(rollPrice = " 24.5 ", currency = " € "))
        assertEquals(24.5, c.rollPrice)
        assertEquals(null, c.kwhPrice)
        assertEquals("€", c.currency)
        assertEquals(PrinterCosts(), ok(TrackingInput.CostsForm()))
    }

    @Test fun `a comma is a decimal point`() {
        assertEquals(0.15, ok(TrackingInput.CostsForm(kwhPrice = "0,15")).kwhPrice)
    }

    @Test fun `numbers that Jarvis would drop are told at once`() {
        for (f in listOf(
            TrackingInput.CostsForm(rollPrice = "0"), TrackingInput.CostsForm(rollPrice = "-3"), TrackingInput.CostsForm(rollPrice = "10001"),
            TrackingInput.CostsForm(rollGrams = "20001"), TrackingInput.CostsForm(watts = "5001"), TrackingInput.CostsForm(kwhPrice = "101"),
            TrackingInput.CostsForm(watts = "abc"), TrackingInput.CostsForm(currency = "12345"),
        )) assertIs<TrackingInput.Parsed.Problem>(TrackingInput.costs(f), f.toString())
        assertEquals("Roll price: use a number above 0 and up to 10000.", (TrackingInput.costs(TrackingInput.CostsForm(rollPrice = "0")) as TrackingInput.Parsed.Problem).words)
    }

    @Test fun `the limits themselves are allowed`() {
        val c = ok(TrackingInput.CostsForm("10000", "20000", "5000", "100", "USD"))
        assertEquals(listOf(10_000.0, 20_000.0, 5_000.0, 100.0), listOf(c.rollPrice, c.rollGrams, c.watts, c.kwhPrice))
    }

    @Test fun `what Jarvis kept fills the form again`() {
        val f = TrackingInput.form(PrinterCosts(rollPrice = 24.5, rollGrams = 1000.0, currency = "$"))
        assertEquals(TrackingInput.CostsForm("24.5", "1000", "", "", "$"), f)
        assertEquals(TrackingInput.CostsForm(), TrackingInput.form(null))
    }

    @Test fun `hours are whole numbers from 1`() {
        assertEquals(200.0, (TrackingInput.hours(" 200 ", "Nozzle") as TrackingInput.Parsed.Ok).value)
        assertEquals(151.0, (TrackingInput.hours("150.6", "Belts") as TrackingInput.Parsed.Ok).value)
        for (t in listOf("", "x", "0", "0.4", "10001")) assertTrue(TrackingInput.hours(t, "Nozzle") is TrackingInput.Parsed.Problem, t)
    }

    @Test fun `money reads like the PC page`() {
        assertEquals("$0.05", TrackingInput.money(0.05, null))
        assertEquals("$9.99", TrackingInput.money(9.994, ""))
        assertEquals("€12", TrackingInput.money(12.4, "€"))
        assertEquals("$1,235", TrackingInput.money(1234.6, "$"))
        assertEquals("$2.00", TrackingInput.money(2.0, "$"))
        assertEquals("€24.50", TrackingInput.price(24.5, "€"))
        assertEquals("$1,200.00", TrackingInput.price(1200.0, null))
    }
}
