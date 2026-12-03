package com.edith.app.printer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/** The Printer page's cards, in the order the phone shows them (C39 part 8.3). The ids are what is remembered. */
object PrinterCards {
    const val STATUS = "status"
    const val CAMERA = "camera"
    const val TEMPERATURES = "temperatures"
    const val TOOLHEAD = "toolhead"
    const val FANS = "fans"
    const val LIMITS = "limits"
    const val SENSORS = "sensors"
    const val SLOTS = "slots"
    const val MACROS = "macros"
    const val FILES = "files"
    const val OBJECTS = "objects"
    const val QUEUE = "queue"
    const val RECORDINGS = "recordings"
    const val WATCH = "watch"
    const val HISTORY = "history"
    const val MAINTENANCE = "maintenance"
    const val CONSOLE = "console"
    const val MESH = "mesh"
    const val CALIBRATION = "calibration"
    const val SYSTEM = "system"

    val ALL = listOf(STATUS, CAMERA, TEMPERATURES, TOOLHEAD, FANS, LIMITS, SENSORS, SLOTS, MACROS, FILES, OBJECTS, QUEUE, RECORDINGS, WATCH, HISTORY, MAINTENANCE, CONSOLE, MESH, CALIBRATION, SYSTEM)

    /** A saved order made whole: unknown or repeated ids dropped, and any card it does not name (a newer one) added at its place in [ALL]'s order after the rest. */
    fun normalise(saved: List<String>): List<String> {
        val known = saved.filter { it in ALL }.distinct()
        return known + ALL.filter { it !in known }
    }

    /** Open the first time: the rest start folded. */
    val EXPANDED_AT_FIRST = setOf(STATUS, CAMERA, TEMPERATURES)
    val COLLAPSED_AT_FIRST: Set<String> = ALL.toSet() - EXPANDED_AT_FIRST
}

/** What the owner chose on the Printer page and wants kept (kept in the settings DataStore). */
interface PrinterPrefs {
    /** The cards that are folded. Until the owner changes one, every card except Status, Camera and Temperatures. */
    val collapsed: Flow<Set<String>>
    suspend fun setCollapsed(card: String, collapsed: Boolean)

    /** The camera the owner last chose on the Camera card (null: the first one). */
    val camera: Flow<String?>
    suspend fun setCamera(id: String)

    /** Hide the printer's "// value:" console lines (on until switched off). */
    val consoleHideValues: Flow<Boolean>
    suspend fun setConsoleHideValues(on: Boolean)

    /** The lines the owner typed into the console, newest first, at most 50. */
    val consoleHistory: Flow<List<String>>
    suspend fun pushConsoleHistory(line: String)

    /** The order of the Printer page's cards, as the owner arranged them (A3); the default order until they do. */
    val cardOrder: Flow<List<String>> get() = kotlinx.coroutines.flow.flowOf(PrinterCards.ALL)
    suspend fun setCardOrder(order: List<String>) {}

    /** The bed-leveling checks made from this phone, oldest first, at most 20 (plan B1; the history stays on the phone). */
    val levelChecks: Flow<List<com.edith.app.printer.feed.LevelCheck>> get() = kotlinx.coroutines.flow.flowOf(emptyList())
    suspend fun addLevelCheck(check: com.edith.app.printer.feed.LevelCheck) {}
}

class DataStorePrinterPrefs(private val store: DataStore<Preferences>) : PrinterPrefs {
    override val collapsed: Flow<Set<String>> = store.data.map { it[COLLAPSED] ?: PrinterCards.COLLAPSED_AT_FIRST }

    override suspend fun setCollapsed(card: String, collapsed: Boolean) {
        store.edit { p ->
            val now = p[COLLAPSED] ?: PrinterCards.COLLAPSED_AT_FIRST
            p[COLLAPSED] = if (collapsed) now + card else now - card
        }
    }

    override val cardOrder: Flow<List<String>> = store.data.map { PrinterCards.normalise(it[CARD_ORDER]?.split(",").orEmpty()) }
    override suspend fun setCardOrder(order: List<String>) { store.edit { it[CARD_ORDER] = PrinterCards.normalise(order).joinToString(",") } }

