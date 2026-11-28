package com.edith.app.printer.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A1: the Camera card shows the webcam, not the printer's screen, unless the screen is picked for the visit. */
class PrinterCamerasTest {
    private val video = PrinterCamera("video", "Camera")
    private val screen = PrinterCamera("screen", "Printer screen")
    private val other = PrinterCamera("cam2", "Second camera")

    @Test fun `the webcam is shown even when the screen is listed first`() = assertEquals("video", PrinterCameras.choose(listOf(screen, video))?.id)

    @Test fun `a screen saved as the favourite is not the default while a webcam exists`() = assertEquals("video", PrinterCameras.choose(listOf(video, screen), saved = "screen")?.id)

    @Test fun `the saved webcam wins over the first one`() = assertEquals("cam2", PrinterCameras.choose(listOf(video, other, screen), saved = "cam2")?.id)

    @Test fun `a pick for this visit wins and the screen can be picked`() = assertEquals("screen", PrinterCameras.choose(listOf(video, screen), picked = "screen", saved = "video")?.id)

    @Test fun `a printer with only a screen shows it and one with nothing shows nothing`() {
        assertEquals("screen", PrinterCameras.choose(listOf(screen))?.id)
        assertNull(PrinterCameras.choose(emptyList()))
    }

    @Test fun `a saved or picked camera that is gone falls back to the first webcam`() = assertEquals("video", PrinterCameras.choose(listOf(video, screen), picked = "gone", saved = "gone")?.id)
}

/** A2: the pressure advance box rules. */
class PressureAdvanceInputTest {
    @Test fun `only the boxes with a number are sent and empty ones are left alone`() {
        assertEquals(PrinterCommand.PressureAdvance(0.05, null), PrinterInput.pressureAdvance("0.05", ""))
        assertEquals(PrinterCommand.PressureAdvance(null, 0.04), PrinterInput.pressureAdvance(" ", "0.04"))
        assertEquals(PrinterCommand.PressureAdvance(0.0, 0.1), PrinterInput.pressureAdvance("0", "0.1"))
    }

    @Test fun `nothing typed or a number out of Klipper's range is not sent`() {
        assertNull(PrinterInput.pressureAdvance("", ""))
        assertNull(PrinterInput.pressureAdvance("1.5", ""))
        assertNull(PrinterInput.pressureAdvance("-0.1", ""))
        assertNull(PrinterInput.pressureAdvance("", "0.3"))
        assertNull(PrinterInput.pressureAdvance("abc", ""))
    }
}
