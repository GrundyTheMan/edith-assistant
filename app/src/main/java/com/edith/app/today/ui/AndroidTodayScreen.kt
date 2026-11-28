package com.edith.app.today.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.edith.app.accounts.ui.CalendarViewModel
import com.edith.app.accounts.ui.CalendarViewModelFactory
import com.edith.app.accounts.ui.MailViewModel
import com.edith.app.accounts.ui.MailViewModelFactory
import com.edith.app.accounts.ui.TodoViewModel
import com.edith.app.accounts.ui.TodoViewModelFactory
import com.edith.app.core.time.SystemClock
import com.edith.app.home.StreamLiveFeed
import com.edith.app.home.TrackLiveFeed
import com.edith.app.home.ui.HomeViewModel
import com.edith.app.home.ui.HomeViewModelFactory
import com.edith.app.home.ui.LivePlayer
import com.edith.app.home.ui.RtcPlayer

/**
 * Android's Today tab (K8.1): the shared cards over the Calendar, To-do, Mail and Home view models, so nothing new is loaded for it. Camera events while the app was
 * closed arrive as notifications on Android, so that part of the Home card stays empty here. The Cameras card opens a live view of each camera while the tab is on
 * screen and stops them all when it is left or the app goes to the background.
 */
@Composable
fun TodayScreen(
    onOpenCalendar: () -> Unit,
    onOpenMail: () -> Unit,
    onOpenHome: () -> Unit,
    calendarVm: CalendarViewModel = viewModel(factory = CalendarViewModelFactory),
    todoVm: TodoViewModel = viewModel(factory = TodoViewModelFactory),
    mailVm: MailViewModel = viewModel(factory = MailViewModelFactory),
    homeVm: HomeViewModel = viewModel(factory = HomeViewModelFactory),
    todayVm: TodayViewModel = viewModel(factory = TodayViewModelFactory),
) {
    val calendar by calendarVm.state.collectAsStateWithLifecycle()
    val todo by todoVm.state.collectAsStateWithLifecycle()
    val mail by mailVm.state.collectAsStateWithLifecycle()
    val home by homeVm.state.collectAsStateWithLifecycle()
    val order by todayVm.order.collectAsStateWithLifecycle()
    val lives by todayVm.lives.collectAsStateWithLifecycle()
    val cameras = TodayModel.cameras(home.view.devices)
    LifecycleStartEffect(cameras.map { it.key }) {
        todayVm.startAll(cameras)
        onStopOrDispose { todayVm.stopAll() }
    }
    TodayContent(
        now = SystemClock.now(), zone = SystemClock.zone(),
        calendar = calendar, todo = todo, mail = mail, devices = home.view.devices, catchUp = emptyList(),
        onOpenCalendar = onOpenCalendar, onOpenMail = onOpenMail, onOpenHome = onOpenHome,
        order = order, onOrder = todayVm::setOrder,
        lives = lives, onRetry = todayVm::start,
        fullScreen = { live, onClose -> com.edith.app.home.ui.LiveFullScreen(live, onExit = onClose, onClose = onClose) },
        liveView = { live, modifier ->
            when (val feed = live.feed) {
                is StreamLiveFeed -> LivePlayer(feed, modifier, muted = true)
                is TrackLiveFeed -> RtcPlayer(feed, modifier)
                else -> {}
            }
        },
    )
}

val TodayViewModelFactory = com.edith.app.di.viewModelFactory { c, _ -> TodayViewModel(c.todayPrefs, c.home) }