    override val levelChecks: Flow<List<com.edith.app.printer.feed.LevelCheck>> = store.data.map { com.edith.app.printer.feed.BedLeveling.decode(it[LEVEL_CHECKS]) }
    override suspend fun addLevelCheck(check: com.edith.app.printer.feed.LevelCheck) {
        store.edit { p ->
            val now = com.edith.app.printer.feed.BedLeveling.decode(p[LEVEL_CHECKS])
            p[LEVEL_CHECKS] = com.edith.app.printer.feed.BedLeveling.encode(com.edith.app.printer.feed.BedLeveling.add(now, check))
        }
    }

    override val camera: Flow<String?> = store.data.map { it[CAMERA] }
    override suspend fun setCamera(id: String) { store.edit { it[CAMERA] = id } }
    override val consoleHideValues: Flow<Boolean> = store.data.map { it[HIDE_VALUES] ?: true }
    override suspend fun setConsoleHideValues(on: Boolean) { store.edit { it[HIDE_VALUES] = on } }

    override val consoleHistory: Flow<List<String>> = store.data.map { lines(it[HISTORY]) }
    override suspend fun pushConsoleHistory(line: String) {
        store.edit { p -> p[HISTORY] = com.edith.app.printer.feed.ConsoleHistory.push(lines(p[HISTORY]), line).joinToString(LINE_BREAK.toString()) }
    }

    /** A saved history is one line of text per entry (a console line never holds a line break). */
    private fun lines(saved: String?): List<String> = saved?.split(LINE_BREAK)?.filter { it.isNotEmpty() }.orEmpty()

    private companion object {
        /** The character that separates saved lines: a line feed (character 10). */
        val LINE_BREAK: Char = 10.toChar()
        val HISTORY = androidx.datastore.preferences.core.stringPreferencesKey("printer.history")
        val COLLAPSED = stringSetPreferencesKey("printer.collapsed")
        val CAMERA = androidx.datastore.preferences.core.stringPreferencesKey("printer.camera")
        val LEVEL_CHECKS = androidx.datastore.preferences.core.stringPreferencesKey("printer.levelChecks")
        val CARD_ORDER =androidx.datastore.preferences.core.stringPreferencesKey("printer.cardOrder")
        val HIDE_VALUES = androidx.datastore.preferences.core.booleanPreferencesKey("printer.consoleHideValues")
    }
}

/** For tests. */
class MemoryPrinterPrefs(initial: Set<String> = PrinterCards.COLLAPSED_AT_FIRST) : PrinterPrefs {
    private val state = MutableStateFlow(initial)
    override val collapsed: Flow<Set<String>> = state.asStateFlow()
    override suspend fun setCollapsed(card: String, collapsed: Boolean) {
        state.value = if (collapsed) state.value + card else state.value - card
    }
    private val orderState = MutableStateFlow(PrinterCards.ALL)
    override val cardOrder: Flow<List<String>> = orderState.asStateFlow()
    override suspend fun setCardOrder(order: List<String>) { orderState.value = PrinterCards.normalise(order) }
    private val levelState = MutableStateFlow<List<com.edith.app.printer.feed.LevelCheck>>(emptyList())
    override val levelChecks: Flow<List<com.edith.app.printer.feed.LevelCheck>> = levelState.asStateFlow()
    override suspend fun addLevelCheck(check: com.edith.app.printer.feed.LevelCheck) { levelState.value = com.edith.app.printer.feed.BedLeveling.add(levelState.value, check) }
    private val cameraState = MutableStateFlow<String?>(null)
    override val camera: Flow<String?> = cameraState.asStateFlow()
    override suspend fun setCamera(id: String) { cameraState.value = id }
    private val hideState = MutableStateFlow(true)
    override val consoleHideValues: Flow<Boolean> = hideState.asStateFlow()
    override suspend fun setConsoleHideValues(on: Boolean) { hideState.value = on }
    private val historyState = MutableStateFlow<List<String>>(emptyList())
    override val consoleHistory: Flow<List<String>> = historyState.asStateFlow()
    override suspend fun pushConsoleHistory(line: String) { historyState.value = com.edith.app.printer.feed.ConsoleHistory.push(historyState.value, line) }
}
