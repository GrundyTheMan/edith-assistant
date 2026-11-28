package com.edith.app.printer.feed

/** Which camera the Printer page's Camera card shows (A1): Jarvis's rule (`chooseCamera` in its `shared/printer.ts`), so the phone and the PC agree. */
object PrinterCameras {
    /** The id Jarvis gives the printer's own screen. */
    const val SCREEN = "screen"

    /**
     * The one picked on this visit, else the saved webcam, else the first webcam, else the printer's screen. The screen is never the default while a webcam exists (it shows
     * the printer's menu, not the print); the owner can still pick it for a visit, and it is not saved.
     */
    fun choose(cameras: List<PrinterCamera>, picked: String? = null, saved: String? = null): PrinterCamera? {
        val webcams = cameras.filter { it.id != SCREEN }
        return cameras.firstOrNull { it.id == picked } ?: webcams.firstOrNull { it.id == saved } ?: webcams.firstOrNull() ?: cameras.firstOrNull()
    }
}
