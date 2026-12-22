/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.vector.KitePath.Segment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The segments that [KitePath.Builder] adds, and the box that [KitePath.bounds] gives. */
class KitePathTest {

    private fun path(block: KitePath.Builder.() -> Unit) = KitePath.Builder().apply(block).build()

    @Test
    fun boundsHoldEveryPointAndControlPoint() {
        val p = path { moveTo(1.0, 2.0); curveTo(5.0, -3.0, 7.0, 9.0, 4.0, 4.0); quadTo(-2.0, 1.0, 0.0, 0.0) }
        assertEquals(Bounds(-2.0, -3.0, 7.0, 9.0), p.bounds())
    }

    @Test
    fun boundsFollowTheMatrix() {
        val square = path { rectangle(0.0, 0.0, 2.0, 1.0) }
        assertEquals(Bounds(10.0, 0.0, 14.0, 3.0), square.bounds(KiteMatrix(2.0, 0.0, 0.0, 3.0, 10.0, 0.0)))
        assertEquals(Bounds(-1.0, 0.0, 0.0, 2.0), square.bounds(KiteMatrix(0.0, 1.0, -1.0, 0.0, 0.0, 0.0)), "a quarter turn")
    }

    @Test
    fun boundsSkipPointsThatAreNotFiniteAndAreNullWithoutAny() {
        assertNull(KitePath.EMPTY.bounds())
        assertNull(path { moveTo(Double.NaN, 1.0); lineTo(Double.POSITIVE_INFINITY, 2.0) }.bounds())
        assertEquals(Bounds(1.0, 1.0, 3.0, 3.0), path { moveTo(1.0, 1.0); lineTo(Double.NaN, 0.0); lineTo(3.0, 3.0) }.bounds())
    }

    @Test
    fun aMoveAfterAMoveReplacesIt() {
        val p = path { repeat(1000) { moveTo(it.toDouble(), 0.0) }; lineTo(5.0, 5.0) }
        assertEquals(listOf(Segment.MoveTo(999.0, 0.0), Segment.LineTo(5.0, 5.0)), p.segments)
    }

    @Test
    fun aCurveAfterACloseStartsAtTheStartOfTheSubpath() {
        val p = path { moveTo(1.0, 1.0); lineTo(5.0, 1.0); close(); curveToV(2.0, 2.0, 3.0, 3.0) }
        assertEquals(Segment.CurveTo(1.0, 1.0, 2.0, 2.0, 3.0, 3.0), p.segments.last())
    }

    @Test
    fun theShortCurveFormsRepeatAnEndPoint() {
        val v = path { moveTo(1.0, 1.0); curveToV(2.0, 2.0, 3.0, 3.0) }
        assertEquals(Segment.CurveTo(1.0, 1.0, 2.0, 2.0, 3.0, 3.0), v.segments.last())
        val y = path { moveTo(1.0, 1.0); curveToY(2.0, 2.0, 3.0, 3.0) }
        assertEquals(Segment.CurveTo(2.0, 2.0, 3.0, 3.0, 3.0, 3.0), y.segments.last())
    }

    @Test
    fun aRectangleIsOneClosedSubpath() {
        val p = path { rectangle(1.0, 2.0, 3.0, 4.0) }
        assertEquals(
            listOf(Segment.MoveTo(1.0, 2.0), Segment.LineTo(4.0, 2.0), Segment.LineTo(4.0, 6.0), Segment.LineTo(1.0, 6.0), Segment.Close),
            p.segments,
        )
    }

    @Test
    fun resetForgetsTheSegmentsAndTheCurrentPoint() {
        val b = KitePath.Builder().apply { moveTo(5.0, 5.0); lineTo(6.0, 6.0) }
        b.reset()
        assertTrue(b.isEmpty())
        b.curveToV(1.0, 1.0, 2.0, 2.0)
        assertEquals(listOf(Segment.MoveTo(0.0, 0.0), Segment.CurveTo(0.0, 0.0, 1.0, 1.0, 2.0, 2.0)), b.build().segments)
    }

    @Test
    fun aTransformedPathHasTheBoundsAndTheKindsOfTheMappedPath() {
        val p = path { moveTo(1.0, 2.0); lineTo(4.0, 2.0); quadTo(5.0, 3.0, 4.0, 4.0); curveTo(3.0, 5.0, 2.0, 5.0, 1.0, 4.0); close() }
        val m = KiteMatrix(2.0, 0.5, -1.0, 3.0, 10.0, 20.0)
        val mapped = p.transformed(m)
        assertEquals(p.bounds(m), mapped.bounds())
        assertEquals(p.segments.map { it::class }, mapped.segments.map { it::class })
        assertEquals(p, p.transformed(KiteMatrix.IDENTITY))
    }

    @Test
    fun aPathWithNoFirstMoveStartsAtTheMappedOrigin() {
        val open = KitePath(listOf(Segment.Close, Segment.LineTo(1.0, 0.0)))
        assertEquals(
            listOf(Segment.MoveTo(10.0, 20.0), Segment.LineTo(12.0, 20.0)),
            open.transformed(KiteMatrix(2.0, 0.0, 0.0, 2.0, 10.0, 20.0)).segments,
        )
    }

    @Test
    fun addPathLeavesTheCurrentPointAtTheEndOfTheAddedPath() {
        val p = path {
            moveTo(9.0, 9.0); lineTo(8.0, 8.0)
            addPath(path { moveTo(0.0, 0.0); lineTo(1.0, 0.0) }, KiteMatrix.translation(5.0, 5.0))
            curveToV(7.0, 7.0, 8.0, 8.0)
        }
        assertEquals(
            listOf(
                Segment.MoveTo(9.0, 9.0), Segment.LineTo(8.0, 8.0), Segment.MoveTo(5.0, 5.0), Segment.LineTo(6.0, 5.0),
                Segment.CurveTo(6.0, 5.0, 7.0, 7.0, 8.0, 8.0),
            ),
            p.segments,
        )
    }
}
