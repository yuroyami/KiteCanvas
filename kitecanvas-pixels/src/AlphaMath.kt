/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

/** Turns premultiplied channel [c] back into a straight channel for alpha [a], rounded to the nearest value. */
internal fun unpremultiply(c: Int, a: Int): Int =
    if (a == 0) 0 else minOf((c * 255 + a / 2) / a, 255)

/** Returns `c * a / 255` rounded to the nearest value, with the rounding of Skia's `SkMulDiv255Round`. */
internal fun mulDiv255(c: Int, a: Int): Int {
    val p = c * a + 128
    return (p + (p shr 8)) shr 8
}
