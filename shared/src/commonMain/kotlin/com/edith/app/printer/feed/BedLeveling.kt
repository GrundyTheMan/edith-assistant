package com.edith.app.printer.feed

import kotlin.math.roundToLong

/** One instruction per bed screw (plan B1, ported from Jarvis's `printerLeveling.ts`): [turn] is whether it needs turning at all, [text] says what to do. */
data class ScrewStep(val name: String, val text: String, val turn: Boolean)

/** One bed check kept on the phone: when (ms since the epoch) and how far apart the screws' heights were (mm). */
data class LevelCheck(val at: Long, val spread: Double)

/**
 * What Klipper's `SCREWS_TILT_CALCULATE` result means as something to do ("turn the front left screw clockwise a quarter turn"), whether the bed is level enough,
 * and how the checks have gone. Pure. Jarvis keeps the same rules for the PC; they are small, so Edith keeps its own copy (Jarvis's rules are not served).
 */
object BedLeveling {
    /** The macro the helper runs. It homes and probes the bed, so Jarvis asks for a yes first and refuses it while a print runs. */
    const val MACRO = "SCREWS_TILT_CALCULATE"

    /** Minutes of a turn under which a screw is left alone (a twelfth of a turn is below what a hand can set). */
    const val LEAVE_MINUTES = 5
    const val KEEP_CHECKS = 20
    /** A second look within this long of the last one is the same check. */
    const val SAME_CHECK_MS = 60_000L

    /** Klipper gives a turn as "HH:MM": whole turns, then minutes of a clock face, 60 to a turn (00:15 is a quarter). Null when it cannot be read. */
    fun parseTurn(adjust: String): Pair<Int, Int>? {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(adjust.trim()) ?: return null
        val minutes = m.groupValues[2].toInt()
        return if (minutes < 60) m.groupValues[1].toInt() to minutes else null
    }

    private val fractions = mapOf(15 to "a quarter turn", 30 to "a half turn", 45 to "three quarters of a turn")

    /** The turn in words: "a quarter turn", "one full turn and a half turn", "10 minutes of a turn (10/60)". */
    fun turnWords(turns: Int, minutes: Int): String = buildList {
        if (turns > 0) add(if (turns == 1) "one full turn" else "$turns full turns")
        if (minutes > 0) add(fractions[minutes] ?: "$minutes minutes of a turn ($minutes/60)")
    }.joinToString(" and ")

    /** One instruction per screw. The base screw (the one the others are measured against) is never turned. */
    fun steps(screws: List<CalibrationScrew>): List<ScrewStep> = screws.map { s ->
        if (s.isBase) return@map ScrewStep(s.name, "is the one the others are set against: leave it", false)
        val m = Regex("^(CW|CCW)\\s+(\\S+)$").matchEntire(s.adjust.trim())
        val turn = m?.let { parseTurn(it.groupValues[2]) }
        when {
            m == null || turn == null -> ScrewStep(s.name, "no turn could be read from “${s.adjust}”", false)
            turn.first == 0 && turn.second < LEAVE_MINUTES -> ScrewStep(s.name, "is level enough: leave it", false)
            else -> ScrewStep(s.name, "turn ${if (m.groupValues[1] == "CW") "clockwise" else "anticlockwise"} ${turnWords(turn.first, turn.second)}", true)
        }
    }

    /** How far apart the screws' heights are, mm; null with fewer than two. */
    fun spreadOf(screws: List<CalibrationScrew>): Double? {
        if (screws.size < 2) return null
        val zs = screws.map { it.z }
        return round3(zs.max() - zs.min())
    }

    /** The saved checks made safe: nothing negative, absurd or repeated beyond the newest [KEEP_CHECKS]. */
    fun clean(raw: List<LevelCheck>): List<LevelCheck> = raw.filter { it.at > 0 && it.spread.isFinite() && it.spread >= 0 && it.spread < 100 }.takeLast(KEEP_CHECKS)

    /** The checks with a new one added; one close after the last replaces it, and only the newest [KEEP_CHECKS] stay. */
    fun add(checks: List<LevelCheck>, check: LevelCheck): List<LevelCheck> {
        val last = checks.lastOrNull()
        val base = if (last != null && check.at - last.at < SAME_CHECK_MS) checks.dropLast(1) else checks
        return (base + check).takeLast(KEEP_CHECKS)
    }

    /** Whether the bed is level enough, and how the latest check compares with the one before. */
    fun words(checks: List<LevelCheck>, steps: List<ScrewStep>): String {
        val now = checks.lastOrNull()
        val before = checks.getOrNull(checks.size - 2)
        val turning = steps.count { it.turn }
        val head = if (turning == 0) "The bed is level enough: nothing to turn." else "$turning screw${if (turning == 1) "" else "s"} to turn. Turn, then check again."
        if (now == null || before == null) return head
        val diff = round3(now.spread - before.spread)
        val trend = when {
            diff < 0 -> "better than last time (${num(before.spread)} mm apart then, ${num(now.spread)} mm now)"
            diff > 0 -> "worse than last time (${num(before.spread)} mm apart then, ${num(now.spread)} mm now)"
            else -> "the same as last time (${num(now.spread)} mm apart)"
        }
        return "$head It is $trend."
    }

    /** The kept checks as one line of text ("at:spread" pairs, comma between), for the phone's settings. */
    fun encode(checks: List<LevelCheck>): String = checks.joinToString(",") { "${it.at}:${it.spread}" }

    /** What [encode] wrote; anything that does not read is dropped. */
    fun decode(saved: String?): List<LevelCheck> = clean(
        saved.orEmpty().split(',').mapNotNull { part ->
            val bits = part.split(':')
            val at = bits.getOrNull(0)?.toLongOrNull()
            val spread = bits.getOrNull(1)?.toDoubleOrNull()
            if (bits.size == 2 && at != null && spread != null) LevelCheck(at, spread) else null
        },
    )

    private fun round3(v: Double): Double = (v * 1000).roundToLong() / 1000.0

    /** 0.2, not 0.200; 1, not 1.0. */
    fun num(v: Double): String {
        val r = round3(v)
        return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
    }
}
