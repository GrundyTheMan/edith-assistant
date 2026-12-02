package com.edith.app.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image

// makeFromEncoded alone only wraps the bytes: the picture would be decoded later, while it is drawn, on the thread that draws the screen. Making it a bitmap here
// does the decoding on the caller's (background) thread, so drawing a new picture is cheap.
actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? = runCatching {
    val encoded = Image.makeFromEncoded(bytes)
    Image.makeFromBitmap(Bitmap.makeFromImage(encoded)).toComposeImageBitmap()
}.getOrNull()
