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
    private val width: Int,
    private val height: Int,
    opaque: Boolean,
) {
    private val info = ImageInfo(width, height, ColorType.N32, if (opaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL)
    private val layout = if (ColorType.N32 == ColorType.BGRA_8888) PixelLayout.BgraBytes else PixelLayout.RgbaBytes
    private val kind = if (opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
    private val skiaBitmap = Bitmap()

    init {
        check(skiaBitmap.allocPixelsFlags(info, zeroPixels = true)) { "Skia cannot allocate a ${width}x$height bitmap" }
        // Opaque black. The zeroed pixels are already transparent.
        if (opaque) skiaBitmap.erase(OPAQUE_BLACK)
        skiaBitmap.setImmutable()
    }

    actual val image: ImageBitmap = skiaBitmap.asComposeImageBitmap()

    actual fun newStagingBuffer(): StagingBuffer {
        val buffer = PixelBuffer.ofBytes(ByteArray(width * height * 4), width, height, layout, kind)
        return StagingBuffer(buffer, buffer)
    }

    // Skia needs alpha 255 in an opaque bitmap. Both N32 byte orders keep alpha in the fourth byte.
    actual fun prepareFilled(buffer: StagingBuffer) {
        if (kind != AlphaKind.Opaque) return
        val bytes = buffer.installSource.bytes
        for (i in 3..<bytes.size step 4) bytes[i] = -1
    }

    actual fun install(source: PixelBuffer) {
        check(skiaBitmap.installPixels(info, source.bytes, width * 4)) { "Skia refused the pixels of $source" }
        skiaBitmap.setImmutable()
    }

    actual fun close() {
        skiaBitmap.close()
    }
}

private const val OPAQUE_BLACK: Int = -0x1000000
