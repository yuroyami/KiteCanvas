/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [strokeOutline] covers what a stroke paints, and nothing else. */
class StrokeOutlineTest {

    private fun path(block: KitePath.Builder.() -> Unit) = KitePath.Builder().apply(block).build()

    private val line = path { moveTo(0.0, 0.0); lineTo(10.0, 0.0) }

    /** Two lines that meet at a right angle at (10, 0). */
    private val corner = path { moveTo(0.0, 0.0); lineTo(10.0, 0.0); lineTo(10.0, 10.0) }

    @Test
    fun aLineCoversItsWidthAndNoMore() {
        val o = line.strokeOutline(StrokeStyle(2.0))
        assertTrue(o.contains(5.0, 0.9))
        assertTrue(o.contains(5.0, -0.9))
        assertFalse(o.contains(5.0, 1.1))
        assertFalse(o.contains(-0.1, 0.0), "a butt cap ends at the end point")
    }

    @Test
    fun capsExtendTheEnds() {
        assertTrue(line.strokeOutline(StrokeStyle(2.0, cap = Cap.Round)).contains(-0.9, 0.0))
        assertFalse(line.strokeOutline(StrokeStyle(2.0, cap = Cap.Round)).contains(-0.8, 0.8), "a round cap is round")
        assertTrue(line.strokeOutline(StrokeStyle(2.0, cap = Cap.Square)).contains(-0.8, 0.8))
        assertTrue(line.strokeOutline(StrokeStyle(2.0, cap = Cap.Square)).contains(10.8, -0.8))
    }

    @Test
    fun joinsFillTheOuterCorner() {
        // The outer corner of the turn at (10, 0) is the square from (10, -1) to (11, 0).
        assertTrue(corner.strokeOutline(StrokeStyle(2.0, join = Join.Miter)).contains(10.9, -0.9), "a miter reaches the corner")
        assertFalse(corner.strokeOutline(StrokeStyle(2.0, join = Join.Bevel)).contains(10.9, -0.9), "a bevel cuts the corner")
        assertTrue(corner.strokeOutline(StrokeStyle(2.0, join = Join.Bevel)).contains(10.4, -0.4))
        assertTrue(corner.strokeOutline(StrokeStyle(2.0, join = Join.Round)).contains(10.6, -0.6))
        assertFalse(corner.strokeOutline(StrokeStyle(2.0, join = Join.Round)).contains(10.9, -0.9), "a round join is round")
    }

    @Test
    fun aMiterPastTheLimitBecomesABevel() {
        // A right angle has a miter 1.414 times the width.
        assertFalse(corner.strokeOutline(StrokeStyle(2.0, join = Join.Miter, miterLimit = 1.4)).contains(10.9, -0.9))
        assertTrue(corner.strokeOutline(StrokeStyle(2.0, join = Join.Miter, miterLimit = 1.5)).contains(10.9, -0.9))
    }

    @Test
    fun aClosedSquareStrokesItsEdgesAndNotItsInside() {
        val square = path { moveTo(0.0, 0.0); lineTo(10.0, 0.0); lineTo(10.0, 10.0); lineTo(0.0, 10.0); close() }
        val o = square.strokeOutline(StrokeStyle(2.0))
        assertTrue(o.contains(0.0, 5.0), "the closing edge is stroked")
        assertTrue(o.contains(-0.9, -0.9), "the start corner is joined, not capped")
        assertFalse(o.contains(5.0, 5.0))
        assertFalse(o.contains(-1.1, 5.0))
    }

    @Test
    fun dashesLeaveGaps() {
        val o = line.strokeOutline(StrokeStyle(2.0, dashes = doubleArrayOf(2.0, 2.0)))
        assertTrue(o.contains(1.0, 0.0))
        assertFalse(o.contains(3.0, 0.0))
        assertTrue(o.contains(5.0, 0.0))
        // The phase shifts the pattern: the first dash now covers only 0 to 1.
        val shifted = line.strokeOutline(StrokeStyle(2.0, dashes = doubleArrayOf(2.0, 2.0), dashPhase = 1.0))
        assertTrue(shifted.contains(0.5, 0.0))
        assertFalse(shifted.contains(2.0, 0.0))
        assertTrue(shifted.contains(3.5, 0.0))
    }

    @Test
    fun zeroLengthDashesWithRoundCapsAreDots() {
        val o = line.strokeOutline(StrokeStyle(2.0, cap = Cap.Round, dashes = doubleArrayOf(0.0, 4.0)))
        assertTrue(o.contains(0.0, 0.0))
        assertTrue(o.contains(4.0, 0.9))
        assertFalse(o.contains(2.0, 0.0))
        assertTrue(line.strokeOutline(StrokeStyle(2.0, dashes = doubleArrayOf(0.0, 4.0))).isEmpty(), "butt caps give zero-length dashes no area")
    }

