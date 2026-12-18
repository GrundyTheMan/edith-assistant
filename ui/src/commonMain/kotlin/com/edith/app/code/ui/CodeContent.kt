package com.edith.app.code.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.edith.app.code.feed.CodeApprovals
import com.edith.app.code.feed.CodeControlState
import com.edith.app.code.feed.CodeModes
import com.edith.app.code.feed.CodeScreenState
import com.edith.app.code.feed.CodeView
import com.edith.app.code.feed.CodeWaitingKinds
import com.edith.app.code.feed.CodeWords
import com.edith.app.code.feed.WireWaiting
import kotlinx.coroutines.delay
import kotlin.time.Clock

/** The wall clock in milliseconds; the screen's countdown reads it (tests give their own). */
private fun systemNowMs(): Long = Clock.System.now().toEpochMilliseconds()

/**
 * The Code screen (C77): the session open on the PC's Code page, what it is waiting for, and a box to send from.
 * It shows the last view while Jarvis is away rather than going blank, because a dropped connection is not news.
 *
 * [nowMs] is the clock the "N min left" reads; [tick] says whether the screen re-reads it every 15 seconds (tests turn
 * that off, since a loop that never ends keeps a test from going idle). [onBack] adds an up arrow when the host has one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeContent(ui: CodeUi, actions: CodeActions, onBack: (() -> Unit)? = null, nowMs: () -> Long = ::systemNowMs, tick: Boolean = true) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            actions.messageShown()
        }
    }
    var now by remember { mutableLongStateOf(nowMs()) }
    LaunchedEffect(tick) {
        if (!tick) return@LaunchedEffect
        while (true) {
            delay(15_000)
            now = nowMs()
        }
    }
    val control = ui.screen.control()
    val browsing = ui.browsing
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(ui.title()) },
                modifier = Modifier.testTag("code-top-bar"),
                navigationIcon = {
                    if (browsing != null) {
                        IconButton(onClick = actions::back, modifier = Modifier.testTag("back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    } else if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    }
                },
                actions = {
                    val canBrowse = browsing == null && (ui.screen is CodeScreenState.Live || ui.screen is CodeScreenState.NoSession)
                    if (canBrowse) TextButton(onClick = actions::openSessions, modifier = Modifier.testTag("sessions")) { Text("Sessions") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (browsing != null) {
                SessionsPane(browsing, control, now, ui.sending, actions)
            } else {
                when (val screen = ui.screen) {
                    CodeScreenState.NoJarvis -> Centre("Edith isn't paired with a PC. Pair one in Settings.")
                    CodeScreenState.NotShared -> Centre("Jarvis isn't sharing Code sessions. Switch it on in Jarvis → Settings → Phone and Edith.")
                    CodeScreenState.Connecting -> Connecting()
                    is CodeScreenState.JarvisAway -> AwayColumn(screen.last, screen.why)
                    is CodeScreenState.Live -> LiveColumn(ui, screen.view, now, actions)
                    is CodeScreenState.NoSession -> NoSessionColumn(screen, now, actions)
                }
            }
        }
    }
    ui.confirm?.let { ConfirmApproval(it, actions) }
    if (ui.askingArm) ArmQuestion(control, actions)
}

private fun CodeUi.title(): String =
    when {
        browsing?.reading != null -> browsing.reading.title.ifBlank { "Session" }
        browsing != null -> "Sessions"
        else -> when (val s = screen) {
            is CodeScreenState.Live -> s.view.title.ifBlank { "Code" }
            else -> "Code"
        }
    }

@Composable
private fun Centre(why: String) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(why, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Connecting() {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator()
        Text("Connecting to Jarvis…", Modifier.padding(top = 16.dp).testTag("connecting"))
    }
}

/** Jarvis could not be asked: the last view, with why. */
@Composable
private fun AwayColumn(last: CodeView?, why: String) {
    Column(Modifier.fillMaxSize()) {
        Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp).testTag("jarvis-away"))
        if (last != null) MessageList(last.messages, Modifier.weight(1f))
    }
}

/** No session is open on the PC: the saved ones to read, and control. */
@Composable
private fun NoSessionColumn(screen: CodeScreenState.NoSession, now: Long, actions: CodeActions) {
    Column(Modifier.fillMaxSize()) {
        Text("No Code session is open on the PC.", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp).testTag("no-session"))
        SessionList(screen.sessions, Modifier.weight(1f), actions::read)
        Column(Modifier.padding(16.dp)) { ControlRow(screen.control, now, actions) }
    }
}

