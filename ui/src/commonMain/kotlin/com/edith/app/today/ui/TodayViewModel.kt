package com.edith.app.today.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.edith.app.core.error.Outcome
import com.edith.app.home.Home
import com.edith.app.home.HomeDevice
import com.edith.app.home.LiveFeed
import com.edith.app.home.ui.LiveUi
import com.edith.app.today.TodayOrder
import com.edith.app.today.TodayPrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Today tab's own state (K8.2): the owner's card order, and a live view for each camera on the Cameras card. The views are the Home tab's live feeds, one per camera at
 * once; they are opened one after another (a service is asked about one camera at a time) and all stopped when the tab is left, so no camera is left streaming.
 * Everything else the cards show comes from the other tabs' view models.
 */
class TodayViewModel(private val prefs: TodayPrefs, private val home: Home) : ViewModel() {
    val order: StateFlow<List<String>> = prefs.order.stateIn(viewModelScope, SharingStarted.Eagerly, TodayOrder.DEFAULT)

    fun setOrder(order: List<String>) {
        viewModelScope.launch { prefs.setOrder(order) }
    }

    private val _lives = MutableStateFlow<Map<String, LiveUi>>(emptyMap())

    /** Each camera's live view by [HomeDevice.key]: absent until it is asked for, then the feed, or why there is none. */
    val lives: StateFlow<Map<String, LiveUi>> = _lives.asStateFlow()

    private val jobs = HashMap<String, Job>()
    private val feeds = HashMap<String, LiveFeed>()
    private var all: Job? = null

    /** Opens a live view of each of [devices], one after another, leaving alone any that is already open or opening. */
    fun startAll(devices: List<HomeDevice>) {
        all?.cancel()
        all = viewModelScope.launch {
            for (d in devices) {
                if (jobs[d.key]?.isActive != true && _lives.value[d.key]?.feed == null) start(d)
                delay(STAGGER_MS)
            }
        }
    }

    /** Opens (or reopens) one camera's live view. */
    fun start(device: HomeDevice) {
        stop(device.key)
        _lives.update { it + (device.key to LiveUi(device.name)) }
        jobs[device.key] = viewModelScope.launch {
            when (val r = home.startLive(device)) {
                is Outcome.Failure -> _lives.update { it + (device.key to LiveUi(device.name, error = "No live view: ${Home.why(r.error)}.")) }
                is Outcome.Success -> {
                    val feed = r.value
                    if (_lives.value[device.key] == null) { feed.stop(); return@launch }   // closed meanwhile
                    feeds[device.key] = feed
                    _lives.update { it + (device.key to LiveUi(device.name, feed = feed)) }
                    val why = feed.ended.filterNotNull().first()
                    if (feeds[device.key] === feed) {   // it ended by itself, not because the owner left the tab
                        feeds.remove(device.key)
                        _lives.update { it + (device.key to LiveUi(device.name, endedBecause = why)) }
                    }
                }
            }
        }
    }

    /** Stops one camera's view and its stream. */
    fun stop(key: String) {
        jobs.remove(key)?.cancel()
        feeds.remove(key)?.stop()
        _lives.update { it - key }
    }

    /** Stops every view (the tab is left or the app goes away): a camera left streaming drains its battery. */
    fun stopAll() {
        all?.cancel(); all = null
        (jobs.keys + feeds.keys + _lives.value.keys).toList().forEach(::stop)
    }

    override fun onCleared() {
        feeds.values.forEach { it.stop() }
        feeds.clear()
    }

    private companion object {
        const val STAGGER_MS = 1_500L
    }
}
