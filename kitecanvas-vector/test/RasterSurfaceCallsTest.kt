/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

/** The calls of [RasterSurface] that KitePDF's canvas needs beyond painting: the paint box and pixel writes. */
class RasterSurfaceCallsTest {

    private fun rect(x: Double, y: Double, w: Double, h: Double) = KitePath.Builder().apply { rectangle(x, y, w, h) }.build()
    private val I = KiteMatrix.IDENTITY
    private val red = Paint.Solid(KiteColor.argb(0xFFFF0000.toInt()))

    @Test
    fun paintBoundsFollowTheLayerAndTheClip() {
        val s = RasterSurface(40, 30)
        assertEquals(PixelRect(0, 0, 40, 30), s.paintBounds(), "a new surface")
        s.pushClip(rect(4.5, 3.2, 20.0, 10.0))
        assertEquals(PixelRect(4, 3, 25, 14), s.paintBounds(), "after a clip, in whole pixels")
        s.pushLayer(bounds = Bounds(10.0, 0.0, 40.0, 8.0))
        assertEquals(PixelRect(10, 3, 25, 8), s.paintBounds(), "inside a layer with bounds")
        s.pushClip(rect(30.0, 20.0, 5.0, 5.0))
        assertEquals(PixelRect.EMPTY, s.paintBounds(), "a clip outside the layer leaves nothing")
        s.popClip()
        assertEquals(PixelRect(10, 3, 25, 8), s.paintBounds(), "after the inner clip pops")
        s.popLayer()
        assertEquals(PixelRect(4, 3, 25, 14), s.paintBounds(), "after the layer pops")
        s.popClip()
        assertEquals(PixelRect(0, 0, 40, 30), s.paintBounds(), "after the clip pops")
    }

