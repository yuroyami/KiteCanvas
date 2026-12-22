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

/** 2 to the power of 24 over each alpha, rounded up. A multiply and a shift then divide as [unpremultiply] does, exactly. */
internal val RECIPROCALS: IntArray = IntArray(256) { a -> if (a == 0) 0 else ((1 shl 24) + a - 1) / a }

/** The packed straight pixel [p] with its colour multiplied by its alpha, each channel as [mulDiv255] gives it. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun premultiplyArgb(p: Int): Int {
    val a = p ushr 24
    if (a == 255) return p
    if (a == 0) return 0
    // Red and blue in one multiply: no channel reaches into the next, because 255 * 255 + 128 + 254 is under 65,536.
    var rb = (p and 0xFF00FF) * a + 0x800080
    rb = ((rb + ((rb ushr 8) and 0xFF00FF)) ushr 8) and 0xFF00FF
    var g = ((p ushr 8) and 0xFF) * a + 0x80
    g = (g + (g ushr 8)) and 0xFF00
    return (a shl 24) or rb or g
}

/** The packed premultiplied pixel [p] as a straight one, each channel as [unpremultiply] gives it. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun unpremultiplyArgb(p: Int, reciprocals: IntArray): Int {
    val a = p ushr 24
    if (a == 255) return p
    if (a == 0) return 0
    val m = reciprocals[a]
    val half = a ushr 1
    return (a shl 24) or
        (divide((p ushr 16) and 0xFF, a, half, m) shl 16) or
        (divide((p ushr 8) and 0xFF, a, half, m) shl 8) or
        divide(p and 0xFF, a, half, m)
}

/** A channel at or over the alpha gives 255. For every other one the product stays under 2 to the power of 32. */
@Suppress("NOTHING_TO_INLINE")
private inline fun divide(c: Int, a: Int, half: Int, m: Int): Int =
    if (c >= a) 255 else ((c * 255 + half) * m) ushr 24
