/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AssertSamePixelsTest {

    private val w = TestPattern.WIDTH
    private val h = TestPattern.HEIGHT

    private fun pattern(): PixelBuffer = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight)

    /** A straight ARGB copy of the pattern, with each pixel taken from [source] at the new position. */
    private fun damaged(width: Int = w, height: Int = h, source: (x: Int, y: Int, p: IntArray) -> Int): PixelBuffer {
        val p = pattern().ints
        val out = IntArray(width * height) { source(it % width, it / width, p) }
        return PixelBuffer.ofInts(out, width, height, AlphaKind.Straight)
    }

    @Test
    fun equalBuffersPass() {
        for (alphaKind in AlphaKind.entries) {
            val reference = TestPattern.create(PixelLayout.ArgbInt, alphaKind)
            for (layout in PixelLayout.entries) assertSamePixels(reference, TestPattern.create(layout, alphaKind))
        }
    }

    @Test
    fun flippedRowsFail() {
        val flipped = damaged { x, y, p -> p[(h - 1 - y) * w + x] }
        assertFailsWith<AssertionError> { assertSamePixels(pattern(), flipped) }
    }

    @Test
    fun flippedColumnsFail() {
        val flipped = damaged { x, y, p -> p[y * w + (w - 1 - x)] }
        assertFailsWith<AssertionError> { assertSamePixels(pattern(), flipped) }
    }

    @Test
    fun swappedRedAndBlueFail() {
        val swapped = damaged { x, y, p ->
            val v = p[y * w + x]
            (v and 0xFF00FF00.toInt()) or ((v shr 16) and 0xFF) or ((v and 0xFF) shl 16)
        }
        assertFailsWith<AssertionError> { assertSamePixels(pattern(), swapped) }
    }

    @Test
    fun swappedWidthAndHeightFail() {
        val transposed = damaged(width = h, height = w) { x, y, p -> p[x * w + y] }
        assertFailsWith<AssertionError> { assertSamePixels(pattern(), transposed) }
    }

    @Test
    fun lostAlphaFails() {
        val opaque = damaged { x, y, p -> p[y * w + x] or 0xFF000000.toInt() }
        assertFailsWith<AssertionError> { assertSamePixels(pattern(), opaque) }
    }

    @Test
    fun differentAlphaKindsFail() {
        val premultiplied = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Premultiplied)
        assertFailsWith<AssertionError> { assertSamePixels(pattern(), premultiplied) }
    }

    @Test
    fun theMessageNamesTheFirstPixelThatDiffers() {
        // Pixel (3, 1) is pixel 10 of the master: a = 90, r = 70, g = 205, b = 170.
        val changed = damaged { x, y, p -> if (x == 3 && y == 1) 0x5A46CDAB else p[y * w + x] }
        val error = assertFailsWith<AssertionError> { assertSamePixels(pattern(), changed) }
        assertEquals("pixel (3, 1): expected 0x5A46CDAA, actual 0x5A46CDAB", error.message)
    }

    @Test
    fun toleranceAllowsASmallDifference() {
        // Green of pixel (3, 1) goes from 205 to 206.
        val nudged = damaged { x, y, p -> p[y * w + x] + if (x == 3 && y == 1) 0x100 else 0 }
        assertSamePixels(pattern(), nudged, tolerance = 1)
        assertFailsWith<AssertionError> { assertSamePixels(pattern(), nudged, tolerance = 0) }
    }

    @Test
    fun opaqueBuffersIgnoreTheStoredAlpha() {
        val a = PixelBuffer.ofInts(intArrayOf(0x00102030), 1, 1, AlphaKind.Opaque)
        val b = PixelBuffer.ofInts(intArrayOf(0xFF102030.toInt()), 1, 1, AlphaKind.Opaque)
        assertSamePixels(a, b)
    }
}
