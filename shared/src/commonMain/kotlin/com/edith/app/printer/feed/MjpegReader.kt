package com.edith.app.printer.feed

import io.ktor.utils.io.ByteReadChannel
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

    suspend fun read(channel: ByteReadChannel, onFrame: suspend (ByteArray) -> Unit) {
        while (true) {
            val length = nextPartLength(channel) ?: return
            if (length <= 0 || length > MAX_FRAME) throw Broken("A picture of $length bytes is not one Edith will take.")
            val frame = try { channel.readByteArray(length) } catch (e: Exception) { return }   // the stream ended inside a picture: that picture is dropped
            onFrame(frame)
        }
    }

    /** Skips to the next part's headers and returns its `Content-Length`; null when the stream has ended. */
    private suspend fun nextPartLength(channel: ByteReadChannel): Int? {
        var length: Int? = null
        var inHeaders = false
        while (true) {
            val line = channel.readLine() ?: return null
            when {
                line.startsWith("--") -> { inHeaders = true; length = null }
                !inHeaders -> Unit   // anything between parts (the empty line after a picture)
                line.isEmpty() -> if (length != null) return length else inHeaders = false
                line.startsWith("Content-Length:", ignoreCase = true) -> length = line.substringAfter(':').trim().toIntOrNull()
            }
        }
    }
}
