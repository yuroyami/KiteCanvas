/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class TestPatternTest {

    private val w = TestPattern.WIDTH
    private val h = TestPattern.HEIGHT

    // The master as straight ARGB, one row per list.
    private val rows = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight).let { p ->
        List(h) { y -> List(w) { x -> p.argbAt(x, y) } }
    }

    @Test
    fun everyRowDiffers() {
        for (a in 0..<h) for (b in a + 1..<h) assertNotEquals(rows[a], rows[b], "rows $a and $b")
    }

    @Test
    fun everyColumnDiffers() {
        val columns = List(w) { x -> List(h) { y -> rows[y][x] } }
        for (a in 0..<w) for (b in a + 1..<w) assertNotEquals(columns[a], columns[b], "columns $a and $b")
    }

    @Test
    fun redDiffersFromBlueInEveryPixel() {
        for (y in 0..<h) for (x in 0..<w) {
            val p = rows[y][x]
            assertNotEquals((p shr 16) and 0xFF, p and 0xFF, "pixel ($x, $y)")
        }
    }

    @Test
    fun theEdgeAlphasAllAppear() {
        val alphas = rows.flatten().map { it ushr 24 }.toSet()
        for (a in listOf(0, 1, 127, 128, 254, 255)) assertTrue(a in alphas, "alpha $a is missing")
    }

    @Test
    fun noTwoPixelsAreEqual() {
        val pixels = rows.flatten()
        assertEquals(pixels.size, pixels.toSet().size)
    }

    @Test
    fun createReturnsANewArrayInEveryLayoutAndAlphaKind() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val first = TestPattern.create(layout, alphaKind)
            val second = TestPattern.create(layout, alphaKind)
            val name = "$layout $alphaKind"
            assertEquals(layout, first.layout, name)
            assertEquals(alphaKind, first.alphaKind, name)
            assertEquals(w, first.width, name)
            assertEquals(h, first.height, name)
            if (layout == PixelLayout.ArgbInt) assertNotSame(first.ints, second.ints, name) else assertNotSame(first.bytes, second.bytes, name)
            assertSamePixels(first, second)
        }
    }
}
