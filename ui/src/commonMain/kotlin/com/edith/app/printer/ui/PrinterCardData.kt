package com.edith.app.printer.ui

import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.PrinterCards
import com.edith.app.printer.PrinterPrefs
import com.edith.app.printer.feed.PrinterCameras
import com.edith.app.printer.feed.BedLeveling
import com.edith.app.printer.feed.LevelCheck
import com.edith.app.printer.feed.ChartBuffer
import com.edith.app.printer.feed.ChartLine
import com.edith.app.printer.feed.ConsoleLine
import com.edith.app.printer.feed.ConsoleView
import com.edith.app.printer.feed.HistoryJob
import com.edith.app.printer.feed.HistoryTotals
import com.edith.app.printer.feed.PrinterFile
import com.edith.app.printer.feed.PrinterFileDetail
import com.edith.app.printer.feed.PrinterRoutes
import com.edith.app.printer.feed.PrinterScreenState
import com.edith.app.printer.feed.PrinterSession
import com.edith.app.printer.feed.PrinterWords
import com.edith.app.printer.feed.Connections
import kotlinx.coroutines.CoroutineScope
import kotlinx.io.buffered
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class HistoryUi(
    val jobs: List<HistoryJob> = emptyList(),
    val totals: HistoryTotals? = null,
    val loading: Boolean = false,
    /** More jobs may be asked for (the last page was full). */
    val more: Boolean = false,
    val error: String? = null,
    /** Job id to the id of the picture Jarvis kept when it ended (plan B4); jobs not in it have none. */
    val pictures: Map<String, String> = emptyMap(),
    /** The picture being looked at, if any. */
    val shown: HistoryPictureUi? = null,
)

/** One History picture on screen: of [jobId] and its [title], the JPEG once it has come, or why it could not. */
data class HistoryPictureUi(val jobId: String, val title: String, val bytes: ByteArray? = null, val loading: Boolean = true, val error: String? = null)

data class FilesUi(
    /** Null until the owner presses Load files: nothing is requested before that. */
    val files: List<PrinterFile>? = null,
    val cachedAt: Long = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val query: String = "",
    val printedOnly: Boolean = true,
    val detailOf: String? = null,
    val detail: PrinterFileDetail? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val upload: UploadUi = UploadUi(),
)

/**
 * A file being sent to the printer (stage 3). [name] is null when nothing was sent lately. While [active], [sent] of [total] bytes have gone;
 * afterwards either [done] (the name Jarvis saved it under) or [error] (in plain words) says how it ended. Cancelling clears all of it.
 */
data class UploadUi(
    val name: String? = null,
    val active: Boolean = false,
    val sent: Long = 0,
    val total: Long = 0,
    val done: String? = null,
    val error: String? = null,
    /** A file is chosen and waits for Send (Controls must be on then). */
    val ready: Boolean = false,
)

data class ConsoleUi(val lines: List<ConsoleLine> = emptyList(), val hideValues: Boolean = true, val error: String? = null, val history: List<String> = emptyList())

/** The Macros card: what Jarvis sent (null until read), and the filter. */
data class MacrosUi(val answer: com.edith.app.printer.feed.MacrosAnswer? = null, val loading: Boolean = false, val error: String? = null, val query: String = "")

/** The camera picture: [frame] is the newest JPEG or PNG; [number] changes with each picture so the page redraws even for equal bytes. */
class CameraUi(val cameraId: String? = null, val frame: ByteArray? = null, val number: Int = 0, val offline: Boolean = false, val why: String? = null)

/** The presets editor: saving, Jarvis's refusal in its words, and a count that goes up when a save worked (the dialog closes on it). */
data class PresetsUi(val saving: Boolean = false, val error: String? = null, val saved: Int = 0)

/** The Calibration card: what Jarvis read (null until read), why it could not, and when it is a kept reading. [refused] is Jarvis's "not while printing": the card then offers Read anyway. */
data class CalibrationUi(
    val answer: com.edith.app.printer.feed.CalibrationAnswer? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val refused: Boolean = false,
    /** The bed-leveling helper (plan B1): a check is running on the printer (the result is read when it ends), and the checks kept on this phone, oldest first. */
    val checking: Boolean = false,
    val checks: List<com.edith.app.printer.feed.LevelCheck> = emptyList(),
)

/** Jarvis's notes for the Print and Restart buttons and the Status card (spec 16.2). Empty until read, and while a print runs. */
data class ChecksUi(val checks: List<com.edith.app.printer.feed.PrinterCheck> = emptyList(), val restartNote: String? = null)

/** Maintenance, prices and how prints ended, as Jarvis keeps them (spec 16.3). [saved] goes up each time a change worked (the editor closes on it); [error] is Jarvis's refusal in its words. */
data class TrackingUi(
    val answer: com.edith.app.printer.feed.TrackingAnswer? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val saving: Boolean = false,
    val saved: Int = 0,
)

/**
 * The Recordings card (spec 6.11): Jarvis's list, each one's picture and length (read one by one, a few at a time), and the one video being downloaded.
 * [saved] is the name of the last video handed to the phone's Save; [message] says in words how a download ended when it did not work.
 */
