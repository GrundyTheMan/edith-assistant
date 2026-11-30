package com.edith.app.printer.feed

import com.edith.app.jarvis.FeedResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/**
 * The printer's camera as live video for the Home tab's Camera button, always through Jarvis (the stream is Jarvis's camera stream, spec 6.9 and 14.8:
 * the same one the Printer page's Camera card uses, so the rules are the same: two views at once at most, and the one-a-second pictures when the stream is refused).
 */
class PrinterLive(private val feed: PrinterFeedSource) {
    sealed interface Opened {
        /** [cameras] is what Jarvis lists; [chosen] is the camera shown first (Jarvis's rule, [PrinterCameras.choose]). */
        class Ready(val cameras: List<PrinterCamera>, val chosen: PrinterCamera, internal val routes: PrinterRoutes) : Opened
        /** Jarvis cannot give a live view; [why] is in plain words. [notShared] when the printer is simply not shared with this phone (the caller may fall back). */
        class No(val why: String, val notShared: Boolean = false) : Opened
    }

    suspend fun open(picked: String? = null): Opened {
        val ready = when (val a = feed.access()) {
            PrinterAccess.NoJarvis -> return Opened.No("Jarvis isn't paired with this phone.", notShared = true)
            PrinterAccess.NotShared -> return Opened.No("Jarvis doesn't share the printer with this phone.", notShared = true)
            is PrinterAccess.Away -> return Opened.No("Jarvis can't be reached: ${a.why}")
            is PrinterAccess.Ready -> a
        }
        val answer = try { ready.api.state(after = null, epoch = null, waitS = 0, quiet = true) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val cameras = (answer as? FeedResult.Ok)?.value?.state?.cameras ?: return Opened.No("Jarvis can't be reached right now.")
        val chosen = PrinterCameras.choose(cameras, picked) ?: return Opened.No("This printer has no camera.")
        return Opened.Ready(cameras, chosen, ready.api)
    }

    /**
     * Hands every picture of [camera] to [onFrame] as it arrives, until the caller is cancelled. The stream first; when Jarvis will not give one the one-a-second pictures
     * are used for a while and the stream is tried again. [onOffline] says whether the camera is answering (two misses in a row mean no).
     */
    suspend fun run(opened: Opened.Ready, camera: PrinterCamera, onOffline: (Boolean) -> Unit, onFrame: suspend (ByteArray) -> Unit) {
        val routes = opened.routes
        var failures = 0
        var streamSkip = 0
        while (coroutineContext.isActive) {
            if (streamSkip > 0) streamSkip--
            else {
                var gotFrame = false
                val s = routes.cameraStream(camera.id) { frame -> gotFrame = true; failures = 0; onOffline(false); onFrame(frame) }
                if (gotFrame) { delay(REOPEN_MS); continue }
                if (s is FeedResult.Unauthorized) { delay(PICTURE_MS); continue }
                streamSkip = RETRY_LOOPS
            }
            when (val r = routes.snapshot(camera.id)) {
                is FeedResult.Ok -> { failures = 0; onOffline(false); onFrame(r.value) }
                else -> { failures++; if (failures >= 2) onOffline(true) }
            }
            delay(PICTURE_MS)
        }
    }

    companion object {
        const val PICTURE_MS = 700L
        const val RETRY_LOOPS = 40
        const val REOPEN_MS = 300L
    }
}