@Composable
private fun LiveColumn(ui: CodeUi, view: CodeView, now: Long, actions: CodeActions) {
    val canDrive = view.control.canDrive(now)
    Column(Modifier.fillMaxSize()) {
        if (view.stale) Text("Showing the last thing Jarvis said.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp).testTag("stale"))
        SessionBar(view)
        view.waiting?.let { WaitingCard(it, canDrive, ui.sending, actions) }
        MessageList(view.messages, Modifier.weight(1f))
        ControlBar(view, canDrive, now, ui, actions)
    }
}

/** The session's name, project and state: what this screen is about. */
@Composable
private fun SessionBar(view: CodeView) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(view.title.ifBlank { "No session open" }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("session-title"))
            val details = buildString {
                if (view.project.isNotBlank()) append(view.project)
                if (view.model.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(view.model)
                }
                if (view.mode != CodeModes.ASK) {
                    if (isNotEmpty()) append(" · ")
                    append(view.mode)
                }
            }
            if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (view.busy) Text("Working…", style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag("busy"))
        if (view.queued > 0) Text("${view.queued} queued", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 8.dp).testTag("queued"))
    }
}

/** Where the agent's commands are cut: Jarvis makes a command one line of at most 80 characters (spec part 2). */
private const val COMMAND_CUT = 80

/**
 * What the agent is waiting for (spec 3.6). An approval offers Approve and Deny but never "always": always-allow is for
 * the PC only. A question offers its choices, or a box to type one. Nothing can be answered until control is on.
 */
@Composable
private fun WaitingCard(waiting: WireWaiting, canDrive: Boolean, sending: Boolean, actions: CodeActions) {
    val enabled = canDrive && !sending
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.padding(16.dp)) {
            when (waiting.kind) {
                CodeWaitingKinds.APPROVAL -> {
                    Text("Waiting for your approval", style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag("waiting-approval"))
                    Text("Wants to use ${waiting.tool}", style = MaterialTheme.typography.titleSmall)
                    if (waiting.summary.isNotBlank()) Text(waiting.summary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("approval-summary"))
                    if (waiting.approval == CodeApprovals.COMMAND && waiting.summary.length >= COMMAND_CUT) {
                        Text("(Cut short here; the whole command is on the PC.)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("approval-cut"))
                    }
                    waiting.diff?.takeIf { it.isNotBlank() }?.let { Scrolling(it, "approval-diff") }
                    waiting.text?.takeIf { it.isNotBlank() && it != waiting.summary }?.let { Scrolling(it, "approval-text") }
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { actions.decide(waiting, true) }, enabled = enabled, modifier = Modifier.testTag("approve")) { Text("Approve") }
                        OutlinedButton(onClick = { actions.decide(waiting, false) }, enabled = enabled, modifier = Modifier.testTag("deny")) { Text("Deny") }
                    }
                    if (!canDrive) Hint(CodeWords.TURN_ON_CONTROL)
                }
                CodeWaitingKinds.QUESTION -> {
                    Text(waiting.question, style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("question"))
                    if (waiting.options.isEmpty()) {
                        var typed by remember(waiting.id) { mutableStateOf("") }
                        OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("answer-box"), enabled = enabled, placeholder = { Text("Your answer") })
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { actions.answer(waiting.id, typed.trim()) }, enabled = enabled && typed.isNotBlank(), modifier = Modifier.testTag("answer-send")) { Text("Answer") }
                            OutlinedButton(onClick = { actions.answer(waiting.id, null) }, enabled = enabled, modifier = Modifier.testTag("skip")) { Text("Skip") }
                        }
                    } else {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            waiting.options.forEach { option ->
                                OutlinedButton(onClick = { actions.answer(waiting.id, option) }, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("option")) { Text(option) }
                            }
                            OutlinedButton(onClick = { actions.answer(waiting.id, null) }, enabled = enabled, modifier = Modifier.testTag("skip")) { Text("Skip") }
                        }
                    }
                    if (!canDrive) Hint(CodeWords.TURN_ON_CONTROL)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp).testTag("control-hint"))
}

/** Long monospace text (a diff, a plan) that scrolls inside a bounded box. */
@Composable
private fun Scrolling(text: String, tag: String) {
    Box(Modifier.fillMaxWidth().heightIn(max = 240.dp).padding(top = 8.dp).verticalScroll(rememberScrollState())) {
        Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag(tag))
    }
}

