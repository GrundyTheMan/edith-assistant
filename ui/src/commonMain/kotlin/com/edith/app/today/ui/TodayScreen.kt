package com.edith.app.today.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.edith.app.home.ui.LiveUi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.edith.app.accounts.mail.MailRanking
import com.edith.app.accounts.tasks.TaskItem
import com.edith.app.accounts.ui.CalendarUi
import com.edith.app.accounts.ui.MailUi
import com.edith.app.accounts.ui.TodoUi
import com.edith.app.alerts.Alert
import com.edith.app.core.time.formatPattern
import com.edith.app.home.Capability
import com.edith.app.home.DeviceType
import com.edith.app.home.HomeDevice
import com.edith.app.home.PrintState
import com.edith.app.today.TodayOrder
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * What one line of a card says and what it opens: pure data so the rules are tested without a screen. Built by [TodayModel] from the states the Calendar, To-do, Mail and Home
 * tabs already hold, so the Today tab adds no loading of its own.
 */
data class TodayLine(val lead: String, val text: String, val detail: String? = null)

/** One card: its heading, its lines, and a sentence when there is nothing to show (or it cannot). */
data class TodayCard(val title: String, val lines: List<TodayLine>, val empty: String?)

/** The rules for what the Today tab shows (K8.1). */
object TodayModel {
    /** The most lines a card shows before "and N more" is left to its own tab. */
    const val MAX_LINES = 5

    /** How far ahead a to-do counts as "due soon". */
    const val DUE_DAYS = 7

    /** Events today and tomorrow, in time order: "9:30 AM  Dentist", all-day ones first with "All day", tomorrow's with "Tomorrow". */
    fun calendar(state: CalendarUi, today: LocalDate): TodayCard = when (state) {
        is CalendarUi.NotConnected -> TodayCard("Calendar", emptyList(), if (state.needsSignIn) "Your accounts need signing in again." else "Add an account to see your calendar here.")
        CalendarUi.Loading -> TodayCard("Calendar", emptyList(), "Loading…")
        is CalendarUi.Failed -> TodayCard("Calendar", emptyList(), "Couldn't load your calendar. Open the Calendar tab for details.")
        is CalendarUi.Agenda -> {
            val tomorrow = today.plus(1, DateTimeUnit.DAY)
            val lines = state.days.filter { it.date == today || it.date == tomorrow }.flatMap { day ->
                day.events.map { m ->
                    val e = m.event
                    val time = if (e.allDay) "All day" else formatPattern(e.start, state.zone, "h:mm a", "en-US")
                    TodayLine(if (day.date == today) time else "Tomorrow", e.title, e.location?.takeIf { it.isNotBlank() })
                }
            }
            TodayCard("Calendar", lines.take(MAX_LINES), if (lines.isEmpty()) "Nothing on your calendar today or tomorrow." else null)
        }
    }

    /** Overdue and due-within-a-week to-dos, soonest first: "Overdue", "Today", "Tomorrow", or the date. */
    fun todos(state: TodoUi): TodayCard = when (state) {
        TodoUi.NotConnected -> TodayCard("To-dos", emptyList(), null)
        TodoUi.Loading -> TodayCard("To-dos", emptyList(), "Loading…")
        is TodoUi.Failed -> TodayCard("To-dos", emptyList(), "Couldn't load your to-dos. Open the Calendar tab for details.")
        is TodoUi.Lists -> {
            val limit = state.today.plus(DUE_DAYS, DateTimeUnit.DAY)
            val due = state.sections.flatMap { s -> s.tasks.mapNotNull { t -> t.due?.takeIf { !t.done && t.parent == null && it <= limit }?.let { d -> Triple(d, t, s) } } }
                .sortedBy { it.first }
            val lines = due.map { (_, t, s) -> TodayLine(dueWords(t, state.today), t.title, s.title) }
            TodayCard("To-dos due soon", lines.take(MAX_LINES), if (lines.isEmpty()) "Nothing due in the next $DUE_DAYS days." else null)
        }
    }

    fun dueWords(t: TaskItem, today: LocalDate): String {
        val due = t.due ?: return ""
        val days = due.toEpochDays() - today.toEpochDays()
        return when {
            days < 0 -> "Overdue"
            days == 0L -> "Today"
            days == 1L -> "Tomorrow"
            else -> formatPattern(due, "EEE, MMM d", "en-US")
        }
    }

