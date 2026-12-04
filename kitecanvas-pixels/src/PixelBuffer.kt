/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

/**
 * A view of 8-bit sRGB pixels in an array that the caller owns.
 *
 * Rows run from the top. The factories wrap the caller's array and never copy it,
 * so a change to the array shows in this buffer.
 */
public class PixelBuffer private constructor(
    /** The width in pixels. */
    public val width: Int,
    /** The height in pixels. */
    public val height: Int,
    /** The order and size of the channels of one pixel. */
    public val layout: PixelLayout,
    /** How alpha relates to the colour channels. */
    public val alphaKind: AlphaKind,
    /**
     * The number of array elements from the start of one row to the start of the next.
     * It counts ints for [PixelLayout.ArgbInt] and bytes for the byte layouts.
     * It can be larger than one row of pixels.
     */
    public val rowStride: Int,
    private val intArray: IntArray?,
    private val byteArray: ByteArray?,
) {
    /** The wrapped array. Throws [IllegalStateException] for a byte layout. */
    public val ints: IntArray
        get() = checkNotNull(intArray) { "$layout stores bytes, not ints" }

    /** The wrapped array. Throws [IllegalStateException] for [PixelLayout.ArgbInt]. */
    public val bytes: ByteArray
        get() = checkNotNull(byteArray) { "$layout stores ints, not bytes" }

    /**
     * Returns the pixel at [x], [y] as straight ARGB packed as `0xAARRGGBB`.
     * Throws [IndexOutOfBoundsException] outside the buffer.
     */
    public fun argbAt(x: Int, y: Int): Int {
        if (x !in 0..<width || y !in 0..<height) {
            throw IndexOutOfBoundsException("($x, $y) is outside a ${width}x$height buffer")
        }
        val a: Int
        val r: Int
        val g: Int
        val b: Int
        when (layout) {
            PixelLayout.ArgbInt -> {
                val p = ints[y * rowStride + x]
                a = p ushr 24
                r = (p shr 16) and 0xFF
                g = (p shr 8) and 0xFF
                b = p and 0xFF
            }
            PixelLayout.RgbaBytes -> {
                val bs = bytes
                val i = y * rowStride + x * 4
                r = bs[i].toInt() and 0xFF
                g = bs[i + 1].toInt() and 0xFF
                b = bs[i + 2].toInt() and 0xFF
                a = bs[i + 3].toInt() and 0xFF
            }
            PixelLayout.BgraBytes -> {
                val bs = bytes
                val i = y * rowStride + x * 4
                b = bs[i].toInt() and 0xFF
                g = bs[i + 1].toInt() and 0xFF
                r = bs[i + 2].toInt() and 0xFF
                a = bs[i + 3].toInt() and 0xFF
            }
        }
        return when (alphaKind) {
            AlphaKind.Straight -> pack(a, r, g, b)
            AlphaKind.Opaque -> pack(255, r, g, b)
            AlphaKind.Premultiplied -> pack(a, unpremultiply(r, a), unpremultiply(g, a), unpremultiply(b, a))
        }
    }

    /** Describes the size, layout and alpha kind, for example `PixelBuffer(7x5, RgbaBytes, Premultiplied)`. */
    override fun toString(): String = "PixelBuffer(${width}x$height, $layout, $alphaKind)"

    /** Factories that wrap a caller's array. */
    public companion object {
        /**
         * Wraps [pixels] as a [PixelLayout.ArgbInt] buffer. Does not copy.
         * [rowStride] counts ints per row.
         * Throws [IllegalArgumentException] for a negative size, a [rowStride] smaller than [width],
         * or an array that is too small.
         */
        public fun ofInts(
            pixels: IntArray,
            width: Int,
            height: Int,
            alphaKind: AlphaKind,
            rowStride: Int = width,
        ): PixelBuffer {
            checkSize(pixels.size, width, height, rowStride, rowLength = width.toLong())
            return PixelBuffer(width, height, PixelLayout.ArgbInt, alphaKind, rowStride, pixels, null)
        }

        /**
         * Wraps [pixels] as a buffer of four bytes per pixel. Does not copy.
         * [rowStride] counts bytes per row.
         * Throws [IllegalArgumentException] for [PixelLayout.ArgbInt], a negative size,
         * a [rowStride] smaller than `width * 4`, or an array that is too small.
         */
        public fun ofBytes(
            pixels: ByteArray,
            width: Int,
            height: Int,
            layout: PixelLayout,
            alphaKind: AlphaKind,
            rowStride: Int = width * 4,
        ): PixelBuffer {
            require(layout != PixelLayout.ArgbInt) { "ofBytes needs a byte layout, not ArgbInt" }
            checkSize(pixels.size, width, height, rowStride, rowLength = width * 4L)
            return PixelBuffer(width, height, layout, alphaKind, rowStride, null, pixels)
        }

        private fun checkSize(arraySize: Int, width: Int, height: Int, rowStride: Int, rowLength: Long) {
            require(width >= 0 && height >= 0) { "Size ${width}x$height is negative" }
            require(rowStride >= rowLength) { "rowStride $rowStride is smaller than one row of $rowLength" }
            if (width == 0 || height == 0) return
            val needed = rowStride.toLong() * (height - 1) + rowLength
            require(arraySize >= needed) { "Array of $arraySize is smaller than the $needed that the size needs" }
        }

        private fun pack(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
