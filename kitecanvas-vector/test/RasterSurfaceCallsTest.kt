/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import kotlin.test.Test
import kotlin.test.assertEquals

/** The calls of [RasterSurface] that KitePDF's canvas needs beyond painting: the paint box and pixel writes. */
class RasterSurfaceCallsTest {

    private fun rect(x: Double, y: Double, w: Double, h: Double) = KitePath.Builder().apply { rectangle(x, y, w, h) }.build()
    private val I = KiteMatrix.IDENTITY
    private val red = Paint.Solid(0xFFFF0000.toInt())

    @Test
    fun paintBoundsFollowTheLayerAndTheClip() {
        val s = RasterSurface(40, 30)
        assertEquals(Bounds(0.0, 0.0, 40.0, 30.0), s.paintBounds(), "a new surface")
        s.pushClip(rect(4.5, 3.2, 20.0, 10.0), I)
        assertEquals(Bounds(4.0, 3.0, 25.0, 14.0), s.paintBounds(), "after a clip, in whole pixels")
        s.pushLayer(bounds = Bounds(10.0, 0.0, 40.0, 8.0))
        assertEquals(Bounds(10.0, 3.0, 25.0, 8.0), s.paintBounds(), "inside a layer with bounds")
        s.pushClip(rect(30.0, 20.0, 5.0, 5.0), I)
        assertEquals(Bounds(0.0, 0.0, 0.0, 0.0), s.paintBounds(), "a clip outside the layer leaves nothing")
        s.popClip()
        assertEquals(Bounds(10.0, 3.0, 25.0, 8.0), s.paintBounds(), "after the inner clip pops")
        s.popLayer()
        assertEquals(Bounds(4.0, 3.0, 25.0, 14.0), s.paintBounds(), "after the layer pops")
        s.popClip()
        assertEquals(Bounds(0.0, 0.0, 40.0, 30.0), s.paintBounds(), "after the clip pops")
    }

    @Test
    fun writePixelsReplacesPixelsInsideTheBoxOnlyAndIgnoresTheClip() {
        val s = RasterSurface(10, 10)
        s.fill(rect(0.0, 0.0, 10.0, 10.0), I, red)
        s.pushClip(rect(0.0, 0.0, 1.0, 1.0), I)
        val see = intArrayOf(0x00000000, 0x80000080.toInt(), 0x40FFFFFF, 0xFF00FF00.toInt(), 0x01020304, 0x7F7F7F7F)
        s.writePixels(PixelBuffer.ofInts(see, 3, 2, AlphaKind.Straight), 4, 5)
        s.popClip()
        val out = s.toPixelBuffer()
        for (y in 0 until 10) for (x in 0 until 10) {
            val inside = x in 4..6 && y in 5..6
            val want = if (inside) RasterBlend.unpremultiply(RasterBlend.premultiply(see[(y - 5) * 3 + (x - 4)])) else 0xFFFF0000.toInt()
            assertEquals(want, out.argbAt(x, y), "pixel ($x, $y)")
        }
    }

    @Test
    fun writePixelsKeepsPremultipliedBytesAsTheyAre() {
        val s = RasterSurface(2, 1)
        // A premultiplied pixel whose straight value would round: red 3 under alpha 7.
        val bytes = byteArrayOf(3, 0, 0, 7, 0, 0, 0, 0)
        s.writePixels(PixelBuffer.ofBytes(bytes, 2, 1, PixelLayout.RgbaBytes, AlphaKind.Premultiplied), 0, 0)
        assertEquals(0x07030000, s.snapshot().ints[0])
    }

    @Test
    fun writePixelsDropsThePartOutsideTheSurface() {
        val s = RasterSurface(4, 4)
        val buffer = PixelBuffer.ofInts(IntArray(9) { 0xFF0000FF.toInt() }, 3, 3, AlphaKind.Straight)
        s.writePixels(buffer, 2, -1)
        s.writePixels(buffer, Int.MAX_VALUE - 1, Int.MIN_VALUE)
        val out = s.toPixelBuffer()
        for (y in 0 until 4) for (x in 0 until 4) {
            assertEquals(if (x >= 2 && y <= 1) 0xFF0000FF.toInt() else 0, out.argbAt(x, y), "pixel ($x, $y)")
        }
    }
}
