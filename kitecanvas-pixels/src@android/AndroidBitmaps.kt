/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:JvmName("AndroidBitmaps")

package io.github.yuroyami.kitecanvas.pixels

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.PorterDuff
import android.os.Build
import java.nio.ByteBuffer

// The largest band of pixels that the band path holds at one time: 256 KiB of ints.
private const val BAND_PIXELS: Int = 65_536

/** The byte layout that an `ARGB_8888` bitmap stores, or null when it is none of the four byte layouts. */
private val storedLayout: PixelLayout? by lazy {
    val probe = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    // Opaque, so premultiplication changes nothing.
    probe.setPixel(0, 0, 0xFF112233.toInt())
    val bytes = ByteArray(4)
    probe.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
    probe.recycle()
    val stored = bytes.map { it.toInt() and 0xFF }
    when (stored) {
        listOf(0x11, 0x22, 0x33, 0xFF) -> PixelLayout.RgbaBytes
        listOf(0x33, 0x22, 0x11, 0xFF) -> PixelLayout.BgraBytes
        listOf(0xFF, 0x11, 0x22, 0x33) -> PixelLayout.ArgbBytes
        listOf(0xFF, 0x33, 0x22, 0x11) -> PixelLayout.AbgrBytes
        else -> null
    }
}

/**
 * True when a bitmap with `isPremultiplied` false stores the values of `setPixels` as they are.
 *
 * Then premultiplied ints go in with no conversion. The check writes values that any conversion would change.
 */
internal val storesRawInts: Boolean by lazy {
    val values = intArrayOf(0x40103020, 0x01010001, 0x7F7F0033, 0x00000000, 0x80808080.toInt(), 0xFF112233.toInt())
    val probe = Bitmap.createBitmap(values.size, 1, Bitmap.Config.ARGB_8888)
    probe.setPixelsAsStored(values, 0, values.size, 0, values.size, 1)
    val bytes = ByteArray(values.size * 4)
    probe.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
    probe.recycle()
    val layout = storedLayout ?: return@lazy false
    val stored = PixelBuffer.ofBytes(bytes, values.size, 1, layout, AlphaKind.Premultiplied)
    stored.converted(PixelLayout.ArgbInt, AlphaKind.Premultiplied).ints contentEquals values
}

/** Runs `setPixels` for rows of premultiplied ints. Correct only when [storesRawInts] is true. */
private fun Bitmap.setPixelsAsStored(ints: IntArray, offset: Int, stride: Int, firstRow: Int, width: Int, rows: Int) {
    isPremultiplied = false
    try {
        setPixels(ints, offset, stride, 0, firstRow, width, rows)
    } finally {
        isPremultiplied = true
    }
}

/**
 * Returns an [Bitmap.Config.ARGB_8888] bitmap with a copy of the pixels of this buffer.
 *
 * The function always copies, so a later change to the buffer does not show in the bitmap.
 * It writes into [reuse] when [reuse] is mutable, not recycled, of the same size and of the config `ARGB_8888`.
 * From API 26, the colour space of [reuse] must also be sRGB.
 * Otherwise it makes a new sRGB bitmap.
 * The result is mutable.
 * A [PixelLayout.ArgbInt] buffer with [AlphaKind.Straight] or [AlphaKind.Premultiplied] is copied with no temporary array.
 * A device stores the bytes of a bitmap red first. Some host renderers store them in another order.
 * The function checks this order once. An [AlphaKind.Premultiplied] or [AlphaKind.Opaque] byte buffer
 * in that order with no row padding is copied as bytes, with no temporary array.
 * For an opaque buffer, one draw then sets the alpha of every pixel to 255 and keeps the colour.
 * Every other buffer is converted in bands, and no temporary array holds more than one band.
 * An [AlphaKind.Opaque] buffer gives a bitmap with `hasAlpha()` false and alpha 255 in every pixel.
 * Throws [IllegalArgumentException] for a buffer with a width or a height of 0.
 */
@JvmOverloads
public fun PixelBuffer.toAndroidBitmap(reuse: Bitmap? = null): Bitmap {
    require(width > 0 && height > 0) { "A Bitmap cannot be ${width}x$height" }
    val fits = reuse != null &&
        reuse.isMutable &&
        !reuse.isRecycled &&
        reuse.width == width &&
        reuse.height == height &&
        reuse.config == Bitmap.Config.ARGB_8888 &&
        (Build.VERSION.SDK_INT < 26 || reuse.colorSpace == ColorSpace.get(ColorSpace.Named.SRGB))
    val bitmap = if (fits) reuse else Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val opaque = alphaKind == AlphaKind.Opaque
    bitmap.isPremultiplied = true
    bitmap.setHasAlpha(!opaque)

    when {
        // Android premultiplies inside setPixels.
        layout == PixelLayout.ArgbInt && alphaKind == AlphaKind.Straight ->
            bitmap.setPixels(ints, offset, rowStride, 0, 0, width, height)
        layout == PixelLayout.ArgbInt && alphaKind == AlphaKind.Premultiplied && storesRawInts ->
            bitmap.setPixelsAsStored(ints, offset, rowStride, 0, width, height)
        // The stored form of an ARGB_8888 bitmap, so the bytes go in as they are.
        layout != PixelLayout.ArgbInt && layout == storedLayout && alphaKind == AlphaKind.Premultiplied &&
            rowStride == width * 4 ->
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(bytes, offset, width * height * 4))
        layout != PixelLayout.ArgbInt && layout == storedLayout && opaque && rowStride == width * 4 ->
            copyOpaqueBytes(bitmap)
        else -> writeInBands(bitmap, opaque)
    }
    return bitmap
}

