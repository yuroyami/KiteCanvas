/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * A shape made of lines and curves, as a list of [Segment]s. A reader walks the segments in
 * order. The coordinates are in path units; a transform maps them to the device when the path
 * is drawn.
 *
 * Make one with [Builder]:
 *
 * ```kotlin
 * val square = KitePath.Builder().apply { rectangle(0.0, 0.0, 10.0, 10.0) }.build()
 * ```
 *
 * A path never changes, and two paths with the same segments are equal.
 */
public class KitePath private constructor(
    /** The steps of the path, in order. */
    public val segments: List<Segment>,
    @Suppress("UNUSED_PARAMETER") own: Unit,
) {
    /** The path of [segments]. It copies the list. A path whose first segment is not a move starts at (0, 0). */
    public constructor(segments: List<Segment>) : this(segments.toList(), Unit)

    /** Whether the path has no segment. */
    public fun isEmpty(): Boolean = segments.isEmpty()

    /**
     * The box of this path's points under [matrix]. It counts the control points, so it holds
     * every curve. Null for a path with no finite point.
     */
    public fun bounds(matrix: KiteMatrix = KiteMatrix.IDENTITY): Bounds? {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        fun point(x: Double, y: Double) {
            val px = matrix.transformX(x, y)
            val py = matrix.transformY(x, y)
            if (!px.isFinite() || !py.isFinite()) return
            minX = minOf(minX, px); maxX = maxOf(maxX, px)
            minY = minOf(minY, py); maxY = maxOf(maxY, py)
        }
        for (s in segments) when (s) {
            is Segment.MoveTo -> point(s.x, s.y)
            is Segment.LineTo -> point(s.x, s.y)
            is Segment.CurveTo -> { point(s.x1, s.y1); point(s.x2, s.y2); point(s.x3, s.y3) }
            is Segment.QuadTo -> { point(s.x1, s.y1); point(s.x2, s.y2) }
            Segment.Close -> Unit
        }
        return if (minX > maxX || minY > maxY) null else Bounds(minX, minY, maxX, maxY)
    }

    /** This path with every point mapped by [matrix]. An affine map of the control points of a curve maps the curve. */
    public fun transformed(matrix: KiteMatrix): KitePath = Builder().apply { addPath(this@KitePath, matrix) }.build()

    override fun equals(other: Any?): Boolean = this === other || other is KitePath && segments == other.segments

    override fun hashCode(): Int = segments.hashCode()

    override fun toString(): String = "KitePath($segments)"

    /** One step of a path. These five kinds are all there are: no 1.x release adds one, so a `when` needs no `else`. */
    public sealed class Segment {
        /** Starts a subpath at ([x], [y]). */
        public data class MoveTo(public val x: Double, public val y: Double) : Segment()

        /** A straight line to ([x], [y]). */
        public data class LineTo(public val x: Double, public val y: Double) : Segment()

        /** A cubic Bézier curve to ([x3], [y3]), with the control points ([x1], [y1]) and ([x2], [y2]). */
        public data class CurveTo(
            public val x1: Double, public val y1: Double,
            public val x2: Double, public val y2: Double,
            public val x3: Double, public val y3: Double,
        ) : Segment()

        /** A quadratic Bézier curve to ([x2], [y2]), with the control point ([x1], [y1]). */
        public data class QuadTo(
            public val x1: Double, public val y1: Double,
            public val x2: Double, public val y2: Double,
        ) : Segment()

        /** A straight line back to the start of the subpath, which closes it. */
        public data object Close : Segment()
    }

    /** Builds a [KitePath] one segment at a time. */
    public class Builder {
        private val segments = mutableListOf<Segment>()
        private var lastX = 0.0
        private var lastY = 0.0
        private var startX = 0.0
        private var startY = 0.0

        /**
         * Starts a subpath at ([x], [y]). A move right after a move replaces it, because a lone
         * point that is not closed draws nothing. So a long run of moves keeps one segment.
         */
        public fun moveTo(x: Double, y: Double) {
            if (segments.lastOrNull() is Segment.MoveTo) segments[segments.size - 1] = Segment.MoveTo(x, y)
            else segments.add(Segment.MoveTo(x, y))
            lastX = x; lastY = y
            startX = x; startY = y
        }

        /** Every path starts with a move, so a first segment that is not one starts at (0, 0). */
        private fun begin() {
            if (segments.isEmpty()) segments.add(Segment.MoveTo(lastX, lastY))
        }

        /** A straight line from the current point to ([x], [y]). The first segment of a path starts at (0, 0). */
        public fun lineTo(x: Double, y: Double) {
            begin()
            segments.add(Segment.LineTo(x, y))
            lastX = x; lastY = y
        }

        /** A cubic Bézier curve from the current point to ([x3], [y3]), with the control points ([x1], [y1]) and ([x2], [y2]). */
        public fun curveTo(
            x1: Double, y1: Double,
            x2: Double, y2: Double,
            x3: Double, y3: Double,
        ) {
            begin()
            segments.add(Segment.CurveTo(x1, y1, x2, y2, x3, y3))
            lastX = x3; lastY = y3
        }

        /** A cubic Bézier curve whose first control point is the current point. */
        public fun curveToV(x2: Double, y2: Double, x3: Double, y3: Double): Unit =
            curveTo(lastX, lastY, x2, y2, x3, y3)

        /** A cubic Bézier curve whose second control point is its end point. */
        public fun curveToY(x1: Double, y1: Double, x3: Double, y3: Double): Unit =
            curveTo(x1, y1, x3, y3, x3, y3)

        /** A quadratic Bézier curve from the current point to ([x2], [y2]), with the control point ([x1], [y1]). */
        public fun quadTo(x1: Double, y1: Double, x2: Double, y2: Double) {
            begin()
            segments.add(Segment.QuadTo(x1, y1, x2, y2))
            lastX = x2; lastY = y2
        }

        /** Closes the subpath. The current point goes back to the start of the subpath. */
        public fun close() {
            segments.add(Segment.Close)
            lastX = startX; lastY = startY
        }

        /** A closed rectangle from ([x], [y]), [w] wide and [h] high. */
        public fun rectangle(x: Double, y: Double, w: Double, h: Double) {
            moveTo(x, y)
            lineTo(x + w, y)
            lineTo(x + w, y + h)
            lineTo(x, y + h)
            close()
        }

        /**
         * An arc of the circle around ([cx], [cy]) with [radius], as cubic curves of 90 degrees or less.
         *
         * - Angles are in degrees from the positive x axis. They grow toward positive y, which is
         *   clockwise on a screen whose y axis points down.
         * - The arc starts at [startDeg] and runs [sweepDeg] degrees. A negative sweep runs the
         *   other way. A sweep of 0 adds the start point only. A sweep of 360 or more adds one
         *   full circle.
         * - When the path has a current point, a line joins it to the start of the arc, as in the
         *   HTML canvas `arc()` method. Otherwise the arc starts a new subpath.
         *
         * @throws IllegalArgumentException when [radius] is negative or a value is not finite.
         */
        public fun arc(cx: Double, cy: Double, radius: Double, startDeg: Double, sweepDeg: Double) {
            require(radius >= 0.0 && radius.isFinite()) { "an arc needs a radius of 0 or more, got $radius" }
            require(cx.isFinite() && cy.isFinite() && startDeg.isFinite() && sweepDeg.isFinite()) {
                "an arc needs finite values, got center ($cx, $cy), start $startDeg, sweep $sweepDeg"
            }
            val sweep = sweepDeg.coerceIn(-360.0, 360.0)
            val start = startDeg * PI / 180
            val x0 = cx + radius * cos(start)
            val y0 = cy + radius * sin(start)
            if (segments.isEmpty()) moveTo(x0, y0)
            else if (x0 != lastX || y0 != lastY) lineTo(x0, y0)
            if (sweep == 0.0) return
            val count = ceil(abs(sweep) / 90.0).toInt()
            val step = sweep * PI / 180 / count
            // The control points of a circular arc of angle step lie this far along its tangents.
            val k = 4.0 / 3.0 * tan(step / 4) * radius
            var angle = start
            var px = x0
            var py = y0
            for (i in 1..count) {
                val next = start + step * i
                // A full circle ends on its exact start, not a rounding error away from it.
                val full = i == count && abs(sweep) == 360.0
                val qx = if (full) x0 else cx + radius * cos(next)
                val qy = if (full) y0 else cy + radius * sin(next)
                curveTo(px - k * sin(angle), py + k * cos(angle), qx + k * sin(next), qy - k * cos(next), qx, qy)
                angle = next; px = qx; py = qy
            }
        }

        /**
         * Adds the segments of [path], with every point mapped by [matrix]. It starts a new subpath, and the current point
         * is then the last point of [path].
         */
        public fun addPath(path: KitePath, matrix: KiteMatrix = KiteMatrix.IDENTITY) {
            var started = false
            for (s in path.segments) {
                // A path with no first move starts at its own origin, which the matrix can move.
                if (!started && s !is Segment.MoveTo) {
                    if (s is Segment.Close) continue
                    moveTo(matrix.e, matrix.f)
                }
                started = true
                when (s) {
                    is Segment.MoveTo -> moveTo(matrix.transformX(s.x, s.y), matrix.transformY(s.x, s.y))
                    is Segment.LineTo -> lineTo(matrix.transformX(s.x, s.y), matrix.transformY(s.x, s.y))
                    is Segment.QuadTo -> quadTo(
                        matrix.transformX(s.x1, s.y1), matrix.transformY(s.x1, s.y1), matrix.transformX(s.x2, s.y2), matrix.transformY(s.x2, s.y2),
                    )
                    is Segment.CurveTo -> curveTo(
                        matrix.transformX(s.x1, s.y1), matrix.transformY(s.x1, s.y1), matrix.transformX(s.x2, s.y2), matrix.transformY(s.x2, s.y2),
                        matrix.transformX(s.x3, s.y3), matrix.transformY(s.x3, s.y3),
                    )
                    Segment.Close -> close()
                }
            }
        }

        /** The path built so far. The builder keeps its segments, so it can go on. */
        public fun build(): KitePath = KitePath(segments)

        /** Forgets every segment and the current point. */
        public fun reset() { segments.clear(); lastX = 0.0; lastY = 0.0; startX = 0.0; startY = 0.0 }

        /** Whether the builder has no segment. */
        public fun isEmpty(): Boolean = segments.isEmpty()
    }

    public companion object {
        /** The path with no segment. */
        public val EMPTY: KitePath = KitePath(emptyList())
    }
}
