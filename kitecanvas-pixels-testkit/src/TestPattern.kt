/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted

/**
 * A small test image of [WIDTH] by [HEIGHT] pixels for tests of a pixel hand-off.
 *
 * No two pixels are equal, so every row differs and every column differs.
 * In every pixel red differs from blue. The alpha values 0, 1, 127, 128, 254 and 255 all appear.
 * A test that sends the pattern through a hand-off and back catches these mistakes:
 * a vertical flip, a horizontal flip, a swap of the red and blue channels, a swap of width and height,
 * and lost alpha.
 */
public object TestPattern {
    /** The width of the pattern in pixels. */
    public const val WIDTH: Int = 7

    /** The height of the pattern in pixels. */
    public const val HEIGHT: Int = 5

    // The alpha values that a hand-off most often gets wrong. They go on pixels 0, 6, 12, 18, 24 and 30.
    private val edgeAlphas = intArrayOf(0, 1, 127, 128, 254, 255)

    /**
     * Returns the pattern in [layout] with [alphaKind]. A new buffer on each call.
     *
     * The master pattern is straight ARGB. A premultiplied buffer holds the master multiplied by alpha,
     * and an opaque buffer holds the master colours with alpha 255.
     */
    public fun create(layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer {
        val master = IntArray(WIDTH * HEIGHT) { masterArgb(it) }
        // The master array is new on each call, so `converted` returning it is still a new array.
        return PixelBuffer.ofInts(master, WIDTH, HEIGHT, AlphaKind.Straight).converted(layout, alphaKind)
    }

    /**
     * Returns the pattern in [layout] with [alphaKind], inside a larger array. A new buffer on each call.
     *
     * The buffer has a non-zero `offset` and padding at the end of each row, so a hand-off that ignores
     * `offset` or `rowStride` reads the wrong pixels. The elements outside the pattern hold a marker value.
     * For a byte layout, the offset and the padding are not multiples of 4.
     * The pixels equal those of [create].
     */
    public fun createPadded(layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer {
        val tight = create(layout, alphaKind)
        if (layout == PixelLayout.ArgbInt) {
            val stride = WIDTH + PADDING_INTS
            val ints = IntArray(OFFSET_INTS + stride * HEIGHT + PADDING_INTS) { MARKER_INT }
            for (y in 0..<HEIGHT) tight.ints.copyInto(ints, OFFSET_INTS + y * stride, y * WIDTH, y * WIDTH + WIDTH)
            return PixelBuffer.ofInts(ints, WIDTH, HEIGHT, alphaKind, stride, OFFSET_INTS)
        }
        val row = WIDTH * 4
        val stride = row + PADDING_BYTES
        val bytes = ByteArray(OFFSET_BYTES + stride * HEIGHT + PADDING_BYTES) { MARKER_BYTE }
        for (y in 0..<HEIGHT) tight.bytes.copyInto(bytes, OFFSET_BYTES + y * stride, y * row, y * row + row)
        return PixelBuffer.ofBytes(bytes, WIDTH, HEIGHT, layout, alphaKind, stride, OFFSET_BYTES)
    }

    private const val OFFSET_INTS = 3
    private const val PADDING_INTS = 2
    private const val OFFSET_BYTES = 5
    private const val PADDING_BYTES = 7
    private const val MARKER_INT = 0x5A5A5A5A
    private const val MARKER_BYTE: Byte = 0x5A

    /** The straight `0xAARRGGBB` value of pixel number [i], counted row by row from the top left. */
    private fun masterArgb(i: Int): Int {
        val a = if (i % 6 == 0) edgeAlphas[i / 6] else 40 + i * 5
        // Red grows by 7 per pixel, so red alone makes every pixel unique.
        val r = i * 7
        val g = 255 - i * 5
        // Blue is red plus 100, wrapped to 0..255, so it never equals red.
        val b = (r + 100) % 256
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
