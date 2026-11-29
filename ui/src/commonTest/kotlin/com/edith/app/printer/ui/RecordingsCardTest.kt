package com.edith.app.printer.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.printer.feed.Recording
import com.edith.app.printer.feed.RecordingList
import com.edith.app.printer.ui.cards.RecordingsCard
import com.edith.app.ui.theme.EdithTheme
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan A5: the Recordings card lists, asks before it downloads, and says why when Jarvis cannot read any. */
@OptIn(ExperimentalTestApi::class)
class RecordingsCardTest {
    private val now = 1_800_000_000_000L
    private val cube = Recording("timelapse/cube.mp4", "cube.mp4", "Cube", size = 48_000_000, time = now - 3_600_000)
    private val frames = Recording("camera/jpeg/vase", "vase", "Vase", size = 10, time = now - 7_200_000, frames = 120)

    @Test fun savingAsksWithTheSizeFirstAndDownloadsOnlyAfterYes() = runComposeUiTest {
        val saved = mutableListOf<String>()
        setContent { EdithTheme { RecordingsCard(RecordingsUi(list = RecordingList(recordings = listOf(cube))), now, TimeZone.UTC, {}, { saved += it }, {}) } }
        onNodeWithTag("recording-save").performClick()
        onNodeWithTag("recording-warning").assertIsDisplayed()
        assertEquals(emptyList(), saved)
        onNodeWithTag("recording-confirm").performClick()
        assertEquals(listOf("timelapse/cube.mp4"), saved)
    }

    @Test fun aFrameSetHasNoSaveButton() = runComposeUiTest {
        setContent { EdithTheme { RecordingsCard(RecordingsUi(list = RecordingList(recordings = listOf(frames))), now, TimeZone.UTC, {}, {}, {}) } }
        onNodeWithTag("recording-row").assertIsDisplayed()
        assertEquals(0, onAllNodesWithTag("recording-save").fetchSemanticsNodes().size)
    }

    @Test fun notSetUpShowsJarvisWords() = runComposeUiTest {
        setContent { EdithTheme { RecordingsCard(RecordingsUi(list = RecordingList(sshError = "Recordings aren't set up.")), now, TimeZone.UTC, {}, {}, {}) } }
        onNodeWithTag("recordings-ssh-error").assertIsDisplayed()
    }

    @Test fun whileOneDownloadsItShowsProgressInsteadOfSave() = runComposeUiTest {
        setContent { EdithTheme { RecordingsCard(RecordingsUi(list = RecordingList(recordings = listOf(cube)), downloading = cube.path), now, TimeZone.UTC, {}, {}, {}) } }
        onNodeWithTag("recording-downloading").assertIsDisplayed()
        assertEquals(0, onAllNodesWithTag("recording-save").fetchSemanticsNodes().size)
    }
}
