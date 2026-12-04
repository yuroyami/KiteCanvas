/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:kotlin.jvm.JvmName("Checkerboard")

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer

private const val LIGHT_GREY: Int = 0xFFCCCCCC.toInt()
private const val DARK_GREY: Int = 0xFF666666.toInt()

/**
 * An opaque backdrop of two greys in squares of [cell] pixels.
 *
 * The top left square is light grey `0xFFCCCCCC`, and the squares next to it are dark grey `0xFF666666`.
 * A backdrop of one colour reads the same either way up, so a draw test can use this one to see a flip.
 * The result is a new [PixelLayout.ArgbInt][io.github.yuroyami.kitecanvas.pixels.PixelLayout.ArgbInt]
 * buffer with [AlphaKind.Opaque].
 * Throws [IllegalArgumentException] for a negative size or a [cell] smaller than 1.
 */
@kotlin.jvm.JvmOverloads
public fun checkerboard(width: Int, height: Int, cell: Int = 2): PixelBuffer {
    require(cell >= 1) { "cell $cell is smaller than 1" }
    require(width >= 0 && height >= 0) { "Size ${width}x$height is negative" }
    val pixels = IntArray(width * height) {
        val x = it % width
        val y = it / width
        if ((x / cell + y / cell) % 2 == 0) LIGHT_GREY else DARK_GREY
    }
    return PixelBuffer.ofInts(pixels, width, height, AlphaKind.Opaque)
}
