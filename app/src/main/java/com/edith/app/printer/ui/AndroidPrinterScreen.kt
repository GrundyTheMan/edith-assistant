package com.edith.app.printer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.edith.app.di.viewModelFactory
import kotlinx.io.asSource
import kotlinx.io.buffered

/** The Printer page's view model, made from the app's container (the shared class has no factory: the iPhone makes it its own way). */
val PrinterViewModelFactory = viewModelFactory { c, _ -> PrinterViewModel(c.printerSession, c.printerPrefs, c.clock) }

/** Android's Printer page (C39 part 8): the shared [PrinterContent] with Android's file picker (.gcode has no media type, so every file is offered) and 12/24-hour clock. It asks Jarvis only while it is on screen. */
@Composable
internal fun PrinterScreen(onBack: () -> Unit, onOpenPairing: () -> Unit, vm: PrinterViewModel = viewModel(factory = PrinterViewModelFactory)) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val controls by vm.controls.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.attach() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.detach() }
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val is24Hour = android.text.format.DateFormat.is24HourFormat(context)
    // .gcode has no media type of its own, so the picker shows every file; the name and size are checked after (PrinterUpload.problem).
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val picked = UploadPick.describe(context.contentResolver, uri)
            vm.data.chooseUpload(picked.name, picked.size) { context.contentResolver.openInputStream(uri)?.asSource()?.buffered() }
        }
    }
    // A downloaded recording is kept until the owner picks where to save it (the system "create document" picker); then the bytes are written there.
    var recording by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<ByteArray?>(null) }
    val saver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        val bytes = recording
        recording = null
        if (uri != null && bytes != null) scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } } }
    }
    androidx.compose.runtime.DisposableEffect(vm) {
        vm.data.onRecordingReady = { name, bytes -> recording = bytes; saver.launch(name); true }
        onDispose { vm.data.onRecordingReady = null }
    }
    PrinterContent(ui, is24Hour, vm.pageActions(onBack, onOpenPairing, pickUpload = { picker.launch(arrayOf("*/*")) }), cards, controls)
}
