package com.edith.app.printer.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.geometry.Offset
import com.edith.app.printer.feed.Connections
import com.edith.app.printer.feed.PrinterCamera
import com.edith.app.printer.feed.PrinterCommand
import com.edith.app.printer.feed.PrinterScreenState
import com.edith.app.printer.feed.PrinterState
import com.edith.app.printer.feed.StateAnswer
import com.edith.app.printer.ui.cards.CameraCard
import com.edith.app.printer.ui.cards.ControlsCtx
import com.edith.app.ui.theme.EdithTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan A6: a tap on the printer's screen picture is a `screenTap` in the printer's own pixels, only while Controls are on. */
@OptIn(ExperimentalTestApi::class)
class ScreenTapCardTest {
    private val now = 1_800_000_000_000L
    private val screen = PrinterCamera("screen", "Printer screen", aspect = 800.0 / 480.0)
    private val webcam = PrinterCamera("video", "Camera")
    private val state = PrinterState(connection = Connections.READY, cameras = listOf(screen))

    private fun ui() = PrinterUi(PrinterScreenState.Live(StateAnswer(rev = 1, state = state), now, 0), "AD5X", emptySet(), null, now, kotlinx.datetime.TimeZone.UTC)

    private fun ctx(armed: Boolean, may: Boolean = true, busy: Boolean = false, sent: MutableList<PrinterCommand>) =
        ControlsCtx(ui(), ControlUi(mayControl = may, armed = armed, busy = busy)) { sent += it }

    private fun showing(ctx: ControlsCtx?, camera: PrinterCamera = screen, cameraUi: CameraUi = CameraUi(cameraId = "screen")) = @androidx.compose.runtime.Composable {
        CameraCard(state.copy(cameras = listOf(camera)), cameraUi, {}, ctx)
    }

    @Test fun aTapWithControlsOnSendsAScreenTapInThePrintersPixels() = runComposeUiTest {
        val sent = mutableListOf<PrinterCommand>()
        val content = showing(ctx(armed = true, sent = sent))
        setContent { EdithTheme { content() } }
        onNodeWithTag("screen-tap-area").performTouchInput { click(Offset(width / 2f, height / 2f)) }
        val tap = sent.single() as PrinterCommand.ScreenTap
        assertEquals(true, tap.x in 399..401 && tap.y in 239..241, "$tap")
        onNodeWithTag("screen-tap-mark").assertIsDisplayed()
    }

    @Test fun withControlsOffATapSendsNothingAndTheNoteSaysWhy() = runComposeUiTest {
        val sent = mutableListOf<PrinterCommand>()
        val content = showing(ctx(armed = false, sent = sent))
        setContent { EdithTheme { content() } }
        onNodeWithTag("screen-tap-area").performTouchInput { click(Offset(width / 2f, height / 2f)) }
        assertEquals(0, sent.size)
        onNodeWithTag("screen-tap-note").assertIsDisplayed()
        assertEquals(0, onAllNodesWithTag("screen-tap-mark").fetchSemanticsNodes().size)
    }

    @Test fun whileACommandIsInFlightATapSendsNothing() = runComposeUiTest {
        val sent = mutableListOf<PrinterCommand>()
        val content = showing(ctx(armed = true, busy = true, sent = sent))
        setContent { EdithTheme { content() } }
        onNodeWithTag("screen-tap-area").performTouchInput { click(Offset(width / 2f, height / 2f)) }
        assertEquals(0, sent.size)
    }

    @Test fun aLookOnlyPhoneAndAWebcamHaveNoTapArea() = runComposeUiTest {
        val sent = mutableListOf<PrinterCommand>()
        val lookOnly = showing(ctx(armed = true, may = false, sent = sent))
        setContent { EdithTheme { lookOnly() } }
        assertEquals(0, onAllNodesWithTag("screen-tap-area").fetchSemanticsNodes().size)
    }

    @Test fun aWebcamIsNeverTappable() = runComposeUiTest {
        val sent = mutableListOf<PrinterCommand>()
        val content = showing(ctx(armed = true, sent = sent), webcam, CameraUi(cameraId = "video"))
        setContent { EdithTheme { content() } }
        assertEquals(0, onAllNodesWithTag("screen-tap-area").fetchSemanticsNodes().size)
    }
}
