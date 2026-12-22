/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The pixels that [RasterSurface] paints. */
class RasterSurfaceTest {

    private fun rect(x: Double, y: Double, w: Double, h: Double) = KitePath.Builder().apply { rectangle(x, y, w, h) }.build()

    private val red = Paint.Solid(KiteColor.argb(0xFFFF0000.toInt()))
    private val blue = Paint.Solid(KiteColor.argb(0xFF0000FF.toInt()))
    private val black = Paint.Solid(KiteColor.argb(0xFF000000.toInt()))
    private val I = KiteMatrix.IDENTITY

    private fun PixelBuffer.argb(x: Int, y: Int) = argbAt(x, y)
    private fun PixelBuffer.alpha(x: Int, y: Int) = argbAt(x, y) ushr 24
    private fun PixelBuffer.red(x: Int, y: Int) = argbAt(x, y) ushr 16 and 255
    private fun PixelBuffer.raw(x: Int, y: Int) = ints[offset + y * rowStride + x]

    @Test
    fun aThousandSquaresOnWholePixelsCoverExactlyTheirOwnPixels() {
        val s = RasterSurface(2000, 3)
        for (i in 0 until 1000) s.fill(rect(2.0 * i, 0.0, 1.0, 3.0), black)
        val p = s.toPixelBuffer()
        for (y in 0 until 3) for (x in 0 until 2000) {
            assertEquals(if (x % 2 == 0) 0xFF000000.toInt() else 0, p.argb(x, y), "pixel ($x, $y)")
        }
    }

    @Test
    fun aRoundIconHasSoftEdgesAndASolidInsideAtEachSize() {
        for (size in intArrayOf(24, 48, 96)) {
            val s = RasterSurface(size, size)
            val dot = KitePath.Builder().apply { arc(0.5, 0.5, 0.4, 0.0, 360.0); close() }.build()
            s.fill(dot, red, KiteMatrix.scaling(size.toDouble(), size.toDouble()))
            val p = s.toPixelBuffer()
            val r = 0.4 * size
            val c = 0.5 * size
            var partial = 0
            for (y in 0 until size) for (x in 0 until size) {
                // The nearest and the farthest point of the pixel square from the centre.
                val nx = max(0.0, max(x - c, c - (x + 1))); val ny = max(0.0, max(y - c, c - (y + 1)))
                val near = hypot(nx, ny)
                val far = hypot(max(abs(x - c), abs(x + 1 - c)), max(abs(y - c), abs(y + 1 - c)))
                val a = p.alpha(x, y)
                when {
                    far < r - 0.01 -> assertEquals(255, a, "inside pixel ($x, $y) at $size")
                    near > r + 0.01 -> assertEquals(0, a, "outside pixel ($x, $y) at $size")
                    a in 1..254 -> partial++
                }
            }
            assertTrue(partial >= 4 * r, "only $partial edge pixels at $size")
            val edge = (c + r).toInt()
            assertTrue(p.alpha(edge, size / 2) in 1..254, "the pixel where the right edge crosses at $size is partial")
        }
    }

    @Test
    fun poppingAClipRestoresTheClipFromBeforeIt() {
        val s = RasterSurface(10, 10)
        s.pushClip(rect(0.0, 0.0, 5.0, 10.0))
        s.pushClip(rect(0.0, 0.0, 10.0, 5.0))
        s.popClip()
        s.fill(rect(0.0, 0.0, 10.0, 10.0), red)
        s.popClip()
        val p = s.toPixelBuffer()
        assertEquals(0xFFFF0000.toInt(), p.argb(2, 8), "the left half is painted below the popped clip too")
        assertEquals(0, p.argb(7, 2), "the right half stays outside the first clip")
        s.fill(rect(0.0, 0.0, 10.0, 10.0), blue)
        assertEquals(0xFF0000FF.toInt(), s.toPixelBuffer().argb(7, 2), "with no clip left, every pixel paints")
    }

    @Test
    fun nestedClipsMatchMupdf() {
        val page = MupdfFixtures.nestedClips
        val s = RasterSurface(page.width, page.height)
        s.clear(KiteColor.argb(0xFFFFFFFF.toInt()))
        s.pushClip(KitePath.Builder().apply { moveTo(2.0, 2.0); lineTo(10.3, 2.0); lineTo(10.3, 10.4); lineTo(2.0, 10.4); lineTo(1.0, 6.0); close() }.build())
        s.pushClip(KitePath.Builder().apply { moveTo(3.0, 3.0); lineTo(10.6, 3.0); lineTo(10.6, 10.7); lineTo(3.0, 10.7); lineTo(2.5, 7.0); close() }.build())
        s.fill(rect(0.0, 0.0, 20.0, 20.0), black)
        val p = s.toPixelBuffer()
        for (y in 0 until page.height) for (x in 0 until page.width) {
            assertTrue(abs(p.red(x, y) - page.gray(x, y)) <= 8, "pixel ($x, $y): MuPDF ${page.gray(x, y)}, surface ${p.red(x, y)}")
        }
    }