/**
 * Copies this opaque buffer, in the stored byte order of the bitmap, as bytes. Then sets alpha 255 in every pixel.
 *
 * An opaque buffer can store any alpha. Black drawn behind the pixels gives alpha 255 and adds nothing to the colour.
 * The draw runs while the bitmap has alpha, so Skia does not skip it as a draw behind opaque pixels.
 */
private fun PixelBuffer.copyOpaqueBytes(bitmap: Bitmap) {
    bitmap.setHasAlpha(true)
    bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(bytes, offset, width * height * 4))
    Canvas(bitmap).drawColor(Color.BLACK, PorterDuff.Mode.DST_OVER)
    bitmap.setHasAlpha(false)
}

/**
 * Writes the pixels in bands of rows through one reused `IntArray` of ARGB. A premultiplied buffer stays
 * premultiplied when [storesRawInts] is true. Else Android gets straight colours and multiplies them itself.
 * An opaque bitmap stores the alpha that it gets, so an opaque buffer gets alpha 255 here.
 */
internal fun PixelBuffer.writeInBands(bitmap: Bitmap, opaque: Boolean) {
    val bandRows = minOf(maxOf(BAND_PIXELS / width, 1), height)
    val band = IntArray(bandRows * width)
    val raw = alphaKind == AlphaKind.Premultiplied && storesRawInts
    val bandKind = if (opaque) AlphaKind.Opaque else if (raw) AlphaKind.Premultiplied else AlphaKind.Straight
    val bandBuffer = PixelBuffer.ofInts(band, width, bandRows, bandKind)
    var firstRow = 0
    while (firstRow < height) {
        val rows = minOf(bandRows, height - firstRow)
        convertRowsInto(bandBuffer, firstRow, rows)
        if (raw) bitmap.setPixelsAsStored(band, 0, width, firstRow, width, rows)
        else bitmap.setPixels(band, 0, width, 0, firstRow, width, rows)
        firstRow += rows
    }
}

/**
 * Returns a new buffer with a new array and a copy of the pixels of this bitmap.
 *
 * The function always copies, with [Bitmap.getPixels], which gives 8-bit sRGB values also for a bitmap
 * in another colour space. The function picks the layout, so read `layout` on the result.
 * The alpha kind is [AlphaKind.Straight] when `hasAlpha()` is true, else [AlphaKind.Opaque].
 * A bitmap with the config [Bitmap.Config.HARDWARE] cannot be read,
 * so the caller copies it to a software bitmap first, for example with [Bitmap.copy].
 * Throws [IllegalArgumentException] for a [Bitmap.Config.HARDWARE] bitmap, for a recycled bitmap,
 * and when the copy would hold more than `Int.MAX_VALUE` pixels.
 */
public fun Bitmap.toPixelBuffer(): PixelBuffer {
    requireReadable(this)
    val pixels = IntArray(intArrayPixelCount(width, height))
    getPixels(pixels, 0, width, 0, 0, width, height)
    return PixelBuffer.ofInts(pixels, width, height, kindOf(this))
}

/**
 * Copies the pixels of this bitmap into [target], in the layout and alpha kind of [target].
 *
 * The values are those of [toPixelBuffer]. A [PixelLayout.ArgbInt] target with the same alpha kind takes them with no
 * temporary array. For every other target, no temporary array holds more than one band of rows.
 * Throws [IllegalArgumentException] for the same bitmaps as [toPixelBuffer],
 * and when the size of [target] differs from the size of the bitmap.
 */
public fun Bitmap.readInto(target: PixelBuffer) {
    requireReadable(this)
    requireSameSize(target, width, height)
    val kind = kindOf(this)
    if (target.layout == PixelLayout.ArgbInt && target.alphaKind == kind) {
        getPixels(target.ints, target.offset, target.rowStride, 0, 0, width, height)
        return
    }
    val bandRows = minOf(maxOf(BAND_PIXELS / width, 1), height)
    val band = IntArray(bandRows * width)
    var firstRow = 0
    while (firstRow < height) {
        val rows = minOf(bandRows, height - firstRow)
        getPixels(band, 0, width, 0, firstRow, width, rows)
        PixelBuffer.ofInts(band, width, rows, kind).convertInto(target.subBuffer(0, firstRow, width, rows))
        firstRow += rows
    }
}

/** The alpha kind of what `getPixels` gives for [bitmap]. */
private fun kindOf(bitmap: Bitmap): AlphaKind = if (bitmap.hasAlpha()) AlphaKind.Straight else AlphaKind.Opaque

private fun requireReadable(bitmap: Bitmap) {
    require(!bitmap.isRecycled) { "A recycled bitmap cannot be read" }
    require(Build.VERSION.SDK_INT < 26 || bitmap.config != Bitmap.Config.HARDWARE) {
        "A HARDWARE bitmap cannot be read. Copy it to a software bitmap first."
    }
}
