/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

/**
 * The order and size of the channels of one pixel in a [PixelBuffer].
 *
 * The set is complete: one packed colour `Int`, or four bytes with alpha first or last and colour as RGB or BGR.
 * A `when` over it needs no `else`.
 */
public enum class PixelLayout {
    /** One `Int` per pixel, packed as `0xAARRGGBB`. */
    ArgbInt,

    /** Four bytes per pixel, in the order red, green, blue, alpha. */
    RgbaBytes,

    /** Four bytes per pixel, in the order blue, green, red, alpha. */
    BgraBytes,

    /** Four bytes per pixel, in the order alpha, red, green, blue. */
    ArgbBytes,

    /** Four bytes per pixel, in the order alpha, blue, green, red. */
    AbgrBytes,
}
