/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:kotlin.jvm.JvmName("PixelConversions")

package io.github.yuroyami.kitecanvas.pixels

/**
 * Returns a copy of the pixels of this buffer in [layout] with [alphaKind]. Always copies.
 *
 * The result has a new array with no row padding and offset 0, also when the layout and the alpha kind
 * already match. A later change to either array does not show in the other buffer.
 * An [AlphaKind.Opaque] result gets alpha 255 in every pixel.
 * Use [convertInto] to write into a buffer that you made, with no allocation.
 * Throws [IllegalArgumentException] when the new array would hold more than `Int.MAX_VALUE` elements.
 */
public fun PixelBuffer.converted(layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer = copied(layout, alphaKind)

/** The copy that [converted] returns: a new array with no row padding and offset 0, even when both already match. */
internal fun PixelBuffer.copied(layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer {
    val target = PixelBuffer.allocate(width, height, layout, alphaKind)
    convertInto(target)
    return target
}

/** Throws [IllegalArgumentException] when [target] does not have the size of an image of [width] by [height]. */
internal fun requireSameSize(target: PixelBuffer, width: Int, height: Int) {
    require(target.width == width && target.height == height) {
        "Target is ${target.width}x${target.height}, but the image is ${width}x$height"
    }
}

/**
 * Returns `width * height` for an `IntArray` of one int per pixel.
 * Throws [IllegalArgumentException] when the count is larger than `Int.MAX_VALUE`.
 */
internal fun intArrayPixelCount(width: Int, height: Int): Int {
    val pixels = width.toLong() * height
    require(pixels <= Int.MAX_VALUE) { "A ${width}x$height buffer does not fit in one IntArray" }
    return pixels.toInt()
}

/**
 * Converts the pixels of this buffer into [target], in the layout and alpha kind of [target].
 *
 * It allocates nothing. Each buffer is read and written with its own `rowStride`,
 * and the padding at the end of each row of [target] is not written.
 * [target] can wrap the same array as this buffer with the same `offset` and `rowStride`,
 * so the conversion runs in place.
 * An opaque [target] gets alpha 255 in every pixel.
 * Throws [IllegalArgumentException] when the width or the height differ,
 * or when the two buffers wrap the same array with a different `offset` or `rowStride`.
 */
public fun PixelBuffer.convertInto(target: PixelBuffer) {
    require(target.width == width && target.height == height) {
        "Target is ${target.width}x${target.height}, but the source is ${width}x$height"
    }
    if (sharesArrayWith(target)) {
        require(rowStride == target.rowStride && offset == target.offset) {
            "In place needs the same rowStride and offset, but the source has $rowStride and $offset, " +
                "and the target ${target.rowStride} and ${target.offset}"
        }
    }
    convertRows(target, firstRow = 0, rows = height)
}

/**
 * Converts the rows `firstRow ..< firstRow + rows` of this buffer into the rows `0 ..< rows` of [target].
 *
 * [target] has the same width and a height of at least [rows]. It must not wrap the same array as this buffer.
 */
internal fun PixelBuffer.convertRowsInto(target: PixelBuffer, firstRow: Int, rows: Int) {
    require(target.width == width) { "Target is ${target.width} wide, but the source is $width" }
    require(rows >= 0 && firstRow >= 0 && firstRow.toLong() + rows <= height) {
        "Rows $firstRow ..< ${firstRow.toLong() + rows} are outside a buffer of $height rows"
    }
    require(target.height >= rows) { "Target has ${target.height} rows, fewer than $rows" }
    require(!sharesArrayWith(target)) { "A row range cannot convert in place" }
    convertRows(target, firstRow, rows)
}

private fun PixelBuffer.sharesArrayWith(target: PixelBuffer): Boolean = when {
    layout == PixelLayout.ArgbInt -> target.layout == PixelLayout.ArgbInt && ints === target.ints
    else -> target.layout != PixelLayout.ArgbInt && bytes === target.bytes
}

/** The conversion. The callers check the sizes. Each alpha rule has a loop of its own. */
private fun PixelBuffer.convertRows(target: PixelBuffer, firstRow: Int, rows: Int) {
    // An empty buffer can have a row stride that leads past the end of its array.
    if (width == 0 || rows == 0) return
    val to = target.alphaKind
    val bothBytes = layout != PixelLayout.ArgbInt && target.layout != PixelLayout.ArgbInt
    when {
        // An opaque source has no real alpha, so every target gets 255, an opaque target too.
        alphaKind == AlphaKind.Opaque || alphaKind == AlphaKind.Straight && to == AlphaKind.Opaque ->
            if (bothBytes) reorderByteRows(target, firstRow, rows, opaque = true) else setOpaqueRows(target, firstRow, rows)
        alphaKind == to -> when {
            layout == target.layout -> copyRows(target, firstRow, rows)
            bothBytes -> reorderByteRows(target, firstRow, rows, opaque = false)
            else -> repackRows(target, firstRow, rows)
        }
        to == AlphaKind.Premultiplied -> premultiplyRows(target, firstRow, rows)
        to == AlphaKind.Straight -> unpremultiplyRows(target, firstRow, rows)
        else -> unpremultiplyOpaqueRows(target, firstRow, rows)
    }
}

/** One array copy for each row. Same layout and same alpha kind. */
private fun PixelBuffer.copyRows(target: PixelBuffer, firstRow: Int, rows: Int) {
    // In place, every row is already where it belongs.
    if (sharesArrayWith(target)) return
    val length = if (layout == PixelLayout.ArgbInt) width else width * 4
    for (y in 0..<rows) {
        val si = offset + (firstRow + y) * rowStride
        val di = target.offset + y * target.rowStride
        if (layout == PixelLayout.ArgbInt) {
            ints.copyInto(target.ints, di, si, si + length)
        } else {
            bytes.copyInto(target.bytes, di, si, si + length)
        }
    }
}

/**
 * Byte layout to byte layout, with the alpha copied, or set to 255 when [opaque].
 * It moves bytes and packs no pixel, which is three times as fast as [eachPixel]. It reads the four bytes of a pixel before it writes any,
 * so it also runs in place.
 */
private fun PixelBuffer.reorderByteRows(target: PixelBuffer, firstRow: Int, rows: Int, opaque: Boolean) {
    val src = bytes
    val dst = target.bytes
    val sa = alphaIndex(layout)
    val sr = redIndex(layout)
    val sg = greenIndex(layout)
    val sb = blueIndex(layout)
    val da = alphaIndex(target.layout)
    val dr = redIndex(target.layout)
    val dg = greenIndex(target.layout)
    val db = blueIndex(target.layout)
    for (y in 0..<rows) {
        var si = offset + (firstRow + y) * rowStride
        var di = target.offset + y * target.rowStride
        repeat(width) {
            val a = if (opaque) -1 else src[si + sa].toInt()
            val r = src[si + sr]
            val g = src[si + sg]
            val b = src[si + sb]
            dst[di + da] = a.toByte()
            dst[di + dr] = r
            dst[di + dg] = g
            dst[di + db] = b
            si += 4
            di += 4
        }
    }
}

private fun PixelBuffer.setOpaqueRows(target: PixelBuffer, firstRow: Int, rows: Int) =
    eachPixel(target, firstRow, rows) { it or OPAQUE_BITS }

private fun PixelBuffer.repackRows(target: PixelBuffer, firstRow: Int, rows: Int) =
    eachPixel(target, firstRow, rows) { it }

private fun PixelBuffer.premultiplyRows(target: PixelBuffer, firstRow: Int, rows: Int) =
    eachPixel(target, firstRow, rows) { premultiplyArgb(it) }

private fun PixelBuffer.unpremultiplyRows(target: PixelBuffer, firstRow: Int, rows: Int) {
    val reciprocals = RECIPROCALS
    eachPixel(target, firstRow, rows) { unpremultiplyArgb(it, reciprocals) }
}

private fun PixelBuffer.unpremultiplyOpaqueRows(target: PixelBuffer, firstRow: Int, rows: Int) {
    val reciprocals = RECIPROCALS
    eachPixel(target, firstRow, rows) { unpremultiplyArgb(it, reciprocals) or OPAQUE_BITS }
}

/**
 * Writes [op] of each packed pixel into [target]. Each pair of array types has a loop of its own, and the channel
 * order is read once. A pixel is read whole before it is written, so the loops also run in place.
 */
private inline fun PixelBuffer.eachPixel(target: PixelBuffer, firstRow: Int, rows: Int, op: (Int) -> Int) {
    val fromInts = layout == PixelLayout.ArgbInt
    val toInts = target.layout == PixelLayout.ArgbInt
    val sa = alphaIndex(layout); val sr = redIndex(layout); val sg = greenIndex(layout); val sb = blueIndex(layout)
    val da = alphaIndex(target.layout); val dr = redIndex(target.layout); val dg = greenIndex(target.layout); val db = blueIndex(target.layout)
    val n = width
    for (y in 0..<rows) {
        var si = offset + (firstRow + y) * rowStride
        var di = target.offset + y * target.rowStride
        if (fromInts) {
            val src = ints
            if (toInts) {
                val dst = target.ints
                for (x in 0..<n) dst[di + x] = op(src[si + x])
            } else {
                val dst = target.bytes
                for (x in 0..<n) {
                    val p = op(src[si + x])
                    dst[di + da] = (p ushr 24).toByte()
                    dst[di + dr] = (p ushr 16).toByte()
                    dst[di + dg] = (p ushr 8).toByte()
                    dst[di + db] = p.toByte()
                    di += 4
                }
            }
        } else {
            val src = bytes
            if (toInts) {
                val dst = target.ints
                for (x in 0..<n) {
                    dst[di + x] = op(
                        (src[si + sa].toInt() shl 24) or ((src[si + sr].toInt() and 0xFF) shl 16) or
                            ((src[si + sg].toInt() and 0xFF) shl 8) or (src[si + sb].toInt() and 0xFF),
                    )
                    si += 4
                }
            } else {
                val dst = target.bytes
                for (x in 0..<n) {
                    val p = op(
                        (src[si + sa].toInt() shl 24) or ((src[si + sr].toInt() and 0xFF) shl 16) or
                            ((src[si + sg].toInt() and 0xFF) shl 8) or (src[si + sb].toInt() and 0xFF),
                    )
                    dst[di + da] = (p ushr 24).toByte()
                    dst[di + dr] = (p ushr 16).toByte()
                    dst[di + dg] = (p ushr 8).toByte()
                    dst[di + db] = p.toByte()
                    si += 4
                    di += 4
                }
            }
        }
    }
}

private fun alphaIndex(layout: PixelLayout): Int = when (layout) {
    PixelLayout.RgbaBytes, PixelLayout.BgraBytes -> 3
    else -> 0
}

private fun redIndex(layout: PixelLayout): Int = when (layout) {
    PixelLayout.RgbaBytes -> 0
    PixelLayout.BgraBytes -> 2
    PixelLayout.ArgbBytes -> 1
    else -> 3
}

/** Every byte layout keeps green next to the middle: alpha first puts it at 2, alpha last at 1. */
private fun greenIndex(layout: PixelLayout): Int = if (alphaIndex(layout) == 0) 2 else 1

private fun blueIndex(layout: PixelLayout): Int = when (layout) {
    PixelLayout.RgbaBytes -> 2
    PixelLayout.BgraBytes -> 0
    PixelLayout.ArgbBytes -> 3
    else -> 1
}

/** Reads the stored channels at [i] as `0xAARRGGBB`. [i] is an int index for [PixelLayout.ArgbInt], else a byte index. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun readArgb(layout: PixelLayout, ints: IntArray?, bytes: ByteArray?, i: Int): Int = when (layout) {
    PixelLayout.ArgbInt -> ints!![i]
    PixelLayout.RgbaBytes -> packBytes(bytes!!, i, aAt = 3, rAt = 0, gAt = 1, bAt = 2)
    PixelLayout.BgraBytes -> packBytes(bytes!!, i, aAt = 3, rAt = 2, gAt = 1, bAt = 0)
    PixelLayout.ArgbBytes -> packBytes(bytes!!, i, aAt = 0, rAt = 1, gAt = 2, bAt = 3)
    PixelLayout.AbgrBytes -> packBytes(bytes!!, i, aAt = 0, rAt = 3, gAt = 2, bAt = 1)
}

@Suppress("NOTHING_TO_INLINE")
private inline fun packBytes(bs: ByteArray, i: Int, aAt: Int, rAt: Int, gAt: Int, bAt: Int): Int = pack(
    bs[i + aAt].toInt() and 0xFF,
    bs[i + rAt].toInt() and 0xFF,
    bs[i + gAt].toInt() and 0xFF,
    bs[i + bAt].toInt() and 0xFF,
)

private const val OPAQUE_BITS: Int = -0x1000000

@Suppress("NOTHING_TO_INLINE")
private inline fun pack(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
