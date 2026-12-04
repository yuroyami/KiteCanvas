/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SourceOverTest {

    private val w = TestPattern.WIDTH
    private val h = TestPattern.HEIGHT

    @Test
    fun anOpaqueTopGivesTheTop() {
        val top = checkerboard(w, h, cell = 1)
        val result = sourceOver(top, TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Premultiplied))
        assertEquals(AlphaKind.Premultiplied, result.alphaKind)
        assertSamePixels(top.converted(PixelLayout.ArgbInt, AlphaKind.Premultiplied), result)
    }

    @Test
    fun aTransparentTopGivesTheBottom() {
        val top = PixelBuffer.ofInts(IntArray(w * h), w, h, AlphaKind.Premultiplied)
        val board = checkerboard(w, h)
        val overBoard = sourceOver(top, board)
        assertEquals(AlphaKind.Opaque, overBoard.alphaKind)
        assertSamePixels(board, overBoard)

        val pattern = TestPattern.create(PixelLayout.BgraBytes, AlphaKind.Premultiplied)
        assertSamePixels(pattern, sourceOver(top, pattern))
    }

    @Test
    fun aHalfTransparentPixelMatchesTheHandResult() {
        // Top: straight red at alpha 128, so premultiplied (a, r, g, b) = (128, 128, 0, 0).
        val top = PixelBuffer.ofInts(intArrayOf(0x80FF0000.toInt()), 1, 1, AlphaKind.Straight)
        val bottom = PixelBuffer.ofInts(intArrayOf(0xFF0010FF.toInt()), 1, 1, AlphaKind.Opaque)
        // a = 128 + 255 * 127 / 255 = 255, r = 128, g = 16 * 127 / 255 = 7.97, so 8, b = 255 * 127 / 255 = 127.
        val result = sourceOver(top, bottom)
        assertEquals(AlphaKind.Opaque, result.alphaKind)
        assertEquals(PixelLayout.ArgbInt, result.layout)
        assertEquals(0xFF80087F.toInt(), result.ints[0])
    }

    @Test
    fun sizeMismatchThrows() {
        assertFailsWith<IllegalArgumentException> { sourceOver(checkerboard(7, 5), checkerboard(5, 7)) }
    }
}
