package com.edith.app.printer.ui.cards

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.edith.app.printer.feed.FileList
import com.edith.app.printer.feed.PrinterFormat
import com.edith.app.printer.feed.Recording
import com.edith.app.printer.feed.RecordingWords
import com.edith.app.printer.ui.RecordingsUi
import kotlinx.datetime.TimeZone
import kotlin.io.encoding.Base64

/** The bytes of a `data:` URL's picture (Jarvis's `recordingInfo.thumbnail`), or null when it is not one or is damaged. */
internal fun thumbnailBytes(dataUrl: String?): ByteArray? {
    val comma = dataUrl?.indexOf(',') ?: return null
    if (comma < 0 || !dataUrl.startsWith("data:")) return null
    return runCatching { Base64.Default.decode(dataUrl.substring(comma + 1)) }.getOrNull()
}

/**
 * Recordings (spec 6.11): the timelapses on the printer, as Jarvis lists them. Each row has the picture and length once read, the print it shows,
 * its age and size. Save downloads the whole video **only after the owner confirms its size**, then hands it to the phone's own Save. Reading only
 * otherwise; setting recordings up (the SSH key) stays on the PC, and Jarvis's reason is shown when it is not.
 */
@Composable
internal fun RecordingsCard(recordings: RecordingsUi, nowMs: Long, zone: TimeZone, onRead: () -> Unit, onSave: (String) -> Unit, onClearMessage: () -> Unit) {
    var asking by remember { mutableStateOf<Recording?>(null) }
    asking?.let { r ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Download ${RecordingWords.title(r)}?") },
            text = { Text(RecordingWords.downloadWarning(r), modifier = Modifier.testTag("recording-warning")) },
            confirmButton = { TextButton(onClick = { asking = null; onSave(r.path) }, modifier = Modifier.testTag("recording-confirm")) { Text("Download") } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("recordings-card")) {
        val list = recordings.list
        recordings.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onRead) { Text("Try again") }
        }
        list?.sshError?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("recordings-ssh-error")) }
        if (recordings.loading) CircularProgressIndicator()
        if (list != null && list.recordings.isEmpty() && list.sshError == null && !recordings.loading) Text("No recordings yet.", style = MaterialTheme.typography.bodySmall)
        list?.recordings.orEmpty().sortedByDescending { it.time }.forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider()
            RecordingRow(r, recordings, nowMs, zone) { asking = r }
        }
        recordings.saved?.let { Text("Saved $it.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("recording-saved")) }
        recordings.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("recording-message"))
            TextButton(onClick = onClearMessage) { Text("OK") }
        }
    }
}

@Composable
private fun RecordingRow(r: Recording, recordings: RecordingsUi, nowMs: Long, zone: TimeZone, onAsk: () -> Unit) {
    val info = recordings.info[r.path]
    val picture = rememberDecoded(info?.thumbnail) { thumbnailBytes(info?.thumbnail) }
    val length = (info?.duration ?: r.duration)?.let { PrinterFormat.duration(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().testTag("recording-row")) {
        Box(Modifier.width(88.dp).height(56.dp), contentAlignment = Alignment.Center) {
            if (picture != null) Image(picture, contentDescription = RecordingWords.title(r), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(56.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(RecordingWords.title(r), style = MaterialTheme.typography.bodyLarge)
            val bits = listOfNotNull(
                PrinterFormat.age(r.time, nowMs, zone), FileList.size(r.size), length,
                r.job?.let { it.status.replace('_', ' ').takeIf { s -> s.isNotBlank() } },
                r.frames?.let { "$it frames, no video" },
            )
            Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            r.frames != null -> Unit
            recordings.downloading == r.path -> CircularProgressIndicator(Modifier.size(24.dp).testTag("recording-downloading"))
            else -> Button(onClick = onAsk, enabled = recordings.downloading == null, modifier = Modifier.testTag("recording-save")) { Text("Save") }
        }
    }
}
