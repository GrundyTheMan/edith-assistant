package com.edith.app.printer.feed

import com.edith.app.jarvis.feedJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Found on the owner's iPhone: the printer's History and Maintenance cards said "Jarvis answered something Edith didn't expect." Moonraker's times are
 * seconds with a fraction, and a Jarvis from before the fix sent them times 1000 unrounded (`1764000000728.9`); a plain `Long` refuses a fraction.
 */
class PrinterFeedFractionalTimesTest {
    private val job = """{"id":"1","filename":"a.gcode","title":"a","status":"completed","start":1764000000728.9,"end":1764000900123.4,"printDuration":900.4,"filamentUsed":1234.5}"""

    @Test
    fun `a history whose times have fractions is read, rounded to the millisecond`() {
        val a = feedJson.decodeFromString(HistoryAnswer.serializer(), """{"jobs":[$job],"totals":{"jobs":966,"printTime":1.0,"filamentUsed":2.0,"longestPrint":3.0}}""")
        assertEquals(1764000000729L, a.jobs[0].start)
        assertEquals(1764000900123L, a.jobs[0].end)
        assertEquals(966, a.totals.jobs)
    }

    @Test
    fun `whole times are read as they were, and a job still running has no end`() {
        val a = feedJson.decodeFromString(
            HistoryAnswer.serializer(),
            """{"jobs":[{"id":"2","filename":"b.gcode","status":"in_progress","start":1764000000000,"printDuration":1.0,"filamentUsed":0.0}]}""",
        )
        assertEquals(1764000000000L, a.jobs[0].start)
        assertNull(a.jobs[0].end)
    }

    @Test
    fun `maintenance is read when a lost print has a fractional start`() {
        val a = feedJson.decodeFromString(
            TrackingAnswer.serializer(),
            """{"tracking":{},"maintenance":[],"insights":{"finished":1,"months":[],"weekdays":[],"lost":[${job.replace("completed", "cancelled")}]},"totals":{"printSeconds":1.0},"tasks":[]}""",
        )
        assertEquals(1764000000729L, a.insights.lost[0].start)
    }

    @Test
    fun `console lines, files, the queue and recordings with fractional times are read`() {
        val c = feedJson.decodeFromString(ConsoleAnswer.serializer(), """{"lines":[{"seq":1,"time":1764000000728.9,"text":"ok","kind":"response"}],"seq":1}""")
        assertEquals(1764000000729L, c.lines[0].time)

        val f = feedJson.decodeFromString(PrinterFile.serializer(), """{"path":"a.gcode","size":10,"modified":1764000000728.9}""")
        assertEquals(1764000000729L, f.modified)

        val q = feedJson.decodeFromString(QueueJob.serializer(), """{"id":"1","filename":"a.gcode","title":"a","added":1764000000728.4}""")
        assertEquals(1764000000728L, q.added)

        val r = feedJson.decodeFromString(Recording.serializer(), """{"path":"t/x.mp4","name":"x.mp4","size":5,"time":1764000000728.9}""")
        assertEquals(1764000000729L, r.time)
    }
}
