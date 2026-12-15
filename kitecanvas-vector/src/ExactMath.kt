/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The length of ([x], [y]) from `sqrt` and basic arithmetic only. Those round the same way on
 * every target, while `kotlin.math.hypot` comes from each platform's own maths library and can
 * differ in the last bit. Scaling keeps the squares from overflowing or going to 0.
 */
internal fun exactHypot(x: Double, y: Double): Double {
    val ax = abs(x)
    val ay = abs(y)
    // As kotlin.math.hypot: an infinite side wins over NaN.
    if (ax == Double.POSITIVE_INFINITY || ay == Double.POSITIVE_INFINITY) return Double.POSITIVE_INFINITY
    if (ax.isNaN() || ay.isNaN()) return Double.NaN
    val m = max(ax, ay)
    if (m == 0.0) return 0.0
    if (m in 1e-150..1e150) return sqrt(ax * ax + ay * ay)
    // A power of two scales exactly, so the result rounds as the unscaled one would.
    val s = if (m > 1e150) TWO_TO_MINUS_600 else TWO_TO_600
    val sx = ax * s
    val sy = ay * s
    return sqrt(sx * sx + sy * sy) / s
}

private val TWO_TO_600 = Double.fromBits((1023L + 600) shl 52)
private val TWO_TO_MINUS_600 = Double.fromBits((1023L - 600) shl 52)
