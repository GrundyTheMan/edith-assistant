package com.edith.app.printer.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The same rule as Jarvis's `screenPoint`: the picture fits its box, and a touch on the bars is no tap. */
class ScreenTapTest {
    @Test fun `a box the shape of the screen maps by scale`() {
        assertEquals(PrinterCommand.ScreenTap(400, 240), ScreenTap.point(200f, 120f, 400f, 240f))
        assertEquals(PrinterCommand.ScreenTap(0, 0), ScreenTap.point(0f, 0f, 400f, 240f))
        assertEquals(PrinterCommand.ScreenTap(799, 479), ScreenTap.point(399.9f, 239.9f, 400f, 240f))
    }

    @Test fun `a taller box has bars above and below that tap nothing`() {
        // 400 x 400 box: the 800 x 480 picture is 400 x 240, centred, so its top is at y 80.
        assertNull(ScreenTap.point(200f, 50f, 400f, 400f))
        assertNull(ScreenTap.point(200f, 350f, 400f, 400f))
        assertEquals(PrinterCommand.ScreenTap(400, 240), ScreenTap.point(200f, 200f, 400f, 400f))
        assertEquals(PrinterCommand.ScreenTap(0, 0), ScreenTap.point(0f, 80f, 400f, 400f))
    }

    @Test fun `a wider box has bars left and right`() {
        // 1000 x 240 box: the picture is 400 x 240, centred, so its left is at x 300.
        assertNull(ScreenTap.point(100f, 100f, 1000f, 240f))
        assertEquals(PrinterCommand.ScreenTap(400, 240), ScreenTap.point(500f, 120f, 1000f, 240f))
    }

    @Test fun `an empty box or a touch outside it taps nothing`() {
        assertNull(ScreenTap.point(1f, 1f, 0f, 0f))
        assertNull(ScreenTap.point(-5f, 10f, 400f, 240f))
        assertNull(ScreenTap.point(401f, 10f, 400f, 240f))
    }
}
