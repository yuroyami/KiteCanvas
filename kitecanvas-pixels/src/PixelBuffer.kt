/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

/**
 * A view of 8-bit sRGB pixels in an array that the caller owns.
 *
 * Every buffer holds 8-bit sRGB pixels, and this never changes. The buffer has no colour space field.
 * Deeper samples or other colour spaces will come as a second buffer type, with hand-off functions of the same names.
 *
 * Rows run from the top. The factories and [subBuffer] wrap the caller's array and never copy it,
 * so a change to the array shows in this buffer.
 * Pixel (x, y) is element `offset + y * rowStride + x` of [ints], or starts at byte
 * `offset + y * rowStride + 4 * x` of [bytes].
 *
 * [layout] says how one pixel is stored, and [alphaKind] says how its alpha relates to its colour.
 * A hand-off function hands the buffer to a platform image type and back.
 * A function named `as…` shares the array with the image. A function named `to…` copies the pixels.
 *
 * ### Example
 * ```kotlin
 * // Two pixels: opaque red, then half-transparent blue.
 * val argb = intArrayOf(0xFFFF0000.toInt(), 0x800000FF.toInt())
 * val buffer = PixelBuffer.ofInts(argb, width = 2, height = 1, AlphaKind.Straight)
 * buffer.argbAt(1, 0) // 0x800000FF
 * val rgba = buffer.converted(PixelLayout.RgbaBytes, AlphaKind.Premultiplied)
 * ```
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
    /**
     * The array element where the first row starts.
     * It counts ints for [PixelLayout.ArgbInt] and bytes for the byte layouts.
     */
    public val offset: Int,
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
        val i = elementIndex(x, y)
        val p = readArgb(layout, intArray, byteArray, i)
        val a = p ushr 24
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return when (alphaKind) {
            AlphaKind.Straight -> pack(a, r, g, b)
            AlphaKind.Opaque -> pack(255, r, g, b)
            AlphaKind.Premultiplied -> pack(a, unpremultiply(r, a), unpremultiply(g, a), unpremultiply(b, a))
        }
    }

    /**
     * Returns the part of this buffer that starts at [x], [y] and has the size [width] by [height].
     *
     * The part shares the array of this buffer and has the same layout, alpha kind and `rowStride`.
     * Throws [IllegalArgumentException] when the part is not inside this buffer or has a negative size.
     */
    public fun subBuffer(x: Int, y: Int, width: Int, height: Int): PixelBuffer {
        require(width >= 0 && height >= 0) { "Size ${width}x$height is negative" }
        require(x >= 0 && y >= 0 && x.toLong() + width <= this.width && y.toLong() + height <= this.height) {
            "A ${width}x$height part at ($x, $y) is outside a ${this.width}x${this.height} buffer"
        }
        val start = if (width == 0 || height == 0) offset else elementIndex(x, y)
        return PixelBuffer(width, height, layout, alphaKind, rowStride, start, intArray, byteArray)
    }

    /**
     * Returns this buffer with [alphaKind] in place of its own. Shares the array and converts nothing.
     *
     * Use it when the producer of the pixels names the wrong kind, or when every alpha is 255.
     * Use [converted] to change the values too.
     */
    public fun asAlphaKind(alphaKind: AlphaKind): PixelBuffer =
        if (alphaKind == this.alphaKind) this else PixelBuffer(width, height, layout, alphaKind, rowStride, offset, intArray, byteArray)

    /** The index of the first array element of pixel [x], [y]. */
    internal fun elementIndex(x: Int, y: Int): Int =
        if (layout == PixelLayout.ArgbInt) offset + y * rowStride + x else offset + y * rowStride + x * 4

    /** Describes the size, layout and alpha kind, for example `PixelBuffer(7x5, RgbaBytes, Premultiplied)`. */
    override fun toString(): String = "PixelBuffer(${width}x$height, $layout, $alphaKind)"

    /** Factories that wrap a caller's array. */
    public companion object {
        /**
         * Returns a buffer with a new array of zeros, with no row padding and offset 0.
         * Zeros are clear pixels, or black ones for [AlphaKind.Opaque].
         * Throws [IllegalArgumentException] for a negative size, or when the pixels do not fit in one array.
         */
        @kotlin.jvm.JvmStatic
        public fun allocate(width: Int, height: Int, layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer {
            require(width >= 0 && height >= 0) { "Size ${width}x$height is negative" }
            if (layout == PixelLayout.ArgbInt) return ofInts(IntArray(intArrayPixelCount(width, height)), width, height, alphaKind)
            val size = width.toLong() * height * 4
            require(size <= Int.MAX_VALUE) { "A ${width}x$height buffer does not fit in one ByteArray" }
            return ofBytes(ByteArray(size.toInt()), width, height, layout, alphaKind)
        }

        /**
         * Wraps [pixels] as a [PixelLayout.ArgbInt] buffer. Does not copy.
         * The pixels must be 8-bit sRGB. The buffer cannot check this. A [PixelBuffer] stays 8-bit sRGB in every release.
         * [rowStride] counts ints per row. The first row starts at element [offset].
         * Throws [IllegalArgumentException] for a negative size or [offset], a [rowStride] smaller than [width],
         * or an array that is too small.
         */
        @kotlin.jvm.JvmStatic
        @kotlin.jvm.JvmOverloads
        public fun ofInts(
            pixels: IntArray,
            width: Int,
            height: Int,
            alphaKind: AlphaKind,
            rowStride: Int = width,
            offset: Int = 0,
        ): PixelBuffer {
            checkSize(pixels.size, width, height, rowStride, offset, rowLength = width.toLong())
            return PixelBuffer(width, height, PixelLayout.ArgbInt, alphaKind, rowStride, offset, pixels, null)
        }

        /**
         * Wraps [pixels] as a buffer of four bytes per pixel. Does not copy.
         * The pixels must be 8-bit sRGB. The buffer cannot check this. A [PixelBuffer] stays 8-bit sRGB in every release.
         * [rowStride] counts bytes per row. The first row starts at byte [offset].
         * Throws [IllegalArgumentException] for [PixelLayout.ArgbInt], a negative size or [offset],
         * a [rowStride] smaller than `width * 4`, or an array that is too small.
         */
        @kotlin.jvm.JvmStatic
        @kotlin.jvm.JvmOverloads
        public fun ofBytes(
            pixels: ByteArray,
            width: Int,
            height: Int,
            layout: PixelLayout,
            alphaKind: AlphaKind,
            rowStride: Int = width * 4,
            offset: Int = 0,
        ): PixelBuffer {
            require(layout != PixelLayout.ArgbInt) { "ofBytes needs a byte layout, not ArgbInt" }
            checkSize(pixels.size, width, height, rowStride, offset, rowLength = width * 4L)
            return PixelBuffer(width, height, layout, alphaKind, rowStride, offset, null, pixels)
        }

        private fun checkSize(arraySize: Int, width: Int, height: Int, rowStride: Int, offset: Int, rowLength: Long) {
            require(width >= 0 && height >= 0) { "Size ${width}x$height is negative" }
            require(rowStride >= rowLength) { "rowStride $rowStride is smaller than one row of $rowLength" }
            require(offset in 0..arraySize) { "offset $offset is outside an array of $arraySize" }
            if (width == 0 || height == 0) return
            val needed = offset + rowStride.toLong() * (height - 1) + rowLength
            require(arraySize >= needed) { "Array of $arraySize is smaller than the $needed that the size needs" }
        }

        private fun pack(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
