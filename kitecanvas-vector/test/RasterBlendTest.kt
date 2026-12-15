/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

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

    @Test
    fun premultiplyAndUnpremultiplyRoundTrip() {
        val straight = 0x80FF8040.toInt()
        val premultiplied = RasterBlend.premultiply(straight)
        assertEquals(0x80804020.toInt(), premultiplied)
        assertEquals(straight, RasterBlend.unpremultiply(premultiplied))
        assertEquals(0, RasterBlend.premultiply(0x00FFFFFF))
    }
}
