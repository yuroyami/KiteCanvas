/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:kotlin.jvm.JvmName("AssertSamePixels")

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlin.math.abs

/**
 * Fails with an [AssertionError] that names the first pixel that differs.
 *
 * It compares the stored alpha, red, green and blue of each pixel, row by row from the top left.
 * Each channel can differ by up to [tolerance]. For [AlphaKind.Opaque] buffers it does not compare
 * the stored alpha. The layouts can differ, but the sizes and the alpha kinds must be equal.
 * A message looks like `pixel (3, 1): expected 0x80402010, actual 0x80102040`.
 * Throws [IllegalArgumentException] for a negative [tolerance].
 */
@kotlin.jvm.JvmOverloads
public fun assertSamePixels(expected: PixelBuffer, actual: PixelBuffer, tolerance: Int = 0) {
    require(tolerance >= 0) { "tolerance $tolerance is negative" }
    if (expected.width != actual.width || expected.height != actual.height) {
        throw AssertionError(
            "size: expected ${expected.width}x${expected.height}, actual ${actual.width}x${actual.height}",
        )
    }
    if (expected.alphaKind != actual.alphaKind) {
        throw AssertionError("alpha kind: expected ${expected.alphaKind}, actual ${actual.alphaKind}")
    }
    val firstChannel = if (expected.alphaKind == AlphaKind.Opaque) 1 else 0
    for (y in 0..<expected.height) for (x in 0..<expected.width) {
        val e = expected.storedArgb(x, y)
        val a = actual.storedArgb(x, y)
        for (channel in firstChannel..3) {
            val shift = 24 - channel * 8
            val diff = abs(((e ushr shift) and 0xFF) - ((a ushr shift) and 0xFF))
            if (diff > tolerance) {
                throw AssertionError("pixel ($x, $y): expected ${hex(e)}, actual ${hex(a)}")
            }
        }
    }
}
