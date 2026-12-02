package com.edith.app.printer.feed

import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Pictures with nothing between them: what the iPhone's networking hands over for Jarvis's camera stream. */
class JpegSplitterTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** A small picture shaped like a real one: a header segment that holds an end-marker byte pair (as a thumbnail does), a scan with stuffed bytes and a restart marker. */
    private fun picture(tag: Int): ByteArray =
        b(0xFF, 0xD8) + b(0xFF, 0xE1, 0x00, 0x08, 0x01, 0xFF, 0xD9, 0x02, 0x03, 0x04) +
            b(0xFF, 0xDA, 0x00, 0x04, 0x00, 0x00) + b(tag, 0xFF, 0x00, 0x11, 0xFF, 0xD0, 0x22, 0xFF, 0xFF, 0x33) + b(0xFF, 0xD9)

    private fun split(bytes: ByteArray, step: Int): List<ByteArray> {
        val s = JpegSplitter()
        val got = mutableListOf<ByteArray>()
        var i = 0
        while (i < bytes.size) { val n = minOf(step, bytes.size - i); s.add(bytes.copyOfRange(i, i + n), n) { got += it }; i += n }
        return got
    }

    @Test fun `pictures come out whole whatever the size of the pieces they arrive in`() {
        val a = picture(1); val c = picture(2); val d = picture(3)
        for (step in listOf(1, 2, 3, 7, 64, 10_000)) {
            val got = split(a + c + d, step)
            assertEquals(3, got.size, "step $step")
            assertTrue(a.contentEquals(got[0]) && c.contentEquals(got[1]) && d.contentEquals(got[2]), "step $step")
        }
    }

    @Test fun `an end marker inside a header does not end the picture`() {
        val got = split(picture(5), 1000)
        assertEquals(1, got.size)
        assertEquals(picture(5).size, got[0].size)
    }

    @Test fun `a picture that is cut off is not handed on`() { assertEquals(0, split(picture(1).copyOf(20), 5).size) }

    @Test fun `bytes that are not a picture are refused`() { assertFailsWith<MjpegReader.Broken> { split(b(1, 2, 3, 4), 4) } }

    @Test fun `the reader takes a stream of bare pictures`() = runTest {
        val a = picture(1); val c = picture(2)
        val got = mutableListOf<ByteArray>()
        MjpegReader.read(ByteReadChannel(a + c)) { got += it }
        assertEquals(2, got.size)
        assertTrue(a.contentEquals(got[0]) && c.contentEquals(got[1]))
    }
}
