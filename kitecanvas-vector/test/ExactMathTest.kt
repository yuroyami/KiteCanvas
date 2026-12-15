/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ulp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExactMathTest {

    @Test
    fun exactHypotIsWithinTwoUlpsOfHypot() {
        val values = doubleArrayOf(0.0, 1e-310, 3e-160, 1e-20, 0.1, 1.0, 3.0, 7.25, 1e10, 4e155, 1e300, 1.7e308)
        for (x in values) for (y in values) for (sx in doubleArrayOf(1.0, -1.0)) {
            val want = hypot(x * sx, y)
            val got = exactHypot(x * sx, y)
            // Two ulps: the maths library of a platform does not promise one.
            assertTrue(got == want || abs(got - want) <= 2 * want.ulp, "exactHypot(${x * sx}, $y) = $got, hypot gives $want")
        }
        assertEquals(5.0, exactHypot(3.0, 4.0))
    }

    @Test
    fun exactHypotHandlesInfinityAndNaNAsHypotDoes() {
        assertEquals(Double.POSITIVE_INFINITY, exactHypot(Double.NEGATIVE_INFINITY, Double.NaN))
        assertEquals(Double.POSITIVE_INFINITY, exactHypot(Double.NaN, Double.POSITIVE_INFINITY))
        assertTrue(exactHypot(Double.NaN, 1.0).isNaN())
        assertEquals(0.0, exactHypot(-0.0, 0.0))
    }
}
