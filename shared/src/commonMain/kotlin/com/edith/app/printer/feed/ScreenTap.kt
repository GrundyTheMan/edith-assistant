package com.edith.app.printer.feed

import kotlin.math.floor
import kotlin.math.min

/**
 * Taps on the printer's own touchscreen, shown as camera `screen` (spec 14.8, 9.12). The printer takes a tap in **its own pixels**, 800 by 480 (Jarvis's
 * `SCREEN_SIZE`); the picture on the phone is drawn to fit its box, so a box of another shape has bars around it, and a touch on a bar is no tap at all.
 */
object ScreenTap {
    const val WIDTH = 800
    const val HEIGHT = 480

    /** How long the ring that marks a tap stays on the picture, ms (Jarvis's page uses the same idea). */
    const val MARK_MS = 700L

    /** Where a touch at ([touchX], [touchY]) in a box of [boxWidth] by [boxHeight] lands on the screen, or null on the bars (or in an empty box). Same rule as Jarvis's `screenPoint`. */
    fun point(touchX: Float, touchY: Float, boxWidth: Float, boxHeight: Float): PrinterCommand.ScreenTap? {
        if (!(boxWidth > 0f) || !(boxHeight > 0f)) return null
        val scale = min(boxWidth / WIDTH, boxHeight / HEIGHT)
        val left = (boxWidth - WIDTH * scale) / 2f
        val top = (boxHeight - HEIGHT * scale) / 2f
        val x = floor((touchX - left) / scale).toInt()
        val y = floor((touchY - top) / scale).toInt()
        if (x < 0 || y < 0 || x >= WIDTH || y >= HEIGHT) return null
        return PrinterCommand.ScreenTap(x, y)
    }
}
