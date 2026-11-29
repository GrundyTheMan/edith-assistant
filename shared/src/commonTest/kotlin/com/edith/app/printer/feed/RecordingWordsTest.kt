package com.edith.app.printer.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecordingWordsTest {
    private fun rec(name: String, title: String = "", size: Long = 0) = Recording(path = "timelapse/$name", name = name, title = title, size = size)

    @Test fun `a saved video is the recording name with mp4`() {
        assertEquals("cube.mp4", RecordingWords.fileName(rec("cube.mp4")))
        assertEquals("cube_01.mp4", RecordingWords.fileName(rec("cube_01.avi")))
    }

    @Test fun `characters a file name cannot hold are replaced and a path is cut to its name`() {
        assertEquals("a_b_c.mp4", RecordingWords.fileName(rec("a:b*c.mp4")))
        assertEquals("x.mp4", RecordingWords.fileName(rec("gcodes/video/x.avi")))
    }

    @Test fun `a recording without a name uses its title and then a plain word`() {
        assertEquals("Vase.mp4", RecordingWords.fileName(rec("", title = "Vase")))
        assertEquals("recording.mp4", RecordingWords.fileName(rec("")))
    }

    @Test fun `the row heading is the print title or else the file name`() {
        assertEquals("Cube", RecordingWords.title(rec("cube.mp4", title = "Cube")))
        assertEquals("cube.mp4", RecordingWords.title(rec("cube.mp4")))
    }

    @Test fun `the download warning names the size and mobile data`() {
        val w = RecordingWords.downloadWarning(rec("cube.mp4", size = 48_000_000))
        assertTrue(w.contains("48.0 MB"), w)
        assertTrue(w.contains("mobile data"), w)
    }
}
