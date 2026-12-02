package com.edith.app.printer.feed

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readByte
import io.ktor.utils.io.readByteArray
import io.ktor.utils.io.readLine

/**
 * Reads Jarvis's camera stream (spec 14.8): `multipart/x-mixed-replace; boundary=jarvisframe`, each part a few header lines (`Content-Type: image/jpeg`,
 * `Content-Length: n`), an empty line, then exactly n bytes of JPEG. Every picture is handed to [onFrame] as it arrives; the function ends when
 * the stream does (Jarvis closes it after ten minutes, or when the phone goes away). Nothing is kept: a picture that is not whole is never handed on.
 */
object MjpegReader {
    /** A single picture over this is refused: a camera frame is a few hundred kilobytes, and a damaged length must not allocate gigabytes. */
    const val MAX_FRAME = 8 * 1024 * 1024

    /** Why a stream could not be read on, when it did not just end. */
    class Broken(message: String) : Exception(message)

    /** What the last stream began with, for the line under the live camera ("how it starts" says which form the phone's networking handed over). */
    var note: String = ""

    suspend fun read(channel: ByteReadChannel, onFrame: suspend (ByteArray) -> Unit) {
        note = "stream: nothing yet"
        // The first byte tells the form: Jarvis's own parts start with "--"; the iPhone's networking takes the part headers away and hands over bare pictures (FF D8 ...).
        val first = try { channel.readByte() } catch (e: Exception) { return }
        note = "stream starts with ${(first.toInt() and 0xFF).toString(16)}"
        if (first == (-1).toByte()) { readBare(channel, first, onFrame); return }
        var carried: String? = "" + (first.toInt() and 0xFF).toChar()
        while (true) {
            val length = nextPartLength(channel, carried) ?: return
            carried = null
            if (length <= 0 || length > MAX_FRAME) throw Broken("A picture of $length bytes is not one Edith will take.")
            val frame = try { channel.readByteArray(length) } catch (e: Exception) { return }   // the stream ended inside a picture: that picture is dropped
            onFrame(frame)
        }
    }

    /** Pictures that follow each other with nothing between them. */
    private suspend fun readBare(channel: ByteReadChannel, first: Byte, onFrame: suspend (ByteArray) -> Unit) {
        val splitter = JpegSplitter()
        val pictures = mutableListOf<ByteArray>()
        splitter.add(byteArrayOf(first), 1) { pictures += it }
        val chunk = ByteArray(16 * 1024)
        var total = 1L
        while (true) {
            val got = try { channel.readAvailable(chunk, 0, chunk.size) } catch (e: Exception) { return }
            if (got < 0) return
            total += got
            splitter.add(chunk, got) { pictures += it }
            note = "stream of bare pictures, $total bytes"
            for (p in pictures) onFrame(p)
            pictures.clear()
        }
    }

    /** Skips to the next part's headers and returns its `Content-Length`; null when the stream has ended. [carried] is the start of the first line, already read. */
    private suspend fun nextPartLength(channel: ByteReadChannel, carried: String? = null): Int? {
        var length: Int? = null
        var inHeaders = false
        var pending = carried
        while (true) {
            val line = if (pending != null) { val rest = channel.readLine() ?: return null; (pending + rest).also { pending = null } } else channel.readLine() ?: return null
            when {
                line.startsWith("--") -> { inHeaders = true; length = null }
                !inHeaders -> Unit   // anything between parts (the empty line after a picture)
                line.isEmpty() -> if (length != null) return length else inHeaders = false
                line.startsWith("Content-Length:", ignoreCase = true) -> length = line.substringAfter(':').trim().toIntOrNull()
            }
        }
    }
}
