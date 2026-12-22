/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals

/** [RasterBlend] follows the formulas of W3C Compositing and Blending Level 1. */
class RasterBlendTest {

    /** An opaque orange pixel, (1, 0.5, 0): the 0.5 reads as 128 / 255. */
    private val orange = RasterBlend.pack(1.0, 0.5, 0.0, 1.0)

    private fun near(expected: Int, actual: Int) {
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val e = expected ushr shift and 255
            val a = actual ushr shift and 255
            assertEquals(true, kotlin.math.abs(e - a) <= 1, "channel at bit $shift: expected $e, got $a")
        }
    }

    @Test
    fun normalPaintsOverByTheSourceAlpha() {
        // Half red over opaque blue: half of each.
        val blue = RasterBlend.pack(0.0, 0.0, 1.0, 1.0)
        near(0xFF800080.toInt(), RasterBlend().over(blue, 0.5, 0.0, 0.0, 0.5, KiteBlendMode.Normal))
        // Over a transparent pixel, the source as it is.
        near(0x80800000.toInt(), RasterBlend().over(0, 0.5, 0.0, 0.0, 0.5, KiteBlendMode.Multiply))
    }

    @Test
    fun separableModesFollowTheirFormulas() {
        val blend = RasterBlend()
        near(0xFF804000.toInt(), blend.over(orange, 0.5, 0.5, 1.0, 1.0, KiteBlendMode.Multiply))
        near(0xFFFFC0FF.toInt(), blend.over(orange, 0.5, 0.5, 1.0, 1.0, KiteBlendMode.Screen))
        near(0xFF8000FF.toInt(), blend.over(orange, 0.5, 0.5, 1.0, 1.0, KiteBlendMode.Difference))
    }

    @Test
    fun hueOfAGraySourceGivesAGrayOfTheBackdropLuminosity() {
        // A gray has no saturation, so the result is the gray of the luminosity of red: 0.3.
        val red = RasterBlend.pack(1.0, 0.0, 0.0, 1.0)
        near(0xFF4D4D4D.toInt(), RasterBlend().over(red, 0.5, 0.5, 0.5, 1.0, KiteBlendMode.Hue))
    }

    @Test
    fun oneInstanceGivesTheSameAnswersAsFreshOnes() {
        val shared = RasterBlend()
        for (mode in KiteBlendMode.entries) {
            val expected = RasterBlend().over(orange, 0.2, 0.4, 0.6, 0.8, mode)
            assertEquals(expected, shared.over(orange, 0.2, 0.4, 0.6, 0.8, mode), "mode $mode")
        }
    }

    /** The formula of each mode for one channel, from ISO 32000-1, 11.3.5, and null for the four modes that need all three. */
    private fun formula(mode: KiteBlendMode, b: Double, s: Double): Double? = when (mode) {
        KiteBlendMode.Normal -> s
        KiteBlendMode.Multiply -> b * s
        KiteBlendMode.Screen -> b + s - b * s
        KiteBlendMode.Overlay -> hardLight(s, b)
        KiteBlendMode.Darken -> min(b, s)
        KiteBlendMode.Lighten -> max(b, s)
        KiteBlendMode.ColorDodge -> if (b == 0.0) 0.0 else if (s >= 1) 1.0 else min(1.0, b / (1 - s))
        KiteBlendMode.ColorBurn -> if (b >= 1.0) 1.0 else if (s <= 0) 0.0 else 1 - min(1.0, (1 - b) / s)
        KiteBlendMode.HardLight -> hardLight(b, s)
        KiteBlendMode.SoftLight -> if (s <= 0.5) b - (1 - 2 * s) * b * (1 - b) else {
            b + (2 * s - 1) * ((if (b <= 0.25) ((16 * b - 12) * b + 4) * b else sqrt(b)) - b)
        }
        KiteBlendMode.Difference -> abs(b - s)
        KiteBlendMode.Exclusion -> b + s - 2 * b * s
        KiteBlendMode.Hue, KiteBlendMode.Saturation, KiteBlendMode.Color, KiteBlendMode.Luminosity, KiteBlendMode.Plus -> null
    }

    private fun hardLight(b: Double, s: Double) = if (s <= 0.5) b * 2 * s else b + (2 * s - 1) - b * (2 * s - 1)

    @Test
    fun eachSeparableModeFollowsItsFormulaAtEveryAlpha() {
        val levels = listOf(0.0, 0.2, 0.4, 0.6, 1.0)
        for (mode in KiteBlendMode.entries) for (b in levels) for (s in levels) for (ab in listOf(0.0, 0.6, 1.0)) for (a in listOf(0.4, 1.0)) {
            val mixed = formula(mode, b, s) ?: continue
            val dst = RasterBlend.pack(b * ab, b * ab, b * ab, ab)
            // ISO 32000-1, 11.3.6, premultiplied: the part of the source over nothing, the backdrop beside the source, and both.
            val c = (1 - ab) * a * s + (1 - a) * ab * b + a * ab * mixed
            near(RasterBlend.pack(c, c, c, a + ab - a * ab), RasterBlend().over(dst, s * a, s * a, s * a, a, mode))
        }
    }

    private fun lum(c: List<Double>) = 0.3 * c[0] + 0.59 * c[1] + 0.11 * c[2]

    private fun sat(c: List<Double>) = c.max() - c.min()

    /** SetLum of ISO 32000-1, 11.3.5.3. */
    private fun withLum(c: List<Double>, l: Double): List<Double> {
        val moved = c.map { it + l - lum(c) }
        val low = moved.min()
        val high = moved.max()
        return moved.map { if (low < 0) l + (it - l) * l / (l - low) else it }.map { if (high > 1) l + (it - l) * (1 - l) / (high - l) else it }
    }

    /** SetSat of ISO 32000-1, 11.3.5.3: the lowest channel goes to 0 and the highest to [s]. */
    private fun withSat(c: List<Double>, s: Double) = c.map { if (sat(c) == 0.0) 0.0 else (it - c.min()) * s / sat(c) }

    @Test
    fun theFourModesOfHueAndLuminosityFollowTheirFormulas() {
        val colors = listOf(listOf(1.0, 0.4, 0.0), listOf(0.2, 0.2, 0.8), listOf(0.0, 0.6, 0.4), listOf(0.4, 0.4, 0.4), listOf(1.0, 1.0, 0.2))
        for (b in colors) for (s in colors) for (ab in listOf(0.6, 1.0)) for (a in listOf(0.4, 1.0)) {
            val mixed = mapOf(
                KiteBlendMode.Hue to withLum(withSat(s, sat(b)), lum(b)), KiteBlendMode.Saturation to withLum(withSat(b, sat(s)), lum(b)),
                KiteBlendMode.Color to withLum(s, lum(b)), KiteBlendMode.Luminosity to withLum(b, lum(s)),
            )
            val dst = RasterBlend.pack(b[0] * ab, b[1] * ab, b[2] * ab, ab)
            for ((mode, m) in mixed) {
                val c = List(3) { (1 - ab) * a * s[it] + (1 - a) * ab * b[it] + a * ab * m[it] }
                near(RasterBlend.pack(c[0], c[1], c[2], a + ab - a * ab), RasterBlend().over(dst, s[0] * a, s[1] * a, s[2] * a, a, mode))
            }
        }
    }

    @Test
    fun plusAddsUpToOne() {
        val dst = RasterBlend.pack(0.4, 0.2, 0.6, 0.6)
        near(RasterBlend.pack(0.6, 0.6, 0.6, 1.0), RasterBlend().over(dst, 0.2, 0.4, 0.0, 0.4, KiteBlendMode.Plus))
        near(RasterBlend.pack(1.0, 0.2, 1.0, 1.0), RasterBlend().over(dst, 0.8, 0.0, 0.8, 0.8, KiteBlendMode.Plus))
        near(dst, RasterBlend().over(dst, 0.0, 0.0, 0.0, 0.0, KiteBlendMode.Plus))
    }
}
