package com.edith.app.printer.feed

import com.edith.app.jarvis.FeedResult
import kotlinx.io.Source

/**
 * The routes of the printer feed as the rest of the app uses them. [PrinterFeedApi] is the real one; tests use fakes, so the
 * session and the page can be checked without a network. See `PrinterFeedApi` for what each function means.
 */
interface PrinterRoutes {
    suspend fun state(after: Long?, epoch: Long?, waitS: Int, quiet: Boolean = false): FeedResult<StateAnswer>
    suspend fun temperatures(): FeedResult<List<TempSeries>>
    suspend fun macros(): FeedResult<MacrosAnswer>
    suspend fun console(after: Long? = null, count: Int = 200): FeedResult<ConsoleAnswer>
    suspend fun files(fresh: Boolean): FeedResult<FilesAnswer>
    suspend fun fileDetail(path: String): FeedResult<PrinterFileDetail>
    suspend fun history(start: Int): FeedResult<HistoryAnswer>
    suspend fun snapshot(cameraId: String): FeedResult<ByteArray>
    /**
     * The live view (spec 6.9, 14.8): every picture of the camera's stream goes to [onFrame] as it arrives, until the stream ends (Jarvis closes it after ten
     * minutes) or the caller is cancelled. Jarvis allows two at once (`429 TOO_MANY` for more); the caller then falls back to [snapshot].
     */
    suspend fun cameraStream(cameraId: String, onFrame: suspend (ByteArray) -> Unit): FeedResult<Unit> = FeedResult.Unreachable
    suspend fun controls(on: Boolean): FeedResult<ArmState>
    suspend fun command(command: PrinterCommand, via: String, confirmed: Boolean, dryRun: Boolean, requestId: String?): CommandAnswer
    suspend fun events(after: Long?, waitS: Int): FeedResult<EventsAnswer>
    /** A picture Jarvis kept for an event (a finished print, a watch problem): JPEG bytes. Jarvis keeps the last 50. */
    suspend fun picture(id: String): FeedResult<ByteArray> = FeedResult.Unreachable
    /** The print watch's review history (spec 16.10); a Jarvis before it answers `404 NOT_FOUND`. Each review's picture is read with [picture]. */
    suspend fun watchReviews(): FeedResult<WatchReviewsAnswer> = FeedResult.Unreachable
    /** The Calibration card's data (spec 16.1). Read on demand: Jarvis refuses it while a print runs unless [force]. */
    suspend fun calibration(force: Boolean = false): FeedResult<CalibrationAnswer> = FeedResult.Unreachable
    /** Jarvis's notes for the Print and Restart buttons (spec 16.2); empty while a print runs. */
    suspend fun checks(force: Boolean = false): FeedResult<ChecksAnswer> = FeedResult.Unreachable
    /** Maintenance, prices and how prints ended (spec 16.3). */
    suspend fun tracking(): FeedResult<TrackingAnswer> = FeedResult.Unreachable
    /** Changes prices, upkeep intervals or marks a job done (the phone may; Controls need not be on). Jarvis answers what is now saved. */
    suspend fun setTracking(request: TrackingRequest): FeedResult<TrackingAnswer> = FeedResult.Unreachable
    /** The recordings (spec 6.11). Not set up on the PC is an answer with an empty list and [RecordingList.sshError]. */
    suspend fun recordings(): FeedResult<RecordingList> = FeedResult.Unreachable
    /** One recording's picture and length; [path] must come from the last list. */
    suspend fun recordingInfo(path: String): FeedResult<RecordingInfo> = FeedResult.Unreachable
    /** The whole video as MP4 bytes (can be tens of megabytes: only on the owner's tap). */
    suspend fun recordingVideo(path: String): FeedResult<ByteArray> = FeedResult.Unreachable
    suspend fun settings(presets: List<Preset>?, hiddenMacros: List<String>?): FeedResult<SettingsAnswer>
    /** Sends a file (stage 3); [onProgress] gets the bytes sent so far. Cancelling the coroutine aborts the request. */
    suspend fun upload(name: String, source: Source, size: Long, onProgress: (Long) -> Unit = {}): FeedResult<String>
}
