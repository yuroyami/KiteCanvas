/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/**
 * A Skia bitmap that takes each frame with `installPixels`.
 *
 * The bitmap is immutable between installs, so Compose shares its pixels at draw time and does not copy them.
 */
internal actual class LiveImagePlatform actual constructor(
    actual val width: Int,
    actual val height: Int,
    opaque: Boolean,
) {
    private val info = ImageInfo(width, height, ColorType.N32, if (opaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL)
    private val skiaBitmap = Bitmap()

    // The Compose wrapper reads the size of the bitmap, so the bitmap has one before the first install.
    init {
        check(skiaBitmap.setImageInfo(info)) { "Skia cannot make a ${width}x$height bitmap" }
    }

    actual val image: ImageBitmap = skiaBitmap.asComposeImageBitmap()

    actual fun install(source: PixelBuffer) {
        check(skiaBitmap.installPixels(info, source.bytes, width * 4)) { "Skia refused the pixels of $source" }
        skiaBitmap.setImmutable()
    }

    actual fun close() {
        skiaBitmap.close()
    }
}

internal actual fun newStagingBuffer(width: Int, height: Int, opaque: Boolean): StagingBuffer {
    val layout = if (ColorType.N32 == ColorType.BGRA_8888) PixelLayout.BgraBytes else PixelLayout.RgbaBytes
    val buffer = PixelBuffer.allocate(width, height, layout, if (opaque) AlphaKind.Opaque else AlphaKind.Premultiplied)
    return StagingBuffer(buffer, buffer)
}

// Skia needs alpha 255 in an opaque bitmap. Both N32 byte orders keep alpha in the fourth byte.
internal actual fun StagingBuffer.prepareFilled() {
    if (installSource.alphaKind != AlphaKind.Opaque) return
    val bytes = installSource.bytes
    for (i in 3..<bytes.size step 4) bytes[i] = -1
}
