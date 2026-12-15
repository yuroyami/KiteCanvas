/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.vector.KitePath.Segment
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** [KitePath.Builder.arc] adds cubic curves on the circle, in the direction and count its rules give. */
class KitePathArcTest {

    private fun path(block: KitePath.Builder.() -> Unit) = KitePath.Builder().apply(block).build()

    private fun near(expected: Double, actual: Double, what: String) =
        assertTrue(abs(expected - actual) < 1e-9, "$what: expected $expected, got $actual")

    /** The end point of each curve, and its middle, lie on the circle around (cx, cy). */
    private fun assertOnCircle(curves: List<Segment.CurveTo>, startX: Double, startY: Double, cx: Double, cy: Double, r: Double) {
        var x = startX
        var y = startY
        for (c in curves) {
            near(r, hypot(c.x3 - cx, c.y3 - cy), "end point radius")
            val mx = (x + 3 * c.x1 + 3 * c.x2 + c.x3) / 8
            val my = (y + 3 * c.y1 + 3 * c.y2 + c.y3) / 8
            // A cubic of 90 degrees strays from the circle by 0.027 percent of the radius.
            assertTrue(abs(hypot(mx - cx, my - cy) - r) < r * 3e-4, "the middle of a curve is on the circle")
            x = c.x3; y = c.y3
        }
    }

    @Test
    fun aPositiveSweepTurnsTowardPositiveY() {
        val p = path { arc(10.0, 20.0, 5.0, 0.0, 90.0) }
        assertEquals(Segment.MoveTo(15.0, 20.0), p.segments[0])
        val curve = assertIs<Segment.CurveTo>(p.segments.single { it is Segment.CurveTo })
        near(10.0, curve.x3, "end x"); near(25.0, curve.y3, "end y")
        assertTrue(curve.y1 > 20.0, "the curve leaves toward positive y")
        assertOnCircle(listOf(curve), 15.0, 20.0, 10.0, 20.0, 5.0)
    }

    @Test
    fun aNegativeSweepRunsTheOtherWay() {
        val p = path { arc(0.0, 0.0, 2.0, 0.0, -135.0) }
        val curves = p.segments.filterIsInstance<Segment.CurveTo>()
        assertEquals(2, curves.size, "each curve covers 90 degrees or less")
        val end = curves.last()
        near(-2.0 / kotlin.math.sqrt(2.0), end.x3, "end x"); near(-2.0 / kotlin.math.sqrt(2.0), end.y3, "end y")
        assertTrue(curves.first().y1 < 0.0, "the curve leaves toward negative y")
        assertOnCircle(curves, 2.0, 0.0, 0.0, 0.0, 2.0)
    }

    @Test
    fun aZeroSweepAddsTheStartPointOnly() {
        assertEquals(listOf<Segment>(Segment.MoveTo(0.0, 3.0)), path { arc(0.0, 0.0, 3.0, 90.0, 0.0) }.segments.map { it.rounded() })
        val afterLine = path { moveTo(-5.0, -5.0); lineTo(-1.0, 0.0); arc(0.0, 0.0, 3.0, 0.0, 0.0) }
        assertEquals(Segment.LineTo(3.0, 0.0), afterLine.segments.last())
        assertEquals(3, afterLine.segments.size)
    }

    @Test
    fun aSweepOf360OrMoreAddsOneFullCircle() {
        for (sweep in doubleArrayOf(360.0, 720.0, -1000.0)) {
            val p = path { arc(1.0, 1.0, 4.0, 45.0, sweep) }
            val curves = p.segments.filterIsInstance<Segment.CurveTo>()
            assertEquals(4, curves.size, "sweep $sweep")
            val start = assertIs<Segment.MoveTo>(p.segments.first())
            near(start.x, curves.last().x3, "the circle ends at its start, sweep $sweep")
            near(start.y, curves.last().y3, "the circle ends at its start, sweep $sweep")
            assertOnCircle(curves, start.x, start.y, 1.0, 1.0, 4.0)
        }
    }

    @Test
    fun anArcAfterALineJoinsItWithALine() {
        val p = path { moveTo(0.0, 0.0); lineTo(10.0, 5.0); arc(5.0, 5.0, 5.0, 0.0, 90.0) }
        // The arc starts at (10, 5), the current point, so it needs no joining line.
        assertEquals(3, p.segments.size)
        assertIs<Segment.CurveTo>(p.segments[2])
        val joined = path { moveTo(0.0, 0.0); lineTo(1.0, 0.0); arc(5.0, 5.0, 5.0, 0.0, 90.0) }
        assertEquals(Segment.LineTo(10.0, 5.0), joined.segments[2])
        assertOnCircle(joined.segments.filterIsInstance<Segment.CurveTo>(), 10.0, 5.0, 5.0, 5.0, 5.0)
    }

    @Test
    fun anArcOnAnEmptyPathStartsASubpath() {
        val p = path { arc(0.0, 0.0, 1.0, 180.0, 90.0) }
        val move = assertIs<Segment.MoveTo>(p.segments.first())
        near(-1.0, move.x, "start x"); near(0.0, move.y, "start y")
        assertEquals(2, p.segments.size)
    }

    @Test
    fun aNegativeRadiusOrAValueThatIsNotFiniteThrows() {
        assertFailsWith<IllegalArgumentException> { path { arc(0.0, 0.0, -1.0, 0.0, 90.0) } }
        assertFailsWith<IllegalArgumentException> { path { arc(0.0, 0.0, 1.0, Double.NaN, 90.0) } }
        assertFailsWith<IllegalArgumentException> { path { arc(0.0, 0.0, 1.0, 0.0, Double.POSITIVE_INFINITY) } }
    }

    private fun Segment.rounded(): Segment = when (this) {
        is Segment.MoveTo -> Segment.MoveTo(round(x), round(y))
        else -> this
    }

    private fun round(v: Double): Double = kotlin.math.round(v * 1e9) / 1e9 + 0.0
}
