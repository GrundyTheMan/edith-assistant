package com.edith.app.printer.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.printer.feed.HistoryJob
import com.edith.app.printer.ui.cards.HistoryCard
import com.edith.app.ui.theme.EdithTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan B4: a History row has a Picture button only when Jarvis kept one, and the dialog says when it is gone. */
@OptIn(ExperimentalTestApi::class)
class HistoryPictureCardTest {
    private val now = 1_800_000_000_000L
    private val jobs = listOf(HistoryJob(id = "a", title = "Cube", end = now), HistoryJob(id = "b", title = "Old", end = now - 1))

    @Test fun onlyAJobWithAKeptPictureHasTheButtonAndItAsksForThatJob() = runComposeUiTest {
        val asked = mutableListOf<String>()
        setContent { EdithTheme { HistoryCard(HistoryUi(jobs = jobs, pictures = mapOf("a" to "41")), now, kotlinx.datetime.TimeZone.UTC, {}, null, { asked += it }, {}) } }
        assertEquals(2, onAllNodesWithTag("history-row").fetchSemanticsNodes().size)
        assertEquals(1, onAllNodesWithTag("history-picture").fetchSemanticsNodes().size)
        onNodeWithTag("history-picture").performClick()
        assertEquals(listOf("a"), asked)
    }

    @Test fun aPictureThatIsGoneShowsTheReasonInTheDialog() = runComposeUiTest {
        val shown = HistoryPictureUi("a", "Cube", loading = false, error = "Jarvis no longer keeps this picture.")
        setContent { EdithTheme { HistoryCard(HistoryUi(jobs = jobs, pictures = mapOf("a" to "41"), shown = shown), now, kotlinx.datetime.TimeZone.UTC, {}) } }
        onNodeWithTag("history-picture-error").assertIsDisplayed()
    }

    @Test fun withNoPicturesNoRowHasAButton() = runComposeUiTest {
        setContent { EdithTheme { HistoryCard(HistoryUi(jobs = jobs), now, kotlinx.datetime.TimeZone.UTC, {}) } }
        assertEquals(0, onAllNodesWithTag("history-picture").fetchSemanticsNodes().size)
    }
}
