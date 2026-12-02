package com.edith.app.printer.feed

import com.edith.app.core.log.Log
import com.edith.app.core.log.LogTag
import com.edith.app.jarvis.FeedResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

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
     * Hands every picture of [camera] to [onFrame] as it arrives, until the caller is cancelled. One picture is asked for first, so there is something to see
     * at once. Then the stream; when Jarvis will not give one, or it sends no picture in time, the one-a-second pictures are used for a while and the stream is
     * tried again. [onOffline] says whether the camera is answering (two misses in a row mean no).
     */
    suspend fun run(opened: Opened.Ready, camera: PrinterCamera, onOffline: (String?) -> Unit, onMode: (String) -> Unit = {}, onFrame: suspend (ByteArray) -> Unit) {
        val routes = opened.routes
        var failures = 0
        var streamSkip = 0
        var first = true
        while (currentCoroutineContext().isActive) {
            if (first) first = false
            else if (streamSkip > 0) streamSkip--
            else {
                val started = TimeSource.Monotonic.markNow()
                var frames = 0
                val t = streamOnce(routes, camera.id) { frame -> if (frames == 0) onMode("stream"); frames++; failures = 0; onOffline(null); onFrame(frame) }
                val ms = started.elapsedNow().inWholeMilliseconds
                Log.i(LogTag.Home, "Printer camera stream try: $frames pictures in ${ms / 1000} s (${if (ms > 0) frames * 10_000 / ms / 10.0 else 0.0} a second), ended: ${t.result?.let { it::class.simpleName } ?: "cut off"}")
                lastTry = "last stream try: $frames pictures in ${ms / 1000} s, ${t.result?.let { it::class.simpleName } ?: "cut off"}"
                if (t.gotFrame) { delay(REOPEN_MS); continue }
                if (t.result is FeedResult.Unauthorized) { delay(PICTURE_MS); continue }
                streamSkip = RETRY_LOOPS
                Log.w(LogTag.Home, "Printer camera: no stream, using one picture every $PICTURE_MS ms for the next $RETRY_LOOPS rounds")
            }
            when (val r = routes.snapshot(camera.id)) {
                is FeedResult.Ok -> { failures = 0; onOffline(null); onMode("pictures"); onFrame(r.value) }
                else -> { failures++; if (failures >= 2) onOffline(whyNot(r)) }
            }
            delay(PICTURE_MS)
        }
    }

    /** What one try at the stream came to: whether any picture arrived, and how the call ended (null when it was cut off for sending nothing). */
    class StreamTry(val gotFrame: Boolean, val result: FeedResult<Unit>?)

    companion object {
        /** What the last stream try came to, for the line under the live camera. */
        var lastTry: String = ""
        const val PICTURE_MS = 700L
        const val RETRY_LOOPS = 40
        const val REOPEN_MS = 300L
        /**
         * How long a stream may take to send its first picture before it is cut off. Jarvis waits about ten seconds for the camera's first picture before it answers at all,
         * so a stream that says nothing for longer is not coming (on the iPhone a call can wait without ever handing on a picture).
         */
        const val FIRST_FRAME_MS = 12_000L

        /** What a failed picture request says, in words: Jarvis's own message and code when it answered, otherwise why there was no answer. */
        fun whyNot(r: FeedResult<*>): String = when (r) {
            is FeedResult.Err -> "Jarvis says: ${r.message.ifBlank { "the camera didn't answer" }}${r.code?.let { " ($it)" }.orEmpty()}"
            FeedResult.Unauthorized -> "Jarvis doesn't know this phone any more."
            else -> "Jarvis can't be reached."
        }

        /** One try at [routes]'s camera stream: every picture goes to [onFrame]; a stream that sends none within [FIRST_FRAME_MS] is cut off. */
        suspend fun streamOnce(routes: PrinterRoutes, cameraId: String, onFrame: suspend (ByteArray) -> Unit): StreamTry {
            var gotFrame = false
            val result: FeedResult<Unit>? = coroutineScope {
                val call = async { routes.cameraStream(cameraId) { frame -> gotFrame = true; onFrame(frame) } }
                val watchdog = launch {
                    delay(FIRST_FRAME_MS)
                    if (!gotFrame) { Log.w(LogTag.Home, "The printer camera stream sent no picture in ${FIRST_FRAME_MS / 1000} s; using pictures instead"); call.cancel() }
                }
                try { call.await() } catch (e: CancellationException) { if (currentCoroutineContext().isActive) null else throw e } finally { watchdog.cancel() }
            }
            return StreamTry(gotFrame, result)
        }
    }
}
