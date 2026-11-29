package com.edith.app.printer.feed

import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan B4: a History row gets the picture of the finished or failed event nearest its end, within ten minutes. */
class HistoryPicturesTest {
    private val minute = 60_000L
    private fun job(id: String, end: Long?) = HistoryJob(id = id, end = end)
    private fun event(kind: String, time: Long, picture: String?) = FeedEvent(seq = time, time = time, kind = kind, picture = picture)

    @Test fun `a job gets the picture of the event close to its end`() {
        val m = HistoryPictures.match(listOf(job("a", 1_000_000)), listOf(event("finished", 1_000_000 + 2 * minute, "11")))
        assertEquals(mapOf("a" to "11"), m)
    }

    @Test fun `an event too far away or of another kind gives nothing`() {
        val jobs = listOf(job("a", 1_000_000))
        assertEquals(emptyMap(), HistoryPictures.match(jobs, listOf(event("finished", 1_000_000 + 11 * minute, "11"))))
        assertEquals(emptyMap(), HistoryPictures.match(jobs, listOf(event("watch-problem", 1_000_000, "12"), event("paused", 1_000_000, "13"))))
        assertEquals(emptyMap(), HistoryPictures.match(jobs, listOf(event("finished", 1_000_000, null), event("failed", 1_000_000, " "))))
    }

    @Test fun `a job still running has no end and gets no picture`() {
        assertEquals(emptyMap(), HistoryPictures.match(listOf(job("a", null)), listOf(event("finished", 5, "1"))))
    }

    @Test fun `the nearest job gets the event and an event is never split between two jobs`() {
        val jobs = listOf(job("a", 1_000_000), job("b", 1_000_000 + 4 * minute))
        val m = HistoryPictures.match(jobs, listOf(event("failed", 1_000_000 + 3 * minute, "7")))
        assertEquals(mapOf("b" to "7"), m)
    }

    @Test fun `each of two prints finishing close together keeps its own picture`() {
        val jobs = listOf(job("a", 1_000_000), job("b", 1_000_000 + 6 * minute))
        val events = listOf(event("finished", 1_000_000 + 1 * minute, "1"), event("finished", 1_000_000 + 7 * minute, "2"))
        assertEquals(mapOf("a" to "1", "b" to "2"), HistoryPictures.match(jobs, events))
    }
}