    @Test
    fun writePixelsReplacesPixelsInsideTheBoxOnlyAndIgnoresTheClip() {
        val s = RasterSurface(10, 10)
        s.fill(rect(0.0, 0.0, 10.0, 10.0), red)
        s.pushClip(rect(0.0, 0.0, 1.0, 1.0))
        val see = intArrayOf(0x00000000, 0x80000080.toInt(), 0x40FFFFFF, 0xFF00FF00.toInt(), 0x01020304, 0x7F7F7F7F)
        val straight = PixelBuffer.ofInts(see, 3, 2, AlphaKind.Straight)
        val kept = straight.converted(PixelLayout.ArgbInt, AlphaKind.Premultiplied)
        s.writePixels(straight, 4, 5)
        s.popClip()
        val out = s.toPixelBuffer()
        for (y in 0 until 10) for (x in 0 until 10) {
            val inside = x in 4..6 && y in 5..6
            val want = if (inside) kept.argbAt(x - 4, y - 5) else 0xFFFF0000.toInt()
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

    @Test
    fun aCaptureReturnsItsPaintsAndLeavesTheSurfaceAlone() {
        val s = RasterSurface(10, 10)
        s.fill(rect(0.0, 0.0, 10.0, 10.0), Paint.Solid(KiteColor.argb(0xFF0000FF.toInt())))
        val before = s.snapshot().ints.copyOf()
        val shot = s.capture(PixelRect.ofSize(2, 3, 4, 4)) { s.fill(rect(3.0, 4.0, 2.0, 2.0), red) }
        assertEquals(4, shot.width)
        for (y in 0 until 4) for (x in 0 until 4) {
            val inside = x in 1..2 && y in 1..2
            assertEquals(if (inside) 0xFFFF0000.toInt() else 0, shot.ints[y * 4 + x], "captured pixel ($x, $y)")
        }
        assertEquals(before.toList(), s.snapshot().ints.toList(), "the surface is unchanged")
    }

    @Test
    fun aCaptureIgnoresTheClipsFromBeforeIt() {
        val s = RasterSurface(10, 10)
        s.pushClip(rect(0.0, 0.0, 1.0, 1.0))
        val shot = s.capture(PixelRect.ofSize(0, 0, 10, 10)) { s.fill(rect(0.0, 0.0, 10.0, 10.0), red) }
        assertEquals(List(100) { 0xFFFF0000.toInt() }, shot.ints.toList())
        s.fill(rect(0.0, 0.0, 10.0, 10.0), red)
        assertEquals(0, s.toPixelBuffer().argbAt(5, 5), "the clip applies again after the capture")
    }

    @Test
    fun aCaptureStartsFromItsInitialBufferAndNests() {
        val s = RasterSurface(4, 1)
        val start = PixelBuffer.ofInts(intArrayOf(0xFF00FF00.toInt(), 0x80000000.toInt(), 0, 0), 4, 1, AlphaKind.Straight)
        var inner: PixelBuffer? = null
        val shot = s.capture(PixelRect.ofSize(0, 0, 4, 1), start) {
            s.fill(rect(2.0, 0.0, 1.0, 1.0), red)
            inner = s.capture(PixelRect.ofSize(3, 0, 1, 1)) { s.fill(rect(0.0, 0.0, 4.0, 1.0), red) }
        }
        assertEquals(listOf(0xFF00FF00.toInt(), 0x80000000.toInt(), 0xFFFF0000.toInt(), 0), shot.ints.toList())
        assertEquals(listOf(0xFFFF0000.toInt()), inner?.ints?.toList())
    }

    @Test
    fun aCaptureWhoseContentThrowsLeavesTheSurfaceUsable() {
        val s = RasterSurface(4, 4)
        s.pushClip(rect(0.0, 0.0, 2.0, 4.0))
        val e = runCatching {
            s.capture(PixelRect.ofSize(0, 0, 4, 4)) {
                s.pushLayer(alpha = 0.5)
                s.pushClip(rect(0.0, 0.0, 1.0, 1.0))
                error("content failed")
            }
        }.exceptionOrNull()
        assertEquals("content failed", e?.message)
        assertEquals(PixelRect(0, 0, 2, 4), s.paintBounds(), "the clip from before the capture is back")
        s.popClip()
        s.fill(rect(0.0, 0.0, 4.0, 4.0), red)
        assertEquals(0xFFFF0000.toInt(), s.toPixelBuffer().argbAt(3, 3), "the surface paints as before")
    }

    @Test
    fun contentCannotPopTheCaptureLayer() {
        val s = RasterSurface(2, 1)
        val shot = s.capture(PixelRect.ofSize(0, 0, 2, 1)) {
            s.fill(rect(0.0, 0.0, 1.0, 1.0), red)
            assertFailsWith<IllegalStateException> { s.popLayer() }
        }
        assertEquals(0xFFFF0000.toInt(), shot.ints[0])
        assertEquals(0, s.toPixelBuffer().argbAt(0, 0), "nothing reached the surface")
    }

    @Test
    fun aColorTableDrawsFlatBandsWithNoBlend() {
        val colors = listOf(0xFF000000.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt())
        val s = RasterSurface(60, 1)
        s.fill(rect(0.0, 0.0, 60.0, 1.0), Paint.LinearGradient(0.0, 0.0, 60.0, 0.0, GradientColors.Table(colors.map { KiteColor.argb(it) })))
        val out = s.toPixelBuffer()
        val seen = (0 until 60).map { out.argbAt(it, 0) }
        assertEquals(colors, seen.distinct(), "every pixel is one of the four entries, in order")
        // The nearest entry: offsets 0, 1/3, 2/3 and 1, so the bands are 10, 20, 20 and 10 pixels wide.
        assertEquals(listOf(10, 20, 20, 10), colors.map { c -> seen.count { it == c } })
    }

    @Test
    fun aColorTableFollowsTheSpreads() {
        val table = GradientColors.Table(listOf(KiteColor.argb(0xFF000000.toInt()), KiteColor.argb(-1)))
        val s = RasterSurface(30, 1)
        s.fill(rect(0.0, 0.0, 30.0, 1.0), Paint.RadialGradient(0.0, 0.0, 0.0, 0.0, 0.0, 10.0, table, Spread.Pad, Spread.None))
        val out = s.toPixelBuffer()
        assertEquals(0xFF000000.toInt(), out.argbAt(2, 0))
        assertEquals(0xFFFFFFFF.toInt(), out.argbAt(8, 0))
        assertEquals(0, out.argbAt(20, 0), "nothing past an end with no spread")
    }

    @Test
    fun aSurfaceDrawsIntoAPartOfAnExistingBuffer() {
        val page = PixelBuffer.ofInts(IntArray(8 * 6) { 0xFF102030.toInt() }, 8, 6, AlphaKind.Premultiplied)
        val s = RasterSurface(page.subBuffer(2, 1, 4, 3))
        assertEquals(PixelRect(0, 0, 4, 3), s.bounds)
        s.fill(rect(-5.0, -5.0, 7.0, 20.0), red)
        s.pushLayer(isolated = false)
        s.fill(rect(3.0, 2.0, 1.0, 1.0), red)
        s.popLayer()
        for (y in 0 until 6) for (x in 0 until 8) {
            val painted = y in 1..3 && x in 2..3 || x == 5 && y == 3
            assertEquals(if (painted) 0xFFFF0000.toInt() else 0xFF102030.toInt(), page.argbAt(x, y), "pixel ($x, $y)")
        }
        assertEquals(0xFF102030.toInt(), s.snapshot(PixelRect(2, 0, 3, 1)).ints[0])
        s.clear()
        assertEquals(12, page.ints.count { it == 0 }, "clear stays inside the part")
    }

    @Test
    fun aSurfaceRefusesABufferThatItCannotDrawInto() {
        assertFailsWith<IllegalArgumentException> { RasterSurface(PixelBuffer.allocate(2, 2, PixelLayout.ArgbInt, AlphaKind.Straight)) }
        assertFailsWith<IllegalArgumentException> { RasterSurface(PixelBuffer.allocate(2, 2, PixelLayout.RgbaBytes, AlphaKind.Premultiplied)) }
    }

    @Test
    fun asPixelBufferIsTheSurfaceItselfAndToPixelBufferIsACopy() {
        val s = RasterSurface(2, 1)
        val live = s.asPixelBuffer()
        val copy = s.toPixelBuffer(AlphaKind.Premultiplied)
        assertSame(live, s.asPixelBuffer())
        s.fill(rect(0.0, 0.0, 1.0, 1.0), Paint.Solid(KiteColor(1.0, 0.0, 0.0, 0.5)))
        assertEquals(0x80800000.toInt(), live.ints[live.offset])
        assertEquals(0, copy.ints[0])
        assertEquals(0x80FF0000.toInt(), s.toPixelBuffer().argbAt(0, 0))
        assertEquals(0xFFFF0000.toInt(), s.toPixelBuffer(AlphaKind.Opaque).argbAt(0, 0))
    }

    @Test
    fun theAlphaOfAPaintCallMultipliesEveryKindOfPaint() {
        val half = KiteColor(0.0, 0.5, 1.0, 0.5)
        val colors = GradientColors.Stops(GradientStop(0.0, half), GradientStop(1.0, half))
        val quarter = RasterSurface(4, 1).apply { fill(rect(0.0, 0.0, 4.0, 1.0), Paint.Solid(KiteColor(0.0, 0.5, 1.0, 0.25))) }.snapshot().ints.toList()
        val paints = listOf(
            Paint.Solid(half), Paint.LinearGradient(0.0, 0.0, 4.0, 0.0, colors), Paint.RadialGradient(0.0, 0.0, 0.0, 0.0, 0.0, 4.0, colors),
        )
        for (paint in paints) {
            assertEquals(quarter, RasterSurface(4, 1).apply { fill(rect(0.0, 0.0, 4.0, 1.0), paint, alpha = 0.5) }.snapshot().ints.toList(), "$paint")
            val line = KitePath.Builder().apply { moveTo(0.0, 0.5); lineTo(4.0, 0.5) }.build()
            assertEquals(quarter, RasterSurface(4, 1).apply { stroke(line, paint, StrokeStyle(1.0), alpha = 0.5) }.snapshot().ints.toList(), "stroke $paint")
        }
    }

    @Test
    fun theFloorKeepsAThinStrokeVisible() {
        val line = KitePath.Builder().apply { moveTo(0.0, 0.5); lineTo(4.0, 0.5) }.build()
        fun alpha(width: Double, floor: StrokeFloor) = RasterSurface(4, 1).apply { stroke(line, red, StrokeStyle(width), floor = floor) }.toPixelBuffer().argbAt(2, 0) ushr 24
        assertEquals(0, alpha(0.0, StrokeFloor.NONE))
        assertEquals(255, alpha(0.0, StrokeFloor(1.0, 0.5)))
        assertEquals(128, alpha(0.01, StrokeFloor(1.0, 0.5)))
    }

    @Test
    fun drawPixelsAtAPlaceFollowsTheClipTheMaskTheAlphaAndTheMode() {
        val white = PixelBuffer.ofInts(IntArray(16) { -1 }, 4, 4, AlphaKind.Straight).subBuffer(1, 1, 3, 2)
        val s = RasterSurface(4, 3)
        s.clear(KiteColor(0.0, 0.0, 0.0))
        s.pushClip(rect(0.0, 0.0, 4.0, 2.0))
        s.drawPixels(white, 2, 1, alpha = 0.5, mask = AlphaMask(PixelRect(2, 1, 4, 3), floatArrayOf(1f, 0.5f, 1f, 1f)))
        val p = s.toPixelBuffer()
        val want = mapOf((2 to 1) to 0xFF808080.toInt(), (3 to 1) to 0xFF404040.toInt())
        for (y in 0 until 3) for (x in 0 until 4) assertEquals(want[x to y] ?: 0xFF000000.toInt(), p.argbAt(x, y), "pixel ($x, $y)")
        s.drawPixels(white, 0, 0, blendMode = KiteBlendMode.Difference)
        assertEquals(-1, s.toPixelBuffer().argbAt(0, 0))
        s.drawPixels(white, 0, 0, blendMode = KiteBlendMode.Difference)
        assertEquals(0xFF000000.toInt(), s.toPixelBuffer().argbAt(0, 0), "white differs from white by nothing")
        s.drawPixels(white, Int.MAX_VALUE, Int.MAX_VALUE)
        s.drawPixels(white, Int.MIN_VALUE, Int.MIN_VALUE)
        s.drawPixels(white, -2, -1)
        assertEquals(-1, s.toPixelBuffer().argbAt(0, 0), "the last pixel of the buffer lands at the corner")
    }

    @Test
    fun drawPixelsAtAPlaceEqualsALayerWithTheSamePixels() {
        val buffer = PixelBuffer.ofInts(IntArray(30) { i -> (i * 8 shl 24) or (i * 0x070503 and 0xFFFFFF) }, 6, 5, AlphaKind.Straight)
        val mask = AlphaMask(PixelRect(1, 1, 7, 6), FloatArray(30) { it / 29f })
        for (mode in listOf(KiteBlendMode.Normal, KiteBlendMode.Multiply, KiteBlendMode.Plus)) {
            fun surface() = RasterSurface(9, 8).apply {
                fill(rect(2.0, 0.0, 5.0, 8.0), Paint.Solid(KiteColor(0.8, 0.5, 0.1, 0.7)))
                pushClip(rect(1.5, 1.2, 5.0, 5.0))
            }
            val direct = surface().apply { drawPixels(buffer, 1, 2, 0.5, mode, mask) }
            val layered = surface().apply { pushLayer(0.5, mode); writePixels(buffer, 1, 2); popLayer(mask) }
            assertEquals(layered.snapshot().ints.toList(), direct.snapshot().ints.toList(), "$mode")
        }
    }

    @Test
    fun theResultOfPaintBoundsGoesStraightToCapture() {
        val s = RasterSurface(9, 8)
        s.pushClip(rect(1.5, 1.2, 5.0, 5.0))
        val shot = s.capture(s.paintBounds()) { s.fill(rect(0.0, 0.0, 9.0, 8.0), red) }
        assertEquals(listOf(6, 6), listOf(shot.width, shot.height))
    }

    @Test
    fun restoreClosesWhatOpenedAfterTheMark() {
        val s = RasterSurface(4, 1)
        s.pushClip(rect(0.0, 0.0, 3.0, 1.0))
        val mark = s.mark()
        assertEquals(mark, s.mark())
        s.pushClip(rect(0.0, 0.0, 2.0, 1.0))
        assertNotEquals(mark, s.mark())
        s.pushLayer(alpha = 0.5)
        s.pushLayer()
        s.fill(rect(0.0, 0.0, 4.0, 1.0), red)
        s.restore(mark)
        assertEquals(mark, s.mark())
        assertEquals(PixelRect(0, 0, 3, 1), s.paintBounds())
        assertEquals(listOf(0x80, 0x80, 0, 0), List(4) { s.toPixelBuffer().argbAt(it, 0) ushr 24 }, "the layers composite as popLayer does")
        s.restore(mark)
    }

    @Test
    fun aMarkThatIsClosedIsRefusedAndNothingChanges() {
        val s = RasterSurface(4, 1)
        s.pushClip(rect(0.0, 0.0, 3.0, 1.0))
        val closed = s.mark()
        s.popClip()
        s.pushClip(rect(0.0, 0.0, 3.0, 1.0))
        val open = s.mark()
        assertNotEquals(closed, open, "another clip of the same size")
        assertFailsWith<IllegalStateException> { s.restore(closed) }
        assertEquals(open, s.mark())
        s.capture(s.bounds) {
            s.pushLayer()
            val inside = s.mark()
            assertFailsWith<IllegalStateException> { s.restore(open) }
            assertEquals(inside, s.mark())
        }
        assertEquals(open, s.mark())
    }

    @Test
    fun aPopWithNothingOpenIsRefused() {
        val s = RasterSurface(2, 1)
        assertFailsWith<IllegalStateException> { s.popClip() }
        assertFailsWith<IllegalStateException> { s.popLayer() }
        s.pushClip(rect(0.0, 0.0, 1.0, 1.0))
        s.pushLayer()
        assertFailsWith<IllegalStateException> { s.popClip() }
        s.popLayer()
        s.popClip()
    }

    @Test
    fun aBoxOutsideTheSurfaceIsRefused() {
        val s = RasterSurface(4, 3)
        assertFailsWith<IllegalArgumentException> { s.snapshot(PixelRect(0, 0, 5, 3)) }
        assertFailsWith<IllegalArgumentException> { s.capture(PixelRect(-1, 0, 2, 3)) {} }
        assertEquals(0, s.snapshot(PixelRect.EMPTY).width)
    }
}
