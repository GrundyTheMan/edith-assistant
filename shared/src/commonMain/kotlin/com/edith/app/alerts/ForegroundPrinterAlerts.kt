package com.edith.app.alerts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Printer alerts while the app is open on the iPhone (plan A4): the same [PrinterAlertWatcher] Android's service runs, looking while any printer alert is on. Nothing
 * runs in the background (iOS suspends the app); while Edith is closed Jarvis's Apple push says it instead. New alerts wait in [banners] for the screen to show.
 */
class ForegroundPrinterAlerts(
    private val watcher: PrinterAlertWatcher,
    private val prefs: AlertPrefs,
    private val scope: CoroutineScope,
) {
    private val _banners = MutableStateFlow<List<PrinterAlert>>(emptyList())
    /** The newest alerts, oldest first, until dismissed (at most [MAX_BANNERS]). */
    val banners: StateFlow<List<PrinterAlert>> = _banners.asStateFlow()

    private var job: Job? = null

    /** Starts looking (and keeps looking while any printer alert is on). Safe to call again. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (true) {
                val on = prefs.printerKinds.first()
                if (on.isEmpty()) {
                    watcher.reset()   // switched off: switching on again learns afresh and announces nothing old
                    delay(IDLE_MS)
                    continue
                }
                val round = try {
                    watcher.check(on)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PrinterAlertWatcher.Round(emptyList(), PrinterAlertWatcher.MAX_BACKOFF_MS)   // a surprise from the network: carry on
                }
                if (round.alerts.isNotEmpty()) _banners.value = (_banners.value + round.alerts).distinctBy { it.seq }.takeLast(MAX_BANNERS)
                delay(round.nextInMs)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun dismiss(alert: PrinterAlert) {
        _banners.value = _banners.value - alert
    }

    fun dismissAll() {
        _banners.value = emptyList()
    }

    companion object {
        const val MAX_BANNERS = 5
        const val IDLE_MS = 30_000L
    }
}