    @Test
    fun aDegenerateSubpathIsADotOnlyWithRoundCaps() {
        val point = path { moveTo(5.0, 5.0); lineTo(5.0, 5.0) }
        assertTrue(point.strokeOutline(StrokeStyle(2.0, cap = Cap.Round)).contains(5.9, 5.0))
        assertTrue(point.strokeOutline(StrokeStyle(2.0, cap = Cap.Butt)).isEmpty())
        assertTrue(point.strokeOutline(StrokeStyle(2.0, cap = Cap.Square)).isEmpty())
    }

    @Test
    fun aCurveStrokesAlongTheCurve() {
        // A circle of radius 10 from four quarter arcs, stroked 2 wide: the band from 9 to 11.
        val k = 0.5522847498307936 * 10
        val circle = path {
            moveTo(10.0, 0.0)
            curveTo(10.0, k, k, 10.0, 0.0, 10.0)
            curveTo(-k, 10.0, -10.0, k, -10.0, 0.0)
            curveTo(-10.0, -k, -k, -10.0, 0.0, -10.0)
            curveTo(k, -10.0, 10.0, -k, 10.0, 0.0)
            close()
        }
        val o = circle.strokeOutline(StrokeStyle(2.0), tolerance = 0.01)
        val d = 10.0 / kotlin.math.sqrt(2.0)
        assertTrue(o.contains(d + 0.9 / kotlin.math.sqrt(2.0), d + 0.9 / kotlin.math.sqrt(2.0)))
        assertFalse(o.contains(d + 1.1 / kotlin.math.sqrt(2.0), d + 1.1 / kotlin.math.sqrt(2.0)))
        assertFalse(o.contains(0.0, 0.0))
        assertFalse(o.contains(8.8, 0.0))
    }

    @Test
    fun aWidthOfZeroOrLessGivesNothing() {
        assertTrue(line.strokeOutline(StrokeStyle(0.0)).isEmpty())
        assertTrue(line.strokeOutline(StrokeStyle(-1.0)).isEmpty())
    }

    @Test
    fun theDeviceFloorsDoNotWidenAnOutline() {
        // The floors are device widths, and an outline is in path units, so it ignores them.
        val floored = StrokeStyle(0.0, zeroWidthPx = 1.0, minWidthPx = 0.2)
        assertTrue(line.strokeOutline(floored).isEmpty())
        assertEquals(line.strokeOutline(StrokeStyle(2.0)), line.strokeOutline(StrokeStyle(2.0, minWidthPx = 5.0)))
    }

    @Test
    fun aNegativeDashLengthDrawsSolid() {
        assertTrue(line.strokeOutline(StrokeStyle(2.0, dashes = doubleArrayOf(2.0, -2.0))).contains(3.0, 0.0))
    }

    @Test
    fun aSharpTurnLeavesNoHoleWhereThePiecesOverlap() {
        // The two legs of a narrow V overlap near its tip. Every piece winds the same way,
        // so the nonzero rule fills the overlap instead of cancelling it.
        val v = path { moveTo(0.0, 0.0); lineTo(10.0, 1.0); lineTo(0.0, 2.0) }
        val o = v.strokeOutline(StrokeStyle(2.0, join = Join.Bevel))
        assertTrue(o.contains(8.0, 1.0))
        assertTrue(o.contains(5.0, 1.0))
    }

    /** True when (x, y) is inside the path by the nonzero rule. Curves are split into short lines. */
    private fun KitePath.contains(x: Double, y: Double): Boolean {
        var winding = 0
        var cx = 0.0
        var cy = 0.0
        var sx = 0.0
        var sy = 0.0
        fun edge(x0: Double, y0: Double, x1: Double, y1: Double) {
            if (y0 <= y && y1 > y && (x1 - x0) * (y - y0) - (x - x0) * (y1 - y0) > 0) winding++
            if (y0 > y && y1 <= y && (x1 - x0) * (y - y0) - (x - x0) * (y1 - y0) < 0) winding--
        }
        for (s in segments) when (s) {
            is KitePath.Segment.MoveTo -> { edge(cx, cy, sx, sy); cx = s.x; cy = s.y; sx = s.x; sy = s.y }
            is KitePath.Segment.LineTo -> { edge(cx, cy, s.x, s.y); cx = s.x; cy = s.y }
            is KitePath.Segment.CurveTo -> {
                var px = cx
                var py = cy
                for (i in 1..64) {
                    val t = i / 64.0
                    val u = 1 - t
                    val nx = u * u * u * cx + 3 * u * u * t * s.x1 + 3 * u * t * t * s.x2 + t * t * t * s.x3
                    val ny = u * u * u * cy + 3 * u * u * t * s.y1 + 3 * u * t * t * s.y2 + t * t * t * s.y3
                    edge(px, py, nx, ny)
                    px = nx; py = ny
                }
                cx = s.x3; cy = s.y3
            }
            is KitePath.Segment.QuadTo -> { edge(cx, cy, s.x2, s.y2); cx = s.x2; cy = s.y2 }
            KitePath.Segment.Close -> { edge(cx, cy, sx, sy); cx = sx; cy = sy }
        }
        edge(cx, cy, sx, sy)
        return winding != 0
    }
}
