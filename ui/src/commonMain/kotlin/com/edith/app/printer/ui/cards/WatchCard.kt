package com.edith.app.printer.ui.cards

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.edith.app.printer.feed.PrinterFormat
import com.edith.app.printer.feed.PrinterWatch
import com.edith.app.printer.feed.WatchReview
import com.edith.app.printer.ui.WatchUi
import kotlinx.datetime.TimeZone

/** The words for a review's verdict. */
internal fun watchVerdict(status: String): String = when (status) {
    "ok" -> "Looked fine"
    "problem" -> "Problem"
    "unsure" -> "Not sure"
    else -> "Looked"
}

/**
 * Print watch (spec 16.10): what Jarvis's watch saw while a print ran, newest first. Each look has its time, the verdict, the model's words and the picture it
 * looked at. The watch itself (on or off, the model, how often) stays on the PC; this card only reads. The newest few pictures are read when the card opens, the
 * rest when tapped.
 */
@Composable
internal fun WatchCard(watch: WatchUi, status: PrinterWatch?, nowMs: Long, zone: TimeZone, onRead: () -> Unit, onPicture: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("watch-card")) {
        WatchLine(status, nowMs, zone)
        watch.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("watch-error"))
            TextButton(onClick = onRead) { Text("Try again") }
        }
        if (watch.loading) CircularProgressIndicator(Modifier.size(24.dp))
        if (watch.notServed) Text("This Jarvis doesn't keep a history of the watch's looks yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("watch-not-served"))
        val reviews = watch.reviews
        if (reviews != null && reviews.isEmpty() && !watch.loading) Text("The watch hasn't looked at a print yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("watch-empty"))
        reviews.orEmpty().asReversed().forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider()
            WatchRow(r, watch, nowMs, zone, onPicture)
        }
    }
}

@Composable
private fun WatchRow(r: WatchReview, watch: WatchUi, nowMs: Long, zone: TimeZone, onPicture: (String) -> Unit) {
    val id = r.picture
    val bytes = id?.let { watch.pictures[it] }
    val picture = rememberDecoded(bytes?.let { id }) { bytes }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().testTag("watch-row")) {
        Box(Modifier.width(96.dp).height(64.dp), contentAlignment = Alignment.Center) {
            when {
                picture != null -> Image(picture, contentDescription = "What the watch looked at", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(64.dp))
                id != null -> TextButton(onClick = { onPicture(id) }, modifier = Modifier.testTag("watch-show-picture")) { Text("Show") }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                watchVerdict(r.status), style = MaterialTheme.typography.bodyLarge,
                color = if (r.status == "problem") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                listOfNotNull(PrinterFormat.age(r.at, nowMs, zone), r.job, r.model).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (r.reason.isNotBlank()) Text(r.reason, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("watch-reason"))
        }
    }
}
