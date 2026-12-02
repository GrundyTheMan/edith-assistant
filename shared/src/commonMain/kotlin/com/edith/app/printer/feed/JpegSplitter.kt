package com.edith.app.printer.feed

/**
 * Cuts a run of JPEG pictures that follow each other with nothing in between into single pictures. This is what the iPhone's networking hands over when Jarvis's
 * camera stream is `multipart/x-mixed-replace`: the system takes the part headers away itself and passes on only the pictures. A picture ends at its end marker
 * (FF D9), but that byte pair can also sit inside a picture (a thumbnail in a header), so the splitter walks the picture's segments by their lengths and only
 * looks for the end marker where one can really be.
 */
class JpegSplitter(private val maxPicture: Int = MjpegReader.MAX_FRAME) {
    private var buf = ByteArray(64 * 1024)
    private var n = 0
    private var scan = 0
    private var inData = false   // inside the compressed picture data after a start-of-scan segment

    /** Adds [len] bytes of [data]; every picture that is now whole goes to [out]. Throws [MjpegReader.Broken] when the bytes are not a JPEG. */
    fun add(data: ByteArray, len: Int, out: (ByteArray) -> Unit) {
        if (n + len > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + len))
        data.copyInto(buf, n, 0, len)
        n += len
        if (n > maxPicture) throw MjpegReader.Broken("A picture over $maxPicture bytes is not one Edith will take.")
        while (step(out)) Unit
    }

    /** One move along the picture; false when more bytes are needed. */
    private fun step(out: (ByteArray) -> Unit): Boolean {
        if (scan == 0) {
            if (n < 2) return false
            if (buf[0] != FF || buf[1] != SOI) throw MjpegReader.Broken("The stream is not made of pictures.")
            scan = 2
        }
        if (inData) {
            var i = scan
            while (i < n && buf[i] != FF) i++
            if (i + 1 >= n) { scan = i; return false }
            val m = buf[i + 1]
            return when {
                m == ZERO || (m >= RST0 && m <= RST7) -> { scan = i + 2; true }
                m == FF -> { scan = i + 1; true }   // a filler byte
                else -> { inData = false; scan = i; true }
            }
        }
        if (scan + 2 > n) return false
        if (buf[scan] != FF) throw MjpegReader.Broken("The picture's data is damaged.")
        val m = buf[scan + 1]
        when {
            m == FF -> scan++
            m == EOI -> {
                val end = scan + 2
                out(buf.copyOf(end))
                buf.copyInto(buf, 0, end, n)
                n -= end; scan = 0; inData = false
            }
            m == TEM || (m >= RST0 && m <= SOI) -> scan += 2
            else -> {
                if (scan + 4 > n) return false
                val size = ((buf[scan + 2].toInt() and 0xFF) shl 8) or (buf[scan + 3].toInt() and 0xFF)
                if (size < 2) throw MjpegReader.Broken("The picture's data is damaged.")
                if (scan + 2 + size > n) return false
                scan += 2 + size
                if (m == SOS) inData = true
            }
        }
        return true
    }

    private companion object {
        const val FF: Byte = -1
        const val SOI: Byte = -40   // D8
        const val EOI: Byte = -39   // D9
        const val SOS: Byte = -38   // DA
        const val ZERO: Byte = 0
        const val TEM: Byte = 1
        const val RST0: Byte = -48  // D0
        const val RST7: Byte = -41  // D7
    }
}
