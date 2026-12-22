/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Unusual layers, coordinates and dashes that once drew the wrong pixels. */
class EdgeCaseTest {

    private val id = KiteMatrix.IDENTITY
    private val red = Paint.Solid(KiteColor.argb(0xFFFF0000.toInt()))
    private val blue = Paint.Solid(KiteColor.argb(0xFF0000FF.toInt()))
    private val black = Paint.Solid(KiteColor.argb(0xFF000000.toInt()))

    private fun rect(x: Double, y: Double, w: Double, h: Double): KitePath =
        KitePath.Builder().apply { rectangle(x, y, w, h) }.build()

    private fun white(side: Int) = RasterSurface(side, side).apply { clear(KiteColor.argb(-1)) }

    private fun PixelBuffer.pixel(x: Int, y: Int): Int = ints[offset + y * rowStride + x]

    private fun assertNear(expected: Int, actual: Int, message: String) {
        for (shift in intArrayOf(24, 16, 8, 0)) {
            assertTrue(
                abs((expected ushr shift and 255) - (actual ushr shift and 255)) <= 1,
                "$message: expected ${expected.toUInt().toString(16)}, got ${actual.toUInt().toString(16)}",
            )
        }
    }

    // A layer inside a knockout layer (#114).

    @Test
    fun aLayerInAKnockoutLayerReplacesTheEarlierPaint() {
        for (isolated in listOf(true, false)) {
            val s = white(4)
            s.pushLayer(knockout = true, isolated = isolated)
            s.fill(rect(0.0, 0.0, 4.0, 4.0), red)
            s.pushLayer(alpha = 0.5, isolated = isolated)
            s.fill(rect(0.0, 0.0, 4.0, 4.0), blue)
            s.popLayer()
            s.popLayer()
            assertNear(0xFF8080FF.toInt(), s.toPixelBuffer().pixel(1, 1), "isolated = $isolated")
        }
    }

    @Test
    fun theMaskOfALayerInAKnockoutLayerIsOpacityAndTheClipIsShape() {
        val mask = AlphaMask(PixelRect.ofSize(0, 0, 4, 4), FloatArray(16) { 0.5f })
        val s = white(4)
        s.pushLayer(knockout = true)
        s.fill(rect(0.0, 0.0, 4.0, 4.0), red)
        s.pushClip(rect(0.0, 0.0, 1.5, 4.0))
        s.pushLayer()
        s.fill(rect(0.0, 0.0, 4.0, 4.0), blue)
        s.popLayer(mask)
        s.popClip()
        s.popLayer()
        val p = s.toPixelBuffer()
        assertNear(0xFF8080FF.toInt(), p.pixel(0, 1), "inside the clip")
        assertNear(0xFFC04080.toInt(), p.pixel(1, 1), "half inside the clip")
        assertNear(0xFFFF0000.toInt(), p.pixel(2, 1), "outside the clip")
    }

    @Test
    fun anEdgePixelOfALayerInAKnockoutLayerKnocksOutInPart() {
        for (isolated in listOf(true, false)) for (depth in 1..2) {
            val s = white(4)
            s.pushLayer(knockout = true)
            s.fill(rect(0.0, 0.0, 4.0, 4.0), red)
            repeat(depth) { s.pushLayer(isolated = isolated) }
            s.fill(rect(0.0, 0.0, 1.5, 4.0), blue)
            repeat(depth) { s.popLayer() }
            s.popLayer()
            val p = s.toPixelBuffer()
            val at = "isolated = $isolated, depth = $depth"
            assertNear(0xFF0000FF.toInt(), p.pixel(0, 1), at)
            assertNear(0xFF800080.toInt(), p.pixel(1, 1), at)
            assertNear(0xFFFF0000.toInt(), p.pixel(2, 1), at)
        }
    }

    // A layer that is not isolated and has a blend mode (#122).

