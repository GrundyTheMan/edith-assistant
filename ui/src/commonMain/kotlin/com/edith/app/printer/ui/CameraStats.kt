package com.edith.app.printer.ui

import kotlin.time.TimeSource

/**
 * What the live camera is doing, for the small line under it: how the pictures arrive ("stream" or "pictures"), how many arrive and are shown a second,
 * and how long a picture takes to decode. Plain counters, read once a second by the dialog; nothing is kept or sent anywhere.
 */
object CameraStats {
    var mode = "connecting"
    var received = 0
    var shown = 0
    var decodeMs = 0L
    var lastBytes = 0
    private var startedAt = TimeSource.Monotonic.markNow()

    fun reset() { mode = "connecting"; received = 0; shown = 0; decodeMs = 0; lastBytes = 0; startedAt = TimeSource.Monotonic.markNow() }

    fun line(): String {
        val s = startedAt.elapsedNow().inWholeMilliseconds.coerceAtLeast(1) / 1000.0
        fun rate(n: Int) = (n / s * 10).toInt() / 10.0
        val decode = if (shown > 0) decodeMs / shown else 0
        return "$mode · received ${rate(received)}/s · shown ${rate(shown)}/s · decode $decode ms · ${lastBytes / 1024} KB a picture\n${com.edith.app.printer.feed.MjpegReader.note} · ${com.edith.app.printer.feed.PrinterLive.lastTry}"
    }
}
