package com.edith.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.edith.app.core.error.Outcome
import com.edith.app.di.viewModelFactory
import com.edith.app.jarvis.JarvisConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Whether Jarvis shares its Code sessions with this phone (C77, Remote Control), so Settings only offers the Code page when
 * it has something to show. Asked again each time Settings comes back on screen: the owner may switch sharing on or off.
 */
class CodeEntryViewModel(private val connection: () -> JarvisConnection?) : ViewModel() {
    private val _shared = MutableStateFlow(false)
    val shared: StateFlow<Boolean> = _shared.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _shared.value = (connection()?.refreshSharedCode() as? Outcome.Success)?.value?.shared == true
        }
    }
}

val CodeEntryViewModelFactory = viewModelFactory { c, _ -> CodeEntryViewModel { c.accounts.jarvisConnection() } }

/**
 * The Code entry in Settings (C77, Remote Control). It only opens the Code page, and only appears when Jarvis shares Code
 * sessions with this phone. Pairing stays in the Jarvis section above.
 */
@Composable
internal fun CodeSection(onOpenCode: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Code", style = MaterialTheme.typography.titleMedium)
        Text(
            "Watch and drive the Code session running on your PC, and approve its steps from here.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(onClick = onOpenCode) { Text("Open Code") }
    }
}
