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
    val pixels = width.toLong() * height
    val target = if (layout == PixelLayout.ArgbInt) {
        PixelBuffer.ofInts(IntArray(intArrayPixelCount(width, height)), width, height, alphaKind)
    } else {
        require(pixels * 4 <= Int.MAX_VALUE) { "A ${width}x$height buffer does not fit in one ByteArray" }
        PixelBuffer.ofBytes(ByteArray((pixels * 4).toInt()), width, height, layout, alphaKind)
    }
    convertInto(target)
    return target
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

/** The conversion. The callers check the sizes. */
private fun PixelBuffer.convertRows(target: PixelBuffer, firstRow: Int, rows: Int) {
    val op = alphaOp(alphaKind, target.alphaKind)
    when {
        layout == target.layout && op == OP_COPY -> copyRows(target, firstRow, rows)
        layout == PixelLayout.ArgbInt && target.layout == PixelLayout.ArgbInt && op == OP_SET_OPAQUE ->
            setOpaqueIntRows(target, firstRow, rows)
        layout != PixelLayout.ArgbInt && target.layout != PixelLayout.ArgbInt && (op == OP_COPY || op == OP_SET_OPAQUE) ->
            reorderByteRows(target, firstRow, rows, opaque = op == OP_SET_OPAQUE)
        else -> convertPixelRows(target, firstRow, rows, op)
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

/** ArgbInt to ArgbInt with alpha 255 in every pixel. */
private fun PixelBuffer.setOpaqueIntRows(target: PixelBuffer, firstRow: Int, rows: Int) {
    val src = ints
    val dst = target.ints
    for (y in 0..<rows) {
        var si = offset + (firstRow + y) * rowStride
        var di = target.offset + y * target.rowStride
        repeat(width) {
            dst[di] = src[si] or OPAQUE_BITS
            si++
            di++
        }
    }
}

/**
 * Byte layout to byte layout, with the alpha copied, or set to 255 when [opaque].
 * It moves bytes and packs no pixel. It reads the four bytes of a pixel before it writes any,
 * so it also runs in place.
 */
private fun PixelBuffer.reorderByteRows(target: PixelBuffer, firstRow: Int, rows: Int, opaque: Boolean) {
    val src = bytes
    val dst = target.bytes
    val sa = alphaIndex(layout)
    val sr = redIndex(layout)
    val sb = blueIndex(layout)
    val da = alphaIndex(target.layout)
    val dr = redIndex(target.layout)
    val db = blueIndex(target.layout)
    // Every byte layout keeps green next to the middle: alpha first puts it at 2, alpha last at 1.
    val sg = if (sa == 0) 2 else 1
    val dg = if (da == 0) 2 else 1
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

private fun blueIndex(layout: PixelLayout): Int = when (layout) {
    PixelLayout.RgbaBytes -> 2
    PixelLayout.BgraBytes -> 0
    PixelLayout.ArgbBytes -> 3
    else -> 1
}

/** The per-pixel loop, for every case that changes the colour values or crosses between ints and bytes. */
private fun PixelBuffer.convertPixelRows(target: PixelBuffer, firstRow: Int, rows: Int, op: Int) {
    val srcInts = if (layout == PixelLayout.ArgbInt) ints else null
    val srcBytes = if (layout == PixelLayout.ArgbInt) null else bytes
    val dstInts = if (target.layout == PixelLayout.ArgbInt) target.ints else null
    val dstBytes = if (target.layout == PixelLayout.ArgbInt) null else target.bytes

    val srcLayout = layout
    val dstLayout = target.layout
    val srcStep = if (srcLayout == PixelLayout.ArgbInt) 1 else 4
    val dstStep = if (dstLayout == PixelLayout.ArgbInt) 1 else 4
    for (y in 0..<rows) {
        var si = offset + (firstRow + y) * rowStride
        var di = target.offset + y * target.rowStride
        for (x in 0..<width) {
            // The read packs all four channels into one Int, so an in-place write is safe.
            val p = applyAlphaOp(readArgb(srcLayout, srcInts, srcBytes, si), op)
            writeArgb(dstLayout, dstInts, dstBytes, di, p)
            si += srcStep
            di += dstStep
        }
    }
}

private const val OP_COPY = 0
private const val OP_SET_OPAQUE = 1
private const val OP_PREMULTIPLY = 2
private const val OP_UNPREMULTIPLY = 3
private const val OP_UNPREMULTIPLY_OPAQUE = 4

private fun alphaOp(from: AlphaKind, to: AlphaKind): Int = when {
    // An opaque source has no real alpha, so every target gets 255, an opaque target too.
    from == AlphaKind.Opaque -> OP_SET_OPAQUE
    from == to -> OP_COPY
    from == AlphaKind.Straight -> if (to == AlphaKind.Premultiplied) OP_PREMULTIPLY else OP_SET_OPAQUE
    else -> if (to == AlphaKind.Straight) OP_UNPREMULTIPLY else OP_UNPREMULTIPLY_OPAQUE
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

/** Writes `0xAARRGGBB` pixel [p] at [i]. [i] is an int index for [PixelLayout.ArgbInt], else a byte index. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun writeArgb(layout: PixelLayout, ints: IntArray?, bytes: ByteArray?, i: Int, p: Int) {
    when (layout) {
        PixelLayout.ArgbInt -> ints!![i] = p
        PixelLayout.RgbaBytes -> unpackBytes(bytes!!, i, p, aAt = 3, rAt = 0, gAt = 1, bAt = 2)
        PixelLayout.BgraBytes -> unpackBytes(bytes!!, i, p, aAt = 3, rAt = 2, gAt = 1, bAt = 0)
        PixelLayout.ArgbBytes -> unpackBytes(bytes!!, i, p, aAt = 0, rAt = 1, gAt = 2, bAt = 3)
        PixelLayout.AbgrBytes -> unpackBytes(bytes!!, i, p, aAt = 0, rAt = 3, gAt = 2, bAt = 1)
    }
}

@Suppress("NOTHING_TO_INLINE")
private inline fun packBytes(bs: ByteArray, i: Int, aAt: Int, rAt: Int, gAt: Int, bAt: Int): Int = pack(
    bs[i + aAt].toInt() and 0xFF,
    bs[i + rAt].toInt() and 0xFF,
    bs[i + gAt].toInt() and 0xFF,
    bs[i + bAt].toInt() and 0xFF,
)

@Suppress("NOTHING_TO_INLINE")
private inline fun unpackBytes(bs: ByteArray, i: Int, p: Int, aAt: Int, rAt: Int, gAt: Int, bAt: Int) {
    bs[i + aAt] = (p ushr 24).toByte()
    bs[i + rAt] = (p shr 16).toByte()
    bs[i + gAt] = (p shr 8).toByte()
    bs[i + bAt] = p.toByte()
}

@Suppress("NOTHING_TO_INLINE")
private inline fun applyAlphaOp(p: Int, op: Int): Int {
    if (op == OP_COPY) return p
    if (op == OP_SET_OPAQUE) return p or OPAQUE_BITS
    val a = p ushr 24
    val r = (p shr 16) and 0xFF
    val g = (p shr 8) and 0xFF
    val b = p and 0xFF
    return when (op) {
        OP_PREMULTIPLY -> pack(a, mulDiv255(r, a), mulDiv255(g, a), mulDiv255(b, a))
        OP_UNPREMULTIPLY -> pack(a, unpremultiply(r, a), unpremultiply(g, a), unpremultiply(b, a))
        else -> pack(255, unpremultiply(r, a), unpremultiply(g, a), unpremultiply(b, a))
    }
}

private const val OPAQUE_BITS: Int = -0x1000000

@Suppress("NOTHING_TO_INLINE")
private inline fun pack(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
