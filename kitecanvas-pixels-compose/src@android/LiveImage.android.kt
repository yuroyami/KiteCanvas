/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.toAndroidBitmap

/** One mutable `ARGB_8888` bitmap that takes each frame with `toAndroidBitmap(reuse = bitmap)`. */
internal actual class LiveImagePlatform actual constructor(
    actual val width: Int,
    actual val height: Int,
    private val opaque: Boolean,
) {
    private val androidBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    actual val image: ImageBitmap = androidBitmap.asImageBitmap()

    actual fun install(source: PixelBuffer) {
        val result = source.toAndroidBitmap(reuse = androidBitmap)
        check(result === androidBitmap) { "toAndroidBitmap did not reuse the bitmap" }
        if (opaque) androidBitmap.setHasAlpha(false)
    }

    actual fun close() {
        androidBitmap.recycle()
    }
}

// Premultiplied and opaque RGBA bytes both take a byte-copy path of toAndroidBitmap on a device.
internal actual fun newStagingBuffer(width: Int, height: Int, opaque: Boolean): StagingBuffer {
    val buffer = PixelBuffer.allocate(width, height, PixelLayout.RgbaBytes, if (opaque) AlphaKind.Opaque else AlphaKind.Premultiplied)
    return StagingBuffer(buffer, buffer)
}

// toAndroidBitmap sets the alpha of an opaque buffer at install.
internal actual fun StagingBuffer.prepareFilled() {}
