package com.edith.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.edith.app.code.ui.CodeContent
import com.edith.app.code.ui.CodeViewModel

/**
 * The iPhone's Code screen (C77, Remote Control): the shared [CodeContent]. It asks Jarvis only while it is on screen, so the view model
 * attaches when the page opens and detaches when it closes. The way in and out are the host's: Settings → Code opens it, its own back
 * arrow leaves it, and a tap on a Code push opens it on the session the push names (`MainViewController` wires both).
 */
@Composable
fun IosCodeScreen(vm: CodeViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    DisposableEffect(vm) {
        vm.attach()
        onDispose { vm.detach() }
    }
    CodeContent(ui, vm, onBack = onBack)
}