    @Test
    fun aLayerWithABlendModeBlendsItsPaintsWithThePage() {
        val s = RasterSurface(2, 2).apply { clear(KiteColor.argb(0xFF808080.toInt())) }
        s.pushLayer(blendMode = KiteBlendMode.Multiply, isolated = false)
        s.fill(rect(0.0, 0.0, 1.0, 2.0), Paint.Solid(KiteColor.argb(0xFF808080.toInt())), blendMode = KiteBlendMode.Screen)
        s.popLayer()
        val p = s.toPixelBuffer()
        // Screen gives 0.752 over the page, and Multiply takes that times the page. Isolated, it is 0.252.
        assertNear(0xFF606060.toInt(), p.pixel(0, 0), "painted")
        assertEquals(0xFF808080.toInt(), p.pixel(1, 0), "not painted")
    }

    @Test
    fun aLayerOfNormalPaintsIsTheSameIsolatedOrNot() {
        for (page in listOf(0xFFC08040.toInt(), 0x80C08040.toInt(), 0)) for (mode in listOf(KiteBlendMode.Multiply, KiteBlendMode.Difference)) {
            for (inKnockout in listOf(false, true)) {
                val (a, b) = listOf(true, false).map { isolated ->
                    val s = RasterSurface(4, 1).apply { clear(KiteColor.argb(page)) }
                    if (inKnockout) s.pushLayer(knockout = true, isolated = false)
                    s.pushLayer(alpha = 0.75, blendMode = mode, isolated = isolated)
                    s.fill(rect(0.0, 0.0, 2.5, 1.0), Paint.Solid(KiteColor.argb(0x99FF2040.toInt())))
                    s.pushLayer(alpha = 0.5, isolated = isolated)
                    s.fill(rect(1.0, 0.0, 3.0, 1.0), Paint.Solid(KiteColor.argb(0xCC2040FF.toInt())))
                    s.popLayer()
                    s.popLayer()
                    if (inKnockout) s.popLayer()
                    s.snapshot()
                }
                for (x in 0 until 4) assertNear(a.pixel(x, 0), b.pixel(x, 0), "page ${page.toUInt().toString(16)}, $mode, knockout $inKnockout, pixel $x")
            }
        }
    }

    @Test
    fun writtenPixelsThatChangeNothingDoNotCountAsPainted() {
        val s = RasterSurface(2, 1).apply { clear(KiteColor.argb(0xFF808080.toInt())) }
        s.pushLayer(blendMode = KiteBlendMode.Multiply, isolated = false)
        s.writePixels(PixelBuffer.ofInts(intArrayOf(0xFF808080.toInt(), 0xFF404040.toInt()), 2, 1, AlphaKind.Premultiplied), 0, 0)
        s.popLayer()
        val p = s.toPixelBuffer()
        assertEquals(0xFF808080.toInt(), p.pixel(0, 0))
        assertNear(0xFF202020.toInt(), p.pixel(1, 0), "changed")
    }

    // Points that differ by rounding only (#115).

    @Test
    fun aStrokedClosedArcHasNoSpike() {
        for (start in 0 until 360 step 15) for (sweep in listOf(360.0, -360.0, 30.0)) for (radius in listOf(7.3, 13.1, 20.0)) {
            val path = KitePath.Builder().apply { arc(24.0, 24.0, radius, start.toDouble(), sweep); if (sweep != 30.0) close() }.build()
            val box = assertNotNull(path.strokeOutline(StrokeStyle(4.0), 0.05).bounds())
            // The outer radius, plus the little that a miter adds between two short lines.
            val most = radius + 2.2
            assertTrue(
                box.minX > 24 - most && box.minY > 24 - most && box.maxX < 24 + most && box.maxY < 24 + most,
                "start $start, sweep $sweep, radius $radius gives $box",
            )
        }
    }

    @Test
    fun aRoundedStartAndEndCountAsOnePoint() {
        val path = KitePath.Builder().apply {
            moveTo(0.0, 0.0); lineTo(20.0, 0.0); lineTo(20.0, 20.0); lineTo(1e-14, 2e-14); close()
        }.build()
        val clean = KitePath.Builder().apply { moveTo(0.0, 0.0); lineTo(20.0, 0.0); lineTo(20.0, 20.0); close() }.build()
        val a = assertNotNull(path.strokeOutline(StrokeStyle(2.0)).bounds())
        val b = assertNotNull(clean.strokeOutline(StrokeStyle(2.0)).bounds())
        assertEquals(b.minX, a.minX, 1e-6)
        assertEquals(b.maxY, a.maxY, 1e-6)
    }

