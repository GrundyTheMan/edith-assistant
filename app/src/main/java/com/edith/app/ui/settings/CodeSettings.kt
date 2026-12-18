package com.edith.app.ui.settings

import com.edith.app.di.viewModelFactory

/**
 * The Code entry's view model, made from the app's container (the shared class has no factory: Android makes it its own way,
 * the iPhone in `MainViewController`). The view model and the section itself live in `:ui` now, so both platforms share them.
 */
val CodeEntryViewModelFactory = viewModelFactory { c, _ -> CodeEntryViewModel { c.accounts.jarvisConnection() } }
