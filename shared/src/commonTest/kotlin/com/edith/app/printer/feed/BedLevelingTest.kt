package com.edith.app.printer.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Plan B1: the helper's words, the same rules as Jarvis's `printerLeveling`. */
class BedLevelingTest {
    private fun screw(name: String, adjust: String, z: Double = 1.0, base: Boolean = false) = CalibrationScrew(name, adjust, z, base)

    @Test fun `a turn reads as hours and minutes of a clock face`() {
        assertEquals(0 to 15, BedLeveling.parseTurn("00:15"))
        assertEquals(1 to 30, BedLeveling.parseTurn(" 01:30 "))
        assertNull(BedLeveling.parseTurn("00:75"))
        assertNull(BedLeveling.parseTurn("quarter"))
        assertNull(BedLeveling.parseTurn(""))
    }

    @Test fun `turns come out in plain words`() {
        assertEquals("a quarter turn", BedLeveling.turnWords(0, 15))
        assertEquals("a half turn", BedLeveling.turnWords(0, 30))
        assertEquals("one full turn and three quarters of a turn", BedLeveling.turnWords(1, 45))
        assertEquals("2 full turns", BedLeveling.turnWords(2, 0))
        assertEquals("10 minutes of a turn (10/60)", BedLeveling.turnWords(0, 10))
    }

    @Test fun `each screw gets one instruction and the base is left alone`() {
        val steps = BedLeveling.steps(
            listOf(screw("front_left", "base", base = true), screw("front_right", "CW 00:15"), screw("rear", "CCW 01:00"), screw("rear_left", "CW 00:03"), screw("odd", "wobble")),
        )
        assertEquals(listOf(false, true, true, false, false), steps.map { it.turn })
        assertEquals("turn clockwise a quarter turn", steps[1].text)
        assertEquals("turn anticlockwise one full turn", steps[2].text)
        assertEquals("is level enough: leave it", steps[3].text)
        assertEquals("no turn could be read from “wobble”", steps[4].text)
    }

    @Test fun `the spread is the highest minus the lowest screw`() {
        assertNull(BedLeveling.spreadOf(listOf(screw("a", "base", 1.0))))
        assertEquals(0.3, BedLeveling.spreadOf(listOf(screw("a", "base", 1.0), screw("b", "CW 00:10", 1.3), screw("c", "CW 00:05", 1.1)))!!, 0.0001)
    }

    @Test fun `a check close after the last replaces it and only twenty are kept`() {
        val one = BedLeveling.add(emptyList(), LevelCheck(1_000_000, 0.4))
        assertEquals(listOf(LevelCheck(1_030_000, 0.3)), BedLeveling.add(one, LevelCheck(1_030_000, 0.3)))
        var many = emptyList<LevelCheck>()
        for (i in 1..25) many = BedLeveling.add(many, LevelCheck(i * 120_000L, i / 10.0))
        assertEquals(20, many.size)
        assertEquals(6 * 120_000L, many.first().at)
    }

    @Test fun `the words say what to do and how it compares with last time`() {
        val turn = ScrewStep("a", "turn clockwise a quarter turn", true)
        val leave = ScrewStep("b", "is level enough: leave it", false)
        assertEquals("The bed is level enough: nothing to turn.", BedLeveling.words(emptyList(), listOf(leave)))
        assertEquals("1 screw to turn. Turn, then check again.", BedLeveling.words(emptyList(), listOf(turn, leave)))
        assertEquals(
            "2 screws to turn. Turn, then check again. It is better than last time (0.4 mm apart then, 0.2 mm now).",
            BedLeveling.words(listOf(LevelCheck(1, 0.4), LevelCheck(2, 0.2)), listOf(turn, turn)),
        )
        assertEquals(
            "The bed is level enough: nothing to turn. It is worse than last time (0.1 mm apart then, 0.3 mm now).",
            BedLeveling.words(listOf(LevelCheck(1, 0.1), LevelCheck(2, 0.3)), listOf(leave)),
        )
        assertEquals("The bed is level enough: nothing to turn. It is the same as last time (1 mm apart).", BedLeveling.words(listOf(LevelCheck(1, 1.0), LevelCheck(2, 1.0)), listOf(leave)))
    }

    @Test fun `saved checks round trip and bad ones are dropped`() {
        val kept = listOf(LevelCheck(1_700_000_000_000, 0.25), LevelCheck(1_700_000_100_000, 0.1))
        assertEquals(kept, BedLeveling.decode(BedLeveling.encode(kept)))
        assertEquals(emptyList(), BedLeveling.decode(null))
        assertEquals(listOf(LevelCheck(5, 0.5)), BedLeveling.decode("junk,5:0.5,6:-1,7:500,8:x,9"))
    }
}