/** The second tap for an approval that runs something on the PC: it shows what will run, once more. */
@Composable
private fun ConfirmApproval(confirm: ApprovalConfirm, actions: CodeActions) {
    val what = when (confirm.kind) {
        CodeApprovals.COMMAND -> "command"
        CodeApprovals.WEB -> "web request"
        else -> "extension"
    }
    AlertDialog(
        onDismissRequest = actions::cancelConfirm,
        title = { Text("Approve this $what?", Modifier.testTag("confirm-title")) },
        text = {
            Column {
                Text(confirm.tool, style = MaterialTheme.typography.labelMedium)
                if (confirm.summary.isNotBlank()) Text(confirm.summary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("confirm-summary"))
                Text("It runs on the PC.", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { Button(onClick = actions::confirmApprove, modifier = Modifier.testTag("confirm-approve")) { Text("Approve") } },
        dismissButton = { OutlinedButton(onClick = actions::cancelConfirm, modifier = Modifier.testTag("confirm-cancel")) { Text("Cancel") } }
    )
}

/** "Let this phone control Jarvis for N minutes?" (spec 3.5): control starts only when the owner says yes. */
@Composable
private fun ArmQuestion(control: CodeControlState, actions: CodeActions) {
    AlertDialog(
        onDismissRequest = actions::cancelArm,
        title = { Text(CodeWords.armPrompt(control.defaultMinutes), Modifier.testTag("arm-question")) },
        text = { Text("It ends by itself, and you can turn it off at any time. A phone can never choose \"always allow\".") },
        confirmButton = { Button(onClick = { actions.arm(null) }, modifier = Modifier.testTag("arm-confirm")) { Text("Turn on") } },
        dismissButton = { OutlinedButton(onClick = actions::cancelArm, modifier = Modifier.testTag("arm-cancel")) { Text("Cancel") } }
    )
}

/**
 * The message box and Stop, once control is on; otherwise a line saying so. The arm control is always beneath (spec 3.5):
 * a phone that may only watch gets no arm button at all.
 */
@Composable
private fun ControlBar(view: CodeView, canDrive: Boolean, now: Long, ui: CodeUi, actions: CodeActions) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        if (canDrive) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = ui.draft,
                    onValueChange = actions::draftChanged,
                    modifier = Modifier.weight(1f).testTag("message-box"),
                    placeholder = { Text("Ask Jarvis…") },
                    enabled = !ui.sending
                )
                Button(onClick = actions::send, enabled = ui.draft.isNotBlank() && !ui.sending, modifier = Modifier.testTag("send")) { Text("Send") }
            }
        } else {
            Text(CodeWords.TURN_ON_CONTROL_TO_SEND, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("send-hint"))
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (view.busy && canDrive) OutlinedButton(onClick = actions::stop, enabled = !ui.sending, modifier = Modifier.testTag("stop")) { Text("Stop") }
            ControlRow(view.control, now, actions)
        }
    }
}

/** The arm switch: ask for control, say how long is left, and turn it off again. */
@Composable
private fun ControlRow(control: CodeControlState, now: Long, actions: CodeActions) {
    if (!control.allowed) {
        Text("Watch only", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("watch-only"))
        return
    }
    val left = control.minutesLeft(now)
    if (control.canDrive(now)) {
        Text(if (left != null) "Controlling · $left min left" else "Controlling", style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag("armed"))
        OutlinedButton(onClick = actions::disarm, modifier = Modifier.testTag("disarm")) { Text("Turn off") }
    } else {
        Button(onClick = actions::askArm, modifier = Modifier.testTag("arm")) { Text("Let this phone control") }
    }
}

/** What the screen can ask for. */
interface CodeActions {
    fun draftChanged(text: String)
    fun send()
    fun decide(waiting: WireWaiting, approve: Boolean)
    fun confirmApprove()
    fun cancelConfirm()
    fun answer(questionId: String, text: String?)
    fun stop()
    fun askArm()
    fun cancelArm()
    fun arm(minutes: Int? = null)
    fun disarm()
    fun messageShown()
    fun openSessions()
    fun closeSessions()
    fun back()
    fun read(row: com.edith.app.code.feed.CodeSessionRow)
    fun loadOlder()
    fun openOnPc(id: String)
}
