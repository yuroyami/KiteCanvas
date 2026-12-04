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
