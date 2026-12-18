package com.edith.app.code.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.edith.app.di.viewModelFactory

/** The Code screen's view model, made from the app's container (the shared class has no factory: the iPhone makes it its own way). */
val CodeViewModelFactory = viewModelFactory { c, _ -> CodeViewModel(c.codeSession) }

/**
 * Android's Code screen (C77): the shared [CodeContent]. It asks Jarvis only while it is on screen, so a phone that has
 * left the screen stops the long poll rather than holding a request open.
 */
@Composable
internal fun CodeScreen(onBack: () -> Unit, vm: CodeViewModel = viewModel(factory = CodeViewModelFactory)) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.attach() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.detach() }
    // Back inside the sessions pane goes up one step before it leaves the page.
    BackHandler(enabled = ui.browsing != null) { vm.back() }
    CodeContent(ui, vm, onBack = onBack)
}