    /** The highest-ranked unread emails: the score first, then who and what. */
    fun mail(state: MailUi): TodayCard = when (state) {
        is MailUi.NotConnected -> TodayCard("Top mail", emptyList(), if (state.needsSignIn) "Your accounts need signing in again." else "Add an account to see your mail here.")
        MailUi.Loading -> TodayCard("Top mail", emptyList(), "Loading…")
        is MailUi.Failed -> TodayCard("Top mail", emptyList(), "Couldn't load your mail. Open the Mail tab for details.")
        is MailUi.Inbox -> {
            val lines = state.rows.filter { it.summary.unread }.take(MAX_LINES).map { r ->
                TodayLine("${r.rating.score}/10", "${MailRanking.nameOf(r.summary.from)}: ${r.summary.subject.ifBlank { "(no subject)" }}", r.rating.reason.takeIf { it.isNotBlank() })
            }
            TodayCard("Top mail", lines, if (lines.isEmpty()) "No unread mail in the last 14 days." else null)
        }
    }

    /** Camera events since Edith was last open, then the doors, locks and printer that matter now. */
    fun home(devices: List<HomeDevice>, catchUp: List<Alert>, zone: TimeZone, kindLabel: (Alert) -> String): TodayCard {
        val lines = mutableListOf<TodayLine>()
        catchUp.take(3).forEach { a -> lines += TodayLine(formatPattern(Instant.fromEpochMilliseconds(a.at), zone, "h:mm a", "en-US"), "${kindLabel(a)}: ${a.device}") }
        devices.filter { it.type == DeviceType.GarageDoor }.forEach { d -> lines += TodayLine("Garage", d.name, d.state?.door?.label ?: "Unknown") }
        devices.filter { it.type == DeviceType.Lock }.forEach { d -> lines += TodayLine("Lock", d.name, d.state?.lock?.label ?: "Unknown") }
        devices.filter { it.type == DeviceType.Printer }.forEach { d ->
            val job = d.state?.print
            val text = when {
                job == null -> "No report"
                job.state == PrintState.Printing -> "Printing ${job.title ?: ""}".trim() + " " + (job.progress * 100).toInt() + "%"
                else -> job.state.label
            }
            lines += TodayLine("Printer", d.name, text)
        }
        return TodayCard("Home", lines.take(MAX_LINES + 3), if (lines.isEmpty()) "Nothing to report. Connect Ring, Blink or Meross in Settings to see cameras and doors here." else null)
    }

    /** The cameras the Cameras card offers a picture from (K8.2): online ones that can take a snapshot, not the printer's, by name. */
    fun cameras(devices: List<HomeDevice>): List<HomeDevice> =
        devices.filter { it.online && it.has(Capability.Snapshot) && it.type != DeviceType.Printer }.sortedBy { it.name.lowercase() }

    /** "Friday, Nov 27". */
    fun heading(today: LocalDate): String = formatPattern(today, "EEEE, MMM d", "en-US")

    fun today(now: Instant, zone: TimeZone): LocalDate = now.toLocalDateTime(zone).date
}

/** What a card's arrange buttons do: null for an end it cannot go further. */
private class Arrange(val up: (() -> Unit)?, val down: (() -> Unit)?)

/**
 * The Today tab (K8.1): the day at a glance as cards, each opening its own tab, in the owner's order ([order], K8.2). Arrange shows an up and a down button on each card;
 * [onOrder] gets the new order. The Cameras card shows a live view of every camera ([lives], drawn by the platform's [liveView]); the caller opens and stops them.
 */
