package com.edith.app.today

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/** The Today tab's cards and the owner's order for them (K8.2). */
object TodayOrder {
    const val CALENDAR = "calendar"
    const val TODOS = "todos"
    const val MAIL = "mail"
    const val CAMERAS = "cameras"
    const val HOME = "home"

    val DEFAULT = listOf(CALENDAR, TODOS, MAIL, CAMERAS, HOME)

    /** A saved order made whole: unknown or repeated ids dropped, and any card the order does not name (a newer one) added at the end in its default place. */
    fun normalise(saved: List<String>): List<String> {
        val known = saved.filter { it in DEFAULT }.distinct()
        return known + DEFAULT.filter { it !in known }
    }

    /**
     * [order] with [id] moved one place up ([delta] -1) or down (+1) among the cards that are showing ([visible], in order): it swaps with its visible neighbour, so a hidden
     * card (one with nothing to say) never makes a tap look like it did nothing. Unchanged at either end.
     */
    fun move(order: List<String>, visible: List<String>, id: String, delta: Int): List<String> {
        val at = visible.indexOf(id)
        val other = visible.getOrNull(at + delta)
        if (at < 0 || other == null) return order
        val list = order.toMutableList()
        val i = list.indexOf(id)
        val j = list.indexOf(other)
        if (i < 0 || j < 0) return order
        list[i] = other; list[j] = id
        return list
    }

    fun encode(order: List<String>): String = order.joinToString(",")
    fun decode(text: String?): List<String> = normalise(text.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() })
}

/** Where the owner's card order is kept. */
interface TodayPrefs {
    val order: Flow<List<String>>
    suspend fun setOrder(order: List<String>)
}

/** Kept in the settings DataStore. */
class DataStoreTodayPrefs(private val store: DataStore<Preferences>) : TodayPrefs {
    override val order: Flow<List<String>> = store.data.map { TodayOrder.decode(it[ORDER]) }
    override suspend fun setOrder(order: List<String>) { store.edit { it[ORDER] = TodayOrder.encode(TodayOrder.normalise(order)) } }

    private companion object {
        val ORDER = stringPreferencesKey("today_card_order")
    }
}

/** For tests. */
class MemoryTodayPrefs(initial: List<String> = TodayOrder.DEFAULT) : TodayPrefs {
    private val state = MutableStateFlow(TodayOrder.normalise(initial))
    override val order: Flow<List<String>> = state.asStateFlow()
    override suspend fun setOrder(order: List<String>) { state.value = TodayOrder.normalise(order) }
}
