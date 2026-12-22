/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:kotlin.jvm.JvmName("SkiaBitmaps")

package io.github.yuroyami.kitecanvas.pixels.skia

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.convertInto
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Pixmap
import org.jetbrains.skia.impl.use

// The largest band that the band path converts at one time: 256 KiB.
private const val BAND_BYTES: Int = 262_144

/**
 * Returns an immutable Skia bitmap with the pixels of this buffer. Copies the pixels.
 *
 * Skia copies the pixels into its own memory, so the buffer's array can change afterwards.
 * A [AlphaKind.Straight] or [AlphaKind.Premultiplied] buffer gives premultiplied pixels in the colour type
 * that Skia draws fastest on this platform, with [ColorAlphaType.PREMUL].
 * The bitmap has no colour space, which Skia reads as sRGB. An [AlphaKind.Opaque] buffer gives
 * [ColorAlphaType.OPAQUE] with alpha 255 in every pixel, whatever alpha the buffer stores.
 * A premultiplied buffer in that colour type whose array holds its pixels and nothing else goes to Skia as it is.
 * Every other buffer is converted in bands of rows into the memory of the bitmap,
 * and no temporary array holds more than one band of 256 KiB.
 * Throws [IllegalArgumentException] for a buffer with a width or a height of 0,
 * or when the pixels do not fit in one `ByteArray`.
 * Throws [IllegalStateException] when Skia refuses the pixels.
 */
