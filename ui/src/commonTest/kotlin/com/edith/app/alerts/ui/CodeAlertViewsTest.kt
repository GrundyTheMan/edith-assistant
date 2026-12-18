package com.edith.app.alerts.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.alerts.CodeAlertKind
import com.edith.app.ui.theme.EdithTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** C77: the Code alert switches in Settings (desktop and iPhone simulator). */
@OptIn(ExperimentalTestApi::class)
class CodeAlertViewsTest {
    @Test fun anApprovalAndAQuestionStartOnTheOthersOff() = runComposeUiTest {
        setContent { EdithTheme { CodeAlertSwitches(CodeAlertKind.defaults, { _, _ -> }) } }
        onNodeWithTag("code-alert-approval").assertIsOn()
        onNodeWithTag("code-alert-question").assertIsOn()
        onNodeWithTag("code-alert-done").assertIsOff()
        onNodeWithTag("code-alert-failed").assertIsOff()
    }

    @Test fun aSwitchReportsItsKindAndTheNewValue() = runComposeUiTest {
        val changes = mutableListOf<Pair<CodeAlertKind, Boolean>>()
        setContent { EdithTheme { CodeAlertSwitches(CodeAlertKind.defaults, { k, v -> changes += k to v }) } }
        onNodeWithTag("code-alert-done").performClick()
        onNodeWithTag("code-alert-approval").performClick()
        assertEquals(listOf(CodeAlertKind.Done to true, CodeAlertKind.Approval to false), changes)
    }
}