    @Test
    fun aNonIsolatedLayerBlendsWithThePixelsUnderItAndAKnockoutLayerReplacesItsEarlierPaints() {
        val all = rect(0.0, 0.0, 10.0, 10.0)
        // ISO 32000-1, 11.4.5: blue multiplied onto red inside a non-isolated layer is black.
        val nonIsolated = RasterSurface(10, 10)
        nonIsolated.fill(all, red)
        nonIsolated.pushLayer(isolated = false)
        nonIsolated.fill(all, blue, blendMode = KiteBlendMode.Multiply)
        nonIsolated.popLayer()
        assertEquals(0xFF000000.toInt(), nonIsolated.toPixelBuffer().argb(5, 5))
        // 11.4.6: in a knockout layer a half blue over red shows half blue over the white surface, not over the red.
        val knockout = RasterSurface(10, 10)
        knockout.clear(KiteColor.argb(0xFFFFFFFF.toInt()))
        knockout.pushLayer(knockout = true)
        knockout.fill(all, red)
        knockout.fill(all, Paint.Solid(KiteColor(0.0, 0.0, 1.0, 0.5)))
        knockout.popLayer()
        val p = knockout.toPixelBuffer().argb(5, 5)
        assertTrue((p ushr 16 and 0xFF) in 125..130 && (p ushr 8 and 0xFF) in 125..130 && (p and 0xFF) == 255, "half blue over white: ${p.toString(16)}")
    }

    @Test
    fun anEmptyNonIsolatedLayerLeavesASeeThroughPixelAsItWas() {
        val s = RasterSurface(1, 1)
        s.fill(rect(0.0, 0.0, 1.0, 1.0), Paint.Solid(KiteColor(1.0, 0.0, 0.0, 128 / 255.0)))
        val before = s.snapshot().raw(0, 0)
        assertEquals(128, before ushr 24)
        s.pushLayer(isolated = false)
        s.popLayer()
        assertEquals(before, s.snapshot().raw(0, 0))
    }

    @Test
    fun aLayerCoversItsBoundsOnlyAndDropsTheClipsPushedInsideIt() {
        val s = RasterSurface(10, 10)
        s.pushLayer(bounds = Bounds(0.0, 0.0, 5.0, 10.0))
        s.pushClip(rect(0.0, 0.0, 1.0, 1.0))
        s.fill(rect(0.0, 0.0, 10.0, 10.0), red)
        s.popLayer()
        s.fill(rect(0.0, 9.0, 10.0, 1.0), blue)
        val p = s.toPixelBuffer()
        assertEquals(0xFFFF0000.toInt(), p.argb(0, 0), "inside the inner clip")
        assertEquals(0, p.argb(3, 3), "outside the inner clip")
        assertEquals(0xFF0000FF.toInt(), p.argb(8, 9), "the clip went with the layer")
    }

    @Test
    fun popLayerMultipliesTheLayerByTheMask() {
        val s = RasterSurface(4, 1)
        s.pushLayer()
        s.fill(rect(0.0, 0.0, 4.0, 1.0), red)
        s.popLayer(AlphaMask(PixelRect.ofSize(1, 0, 2, 1), floatArrayOf(1f, 0.5f)))
        val p = s.toPixelBuffer()
        assertEquals(0, p.alpha(0, 0), "outside the mask box")
        assertEquals(255, p.alpha(1, 0))
        assertEquals(128, p.alpha(2, 0))
        assertEquals(0, p.alpha(3, 0))
    }

    @Test
    fun aSnapshotDrawnOntoAClearSurfaceGivesTheSamePixels() {
        val s = RasterSurface(9, 7)
        s.fill(KitePath.Builder().apply { arc(4.5, 3.5, 3.0, 0.0, 360.0); close() }.build(), Paint.Solid(KiteColor(0.2, 0.6, 0.9, 0.7)))
        s.stroke(rect(1.3, 1.1, 6.0, 4.0), Paint.Solid(KiteColor.argb(0x80FF8000.toInt())), StrokeStyle(1.5))
        val shot = s.snapshot()
        for (smooth in listOf(false, true)) {
            val copy = RasterSurface(9, 7)
            copy.drawPixels(shot, I, smooth = smooth)
            val back = copy.snapshot()
            for (y in 0 until 7) for (x in 0 until 9) assertEquals(shot.raw(x, y), back.raw(x, y), "pixel ($x, $y), smooth $smooth")
        }
    }

