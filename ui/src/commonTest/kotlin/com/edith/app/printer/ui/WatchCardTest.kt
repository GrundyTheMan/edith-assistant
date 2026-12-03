package com.edith.app.printer.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.printer.feed.WatchReview
import com.edith.app.printer.ui.cards.WatchCard
import com.edith.app.printer.ui.cards.watchVerdict
import com.edith.app.ui.theme.EdithTheme
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Print watch card (spec 16.10) lists the looks newest first, offers a tap for a picture not read yet, and says plainly when Jarvis keeps no history. */
@OptIn(ExperimentalTestApi::class)
class WatchCardTest {
    private val now = 1_800_000_000_000L
    private val ok = WatchReview(seq = 1, at = now - 600_000, status = "ok", reason = "The print looks fine.", picture = "a")
    private val bad = WatchReview(seq = 2, at = now - 300_000, status = "problem", reason = "Spaghetti under the nozzle.", picture = "b")

    @Test fun eachLookShowsItsWords() = runComposeUiTest {
        setContent { EdithTheme { WatchCard(WatchUi(reviews = listOf(ok, bad)), null, now, TimeZone.UTC, {}, {}) } }
        assertEquals(2, onAllNodesWithTag("watch-row").fetchSemanticsNodes().size)
        assertEquals(2, onAllNodesWithTag("watch-reason").fetchSemanticsNodes().size)
    }

    @Test fun aPictureNotReadYetHasAShowButtonThatAsksForIt() = runComposeUiTest {
        val asked = mutableListOf<String>()
        setContent { EdithTheme { WatchCard(WatchUi(reviews = listOf(bad)), null, now, TimeZone.UTC, {}, { asked += it }) } }
        onNodeWithTag("watch-show-picture").performClick()
        assertEquals(listOf("b"), asked)
    }

    @Test fun aJarvisWithoutAHistoryIsANote() = runComposeUiTest {
        setContent { EdithTheme { WatchCard(WatchUi(notServed = true), null, now, TimeZone.UTC, {}, {}) } }
        onNodeWithTag("watch-not-served").assertIsDisplayed()
    }

    @Test fun noLooksYetSaysSo() = runComposeUiTest {
        setContent { EdithTheme { WatchCard(WatchUi(reviews = emptyList()), null, now, TimeZone.UTC, {}, {}) } }
        onNodeWithTag("watch-empty").assertIsDisplayed()
    }

    @Test fun verdictsHaveWords() {
        assertEquals("Problem", watchVerdict("problem"))
        assertEquals("Looked fine", watchVerdict("ok"))
        assertEquals("Not sure", watchVerdict("unsure"))
    }
}