    // Long dashed paths (#116).

    @Test
    fun aLongDashedPathKeepsItsDashes() {
        val path = KitePath.Builder().apply {
            for (i in 0 until 200) { moveTo(-100_000.0, i % 8 + 0.5); lineTo(100_000.0, i % 8 + 0.5) }
        }.build()
        for (matrix in listOf(id, KiteMatrix(1.0, 0.0, 0.0, 2.0, 0.0, 0.0))) {
            val s = white(8)
            s.stroke(path, black, StrokeStyle(1.0, dashes = doubleArrayOf(2.0, 2.0)), matrix)
            val p = s.toPixelBuffer()
            assertEquals(listOf(0xFF000000.toInt(), 0xFF000000.toInt(), -1, -1, 0xFF000000.toInt()), (0..4).map { p.pixel(it, 0) })
        }
    }

    @Test
    fun aPatternUnderHalfAPixelDrawsSolid() {
        val s = white(4)
        val line = KitePath.Builder().apply { moveTo(0.0, 0.5); lineTo(4.0, 0.5) }.build()
        s.stroke(line, black, StrokeStyle(1.0, dashes = doubleArrayOf(0.2, 0.2)))
        assertEquals(0xFF000000.toInt(), s.toPixelBuffer().pixel(1, 0))
    }

    // Very large and very small numbers (#117, #118, #119).

    @Test
    fun hugeCoordinatesDoNotThrowAndDoNotSpoilTheNextPaint() {
        val s = white(10)
        val path = KitePath.Builder().apply { moveTo(0.0, -1e308); lineTo(10.0, 1e308); lineTo(5.0, 0.0); close() }.build()
        s.fill(path, red)
        s.stroke(path, red, StrokeStyle(1.0, dashes = doubleArrayOf(1.0, 1.0)))
        s.clear(KiteColor.argb(-1))
        s.fill(rect(2.0, 2.0, 4.0, 4.0), blue)
        val clean = white(10).apply { fill(rect(2.0, 2.0, 4.0, 4.0), blue) }
        assertTrue(clean.toPixelBuffer().ints contentEquals s.toPixelBuffer().ints)
    }

    @Test
    fun aHugeTriangleCoversItsHalfOfTheSurface() {
        val s = white(10)
        s.fill(KitePath.Builder().apply { moveTo(5.0, -1e308); lineTo(5.0, 1e308); lineTo(-1e308, 0.0); close() }.build(), red)
        val p = s.toPixelBuffer()
        assertEquals(0xFFFF0000.toInt(), p.pixel(4, 5))
        assertEquals(-1, p.pixel(5, 5))
    }

    @Test
    fun aGradientPaintsUnderATinyScale() {
        val stops = GradientColors.Stops(GradientStop(0.0, KiteColor.argb(0xFFFF0000.toInt())), GradientStop(1.0, KiteColor.argb(0xFF0000FF.toInt())))
        for (scale in listOf(1e-7, 1e-30, 1e30)) {
            val far = 10 / scale
            val s = white(10)
            s.fill(rect(0.0, 0.0, far, far), Paint.LinearGradient(0.0, 0.0, far, 0.0, stops), KiteMatrix.scaling(scale, scale))
            val p = s.toPixelBuffer()
            assertNear(0xFFF2000D.toInt(), p.pixel(0, 5), "left at $scale")
            assertNear(0xFF0D00F2.toInt(), p.pixel(9, 5), "right at $scale")
        }
    }

    @Test
    fun aTinyRadialGradientPaints() {
        for (r in listOf(1e-7, 1.0, 1e9)) {
            assertEquals(0.5, radialT(0.0, 0.0, 0.0, 0.0, 0.0, r, r / 2, 0.0, Spread.Pad, Spread.Pad), 1e-12, "radius $r")
            // Circles that touch: the quadratic term is 0 but for rounding.
            assertEquals(0.5, radialT(0.0, 0.0, 0.0, r, 0.0, r, r, 0.0, Spread.None, Spread.None), 1e-9, "touching, radius $r")
        }
    }

