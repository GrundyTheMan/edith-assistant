package com.edith.app.code.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.edith.app.code.feed.CodeControlState
import com.edith.app.code.feed.CodeSessionRow
import com.edith.app.code.feed.CodeWords

/** The saved sessions, and one of them being read (spec 3.2 and 3.3). */
@Composable
internal fun SessionsPane(browsing: Browsing, control: CodeControlState, now: Long, sending: Boolean, actions: CodeActions) {
    val reading = browsing.reading
    if (reading != null) {
        ReadingPane(reading, control.canDrive(now), sending, actions)
    } else if (browsing.loading && browsing.sessions.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { CircularProgressIndicator() }
    } else if (browsing.sessions.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp)) { Text("Jarvis has no saved Code sessions.", modifier = Modifier.testTag("no-sessions")) }
    } else {
        SessionList(browsing.sessions, Modifier.fillMaxSize(), actions::read)
    }
}

/** Newest first, as Jarvis sends them. A session that is live or waiting says so. */
@Composable
internal fun SessionList(sessions: List<CodeSessionRow>, modifier: Modifier, onOpen: (CodeSessionRow) -> Unit) {
    LazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(sessions, key = { it.id }) { row ->
            Column(Modifier.fillMaxWidth().clickable { onOpen(row) }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("session-row")) {
                Text(row.title.ifBlank { "Untitled session" }, style = MaterialTheme.typography.bodyLarge)
                val state = when {
                    row.waiting != null -> "Waiting for you"
                    row.busy -> "Working"
                    row.live -> "Live"
                    else -> null
                }
                val detail = listOf(row.project, row.model).filter { it.isNotBlank() }.joinToString(" · ")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state != null) Text(state, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("session-state"))
                }
            }
        }
    }
}

/** One session's messages, older ones on request, and "Open on PC" when control is on. */
@Composable
private fun ReadingPane(reading: Reading, canDrive: Boolean, sending: Boolean, actions: CodeActions) {
    Column(Modifier.fillMaxSize()) {
        val details = listOf(reading.project, reading.model).filter { it.isNotBlank() }.joinToString(" · ")
        if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (reading.loading && reading.messages.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator() }
        } else {
            MessageList(
                reading.messages,
                Modifier.weight(1f),
                header = if (reading.more) ({
                    OutlinedButton(onClick = actions::loadOlder, enabled = !reading.loading, modifier = Modifier.testTag("load-older")) { Text(if (reading.loading) "Loading…" else "Load older") }
                }) else null
            )
        }
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            if (reading.live) {
                Text(CodeWords.ALREADY_LIVE, style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag("already-live"))
            } else {
                Button(onClick = { actions.openOnPc(reading.id) }, enabled = canDrive && !sending, modifier = Modifier.testTag("open-on-pc")) { Text("Open on PC") }
                if (!canDrive) Text("Turn on control to open it on the PC.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp).testTag("open-hint"))
            }
        }
    }
}
