package com.edith.app.today.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.edith.app.core.error.Outcome
import com.edith.app.home.Home
import com.edith.app.home.HomeDevice
import com.edith.app.today.TodayOrder
import com.edith.app.today.TodayPrefs
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The Today tab's own state (K8.2): the owner's card order, and the pictures its Cameras card asks for. Everything else the cards show comes from the other tabs' view models. */
class TodayViewModel(private val prefs: TodayPrefs, private val home: Home) : ViewModel() {
    val order: StateFlow<List<String>> = prefs.order.stateIn(viewModelScope, SharingStarted.Eagerly, TodayOrder.DEFAULT)

    fun setOrder(order: List<String>) {
        viewModelScope.launch { prefs.setOrder(order) }
    }

    suspend fun snapshot(device: HomeDevice): Outcome<ByteArray> = home.snapshot(device)
}
