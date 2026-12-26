package com.edith.app.code.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.edith.app.chat.ui.MarkdownText
import com.edith.app.code.feed.CodeRoles
import com.edith.app.code.feed.ToolStatuses
import com.edith.app.code.feed.WireMessage

/** The session's messages. The phone never edits them; a streaming reply grows. [modifier] carries the caller's `weight`. */
@Composable
internal fun MessageList(messages: List<WireMessage>, modifier: Modifier = Modifier, header: (@Composable () -> Unit)? = null) {
    LazyColumn(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (header != null) item(key = "header") { header() }
        items(messages, key = { it.index }) { message -> MessageRow(message) }
    }
}

@Composable
internal fun MessageRow(message: WireMessage) {
    Column(Modifier.fillMaxWidth().testTag("message")) {
        when (message.role) {
            CodeRoles.USER -> Text(message.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("user-message"))
            CodeRoles.ASSISTANT -> {
                message.thinking?.takeIf { it.isNotBlank() }?.let { ThinkingRow(it) }
                MarkdownText(message.text)
            }
            CodeRoles.TOOL -> message.tool?.let { ToolRow(it.name, it.summary, it.status, it.diff, it.output) }
            // A note, and any role a newer Jarvis adds: shown quietly rather than dropped.
            else -> if (message.text.isNotBlank()) Text(message.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("note"))
        }
        message.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("message-error")) }
        if (message.stopped) Text("(stopped)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The model's thinking, closed until tapped. It grows while the model is still at it. */
@Composable
private fun ThinkingRow(thinking: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("thinking").clickable { open = !open }) {
        Text(if (open) "Thinking · hide" else "Thinking · show", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("thinking-toggle"))
        if (open) Text(thinking, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("thinking-text"))
    }
}

/** A tool call in one line; tap it to see the change or the output (the contract keeps them short enough to show whole). */
@Composable
private fun ToolRow(name: String, summary: String, status: String, diff: String?, output: String?) {
    var open by remember { mutableStateOf(false) }
    val more = !diff.isNullOrBlank() || !output.isNullOrBlank()
    Column(Modifier.testTag("tool").then(if (more) Modifier.clickable { open = !open } else Modifier)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("$name · $status", style = MaterialTheme.typography.labelSmall, color = if (status == ToolStatuses.ERROR || status == ToolStatuses.DENIED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (more) Text(if (open) "hide" else "show", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("tool-toggle"))
        }
        if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        if (open) {
            diff?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("tool-diff")) }
            output?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("tool-output")) }
        }
    }
}
