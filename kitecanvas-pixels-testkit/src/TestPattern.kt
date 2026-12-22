/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.convertInto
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
    public fun createPadded(layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer =
        if (layout == PixelLayout.ArgbInt) createPadded(layout, alphaKind, OFFSET_INTS, PADDING_INTS)
        else createPadded(layout, alphaKind, OFFSET_BYTES, PADDING_BYTES)

    /**
     * Returns the pattern in [layout] with [alphaKind], with the first row at element [offset] of a larger array and
     * [padding] elements after each row. A new buffer on each call.
     *
     * [offset] and [padding] count ints for [PixelLayout.ArgbInt] and bytes for the byte layouts.
     * An [offset] of 0 with padding catches a hand-off that has a short path for offset 0.
     * Throws [IllegalArgumentException] for a negative [offset] or [padding].
     */
    public fun createPadded(layout: PixelLayout, alphaKind: AlphaKind, offset: Int, padding: Int): PixelBuffer {
        require(offset >= 0 && padding >= 0) { "offset $offset or padding $padding is negative" }
        val tight = create(layout, alphaKind)
        if (layout == PixelLayout.ArgbInt) {
            val stride = WIDTH + padding
            val ints = IntArray(offset + stride * HEIGHT + PADDING_INTS) { MARKER_INT }
            val target = PixelBuffer.ofInts(ints, WIDTH, HEIGHT, alphaKind, stride, offset)
            tight.convertInto(target)
            return target
        }
        val stride = WIDTH * 4 + padding
        val bytes = ByteArray(offset + stride * HEIGHT + PADDING_BYTES) { MARKER_BYTE }
        val target = PixelBuffer.ofBytes(bytes, WIDTH, HEIGHT, layout, alphaKind, stride, offset)
        tight.convertInto(target)
        return target
    }

    /** Every pair of a layout and an alpha kind, for a test that runs a hand-off with each. */
    public val formats: List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    /**
     * The pattern in [layout] with [alphaKind] in every shape that a hand-off can meet: with no padding, with an
     * offset and padding, and with padding at offset 0. New buffers on each call.
     */
    public fun createShapes(layout: PixelLayout, alphaKind: AlphaKind): List<PixelBuffer> = listOf(
        create(layout, alphaKind),
        createPadded(layout, alphaKind),
        createPadded(layout, alphaKind, offset = 0, padding = if (layout == PixelLayout.ArgbInt) PADDING_INTS else PADDING_BYTES),
        createPadded(layout, alphaKind, offset = 0, padding = if (layout == PixelLayout.ArgbInt) 1 else 4),
    )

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