data class RecordingsUi(
    val list: com.edith.app.printer.feed.RecordingList? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val info: Map<String, com.edith.app.printer.feed.RecordingInfo> = emptyMap(),
    val downloading: String? = null,
    val saved: String? = null,
    val message: String? = null,
)

/**
 * The Print watch card (spec 16.10): the looks Jarvis kept, oldest first, and the pictures read so far (by picture id). [notServed] is a Jarvis that does not keep a history yet.
 */
data class WatchUi(
    val reviews: List<com.edith.app.printer.feed.WatchReview>? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val notServed: Boolean = false,
    val pictures: Map<String, ByteArray> = emptyMap(),
)

data class CardsUi(
    val chart: List<ChartLine> = emptyList(),
    val chartHidden: Set<String> = emptySet(),
    val history: HistoryUi = HistoryUi(),
    val files: FilesUi = FilesUi(),
    val console: ConsoleUi = ConsoleUi(),
    val camera: CameraUi = CameraUi(),
    val macros: MacrosUi = MacrosUi(),
    val presets: PresetsUi = PresetsUi(),
    val calibration: CalibrationUi = CalibrationUi(),
    val checks: ChecksUi = ChecksUi(),
    val tracking: TrackingUi = TrackingUi(),
    val recordings: RecordingsUi = RecordingsUi(),
    val watch: WatchUi = WatchUi(),
)

/**
 * The data the Printer page's cards read from Jarvis beyond the live state (C39 8.4). Everything here is lazy and tied to what is
 * on screen: the chart is read when Temperatures opens, the history and the console when they open, the camera is asked for about once
 * a second only while its card is open, and **the file list is never asked for until the owner presses Load files** (it freezes the
 * printer for several seconds). [visible] is how the page says which cards are open.
 */
