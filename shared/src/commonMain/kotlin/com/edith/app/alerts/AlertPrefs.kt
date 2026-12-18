package com.edith.app.alerts

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/** The owner's alert switches (Settings → Home → Alerts, C33). All off until switched on. */
interface AlertPrefs {
    val choices: Flow<AlertChoices>
    suspend fun set(backendId: String, kind: AlertKind, on: Boolean)

    /** When the app was last opened (ms since 1970), or null the first time: the start of While you were away (K4.16). The defaults make it optional for tests. */
    val lastOpened: Flow<Long?> get() = kotlinx.coroutines.flow.flowOf(null)
    suspend fun markOpened(atMs: Long) {}

    /** "Also when Edith is closed (through Jarvis)": the phone asks Jarvis to send Apple pushes (K6.2). Off until switched on. */
    val closedPush: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setClosedPush(on: Boolean) {}

    /** The printer alerts that are on (A4). All off until switched on. */
    val printerKinds: Flow<Set<PrinterAlertKind>> get() = kotlinx.coroutines.flow.flowOf(emptySet())
    suspend fun setPrinter(kind: PrinterAlertKind, on: Boolean) {}

    /** The Code alerts that are on (C77, Remote Control). Unlike the others, an approval and a question are on by default: they wait for an answer now. */
    val codeKinds: Flow<Set<CodeAlertKind>> get() = kotlinx.coroutines.flow.flowOf(CodeAlertKind.defaults)
    suspend fun setCode(kind: CodeAlertKind, on: Boolean) {}
}

/** Kept in the settings DataStore. */
class DataStoreAlertPrefs(private val store: DataStore<Preferences>) : AlertPrefs {
    override val lastOpened: Flow<Long?> = store.data.map { it[OPENED] }
    override val closedPush: Flow<Boolean> = store.data.map { it[CLOSED_PUSH] == true }
    override suspend fun setClosedPush(on: Boolean) { store.edit { it[CLOSED_PUSH] = on } }

    override val printerKinds: Flow<Set<PrinterAlertKind>> = store.data.map { p -> p[PRINTER_ON].orEmpty().mapNotNull { PrinterAlertKind.of(it) }.toSet() }
    override suspend fun setPrinter(kind: PrinterAlertKind, on: Boolean) {
        store.edit { p -> p[PRINTER_ON] = if (on) p[PRINTER_ON].orEmpty() + kind.wire else p[PRINTER_ON].orEmpty() - kind.wire }
    }

    // An absent key means the owner has not touched these: the defaults (an approval and a question on). The first switch writes the whole set.
    override val codeKinds: Flow<Set<CodeAlertKind>> = store.data.map { p -> (p[CODE_ON] ?: CodeAlertKind.defaults.map { it.wire }.toSet()).mapNotNull { CodeAlertKind.of(it) }.toSet() }
    override suspend fun setCode(kind: CodeAlertKind, on: Boolean) {
        store.edit { p ->
            val now = p[CODE_ON] ?: CodeAlertKind.defaults.map { it.wire }.toSet()
            p[CODE_ON] = if (on) now + kind.wire else now - kind.wire
        }
    }

    override suspend fun markOpened(atMs: Long) {
        store.edit { it[OPENED] = atMs }
    }

    override val choices: Flow<AlertChoices> = store.data.map { AlertChoices(it[ON].orEmpty()) }

    override suspend fun set(backendId: String, kind: AlertKind, on: Boolean) {
        store.edit { p ->
            val key = AlertChoices.key(backendId, kind)
            p[ON] = if (on) p[ON].orEmpty() + key else p[ON].orEmpty() - key
        }
    }

    private companion object {
        val ON = stringSetPreferencesKey("alerts_on")
        val OPENED = longPreferencesKey("alerts_last_opened")
        val PRINTER_ON = stringSetPreferencesKey("alerts_printer_on")
        val CODE_ON = stringSetPreferencesKey("alerts_code_on")
        val CLOSED_PUSH = androidx.datastore.preferences.core.booleanPreferencesKey("alerts_closed_push")
    }
}

/** For tests. */
class MemoryAlertPrefs(initial: AlertChoices = AlertChoices()) : AlertPrefs {
    private val opened = MutableStateFlow<Long?>(null)
    private val push = MutableStateFlow(false)
    override val closedPush: Flow<Boolean> = push.asStateFlow()
    override suspend fun setClosedPush(on: Boolean) { push.value = on }
    private val printer = MutableStateFlow<Set<PrinterAlertKind>>(emptySet())
    override val printerKinds: Flow<Set<PrinterAlertKind>> = printer.asStateFlow()
    override suspend fun setPrinter(kind: PrinterAlertKind, on: Boolean) { printer.value = if (on) printer.value + kind else printer.value - kind }
    private val code = MutableStateFlow(CodeAlertKind.defaults)
    override val codeKinds: Flow<Set<CodeAlertKind>> = code.asStateFlow()
    override suspend fun setCode(kind: CodeAlertKind, on: Boolean) { code.value = if (on) code.value + kind else code.value - kind }
    override val lastOpened: Flow<Long?> = opened.asStateFlow()
    override suspend fun markOpened(atMs: Long) { opened.value = atMs }

    private val state = MutableStateFlow(initial)
    override val choices: Flow<AlertChoices> = state.asStateFlow()

    override suspend fun set(backendId: String, kind: AlertKind, on: Boolean) {
        val key = AlertChoices.key(backendId, kind)
        state.value = AlertChoices(if (on) state.value.on + key else state.value.on - key)
    }
}