    // Exact gradient colours (#124).

    @Test
    fun aHardStopSitsAtItsOffset() {
        val stops = GradientColors.Stops(GradientStop(0.0, KiteColor.argb(-1)), GradientStop(0.4996, KiteColor.argb(-1)), GradientStop(0.4996, KiteColor.argb(0xFF000000.toInt())), GradientStop(1.0, KiteColor.argb(0xFF000000.toInt())))
        val s = RasterSurface(4000, 1)
        s.fill(rect(0.0, 0.0, 4000.0, 1.0), Paint.LinearGradient(0.0, 0.0, 4000.0, 0.0, stops))
        val p = s.toPixelBuffer()
        // 0.4996 of 4,000 pixels.
        assertEquals(1998, (0 until 4000).first { p.pixel(it, 0) != -1 })
    }

    @Test
    fun manyStopsKeepEveryPixelWithinHalfALevel() {
        val stops = GradientColors.Stops(List(9) { GradientStop(it / 8.0, KiteColor.argb(if (it % 2 == 0) 0xFF000000.toInt() else -1)) })
        val s = RasterSurface(4000, 1)
        s.fill(rect(0.0, 0.0, 4000.0, 1.0), Paint.LinearGradient(0.0, 0.0, 4000.0, 0.0, stops))
        val p = s.toPixelBuffer()
        for (x in 0 until 4000) {
            val at = (x + 0.5) / 500 % 2
            val exact = (if (at > 1) 2 - at else at) * 255
            assertTrue(abs((p.pixel(x, 0) and 255) - exact) <= 0.5 + 1e-9, "pixel $x")
        }
    }

