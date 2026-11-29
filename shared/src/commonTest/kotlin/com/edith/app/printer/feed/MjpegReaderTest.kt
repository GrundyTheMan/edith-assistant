package com.edith.app.printer.feed

import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The camera stream as Jarvis sends it (spec 14.8): parts of `Content-Type`, `Content-Length`, an empty line and the picture. */
class MjpegReaderTest {
    private fun part(body: ByteArray, boundary: String = "--jarvisframe") =
        "$boundary\r\nContent-Type: image/jpeg\r\nContent-Length: ${body.size}\r\n\r\n".encodeToByteArray() + body + "\r\n".encodeToByteArray()

    private suspend fun frames(bytes: ByteArray): List<ByteArray> {
        val got = mutableListOf<ByteArray>()
        MjpegReader.read(ByteReadChannel(bytes)) { got += it }
        return got
    }

    @Test fun `two pictures come out whole and in order`() = runTest {
        val a = byteArrayOf(-1, -40, 1, 2, 3, -1, -39)
        val b = ByteArray(1000) { (it % 251).toByte() }
        val got = frames(part(a) + part(b))
        assertEquals(2, got.size)
        assertTrue(a.contentEquals(got[0]))
        assertTrue(b.contentEquals(got[1]))
    }

    @Test fun `a picture that holds the boundary text or line breaks is still read by its length`() = runTest {
        val tricky = "--jarvisframe\r\n\r\n".encodeToByteArray() + byteArrayOf(10, 13, 10)
        val got = frames(part(tricky) + part(byteArrayOf(5)))
        assertTrue(tricky.contentEquals(got[0]))
        assertEquals(2, got.size)
    }

    @Test fun `a stream that ends inside a picture drops that picture`() = runTest {
        val whole = part(byteArrayOf(1, 2, 3, 4))
        val cut = part(ByteArray(100) { 9 }).copyOf(80)
        assertEquals(1, frames(whole + cut).size)
    }

    @Test fun `an empty stream gives no pictures`() = runTest { assertEquals(0, frames(ByteArray(0)).size) }

    @Test fun `a length that is absurd is refused`() = runTest {
        val bad = "--jarvisframe\r\nContent-Length: 999999999\r\n\r\n".encodeToByteArray()
        assertFailsWith<MjpegReader.Broken> { frames(bad) }
    }

    @Test fun `header names are not case sensitive`() = runTest {
        val body = byteArrayOf(7, 7)
        val raw = "--jarvisframe\r\ncontent-length: 2\r\n\r\n".encodeToByteArray() + body + "\r\n".encodeToByteArray()
        assertTrue(body.contentEquals(frames(raw).single()))
    }
}
