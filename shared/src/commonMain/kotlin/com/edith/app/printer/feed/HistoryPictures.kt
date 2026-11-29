package com.edith.app.printer.feed

import kotlin.math.abs

/**
 * The picture Jarvis kept at the end of a print, for a History row (plan B4). Jarvis has no per-job picture route: the picture comes with the `finished` or `failed` event
 * of spec 16.4 (`GET /v1/printer/pictures/{id}`), so a job is matched to the event nearest its end time, the same rule as Jarvis's own page (within 10 minutes).
 * Jarvis keeps the last 50 events and pictures, so only the newest jobs have one. Pure.
 */
object HistoryPictures {
    /** How far a job's end time and its event's time may differ: the history's end time and the moment the picture was taken are not the same clock reading. */
    const val MATCH_MS = 10 * 60_000L

    /** Job id to picture id. An event is given to one job only (the nearest), and a job without an end time (still running) gets none. */
    fun match(jobs: List<HistoryJob>, events: List<FeedEvent>): Map<String, String> {
        val candidates = events.filter { (it.kind == "finished" || it.kind == "failed") && !it.picture.isNullOrBlank() }
        val used = HashSet<String>()
        val out = LinkedHashMap<String, String>()
        // The jobs closest to an event choose first, so one event is never split between two neighbouring jobs.
        val pairs = jobs.flatMap { j -> val end = j.end; if (end == null) emptyList() else candidates.filter { abs(it.time - end) <= MATCH_MS }.map { Triple(j, it, abs(it.time - end)) } }
            .sortedBy { it.third }
        for ((job, event, _) in pairs) {
            val picture = event.picture ?: continue
            if (job.id in out || picture in used) continue
            out[job.id] = picture
            used += picture
        }
        return out
    }
}
