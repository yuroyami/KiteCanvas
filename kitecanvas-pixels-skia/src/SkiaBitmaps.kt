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
 * A premultiplied buffer in that colour type with offset 0 goes to Skia as it is.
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
    require(width.toLong() * height * 4 <= Int.MAX_VALUE) { "A ${width}x$height buffer does not fit in one ByteArray" }
    val bitmap = Bitmap()
    val installed = if (layout == n32Layout && alphaKind == AlphaKind.Premultiplied && offset == 0) {
        // The buffer already holds what Skia needs, so Skia copies it as it is.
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
 * Throws [IllegalArgumentException] for any other alpha type, or when Skia cannot read the pixels.
 */
public fun Bitmap.toPixelBuffer(): PixelBuffer {
    val alphaType = imageInfo.colorInfo.alphaType
    val kind = when (alphaType) {
        ColorAlphaType.PREMUL -> AlphaKind.Premultiplied
        ColorAlphaType.UNPREMUL -> AlphaKind.Straight
        ColorAlphaType.OPAQUE -> AlphaKind.Opaque
        else -> throw IllegalArgumentException("A bitmap with alpha type $alphaType has no alpha kind")
    }
    val w = width
    val h = height
    // Skia converts from the colour space of the bitmap while it reads. A bitmap with no colour space counts as sRGB.
    val info = ImageInfo(w, h, ColorType.BGRA_8888, alphaType, ColorSpace.sRGB)
    val bytes = requireNotNull(readPixels(info, w * 4, 0, 0)) { "Skia cannot read the pixels of a ${w}x$h bitmap" }
    return PixelBuffer.ofBytes(bytes, w, h, PixelLayout.BgraBytes, kind)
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
    val part = Pixmap()
    try {
        var firstRow = 0
        while (firstRow < height) {
            val rows = minOf(bandRows, height - firstRow)
            subBuffer(0, firstRow, width, rows).fillN32Band(band, n32Layout)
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

/** Writes this buffer into the start of [out] as tight N32 bytes, premultiplied or with alpha 255. */
private fun PixelBuffer.fillN32Band(out: ByteArray, n32Layout: PixelLayout) {
    val opaque = alphaKind == AlphaKind.Opaque
    when {
        layout == PixelLayout.ArgbInt -> fillN32(out, bgra = n32Layout == PixelLayout.BgraBytes)
        // Skia needs alpha 255 in an opaque bitmap, and an opaque buffer can store any alpha.
        opaque && layout == n32Layout -> copyOpaqueN32(out)
        else -> {
            val targetAlpha = if (opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
            convertInto(PixelBuffer.ofBytes(out, width, height, n32Layout, targetAlpha))
        }
    }
}

/** Copies this opaque buffer, which is in the N32 byte order, into [out] with no row padding and alpha 255. */
private fun PixelBuffer.copyOpaqueN32(out: ByteArray) {
    val src = bytes
    val rowBytes = width * 4
    for (y in 0..<height) {
        val from = offset + y * rowStride
        src.copyInto(out, y * rowBytes, from, from + rowBytes)
    }
    for (i in 3..<height * rowBytes step 4) out[i] = -1
}

/** Writes this [PixelLayout.ArgbInt] buffer into [out] as tight N32 bytes, blue first when [bgra] is true. */
private fun PixelBuffer.fillN32(out: ByteArray, bgra: Boolean) {
    val src = ints
    // Rows with no padding are one run, so the whole buffer goes through one loop.
    val runs = if (rowStride == width) 1 else height
    val runLength = if (rowStride == width) width * height else width
    for (run in 0..<runs) {
        val from = offset + run * rowStride
        val at = run * width * 4
        when (alphaKind) {
            AlphaKind.Straight -> premultiplyRun(src, from, from + runLength, out, at, bgra)
            AlphaKind.Premultiplied -> copyRun(src, from, from + runLength, out, at, bgra, opaque = false)
            AlphaKind.Opaque -> copyRun(src, from, from + runLength, out, at, bgra, opaque = true)
        }
    }
}

// Each run function calls its loop with a constant red offset, so each copy of the loop has fixed offsets.
private fun premultiplyRun(src: IntArray, from: Int, to: Int, out: ByteArray, at: Int, bgra: Boolean) {
    if (bgra) premultiplyLoop(src, from, to, out, at, redAt = 2) else premultiplyLoop(src, from, to, out, at, redAt = 0)
}

private fun copyRun(src: IntArray, from: Int, to: Int, out: ByteArray, at: Int, bgra: Boolean, opaque: Boolean) {
    when {
        opaque && bgra -> copyLoop(src, from, to, out, at, redAt = 2, alphaBits = OPAQUE_BITS)
        opaque -> copyLoop(src, from, to, out, at, redAt = 0, alphaBits = OPAQUE_BITS)
        bgra -> copyLoop(src, from, to, out, at, redAt = 2, alphaBits = 0)
        else -> copyLoop(src, from, to, out, at, redAt = 0, alphaBits = 0)
    }
}

@Suppress("NOTHING_TO_INLINE")
private inline fun premultiplyLoop(src: IntArray, from: Int, to: Int, out: ByteArray, start: Int, redAt: Int) {
    val blueAt = 2 - redAt
    var at = start
    for (i in from..<to) {
        val p = src[i]
        val a = p ushr 24
        var r = 0
        var g = 0
        var b = 0
        // Alpha 0 premultiplies to zero in every channel. The band array is reused, so zero is written too.
        if (a != 0) {
            r = (p ushr 16) and 0xFF
            g = (p ushr 8) and 0xFF
            b = p and 0xFF
            if (a != 0xFF) {
                r = mulDiv255(r, a)
                g = mulDiv255(g, a)
                b = mulDiv255(b, a)
            }
        }
        out[at + redAt] = r.toByte()
        out[at + 1] = g.toByte()
        out[at + blueAt] = b.toByte()
        out[at + 3] = a.toByte()
        at += 4
    }
}

/** Copies the channels with no alpha math. [alphaBits] is ORed into each pixel, so `OPAQUE_BITS` sets alpha 255. */
@Suppress("NOTHING_TO_INLINE")
private inline fun copyLoop(src: IntArray, from: Int, to: Int, out: ByteArray, start: Int, redAt: Int, alphaBits: Int) {
    val blueAt = 2 - redAt
    var at = start
    for (i in from..<to) {
        val p = src[i] or alphaBits
        out[at + redAt] = (p ushr 16).toByte()
        out[at + 1] = (p ushr 8).toByte()
        out[at + blueAt] = p.toByte()
        out[at + 3] = (p ushr 24).toByte()
        at += 4
    }
}

private const val OPAQUE_BITS: Int = -0x1000000

/** Returns `c * a / 255` rounded to the nearest value, as Skia premultiplies. */
@Suppress("NOTHING_TO_INLINE")
private inline fun mulDiv255(c: Int, a: Int): Int {
    val p = c * a + 128
    return (p + (p ushr 8)) ushr 8
}