public fun PixelBuffer.toSkiaBitmap(): Bitmap {
    require(width > 0 && height > 0) { "A Skia bitmap cannot be ${width}x$height" }
    val n32Layout = if (ColorType.N32 == ColorType.BGRA_8888) PixelLayout.BgraBytes else PixelLayout.RgbaBytes
    val opaque = alphaKind == AlphaKind.Opaque
    val info = ImageInfo(width, height, ColorType.N32, if (opaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL)
    requireOneArray(width, height)
    val bitmap = Bitmap()
    // Skia copies the whole array it gets, and keeps it. It refuses a row stride that is not a multiple of 4.
    val isWholeArray = layout == n32Layout && offset == 0 && rowStride == width * 4 && bytes.size == rowStride * height
    val installed = if (isWholeArray && alphaKind == AlphaKind.Premultiplied) {
        bitmap.installPixels(info, bytes, rowStride)
    } else {
        bitmap.allocPixels(info) && writeInBands(bitmap, info, n32Layout)
    }
    if (!installed) {
        bitmap.close()
        throw IllegalStateException("Skia refused the pixels of $this")
    }
    bitmap.setImmutable()
    return bitmap
}

/**
 * Returns a Skia image with the pixels of this buffer. Copies the pixels.
 *
 * It makes the image from [toSkiaBitmap], so the alpha rules and the exceptions are the same.
 * The buffer's array can change afterwards.
 */
public fun PixelBuffer.toSkiaImage(): Image {
    val bitmap = toSkiaBitmap()
    return try {
        Image.makeFromBitmap(bitmap)
    } finally {
        bitmap.close()
    }
}

/**
 * Returns the pixels of this bitmap as a new buffer with a new array. Copies the pixels.
 *
 * The result holds 8-bit sRGB pixels. The function picks the layout, so read `layout` on the result,
 * or call `converted` to get one fixed layout. Skia converts a bitmap in another colour space, such as Display P3,
 * to sRGB while it reads.
 * The alpha kind follows the alpha type of the bitmap: [ColorAlphaType.PREMUL] gives
 * [AlphaKind.Premultiplied], [ColorAlphaType.UNPREMUL] gives [AlphaKind.Straight] and
 * [ColorAlphaType.OPAQUE] gives [AlphaKind.Opaque].
 * Throws [IllegalArgumentException] for any other alpha type, when the copy does not fit in one `ByteArray`,
 * or when Skia cannot read the pixels.
 */
public fun Bitmap.toPixelBuffer(): PixelBuffer {
    val alphaType = imageInfo.colorInfo.alphaType
    val kind = kindOf(alphaType)
    val w = width
    val h = height
    requireOneArray(w, h)
    // Skia converts from the colour space of the bitmap while it reads. A bitmap with no colour space counts as sRGB.
    val info = ImageInfo(w, h, ColorType.BGRA_8888, alphaType, ColorSpace.sRGB)
    val bytes = requireNotNull(readPixels(info, w * 4, 0, 0)) { "Skia cannot read the pixels of a ${w}x$h bitmap" }
    return PixelBuffer.ofBytes(bytes, w, h, PixelLayout.BgraBytes, kind)
}

/**
 * Copies the pixels of this bitmap into [target], in the layout and alpha kind of [target].
 *
 * The values are those of [toPixelBuffer]. No temporary array holds more than one band of 256 KiB, or one row.
 * Throws [IllegalArgumentException] when the size of [target] differs from the size of the bitmap,
 * for a bitmap with no alpha type, or when Skia cannot read the pixels.
 */
public fun Bitmap.readInto(target: PixelBuffer) {
    val w = width
    val h = height
    require(target.width == w && target.height == h) { "Target is ${target.width}x${target.height}, but the bitmap is ${w}x$h" }
    val alphaType = imageInfo.colorInfo.alphaType
    val kind = kindOf(alphaType)
    if (w == 0 || h == 0) return
    val bandRows = minOf(maxOf(BAND_BYTES / (w * 4), 1), h)
    var firstRow = 0
    while (firstRow < h) {
        val rows = minOf(bandRows, h - firstRow)
        val info = ImageInfo(w, rows, ColorType.BGRA_8888, alphaType, ColorSpace.sRGB)
        val bytes = requireNotNull(readPixels(info, w * 4, 0, firstRow)) { "Skia cannot read the pixels of a ${w}x$h bitmap" }
        PixelBuffer.ofBytes(bytes, w, rows, PixelLayout.BgraBytes, kind).convertInto(target.subBuffer(0, firstRow, w, rows))
        firstRow += rows
    }
}

private fun kindOf(alphaType: ColorAlphaType): AlphaKind = when (alphaType) {
    ColorAlphaType.PREMUL -> AlphaKind.Premultiplied
    ColorAlphaType.UNPREMUL -> AlphaKind.Straight
    ColorAlphaType.OPAQUE -> AlphaKind.Opaque
    else -> throw IllegalArgumentException("A bitmap with alpha type $alphaType has no alpha kind")
}

/** Skiko sizes its arrays as an `Int` with no check, so a size over the limit has to stop before it. */
internal fun requireOneArray(width: Int, height: Int) {
    require(width.toLong() * height * 4 <= Int.MAX_VALUE) { "A ${width}x$height bitmap does not fit in one ByteArray" }
}

/**
 * Converts this buffer into the memory of [bitmap], which has [info], in bands of rows.
 *
 * Each band is converted in plain Kotlin into one reused array, and Skia copies the band with no conversion.
 * Returns false when Skia refuses a step.
 */
private fun PixelBuffer.writeInBands(bitmap: Bitmap, info: ImageInfo, n32Layout: PixelLayout): Boolean {
    val target = bitmap.peekPixels() ?: return false
    val rowBytes = width * 4
    val bandRows = minOf(maxOf(BAND_BYTES / rowBytes, 1), height)
    val band = ByteArray(bandRows * rowBytes)
    // Skia needs alpha 255 in an opaque bitmap, and an opaque buffer can store any alpha.
    val targetKind = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
    val part = Pixmap()
    try {
        var firstRow = 0
        while (firstRow < height) {
            val rows = minOf(bandRows, height - firstRow)
            subBuffer(0, firstRow, width, rows).convertInto(PixelBuffer.ofBytes(band, width, rows, n32Layout, targetKind))
            if (!target.extractSubset(part, IRect.makeXYWH(0, firstRow, width, rows))) return false
            val copied = Data.makeFromBytes(band, 0, rows * rowBytes).use { data ->
                Pixmap.make(ImageInfo(width, rows, info.colorType, info.colorInfo.alphaType), data, rowBytes).use { it.readPixels(part) }
            }
            if (!copied) return false
            firstRow += rows
        }
        bitmap.notifyPixelsChanged()
        return true
    } finally {
        part.close()
        target.close()
    }
}
