package com.edith.app.printer.feed

import com.edith.app.jarvis.FeedResult
import kotlinx.coroutines.channels.Channel
import kotlinx.io.Source
import kotlinx.io.readByteArray

/** Fakes for the printer tests: routes that answer `state` from a queue (an empty queue is a held poll), and a feed with scripted access. */
internal class Asked(val after: Long?, val epoch: Long?, val waitS: Int, val quiet: Boolean)

/** Answers `state` from a queue, so a test decides when Jarvis "answers" (a held poll is a queue with nothing in it). */
internal class FakePrinterRoutes : PrinterRoutes {
    val answers = Channel<FeedResult<StateAnswer>>(Channel.UNLIMITED)
    val asked = mutableListOf<Asked>()
    val controlsCalls = mutableListOf<Boolean>()
    override suspend fun state(after: Long?, epoch: Long?, waitS: Int, quiet: Boolean): FeedResult<StateAnswer> {
        asked += Asked(after, epoch, waitS, quiet)
        return answers.receive()
    }
    /** When Controls are switched on, the time (ms) Jarvis says they end. */
    var armUntil: Long? = 1_000_000_000_000L
    override suspend fun controls(on: Boolean): FeedResult<ArmState> { controlsCalls += on; return FeedResult.Ok(ArmState(on, if (on) armUntil else null)) }
    // What the other routes answer, and what they were asked: tests set these.
    var temperaturesAnswer: FeedResult<List<TempSeries>> = FeedResult.Ok(emptyList())
    var historyAnswer: (Int) -> FeedResult<HistoryAnswer> = { FeedResult.Ok(HistoryAnswer()) }
    var filesAnswer: FeedResult<FilesAnswer> = FeedResult.Ok(FilesAnswer())
    var detailAnswer: FeedResult<PrinterFileDetail> = FeedResult.Ok(PrinterFileDetail())
    var consoleAnswer: (Long?) -> FeedResult<ConsoleAnswer> = { FeedResult.Ok(ConsoleAnswer()) }
    var snapshotAnswer: () -> FeedResult<ByteArray> = { FeedResult.Ok(byteArrayOf(1, 2, 3)) }
    var temperaturesCalls = 0
    val historyStarts = mutableListOf<Int>()
    val filesFresh = mutableListOf<Boolean>()
    val detailPaths = mutableListOf<String>()
    val consoleAfters = mutableListOf<Long?>()
    val snapshotIds = mutableListOf<String>()
    override suspend fun temperatures(): FeedResult<List<TempSeries>> { temperaturesCalls++; return temperaturesAnswer }
    var macrosAnswer: FeedResult<MacrosAnswer> = FeedResult.Ok(MacrosAnswer())
    var macrosCalls = 0
    override suspend fun macros(): FeedResult<MacrosAnswer> { macrosCalls++; return macrosAnswer }
    override suspend fun console(after: Long?, count: Int): FeedResult<ConsoleAnswer> { consoleAfters += after; return consoleAnswer(after) }
    override suspend fun files(fresh: Boolean): FeedResult<FilesAnswer> { filesFresh += fresh; return filesAnswer }
    override suspend fun fileDetail(path: String): FeedResult<PrinterFileDetail> { detailPaths += path; return detailAnswer }
    override suspend fun history(start: Int): FeedResult<HistoryAnswer> { historyStarts += start; return historyAnswer(start) }
    override suspend fun snapshot(cameraId: String): FeedResult<ByteArray> { snapshotIds += cameraId; return snapshotAnswer() }
    /** What `cameraStream` does: by default it is refused (the caller then uses pictures); a test gives frames to send and how it ends. */
    var streamFrames: List<ByteArray> = emptyList()
    var streamEnd: FeedResult<Unit> = FeedResult.Err(429, "TOO_MANY", "Two views are already open.", "")
    val streamIds = mutableListOf<String>()
    /** A stream that is opened and then says nothing, as the iPhone's can: it waits until the caller gives up on it. */
    var streamHangs = false
    override suspend fun cameraStream(cameraId: String, onFrame: suspend (ByteArray) -> Unit): FeedResult<Unit> {
        streamIds += cameraId
        if (streamHangs) kotlinx.coroutines.awaitCancellation()
        streamFrames.forEach { onFrame(it) }
        return streamEnd
    }
    /** What `command` was asked, and what it answers next (the default is Sent). */
    class CommandCall(val command: PrinterCommand, val via: String, val confirmed: Boolean, val dryRun: Boolean, val requestId: String?)
    val commandCalls = mutableListOf<CommandCall>()
    val commandAnswers = ArrayDeque<CommandAnswer>()
    override suspend fun command(command: PrinterCommand, via: String, confirmed: Boolean, dryRun: Boolean, requestId: String?): CommandAnswer {
        commandCalls += CommandCall(command, via, confirmed, dryRun, requestId)
        return commandAnswers.removeFirstOrNull() ?: CommandAnswer.Sent(command.toString(), Risks.NONE)
    }
    /** What `events` answers (the History pictures read it), and what it was asked as (after, waitS). */
    var eventsAnswer: (Long?, Int) -> FeedResult<EventsAnswer> = { _, _ -> FeedResult.Ok(EventsAnswer()) }
    val eventsAsked = mutableListOf<Pair<Long?, Int>>()
    override suspend fun events(after: Long?, waitS: Int): FeedResult<EventsAnswer> { eventsAsked += after to waitS; return eventsAnswer(after, waitS) }
    var pictureAnswer: (String) -> FeedResult<ByteArray> = { FeedResult.Ok(byteArrayOf(7, 7)) }
    val pictureIds = mutableListOf<String>()
    override suspend fun picture(id: String): FeedResult<ByteArray> { pictureIds += id; return pictureAnswer(id) }
    /** What `calibration` and `checks` answer, and how they were asked (force or not). */
    var calibrationAnswer: (Boolean) -> FeedResult<CalibrationAnswer> = { FeedResult.Ok(CalibrationAnswer()) }
    val calibrationForce = mutableListOf<Boolean>()
    override suspend fun calibration(force: Boolean): FeedResult<CalibrationAnswer> { calibrationForce += force; return calibrationAnswer(force) }
    var recordingsAnswer: FeedResult<RecordingList> = FeedResult.Ok(RecordingList())
    var recordingInfoAnswer: (String) -> FeedResult<RecordingInfo> = { FeedResult.Ok(RecordingInfo()) }
    var recordingVideoAnswer: (String) -> FeedResult<ByteArray> = { FeedResult.Ok(byteArrayOf(1, 2, 3, 4)) }
    val recordingInfoPaths = mutableListOf<String>()
    val recordingVideoPaths = mutableListOf<String>()
    override suspend fun recordings() = recordingsAnswer
    var watchReviewsAnswer: FeedResult<WatchReviewsAnswer> = FeedResult.Ok(WatchReviewsAnswer())
    override suspend fun watchReviews() = watchReviewsAnswer
    override suspend fun recordingInfo(path: String): FeedResult<RecordingInfo> { recordingInfoPaths += path; return recordingInfoAnswer(path) }
    override suspend fun recordingVideo(path: String): FeedResult<ByteArray> { recordingVideoPaths += path; return recordingVideoAnswer(path) }
    var checksAnswer: FeedResult<ChecksAnswer> = FeedResult.Ok(ChecksAnswer())
    var checksCalls = 0
    var trackingAnswer: FeedResult<TrackingAnswer> = FeedResult.Ok(TrackingAnswer())
    var trackingCalls = 0
    val trackingRequests = mutableListOf<TrackingRequest>()
    override suspend fun tracking(): FeedResult<TrackingAnswer> { trackingCalls++; return trackingAnswer }
    var setTrackingAnswer: (TrackingRequest) -> FeedResult<TrackingAnswer> = { FeedResult.Ok(TrackingAnswer()) }
    override suspend fun setTracking(request: TrackingRequest): FeedResult<TrackingAnswer> { trackingRequests += request; return setTrackingAnswer(request) }
    override suspend fun checks(force: Boolean): FeedResult<ChecksAnswer> { checksCalls++; return checksAnswer }
    var settingsAnswer: FeedResult<SettingsAnswer> = FeedResult.Ok(SettingsAnswer())
    val settingsCalls = mutableListOf<Pair<List<Preset>?, List<String>?>>()
    override suspend fun settings(presets: List<Preset>?, hiddenMacros: List<String>?): FeedResult<SettingsAnswer> { settingsCalls += presets to hiddenMacros; return settingsAnswer }
    /** An upload as the fake saw it: the name, the declared size, and the bytes read from the stream. */
    class UploadCall(val name: String, val size: Long, val bytes: ByteArray)
    val uploadCalls = mutableListOf<UploadCall>()
    var uploadAnswer: FeedResult<String> = FeedResult.Ok("")
    /** When set, an upload reads its stream, reports progress, then waits on this before answering (so a test can cancel it midway). */
    var uploadGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun upload(name: String, source: Source, size: Long, onProgress: (Long) -> Unit): FeedResult<String> {
        val bytes = source.readByteArray()
        onProgress(bytes.size.toLong())
        uploadGate?.await()
        uploadCalls += UploadCall(name, size, bytes)
        return uploadAnswer.let { if (it is FeedResult.Ok && it.value.isEmpty()) FeedResult.Ok(name) else it }
    }
    fun say(answer: StateAnswer) { answers.trySend(FeedResult.Ok(answer)) }
    fun say(rev: Long, epoch: Long = 1, serverTime: Long = 0, armed: Boolean = false) {
        answers.trySend(FeedResult.Ok(StateAnswer(rev = rev, epoch = epoch, serverTime = serverTime, arm = ArmState(armed))))
    }
    fun fail(r: FeedResult<StateAnswer>) { answers.trySend(r) }
}

/** Hands out the scripted accesses in order, then repeats the last. */
internal class FakePrinterFeed(vararg script: PrinterAccess) : PrinterFeedSource {
    private val list = script.toList()
    var calls = 0
    override suspend fun access(): PrinterAccess = list[minOf(calls++, list.lastIndex)]
}