    @Test
    fun aPadTakesTheOutermostStop() {
        val stops = GradientColors.Stops(
            GradientStop(0.0, KiteColor.argb(0xFFFF0000.toInt())), GradientStop(0.0, KiteColor.argb(0xFF00FF00.toInt())),
            GradientStop(1.0, KiteColor.argb(0xFF00FF00.toInt())), GradientStop(1.0, KiteColor.argb(0xFF0000FF.toInt())),
        )
        val s = RasterSurface(12, 1)
        s.fill(rect(0.0, 0.0, 12.0, 1.0), Paint.LinearGradient(4.0, 0.0, 8.0, 0.0, stops))
        val p = s.toPixelBuffer()
        assertEquals(listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt()), listOf(p.pixel(3, 0), p.pixel(5, 0), p.pixel(8, 0)))
    }

    @Test
    fun aMatrixIsSingularByTheSizeOfItsOwnTerms() {
        assertNotNull(KiteMatrix.scaling(1e-9, 1e-9).invert())
        assertNull(KiteMatrix(1.0, 2.0, 2.0, 4.0, 0.0, 0.0).invert())
        assertNull(KiteMatrix(0.1e6, 0.3e6, 0.2e6, 0.6e6, 0.0, 0.0).invert())
        assertNull(KiteMatrix.scaling(0.0, 5.0).invert())
        assertNull(KiteMatrix(Double.NaN, 0.0, 0.0, 1.0, 0.0, 0.0).invert())
        assertNull(KiteMatrix.scaling(Double.POSITIVE_INFINITY, 1.0).invert())
    }

    @Test
    fun aClipDropsOnlyTheContourWithAnInfinitePoint() {
        val s = white(8)
        s.pushClip(KitePath.Builder().apply {
                rectangle(1.0, 1.0, 4.0, 4.0)
                moveTo(0.0, 0.0); lineTo(Double.POSITIVE_INFINITY, 0.0); lineTo(0.0, 8.0); close()
            }.build())
        s.fill(rect(0.0, 0.0, 8.0, 8.0), red)
        val p = s.toPixelBuffer()
        assertEquals(0xFFFF0000.toInt(), p.pixel(2, 2))
        assertEquals(-1, p.pixel(6, 6))
    }

    @Test
    fun aLayerWithInfiniteBoundsHasNoLimit() {
        val s = white(4)
        s.pushLayer(bounds = Bounds(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, 2.0))
        s.fill(rect(0.0, 0.0, 4.0, 4.0), red)
        s.popLayer()
        val p = s.toPixelBuffer()
        assertEquals(0xFFFF0000.toInt(), p.pixel(3, 1))
        assertEquals(-1, p.pixel(3, 2))
    }

    // A path that does not begin with a move (#120).

    @Test
    fun aPathWithNoFirstMoveStartsAtThePathOrigin() {
        val built = KitePath.Builder().apply { lineTo(10.0, 0.0); lineTo(10.0, 10.0) }.build()
        assertEquals(KitePath.Segment.MoveTo(0.0, 0.0), built.segments.first())
        val raw = KitePath(built.segments.drop(1))
        for (matrix in listOf(KiteMatrix.translation(5.0, 5.0), KiteMatrix(1.0, 0.0, 0.5, 2.0, 5.0, 5.0))) {
            for (draw in listOf<RasterSurface.(KitePath) -> Unit>({ fill(it, red, matrix) }, { stroke(it, red, StrokeStyle(2.0), matrix) })) {
                val a = white(32).apply { draw(built) }.toPixelBuffer()
                val b = white(32).apply { draw(raw) }.toPixelBuffer()
                assertTrue(a.ints contentEquals b.ints)
                assertEquals(-1, a.pixel(1, 1))
            }
        }
    }

    // clear while a layer is open (#121).

    @Test
    fun clearInACaptureLeavesThePageAlone() {
        val s = RasterSurface(4, 4).apply { fill(rect(0.0, 0.0, 4.0, 4.0), red) }
        val part = s.capture(PixelRect.ofSize(0, 0, 2, 2)) { s.clear(KiteColor.argb(-1)) }
        assertTrue(part.ints.all { it == -1 })
        assertTrue(s.toPixelBuffer().ints.all { it == 0xFFFF0000.toInt() })
    }

    // The join inside a curve (#123).

    /**
     * Each curve turns back on itself within a pen width and has no corner. The spike needs a line that ends right at
     * the turn, which depends on the length of the curve, so the test takes many lengths.
     */
    @Test
    fun aTightCurveHasNoSpikeWithAnyJoin() {
        for (control in 100..180) for (join in Join.entries) for (dashes in listOf(null, doubleArrayOf(500.0, 10.0))) {
            val c = control.toDouble()
            val curve = KitePath.Builder().apply { moveTo(0.0, 0.0); curveTo(c, 0.0, c, 1.0, 0.0, 1.0) }.build()
            val right = curve.strokeOutline(StrokeStyle(10.0, join = join, dashes = dashes)).bounds()!!.maxX
            // The turn is at 3/4 of the control point, and the pen reaches 5 past it.
            assertTrue(right - c * 0.75 in 4.5..5.5, "control $c, $join, dashed ${dashes != null}: the stroke ends at $right")
        }
    }

    @Test
    fun theJoinOfTheCallerStaysWhereTwoCurvesMeet() {
        // Two straight curves that meet at a right angle in (10, 0).
        val corner = KitePath.Builder().apply {
            moveTo(0.0, 0.0); curveTo(3.0, 0.0, 7.0, 0.0, 10.0, 0.0); curveTo(10.0, 3.0, 10.0, 7.0, 10.0, 10.0)
        }.build()
        fun paints(join: Join, x: Double, y: Double): Boolean {
            val s = RasterSurface(160, 160)
            s.fill(corner.strokeOutline(StrokeStyle(4.0, join = join)), red, KiteMatrix(10.0, 0.0, 0.0, 10.0, 20.0, 40.0))
            return s.toPixelBuffer().pixel((x * 10 + 20).toInt(), (y * 10 + 40).toInt()) != 0
        }
        assertTrue(paints(Join.Miter, 11.8, -1.8))
        assertTrue(!paints(Join.Round, 11.8, -1.8) && paints(Join.Round, 11.3, -1.3))
        assertTrue(!paints(Join.Bevel, 11.3, -1.3) && paints(Join.Bevel, 10.8, -0.8))
    }
}