class PrinterCardData(
    private val session: PrinterSession,
    private val prefs: PrinterPrefs,
    private val scope: CoroutineScope,
    /** Where a picked file is opened (a disk read); tests give their own. */
    private val io: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
    /** The phone's clock in ms, for dating a bed check; tests give their own. */
    private val nowMs: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    private val _ui = MutableStateFlow(CardsUi())
    val ui: StateFlow<CardsUi> = _ui.asStateFlow()

    private val chart = ChartBuffer()
    private val open = HashSet<String>()
    private var lastRev = -1L
    private var lastEpoch = -1L
    private var consoleSeq = 0L
    private var chartSeeded = false
    private var historyLoaded = false
    private var consoleLoaded = false
    private var macrosLoaded = false
    private var calibrationLoaded = false
    private var checksLoaded = false
    private var trackingLoaded = false
    private var recordingsLoaded = false
    private var recordingsJob: Job? = null
    private var watchLoaded = false
    private var watchJob: Job? = null
    private var downloadJob: Job? = null
    private var wasBusy: Boolean? = null
    private var levelSawBusy = false
    private var levelJob: Job? = null
    private var cameraJob: Job? = null
    private var consoleJob: Job? = null
    private var uploadJob: Job? = null
    private var chosen: Chosen? = null
    private var camera = CameraUi()

    init {
        scope.launch {
            session.state.collect { s ->
                if (s is PrinterScreenState.Live && !s.stale) onLive(s)
            }
        }
        scope.launch { prefs.levelChecks.collect { c -> _ui.update { it.copy(calibration = it.calibration.copy(checks = c)) } } }
        scope.launch { prefs.consoleHideValues.collect { hide -> _ui.update { it.copy(console = it.console.copy(hideValues = hide)) } } }
        scope.launch { prefs.consoleHistory.collect { h -> _ui.update { it.copy(console = it.console.copy(history = h)) } } }
    }

    /** The page left the screen: nothing is polled, and the next visit reads the chart again (it has a gap now). */
    fun detached() {
        // An upload cannot go on once the page is gone (the app may have no network in the background): it stops, and says so on return.
        if (uploadJob?.isActive == true) {
            val name = _ui.value.files.upload.name
            uploadJob?.cancel(); uploadJob = null
            chosen = null
            setUpload(UploadUi(name = name, error = "The upload stopped because the page was closed. Choose the file and send it again."))
        } else if (chosen != null) {
            // A chosen file is not kept past the page: Controls end with it, and the file's permission is only good while it is in use.
            chosen = null
            setUpload(UploadUi())
        }
        cameraJob?.cancel(); cameraJob = null
        picked = null
        chartSeeded = false
        historyLoaded = false
        consoleLoaded = false
        macrosLoaded = false
        calibrationLoaded = false
        levelJob?.cancel(); levelJob = null
        _ui.update { it.copy(calibration = it.calibration.copy(checking = false), history = it.history.copy(shown = null)) }
        checksLoaded = false
        trackingLoaded = false
        recordingsLoaded = false
        watchLoaded = false
        watchJob?.cancel(); watchJob = null
        recordingsJob?.cancel(); recordingsJob = null
        downloadJob?.cancel(); downloadJob = null
        _ui.update { it.copy(recordings = it.recordings.copy(downloading = null)) }
    }

    /** The page came back: the cards that are open load again. */
    fun attached() {
        for (id in open.toList()) if (cardNeedsLoad(id)) opened(id)
    }

    /** A card was opened or folded. */
    fun visible(card: String, isOpen: Boolean) {
        if (isOpen) { open.add(card); if (cardNeedsLoad(card)) opened(card) } else { open.remove(card); if (card == PrinterCards.CAMERA) stopCamera() }
    }

    private fun cardNeedsLoad(card: String) = when (card) {
        PrinterCards.TEMPERATURES -> !chartSeeded
        PrinterCards.HISTORY -> !historyLoaded || !trackingLoaded
        PrinterCards.MAINTENANCE, PrinterCards.QUEUE -> !trackingLoaded
        PrinterCards.CONSOLE -> !consoleLoaded
        PrinterCards.MACROS -> !macrosLoaded
        PrinterCards.CAMERA -> cameraJob?.isActive != true
        PrinterCards.CALIBRATION -> !calibrationLoaded
        PrinterCards.RECORDINGS -> !recordingsLoaded
        PrinterCards.WATCH -> !watchLoaded
        PrinterCards.STATUS -> !checksLoaded
        else -> false
    }

    private fun opened(card: String) {
        when (card) {
            PrinterCards.CALIBRATION -> loadCalibration(force = false)
            PrinterCards.RECORDINGS -> loadRecordings()
            PrinterCards.WATCH -> loadWatch()
            PrinterCards.STATUS -> loadChecks()
            PrinterCards.TEMPERATURES -> seedChart()
            PrinterCards.HISTORY -> { if (!historyLoaded) loadHistory(start = 0); if (!trackingLoaded) loadTracking() }
            PrinterCards.MAINTENANCE, PrinterCards.QUEUE -> loadTracking()
            PrinterCards.CONSOLE -> loadConsole()
            PrinterCards.MACROS -> loadMacros()
            PrinterCards.CAMERA -> startCamera()
        }
    }

    // --- The live answers ------------------------------------------------------------------------------------------------

    private fun onLive(s: PrinterScreenState.Live) {
        val a = s.data
        val fresh = a.epoch != lastEpoch || a.rev != lastRev
        lastRev = a.rev
        if (a.epoch != lastEpoch) { lastEpoch = a.epoch; consoleSeq = 0 }
        if (fresh) {
            chart.append(a.state)
            _ui.update { it.copy(chart = chart.lines()) }
        }
        if (PrinterCards.CONSOLE in open && consoleLoaded && a.consoleSeq > consoleSeq) fetchNewConsole()
        // Jarvis's notes are about an idle printer: ask again when a print ends (and drop them when one starts).
        val busy = a.state.print.state == "printing" || a.state.print.state == "paused"
        if (wasBusy != null && wasBusy != busy) { if (busy) _ui.update { it.copy(checks = ChecksUi()) } else if (PrinterCards.STATUS in open) loadChecks() }
        wasBusy = busy
        // A bed check ends when the printer stops being busy after it was; then the result is read and kept.
        if (_ui.value.calibration.checking) {
            if (a.state.print.busy) levelSawBusy = true else if (levelSawBusy) finishLevelCheck()
        }
    }

    // --- Calibration and checks (spec 16.1, 16.2) ---------------------------------------------------------------------------

    /**
     * Reads the Calibration card's data. Jarvis reads the stepper drivers over their wire, so it allows one real read every 10 seconds and refuses
     * while a print runs unless [force] (the "Read anyway" button, which is the page's own rule). Nothing here sends anything to the printer.
     */
    fun loadCalibration(force: Boolean) = readCalibration(force, record = false)

    /** [record]: this read is the result of a bed check the phone started, so its spread is kept in the history (a kept earlier reading is not a result and is not recorded). */
    private fun readCalibration(force: Boolean, record: Boolean) {
        val routes = session.routes() ?: return
        if (_ui.value.calibration.loading) return
        _ui.update { it.copy(calibration = it.calibration.copy(loading = true, error = null, refused = false)) }
        scope.launch {
            when (val r = routes.calibration(force)) {
                is FeedResult.Ok -> {
                    calibrationLoaded = true
                    _ui.update { it.copy(calibration = it.calibration.copy(answer = r.value, loading = false, error = null, refused = false)) }
                    val spread = if (record && r.value.cachedAt == null) r.value.calibration.screws?.screws?.let { BedLeveling.spreadOf(it) } else null
                    if (spread != null) prefs.addLevelCheck(LevelCheck(nowMs(), spread))
                }
                else -> _ui.update {
                    it.copy(calibration = it.calibration.copy(loading = false, error = PrinterWords.forFailure(r), refused = r is FeedResult.Err && r.code == "REFUSED"))
                }
            }
        }
    }

    /** The bed check was accepted by Jarvis: wait for the printer to be busy and then not (or [LEVEL_WAIT_MS] if it never looked busy), then read the result. */
    private fun startLevelCheck() {
        levelSawBusy = false
        _ui.update { it.copy(calibration = it.calibration.copy(checking = true)) }
        levelJob?.cancel()
        levelJob = scope.launch { delay(LEVEL_WAIT_MS); if (_ui.value.calibration.checking && !levelSawBusy) finishLevelCheck() }
    }

    private fun finishLevelCheck() {
        levelJob?.cancel(); levelJob = null
        levelSawBusy = false
        _ui.update { it.copy(calibration = it.calibration.copy(checking = false)) }
        readCalibration(force = false, record = true)
    }

    // --- Maintenance, prices and how prints ended (spec 16.3) -------------------------------------------------------------

    fun loadTracking() {
        val routes = session.routes() ?: return
        if (_ui.value.tracking.loading) return
        _ui.update { it.copy(tracking = it.tracking.copy(loading = true, error = null)) }
        scope.launch {
            when (val r = routes.tracking()) {
                is FeedResult.Ok -> { trackingLoaded = true; _ui.update { it.copy(tracking = it.tracking.copy(answer = r.value, loading = false, error = null)) } }
                else -> _ui.update { it.copy(tracking = it.tracking.copy(loading = false, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    /** The owner pressed Done on an upkeep job: Jarvis stamps it with its own print total and clock. */
    fun markMaintenanceDone(taskId: String) = changeTracking(com.edith.app.printer.feed.TrackingRequest(markDone = taskId))

    /** Saves the prices (all of them: Jarvis replaces the set). A value Jarvis would drop is refused with its reason, shown in the editor. */
    fun saveCosts(costs: com.edith.app.printer.feed.PrinterCosts) = changeTracking(com.edith.app.printer.feed.TrackingRequest(costs = costs))

    /** Saves the print hours between two or more jobs ([hours] by job id). */
    fun saveIntervals(hours: Map<String, Double>) = changeTracking(com.edith.app.printer.feed.TrackingRequest(intervals = hours))

    fun clearTrackingError() = _ui.update { it.copy(tracking = it.tracking.copy(error = null)) }

    private fun changeTracking(request: com.edith.app.printer.feed.TrackingRequest) {
        val routes = session.routes() ?: return
        if (_ui.value.tracking.saving) return
        _ui.update { it.copy(tracking = it.tracking.copy(saving = true, error = null)) }
        scope.launch {
            when (val r = routes.setTracking(request)) {
                is FeedResult.Ok -> { trackingLoaded = true; _ui.update { it.copy(tracking = TrackingUi(answer = r.value, saved = it.tracking.saved + 1)) } }
                else -> _ui.update { it.copy(tracking = it.tracking.copy(saving = false, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    /** Jarvis's notes for the Print and Restart buttons and the Status card; a failure leaves the page without notes, never blocking anything. */
    fun loadChecks() {
        val routes = session.routes() ?: return
        scope.launch {
            when (val r = routes.checks(false)) {
                is FeedResult.Ok -> { checksLoaded = true; _ui.update { it.copy(checks = ChecksUi(r.value.checks, r.value.restartNote?.takeIf { n -> n.isNotBlank() })) } }
                else -> Unit
            }
        }
    }

    // --- Temperatures ----------------------------------------------------------------------------------------------------

    private fun seedChart() {
        val routes = session.routes() ?: return
        scope.launch {
            when (val r = routes.temperatures()) {
                is FeedResult.Ok -> { chart.seed(r.value); chartSeeded = true; _ui.update { it.copy(chart = chart.lines()) } }
                else -> Unit   // the chart then builds up from the live answers; nothing to say
            }
        }
    }

    /** Taps on the legend: hide or show one line. */
    fun toggleSeries(id: String) = _ui.update { it.copy(chartHidden = if (id in it.chartHidden) it.chartHidden - id else it.chartHidden + id) }

    // --- Recordings (spec 6.11) ------------------------------------------------------------------------------------------

    /**
     * Where a downloaded video goes: the phone's own Save (the system picker on Android, the Files picker on the iPhone). It gets the file name and the
     * bytes and answers whether it took them. Set by the screen; without it a download is refused in words rather than fetched for nothing.
     */
    var onRecordingReady: ((name: String, bytes: ByteArray) -> Boolean)? = null

    /** Lists the recordings, then reads each one's picture and length, one after another (each is a read over SSH on the PC). */
    /**
     * Reads the print watch's review history (spec 16.10) and then the pictures of the newest few, one at a time. Nothing here sends anything to the printer.
     * A Jarvis that does not keep a history answers `404 NOT_FOUND`: that is shown as a plain note, not as an error.
     */
    fun loadWatch() {
        val routes = session.routes() ?: return
        if (_ui.value.watch.loading) return
        _ui.update { it.copy(watch = it.watch.copy(loading = true, error = null, notServed = false)) }
        watchJob?.cancel()
        watchJob = scope.launch {
            when (val r = routes.watchReviews()) {
                is FeedResult.Ok -> {
                    watchLoaded = true
                    _ui.update { it.copy(watch = it.watch.copy(reviews = r.value.reviews, loading = false, error = null)) }
                    for (review in r.value.reviews.asReversed().filter { it.picture != null }.take(WATCH_PICTURES_AT_FIRST)) {
                        if (!isActive) break
                        readWatchPicture(routes, review.picture!!)
                    }
                }
                is FeedResult.Err -> {
                    if (r.code == "NOT_FOUND") { watchLoaded = true; _ui.update { it.copy(watch = it.watch.copy(loading = false, notServed = true)) } }
                    else _ui.update { it.copy(watch = it.watch.copy(loading = false, error = PrinterWords.forFailure(r))) }
                }
                else -> _ui.update { it.copy(watch = it.watch.copy(loading = false, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    /** The owner tapped a review whose picture has not been read yet. */
    fun loadWatchPicture(id: String) {
        val routes = session.routes() ?: return
        if (id in _ui.value.watch.pictures) return
        scope.launch { readWatchPicture(routes, id) }
    }

    private suspend fun readWatchPicture(routes: PrinterRoutes, id: String) {
        if (id in _ui.value.watch.pictures) return
        val bytes = (routes.picture(id) as? FeedResult.Ok)?.value?.takeIf { it.isNotEmpty() } ?: return   // no picture is not an error worth showing: the row still has its words
        _ui.update { it.copy(watch = it.watch.copy(pictures = it.watch.pictures + (id to bytes))) }
    }

    fun loadRecordings() {
        val routes = session.routes() ?: return
        if (_ui.value.recordings.loading) return
        _ui.update { it.copy(recordings = it.recordings.copy(loading = true, error = null)) }
        recordingsJob?.cancel()
        recordingsJob = scope.launch {
            when (val r = routes.recordings()) {
                is FeedResult.Ok -> {
                    recordingsLoaded = true
                    _ui.update { it.copy(recordings = it.recordings.copy(list = r.value, loading = false, error = null)) }
                    for (rec in r.value.recordings.filter { it.frames == null }.take(INFO_AT_ONCE)) {
                        if (!isActive) break
                        when (val i = routes.recordingInfo(rec.path)) {
                            is FeedResult.Ok -> _ui.update { it.copy(recordings = it.recordings.copy(info = it.recordings.info + (rec.path to i.value))) }
                            else -> Unit   // no picture is not an error worth showing: the row still has its title and size
                        }
                    }
                }
                else -> _ui.update { it.copy(recordings = it.recordings.copy(loading = false, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    /**
     * The owner confirmed the download of the recording at [path] (the card showed its size first). One at a time. The bytes go to [onRecordingReady]
     * under the recording's own name with `.mp4`; nothing is kept here.
     */
    fun saveRecording(path: String) {
        val routes = session.routes() ?: return
        if (_ui.value.recordings.downloading != null) return
        val rec = _ui.value.recordings.list?.recordings?.firstOrNull { it.path == path } ?: return
        if (rec.frames != null) return
        val sink = onRecordingReady
        if (sink == null) { _ui.update { it.copy(recordings = it.recordings.copy(message = "This phone can't save videos from here.")) }; return }
        _ui.update { it.copy(recordings = it.recordings.copy(downloading = path, message = null, saved = null)) }
        downloadJob = scope.launch {
            when (val r = routes.recordingVideo(path)) {
                is FeedResult.Ok -> {
                    val name = com.edith.app.printer.feed.RecordingWords.fileName(rec)
                    val taken = sink(name, r.value)
                    _ui.update { it.copy(recordings = it.recordings.copy(downloading = null, saved = if (taken) name else null, message = if (taken) null else "The video came, but the phone couldn't save it.")) }
                }
                else -> _ui.update { it.copy(recordings = it.recordings.copy(downloading = null, message = PrinterWords.forFailure(r))) }
            }
        }
    }

    fun clearRecordingMessage() = _ui.update { it.copy(recordings = it.recordings.copy(message = null, saved = null)) }

    // --- History ---------------------------------------------------------------------------------------------------------

    private fun loadHistory(start: Int) {
        val routes = session.routes() ?: return
        if (_ui.value.history.loading) return
        _ui.update { it.copy(history = it.history.copy(loading = true, error = null)) }
        scope.launch {
            when (val r = routes.history(start)) {
                is FeedResult.Ok -> {
                    historyLoaded = true
                    _ui.update { u ->
                        val jobs = if (start == 0) r.value.jobs else u.history.jobs + r.value.jobs
                        u.copy(history = u.history.copy(jobs = jobs, totals = r.value.totals, loading = false, error = null, more = r.value.jobs.size >= PAGE))
                    }
                    findHistoryPictures(routes)
                }
                else -> _ui.update { it.copy(history = it.history.copy(loading = false, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    /** "More": the next 50 jobs. */
    fun moreHistory() = loadHistory(_ui.value.history.jobs.size)

    /** Reads Jarvis's recent events (read only, from the start: this is not the alerts' own place) and matches each ended print to the picture kept at its end. A failure only means no pictures. */
    private suspend fun findHistoryPictures(routes: com.edith.app.printer.feed.PrinterRoutes) {
        val events = (routes.events(null, 0) as? FeedResult.Ok)?.value?.events ?: return
        _ui.update { u -> u.copy(history = u.history.copy(pictures = com.edith.app.printer.feed.HistoryPictures.match(u.history.jobs, events))) }
    }

    /** Show the picture kept for a job: fetched when asked, never kept after it is closed. */
    fun showHistoryPicture(jobId: String) {
        val routes = session.routes() ?: return
        val h = _ui.value.history
        val id = h.pictures[jobId] ?: return
        val job = h.jobs.firstOrNull { it.id == jobId } ?: return
        _ui.update { it.copy(history = it.history.copy(shown = HistoryPictureUi(jobId, job.title.ifBlank { job.filename }))) }
        scope.launch {
            val r = routes.picture(id)
            _ui.update { u ->
                if (u.history.shown?.jobId != jobId) u
                else u.copy(history = u.history.copy(shown = when (r) {
                    is FeedResult.Ok -> HistoryPictureUi(jobId, u.history.shown.title, bytes = r.value, loading = false)
                    is FeedResult.Err -> HistoryPictureUi(jobId, u.history.shown.title, loading = false, error = if (r.status == 404) "Jarvis no longer keeps this picture." else PrinterWords.forFailure(r))
                    is FeedResult.Unreachable -> HistoryPictureUi(jobId, u.history.shown.title, loading = false, error = PrinterWords.forFailure(r))
                    else -> HistoryPictureUi(jobId, u.history.shown.title, loading = false, error = PrinterWords.forFailure(r))
                }))
            }
        }
    }

    fun closeHistoryPicture() = _ui.update { it.copy(history = it.history.copy(shown = null)) }

    // --- Macros ---------------------------------------------------------------------------------------------------------

    private fun loadMacros() {
        val routes = session.routes() ?: return
        _ui.update { it.copy(macros = it.macros.copy(loading = true, error = null)) }
        scope.launch {
            when (val r = routes.macros()) {
                is FeedResult.Ok -> { macrosLoaded = true; _ui.update { it.copy(macros = it.macros.copy(answer = r.value, loading = false, error = null)) } }
                else -> _ui.update { it.copy(macros = it.macros.copy(loading = false, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    fun setMacroQuery(q: String) = _ui.update { it.copy(macros = it.macros.copy(query = q)) }

    /** Hide or show macros on the phone and the PC (Jarvis saves the list; it needs Controls on, and refuses a name that is not a macro name). */
    fun setHiddenMacros(hidden: List<String>) {
        val routes = session.routes() ?: return
        scope.launch {
            when (val r = routes.settings(null, hidden)) {
                is FeedResult.Ok -> loadMacros()
                else -> _ui.update { it.copy(macros = it.macros.copy(error = PrinterWords.forFailure(r))) }
            }
        }
    }

    /** A console line the owner sent is kept for the up arrow. */
    fun rememberConsoleLine(line: String) { scope.launch { prefs.pushConsoleHistory(line) } }

    // --- Presets -------------------------------------------------------------------------------------------------------

    /** Saves the temperature presets in Jarvis (it needs Controls on and checks them again); the page then shows what Jarvis kept. */
    fun savePresets(presets: List<com.edith.app.printer.feed.Preset>) {
        val routes = session.routes() ?: return
        if (_ui.value.presets.saving) return
        _ui.update { it.copy(presets = it.presets.copy(saving = true, error = null)) }
        scope.launch {
            when (val r = routes.settings(presets, null)) {
                is FeedResult.Ok -> {
                    session.updatePresets(r.value.presets)
                    _ui.update { it.copy(presets = PresetsUi(saving = false, error = null, saved = it.presets.saved + 1)) }
                }
                else -> _ui.update { it.copy(presets = it.presets.copy(saving = false, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    fun clearPresetsError() = _ui.update { it.copy(presets = it.presets.copy(error = null)) }

    // --- Console ---------------------------------------------------------------------------------------------------------

    private fun loadConsole() {
        val routes = session.routes() ?: return
        scope.launch {
            when (val r = routes.console(null, 200)) {
                is FeedResult.Ok -> { consoleLoaded = true; consoleSeq = r.value.seq; _ui.update { it.copy(console = it.console.copy(lines = r.value.lines, error = null)) } }
                else -> _ui.update { it.copy(console = it.console.copy(error = PrinterWords.forFailure(r))) }
            }
        }
    }

    /** Only the lines after the last one we have (Jarvis spec 15.6.1): no polling, no re-reading 200 lines. */
    private fun fetchNewConsole() {
        val routes = session.routes() ?: return
        if (consoleJob?.isActive == true) return
        val after = _ui.value.console.lines.lastOrNull()?.seq
        consoleJob = scope.launch {
            val r = routes.console(after, 200)
            if (r is FeedResult.Ok) {
                consoleSeq = r.value.seq
                _ui.update { it.copy(console = it.console.copy(lines = ConsoleView.append(it.console.lines, r.value.lines))) }
            }
        }
    }

    fun setHideValues(on: Boolean) { scope.launch { prefs.setConsoleHideValues(on) } }

    /** Clear empties the view only; the printer keeps its lines. */
    fun clearConsole() = _ui.update { it.copy(console = it.console.copy(lines = emptyList())) }

    // --- Files -----------------------------------------------------------------------------------------------------------

    /** The only thing that asks Jarvis for the list. [fresh] re-lists; the page does not offer it while printing. */
    fun loadFiles(fresh: Boolean) {
        val routes = session.routes() ?: return
        if (_ui.value.files.loading) return
        _ui.update { it.copy(files = it.files.copy(loading = true, error = null)) }
        scope.launch {
            when (val r = routes.files(fresh)) {
                is FeedResult.Ok -> _ui.update { it.copy(files = it.files.copy(files = r.value.files, cachedAt = r.value.cachedAt, loading = false)) }
                else -> _ui.update { it.copy(files = it.files.copy(loading = false, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    fun setFileQuery(q: String) = _ui.update { it.copy(files = it.files.copy(query = q)) }
    fun setPrintedOnly(on: Boolean) = _ui.update { it.copy(files = it.files.copy(printedOnly = on)) }

    fun openFile(path: String) {
        val routes = session.routes() ?: return
        _ui.update { it.copy(files = it.files.copy(detailOf = path, detail = null, detailLoading = true, detailError = null)) }
        scope.launch {
            when (val r = routes.fileDetail(path)) {
                is FeedResult.Ok -> _ui.update { u -> if (u.files.detailOf == path) u.copy(files = u.files.copy(detail = r.value, detailLoading = false)) else u }
                else -> _ui.update { u -> if (u.files.detailOf == path) u.copy(files = u.files.copy(detailLoading = false, detailError = PrinterWords.forFailure(r))) else u } }
        }
    }

    fun closeFile() = _ui.update { it.copy(files = it.files.copy(detailOf = null, detail = null, detailLoading = false, detailError = null)) }

    /**
     * A command of the Files sheet was sent (Print, Add to queue or Delete): the sheet has done its job and closes, and a deleted file leaves
     * the list at once (the list itself is not asked for again: it keeps the printer busy for seconds). Called only when Jarvis accepted it,
     * so a refusal or a "No" on the confirmation leaves the sheet as it is.
     */
    fun commandSent(command: com.edith.app.printer.feed.PrinterCommand) {
        if (command is com.edith.app.printer.feed.PrinterCommand.Macro && command.name == BedLeveling.MACRO) { startLevelCheck(); return }
        val path = when (command) {
            is com.edith.app.printer.feed.PrinterCommand.DeleteFile -> command.path
            is com.edith.app.printer.feed.PrinterCommand.Start -> command.path
            is com.edith.app.printer.feed.PrinterCommand.QueueAdd -> command.path
            else -> return
        }
        _ui.update { u ->
            val f = u.files
            val list = if (command is com.edith.app.printer.feed.PrinterCommand.DeleteFile) f.files?.filterNot { it.path == path } else f.files
            u.copy(files = f.copy(files = list, detailOf = null, detail = null, detailLoading = false, detailError = null))
        }
    }

    // --- Upload (stage 3) ---------------------------------------------------------------------------------------------------

    private class Chosen(val name: String, val size: Long, val open: () -> kotlinx.io.Source?)

    /**
     * The owner picked a file in the system picker. It is checked here with Jarvis's own rules (so a wrong file is told at once) and then
     * **waits**: nothing is sent until the owner presses Send ([sendUpload]). Two steps, not one, because the picker is another screen: it
     * takes the Printer page off the screen, and leaving the page switches Controls off on purpose (an emulator check showed a one-step
     * upload was always refused for that reason). Controls must be on when Send is pressed. [open] opens the file's stream later, once.
     */
    fun chooseUpload(name: String, size: Long, open: () -> kotlinx.io.Source?) {
        if (uploadJob?.isActive == true) return
        com.edith.app.printer.feed.PrinterUpload.problem(name, size)?.let { why -> chosen = null; setUpload(UploadUi(name = name, error = why)); return }
        chosen = Chosen(name, size, open)
        setUpload(UploadUi(name = name, total = size, ready = true))
    }

    /**
     * Sends the chosen file to the printer through Jarvis, streaming it (never held in memory) and showing the progress. One upload at a
     * time. Jarvis still decides: it needs Controls on, and its refusal is shown in its words (the file stays chosen, so the owner can turn
     * Controls on and press Send again).
     */
    fun sendUpload() {
        if (uploadJob?.isActive == true) return
        val file = chosen ?: return
        val routes = session.routes() ?: return
        setUpload(UploadUi(name = file.name, active = true, total = file.size))
        uploadJob = scope.launch {
            val stream = kotlinx.coroutines.withContext(io) { runCatching(file.open).getOrNull() }
            if (stream == null) { chosen = null; setUpload(UploadUi(name = file.name, error = com.edith.app.printer.feed.PrinterUpload.UNREADABLE_WORDS)); return@launch }
            val r = routes.upload(file.name, stream, file.size) { sent -> _ui.update { u -> u.copy(files = u.files.copy(upload = u.files.upload.copy(sent = sent))) } }
            when (r) {
                is FeedResult.Ok -> {
                    chosen = null
                    setUpload(UploadUi(name = file.name, sent = file.size, total = file.size, done = r.value.ifBlank { file.name }))
                    // A new file has not been printed before: the default "Printed before" filter would hide it from the list the owner is told to refresh.
                    _ui.update { it.copy(files = it.files.copy(printedOnly = false)) }
                }
                is FeedResult.Err -> if (r.code == "CONTROLS_OFF") setUpload(UploadUi(name = file.name, total = file.size, ready = true, error = PrinterWords.forFailure(r)))
                    else { chosen = null; setUpload(UploadUi(name = file.name, error = PrinterWords.forFailure(r))) }
                else -> { chosen = null; setUpload(UploadUi(name = file.name, error = PrinterWords.forFailure(r))) }
            }
        }
    }

    /** Stops the upload in progress, or drops the chosen file; nothing is left on screen about it. (Jarvis throws away a half-received file.) */
    fun cancelUpload() {
        uploadJob?.cancel(); uploadJob = null
        chosen = null
        setUpload(UploadUi())
    }

    /** The owner read the result of the last upload. */
    fun clearUpload() { if (uploadJob?.isActive != true) { chosen = null; setUpload(UploadUi()) } }

    private fun setUpload(u: UploadUi) = _ui.update { it.copy(files = it.files.copy(upload = u)) }

    // --- Camera ----------------------------------------------------------------------------------------------------------

    /** The camera the owner picked on this visit (the page leaving forgets it): it wins over the saved one, and the printer's screen can only be picked this way, never saved. */
    private var picked: String? = null

    fun chooseCamera(id: String) {
        picked = id
        if (id != PrinterCameras.SCREEN) scope.launch { prefs.setCamera(id) }
        camera = CameraUi(cameraId = id)
        _ui.update { it.copy(camera = camera) }
        if (PrinterCards.CAMERA in open) { stopCamera(); startCamera() }
    }

    private fun stopCamera() { cameraJob?.cancel(); cameraJob = null }

    /**
     * About one picture a second while the Camera card is open and the page is on screen; two failures in a row say "Camera offline"
     * (and the loop goes on trying). Nothing is asked while the printer is not ready.
     */
    private fun startCamera() {
        cameraJob?.cancel()
        cameraJob = scope.launch {
            var failures = 0
            var streamSkip = 0   // loops left that use one-a-second pictures only, after the stream was refused
            while (isActive) {
                val live = session.state.value as? PrinterScreenState.Live
                val routes = session.routes()
                val cameras = live?.data?.state?.cameras.orEmpty()
                val chosen = PrinterCameras.choose(cameras, picked, prefs.cameraNow())?.id
                if (live != null && routes != null && chosen != null && live.data.state.connection == Connections.READY) {
                    // The live stream first (spec 6.9): every picture as it arrives. When Jarvis will not give one (two views are already open, an older Jarvis, a camera that
                    // does not answer) the loop uses the one-a-second pictures below for a while and then tries the stream again.
                    if (streamSkip > 0) streamSkip--
                    else {
                        // A stream that sends no picture in time is cut off, so the pictures below take over (on the iPhone a stream call can wait without handing one on).
                        val t = com.edith.app.printer.feed.PrinterLive.streamOnce(routes, chosen) { frame ->
                            failures = 0
                            camera = CameraUi(chosen, frame, camera.number + 1, offline = false)
                            _ui.update { it.copy(camera = camera) }
                        }
                        if (t.gotFrame) { delay(STREAM_REOPEN_MS); continue }   // it ran and ended (Jarvis closes it after ten minutes): open it again
                        if (t.result is FeedResult.Unauthorized) { delay(FRAME_MS); continue }
                        streamSkip = STREAM_RETRY_LOOPS
                    }
                    when (val r = routes.snapshot(chosen)) {
                        is FeedResult.Ok -> { failures = 0; camera = CameraUi(chosen, r.value, camera.number + 1, offline = false); _ui.update { it.copy(camera = camera) } }
                        else -> { failures++; if (failures >= 2) { camera = CameraUi(chosen, camera.frame, camera.number, offline = true, why = com.edith.app.printer.feed.PrinterLive.whyNot(r)); _ui.update { it.copy(camera = camera) } } }
                    }
                }
                delay(FRAME_MS)
            }
        }
    }

    private suspend fun PrinterPrefs.cameraNow(): String? = this.camera.firstOrNull()

    companion object {
        const val PAGE = 50
        /** How many recordings' pictures are read when the card opens (each is a read over SSH on the PC). */
        const val INFO_AT_ONCE = 8
        /** How many of the newest print-watch pictures are read when the card opens; the rest on a tap. */
        const val WATCH_PICTURES_AT_FIRST = 4
        /**
         * The wait between camera pictures (the next one is asked for after the last arrived, so the real rate is a little lower). 700 ms is about
         * 1.4 pictures a second, up from 1 a second. Two limits sit above this: Jarvis keeps a picture for 500 ms (asking more often only gets the
         * same one), and it allows 120 requests a minute per phone for everything except the long polls (spec part 5), so this leaves room for
         * commands and the other cards. Real live video is the camera stream of stage 4 (E14), which this does not replace.
         */
        const val FRAME_MS = 700L
        /** After the live stream is refused, about 30 seconds of one-a-second pictures before it is tried again. */
        const val STREAM_RETRY_LOOPS = 40
        /** A bed check that never looked busy (over before the page saw it) is read after this long anyway. */
        const val LEVEL_WAIT_MS = 30_000L
        /** A stream that ended well is reopened after this long. */
        const val STREAM_REOPEN_MS = 300L
    }
}
