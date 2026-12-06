/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.toAndroidBitmap

/** One mutable `ARGB_8888` bitmap that takes each frame with `toAndroidBitmap(reuse = bitmap)`. */
internal actual class LiveImagePlatform actual constructor(
    private val width: Int,
    private val height: Int,
    private val opaque: Boolean,
) {
    private val androidBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    init {
        // A new bitmap is transparent.
        if (opaque) {
            androidBitmap.eraseColor(Color.BLACK)
            androidBitmap.setHasAlpha(false)
        }
    }

    actual val image: ImageBitmap = androidBitmap.asImageBitmap()

    actual fun newStagingBuffer(): StagingBuffer {
        val bytes = ByteArray(width * height * 4)
        val kind = if (opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
        // Premultiplied and opaque RGBA bytes both take a byte-copy path of toAndroidBitmap on a device.
        // The opaque path sets alpha 255, so a producer that writes the buffer in place can write any alpha.
        val buffer = PixelBuffer.ofBytes(bytes, width, height, PixelLayout.RgbaBytes, kind)
        return StagingBuffer(buffer, buffer)
    }

    // toAndroidBitmap sets the alpha of an opaque buffer at install.
    actual fun prepareFilled(buffer: StagingBuffer) {}

    actual fun install(source: PixelBuffer) {
        val result = source.toAndroidBitmap(reuse = androidBitmap)
        check(result === androidBitmap) { "toAndroidBitmap did not reuse the bitmap" }
        if (opaque) androidBitmap.setHasAlpha(false)
    }

    actual fun close() {
        androidBitmap.recycle()
    }
}