@Composable
fun TodayContent(
    now: Instant,
    zone: TimeZone,
    calendar: CalendarUi,
    todo: TodoUi,
    mail: MailUi,
    devices: List<HomeDevice>,
    catchUp: List<Alert>,
    onOpenCalendar: () -> Unit,
    onOpenMail: () -> Unit,
    onOpenHome: () -> Unit,
    order: List<String> = TodayOrder.DEFAULT,
    onOrder: (List<String>) -> Unit = {},
    lives: Map<String, LiveUi> = emptyMap(),
    onRetry: (HomeDevice) -> Unit = {},
    liveView: @Composable (live: LiveUi, modifier: Modifier) -> Unit = { _, _ -> },
    fullScreen: @Composable (live: LiveUi, onClose: () -> Unit) -> Unit = { _, _ -> },
) {
    val today = TodayModel.today(now, zone)
    var arranging by remember { mutableStateOf(false) }
    var openKey by remember { mutableStateOf<String?>(null) }   // the camera shown full screen: its picture leaves its tile meanwhile (one player per feed)
    val cameras = TodayModel.cameras(devices)
    val cards = mapOf(
        TodayOrder.CALENDAR to Triple(TodayModel.calendar(calendar, today), onOpenCalendar, "today-calendar"),
        TodayOrder.TODOS to Triple(TodayModel.todos(todo), onOpenCalendar, "today-todos"),
        TodayOrder.MAIL to Triple(TodayModel.mail(mail), onOpenMail, "today-mail"),
        TodayOrder.HOME to Triple(TodayModel.home(devices, catchUp, zone) { it.kind.label }, onOpenHome, "today-home"),
    )
    val visible = TodayOrder.normalise(order).filter { id ->
        if (id == TodayOrder.CAMERAS) cameras.isNotEmpty() else cards.getValue(id).first.let { it.lines.isNotEmpty() || it.empty != null }
    }
    LazyColumn(Modifier.fillMaxSize().testTag(TODAY_TAG), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(TodayModel.heading(today), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { arranging = !arranging }, modifier = Modifier.testTag(ARRANGE_TAG)) { Text(if (arranging) "Done" else "Arrange") }
            }
        }
        visible.forEachIndexed { index, id ->
            val arrange = if (!arranging) null else Arrange(
                up = if (index > 0) ({ onOrder(TodayOrder.move(order, visible, id, -1)) }) else null,
                down = if (index < visible.lastIndex) ({ onOrder(TodayOrder.move(order, visible, id, 1)) }) else null,
            )
            item(key = id) {
                if (id == TodayOrder.CAMERAS) CamerasCard(cameras, lives, arrange, onOpenHome, onRetry, liveView, openKey) { if (!arranging) openKey = it.key }
                else {
                    val (card, open, tag) = cards.getValue(id)
                    CardView(card, open, tag, arrange)
                }
            }
        }
    }
    // A tap on a camera's picture shows it over the whole screen (K8.3); if its view ends meanwhile, or the camera goes away, the tiles come back.
    openKey?.let { key ->
        val live = lives[key]
        if (live?.feed != null && cameras.any { it.key == key }) fullScreen(live) { openKey = null }
        else LaunchedEffect(key) { openKey = null }
    }
}

@Composable
private fun ArrangeButtons(title: String, arrange: Arrange) {
    Row {
        TextButton(onClick = { arrange.up?.invoke() }, enabled = arrange.up != null, modifier = Modifier.semantics { contentDescription = "Move $title up" }) { Text("▲") }
        TextButton(onClick = { arrange.down?.invoke() }, enabled = arrange.down != null, modifier = Modifier.semantics { contentDescription = "Move $title down" }) { Text("▼") }
    }
}

@Composable
private fun CardView(card: TodayCard, onOpen: () -> Unit, tag: String, arrange: Arrange?) {
    Card(
        Modifier.fillMaxWidth().testTag(tag).let { if (arrange == null) it.clickable(onClick = onOpen) else it },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(card.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                arrange?.let { ArrangeButtons(card.title, it) }
            }
            card.lines.forEach { l ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(l.lead, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp), maxLines = 1)
                    Column(Modifier.weight(1f)) {
                        Text(l.text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        l.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            card.empty?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** The cameras as a grid of live pictures, two to a row, each named; a camera that fails or whose view ends says so and has a Retry. Audio is not played here. */
@Composable
private fun CamerasCard(
    cameras: List<HomeDevice>,
    lives: Map<String, LiveUi>,
    arrange: Arrange?,
    onOpenHome: () -> Unit,
    onRetry: (HomeDevice) -> Unit,
    liveView: @Composable (live: LiveUi, modifier: Modifier) -> Unit,
    fullKey: String?,
    onOpen: (HomeDevice) -> Unit,
) {
    Card(Modifier.fillMaxWidth().testTag("today-cameras"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Cameras", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                if (arrange != null) ArrangeButtons("Cameras", arrange) else TextButton(onClick = onOpenHome) { Text("Home") }
            }
            cameras.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { d -> CameraTile(d, lives[d.key], onRetry, liveView, d.key == fullKey, { onOpen(d) }, Modifier.weight(1f)) }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CameraTile(d: HomeDevice, live: LiveUi?, onRetry: (HomeDevice) -> Unit, liveView: @Composable (LiveUi, Modifier) -> Unit, full: Boolean, onOpen: () -> Unit, modifier: Modifier) {
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black).testTag("today-camera-${d.key}").let { if (live?.feed != null) it.clickable(onClick = onOpen) else it }) {
        val problem = live?.error ?: live?.endedBecause
        when {
            live == null || (live.feed == null && problem == null) -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = Color.White)
            problem != null -> Column(Modifier.align(Alignment.Center).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(problem, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { onRetry(d) }, modifier = Modifier.semantics { contentDescription = "Retry ${d.name}" }) { Text("Retry") }
            }
            full -> Text("Full screen", color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.Center))
            else -> liveView(live, Modifier.fillMaxSize())
        }
        Text(
            d.name, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

const val TODAY_TAG = "today"
const val ARRANGE_TAG = "today-arrange"