    @Test
    fun aBufferDrawsUprightAndAScaleEnlargesIt() {
        val argb = intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0x80FFFFFF.toInt())
        val buffer = PixelBuffer.ofInts(argb, 2, 2, AlphaKind.Straight)
        val s = RasterSurface(2, 2)
        s.drawPixels(buffer, I, smooth = false)
        val p = s.toPixelBuffer()
        for (y in 0 until 2) for (x in 0 until 2) assertEquals(argb[y * 2 + x], p.argb(x, y), "pixel ($x, $y)")
        val big = RasterSurface(4, 4)
        big.drawPixels(buffer, KiteMatrix.scaling(2.0, 2.0), smooth = false)
        assertEquals(0xFF0000FF.toInt(), big.toPixelBuffer().argb(1, 3))
    }

    @Test
    fun aLinearGradientFollowsTheSpreadOfEachEnd() {
        val stops = GradientColors.Stops(GradientStop(0.0, KiteColor.argb(0xFF000000.toInt())), GradientStop(1.0, KiteColor.argb(0xFFFFFFFF.toInt())))
        fun row(start: Spread, end: Spread): PixelBuffer {
            val s = RasterSurface(30, 1)
            s.fill(rect(0.0, 0.0, 30.0, 1.0), Paint.LinearGradient(10.0, 0.0, 20.0, 0.0, stops, start, end))
            return s.toPixelBuffer()
        }
        val pad = row(Spread.Pad, Spread.Pad)
        assertEquals(0xFF000000.toInt(), pad.argb(2, 0))
        assertEquals(0xFFFFFFFF.toInt(), pad.argb(27, 0))
        for (x in 11 until 20) assertTrue(pad.red(x, 0) > pad.red(x - 1, 0), "the gradient rises at $x")
        val none = row(Spread.None, Spread.Pad)
        assertEquals(0, none.alpha(5, 0), "nothing before a start with no spread")
        assertEquals(0xFFFFFFFF.toInt(), none.argb(25, 0), "the end pads")
        val repeat = row(Spread.Repeat, Spread.Repeat)
        assertEquals(pad.argb(10, 0), repeat.argb(20, 0), "after the end it starts again")
        assertEquals(pad.argb(19, 0), repeat.argb(9, 0), "before the start it continues the same way")
        val reflect = row(Spread.Reflect, Spread.Reflect)
        assertEquals(pad.argb(19, 0), reflect.argb(20, 0), "after the end it runs back")
        assertEquals(pad.argb(10, 0), reflect.argb(9, 0), "before the start it runs back too")
    }

    @Test
    fun aGradientMovesInPremultipliedChannels() {
        val s = RasterSurface(10, 1)
        val stops = GradientColors.Stops(GradientStop(0.0, KiteColor.argb(0xFFFF0000.toInt())), GradientStop(1.0, KiteColor.argb(0x00000000)))
        s.fill(rect(0.0, 0.0, 10.0, 1.0), Paint.LinearGradient(0.0, 0.0, 10.0, 0.0, stops))
        val p = s.toPixelBuffer().argb(5, 0)
        assertTrue((p ushr 24) in 110..140, "half alpha in the middle: ${p.toString(16)}")
        assertEquals(0xFF0000, p and 0xFFFFFF, "the colour stays red, with no dark fringe")
    }

    @Test
    fun aRadialGradientPaintsCirclesAndStopsWhereItsSpreadIsNone() {
        val stops = GradientColors.Stops(GradientStop(0.0, KiteColor.argb(0xFF000000.toInt())), GradientStop(1.0, KiteColor.argb(0xFFFFFFFF.toInt())))
        fun disc(end: Spread): PixelBuffer {
            val s = RasterSurface(21, 21)
            s.fill(rect(0.0, 0.0, 21.0, 21.0), Paint.RadialGradient(10.5, 10.5, 0.0, 10.5, 10.5, 8.0, stops, Spread.Pad, end))
            return s.toPixelBuffer()
        }
        val pad = disc(Spread.Pad)
        assertTrue(pad.red(10, 10) < 10, "black at the centre")
        assertEquals(pad.argb(14, 10), pad.argb(10, 14), "the same colour at the same radius")
        assertEquals(0xFFFFFFFF.toInt(), pad.argb(0, 0), "the end pads")
        assertEquals(0, disc(Spread.None).alpha(0, 0), "nothing past an end with no spread")
        // Two circles of different centres: a focal gradient still paints its inner circle black.
        val s = RasterSurface(21, 21)
        s.fill(rect(0.0, 0.0, 21.0, 21.0), Paint.RadialGradient(6.5, 10.5, 0.0, 10.5, 10.5, 8.0, stops))
        assertTrue(s.toPixelBuffer().red(6, 10) < 20, "black at the focus")
    }

    @Test
    fun theSizeIsBounded() {
        // The scan keeps rows as wide as the surface, so a long side is refused even when the other side is 0.
        assertFailsWith<IllegalArgumentException> { RasterSurface(1_000_000_000, 0) }
        assertFailsWith<IllegalArgumentException> { RasterSurface(0, 65_537) }
        assertFailsWith<IllegalArgumentException> { RasterSurface(100, 100, maxPixels = 9_999) }
        assertEquals(10_000, RasterSurface(100, 100, maxPixels = 10_000).let { it.width * it.height })
    }

    @Test
    fun aStrokedCurveStaysOnItsOutlineUnderAStretchedMatrix() {
        // x stretches 4,000 times as far as y, so the curve must be cut by the largest stretch of the matrix.
        val radius = 4000.0
        val half = 10.0 / radius
        fun x(a: Double) = radius * cos(a) - radius
        fun y(a: Double) = radius * sin(a)
        val k = 4.0 / 3.0 * tan(half / 2) * radius
        val arc = KitePath.Builder().apply {
            moveTo(x(-half), y(-half))
            curveTo(x(-half) + k * sin(half), y(-half) + k * cos(half), x(half) + k * sin(half), y(half) - k * cos(half), x(half), y(half))
        }.build()
        val fine = KitePath.Builder().apply {
            val n = 2000
            for (i in 0..n) {
                val a = -half + 2 * half * i / n
                if (i == 0) moveTo(x(a), y(a)) else lineTo(x(a), y(a))
            }
        }.build()
        val m = KiteMatrix(4000.0, 0.0, 0.0, 1.0, 60.0, 12.0)
        val style = StrokeStyle(0.002, join = Join.Round)
        val curved = RasterSurface(80, 24).apply { stroke(arc, red, style, m) }.toPixelBuffer()
        val reference = RasterSurface(80, 24).apply { stroke(fine, red, style, m) }.toPixelBuffer()
        var worst = 0
        for (py in 0 until 24) for (px in 0 until 80) worst = max(worst, abs(curved.alpha(px, py) - reference.alpha(px, py)))
        assertEquals(255, reference.alpha(56, 12), "the reference stroke paints where the arc runs")
        assertTrue(worst <= 32, "the curved stroke differs from the fine polyline by alpha $worst")
    }

    @Test
    fun aContourWithAPointThatIsNotFinitePaintsNothing() {
        val path = KitePath.Builder().apply {
            moveTo(2.0, 2.0); lineTo(10.0, 2.0); lineTo(Double.NaN, 6.0); lineTo(10.0, 10.0); lineTo(2.0, 10.0); close()
            moveTo(20.0, 2.0); lineTo(28.0, 2.0); lineTo(28.0, 10.0); lineTo(20.0, 10.0); close()
        }.build()
        val s = RasterSurface(32, 12)
        s.fill(path, red)
        val p = s.toPixelBuffer()
        assertEquals(0, p.alpha(5, 6), "the square with the NaN corner paints nothing")
        assertEquals(0, p.alpha(15, 6), "the gap between the squares stays empty")
        assertEquals(255, p.alpha(24, 6), "the other square still paints")
    }

    @Test
    fun aPaintThatPaintsNothingDropsItsEdges() {
        val s = RasterSurface(10, 10)
        s.fill(rect(0.0, 0.0, 5.0, 5.0), Paint.LinearGradient(0.0, 0.0, 1.0, 0.0, GradientColors.Stops()))
        s.fill(rect(5.0, 5.0, 5.0, 5.0), red)
        val p = s.toPixelBuffer()
        assertEquals(0, p.alpha(2, 2), "the empty gradient left no edges for the next fill")
        assertEquals(255, p.alpha(7, 7))
    }

    @Test
    fun aColorFromAnIntReadsArgb() {
        val s = RasterSurface(1, 1)
        val c = KiteColor.argb(0x80402010.toInt())
        s.clear(c)
        assertEquals(0x80402010.toInt(), s.toPixelBuffer().argb(0, 0))
        assertEquals(listOf(64 / 255.0, 32 / 255.0, 16 / 255.0, 128 / 255.0), listOf(c.red, c.green, c.blue, c.alpha))
        s.clear()
        assertEquals(0, s.toPixelBuffer().argb(0, 0))
    }
}
