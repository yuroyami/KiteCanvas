/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Turns paths into the coverage of each pixel. Each pixel row is cut
 * into [SUBROWS] lines. On each line the span inside the path counts by its exact width, so a
 * pixel's coverage is exact across a row and has [SUBROWS] steps down it.
 */
internal class RasterScan(private val width: Int, private val height: Int) {

    private var x0 = DoubleArray(64)
    private var y0 = DoubleArray(64)
    private var x1 = DoubleArray(64)
    private var y1 = DoubleArray(64)
    private var dir = IntArray(64)
    private var count = 0

    /** The first edge of the contour being added, and whether that contour has a point that is not finite. */
    private var contourStart = 0
    private var broken = false

    // Doubles, not floats: Kotlin/JS does not round a Float to 32 bits between steps, so float
    // sums would differ from the JVM in the last bit.
    private val cover = DoubleArray(width + 2)
    private val runs = DoubleArray(width + 2)
    private var crossX = DoubleArray(16)
    private var crossDir = IntArray(16)

    /**
     * Adds the edges of [path] under [ctm], with curves cut into lines within [tolerance] pixels.
     * A contour with a point that is not finite adds nothing: dropping only its broken edges would
     * leave it open, and its other edges would pair with other contours and fill the wrong area.
     * A path with no first move starts at its own origin.
     */
    fun add(path: KitePath, ctm: KiteMatrix, tolerance: Double = 0.05) {
        var sx = ctm.e; var sy = ctm.f; var cx = sx; var cy = sy
        var open = false
        contourStart = count
        broken = false
        for (s in path.segments) when (s) {
            is KitePath.Segment.MoveTo -> {
                if (open) line(cx, cy, sx, sy)
                endContour()
                sx = ctm.transformX(s.x, s.y); sy = ctm.transformY(s.x, s.y)
                cx = sx; cy = sy; open = true
            }
            is KitePath.Segment.LineTo -> {
                val nx = ctm.transformX(s.x, s.y); val ny = ctm.transformY(s.x, s.y)
                line(cx, cy, nx, ny); cx = nx; cy = ny; open = true
            }
            is KitePath.Segment.QuadTo -> {
                val ax = ctm.transformX(s.x1, s.y1); val ay = ctm.transformY(s.x1, s.y1)
                val bx = ctm.transformX(s.x2, s.y2); val by = ctm.transformY(s.x2, s.y2)
                val n = steps(sqrt(exactHypot(cx - 2 * ax + bx, cy - 2 * ay + by) / (4 * tolerance)))
                var px = cx; var py = cy
                for (i in 1..n) {
                    val t = i.toDouble() / n; val u = 1 - t
                    val qx = u * u * cx + 2 * u * t * ax + t * t * bx
                    val qy = u * u * cy + 2 * u * t * ay + t * t * by
                    line(px, py, qx, qy); px = qx; py = qy
                }
                cx = bx; cy = by; open = true
            }
            is KitePath.Segment.CurveTo -> {
                val ax = ctm.transformX(s.x1, s.y1); val ay = ctm.transformY(s.x1, s.y1)
                val bx = ctm.transformX(s.x2, s.y2); val by = ctm.transformY(s.x2, s.y2)
                val ex = ctm.transformX(s.x3, s.y3); val ey = ctm.transformY(s.x3, s.y3)
                val dd = max(exactHypot(cx - 2 * ax + bx, cy - 2 * ay + by), exactHypot(ax - 2 * bx + ex, ay - 2 * by + ey))
                val n = steps(sqrt(0.75 * dd / tolerance))
                var px = cx; var py = cy
                for (i in 1..n) {
                    val t = i.toDouble() / n; val u = 1 - t
                    val a = u * u * u; val b = 3 * u * u * t; val c = 3 * u * t * t; val d = t * t * t
                    val qx = a * cx + b * ax + c * bx + d * ex
                    val qy = a * cy + b * ay + c * by + d * ey
                    line(px, py, qx, qy); px = qx; py = qy
                }
                cx = ex; cy = ey; open = true
            }
            KitePath.Segment.Close -> {
                line(cx, cy, sx, sy)
                cx = sx; cy = sy
            }
        }
        if (open) line(cx, cy, sx, sy)
        endContour()
    }

    /** Drops the edges of the contour just added when it is broken, and starts the next contour. */
    private fun endContour() {
        if (broken) count = contourStart
        contourStart = count
        broken = false
    }

    private fun line(ax: Double, ay: Double, bx: Double, by: Double) {
        if (!ax.isFinite() || !ay.isFinite() || !bx.isFinite() || !by.isFinite()) {
            broken = true
            return
        }
        if (ay == by) return
        if (count == x0.size) {
            val n = count * 2
            x0 = x0.copyOf(n); y0 = y0.copyOf(n); x1 = x1.copyOf(n); y1 = y1.copyOf(n); dir = dir.copyOf(n)
        }
        if (ay < by) {
            x0[count] = ax; y0[count] = ay; x1[count] = bx; y1[count] = by; dir[count] = 1
        } else {
            x0[count] = bx; y0[count] = by; x1[count] = ax; y1[count] = ay; dir[count] = -1
        }
        count++
    }

    /**
     * Calls [row] for each pixel row the edges cover inside the box from ([left], [top]) to
     * ([right], [bottom]), with the coverage of pixels [from] to [to] of that row in [coverage],
     * from 0 to 1. Then forgets the edges. When [row] throws, the next fill still starts clean.
     */
    fun fill(
        evenOdd: Boolean, left: Int, top: Int, right: Int, bottom: Int,
        row: (y: Int, from: Int, to: Int, coverage: DoubleArray) -> Unit,
    ) {
        var done = false
        try {
            sweep(evenOdd, left, top, right, bottom, row)
            done = true
        } finally {
            if (!done) { cover.fill(0.0); runs.fill(0.0) }
        }
    }

    private fun sweep(
        evenOdd: Boolean, left: Int, top: Int, right: Int, bottom: Int,
        row: (y: Int, from: Int, to: Int, coverage: DoubleArray) -> Unit,
    ) {
        val n = count
        count = 0
        if (n == 0 || left >= right || top >= bottom) return
        // The edges in order of their top, so a row walks only the edges it crosses.
        val order = sortByTop(n)
        var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
        for (i in 0 until n) { minY = min(minY, y0[i]); maxY = max(maxY, y1[i]) }
        val yStart = max(top, floor(minY).toInt())
        val yEnd = min(bottom, ceil(maxY).toInt())
        if (yStart >= yEnd) return
        if (active.size < n) active = IntArray(n)
        var activeCount = 0
        var next = 0
        val lo = left.toDouble()
        val hi = right.toDouble()
        for (y in yStart until yEnd) {
            // Edges that reach into this row join, edges that end above it leave.
            while (next < n && y0[order[next]] < y + 1) active[activeCount++] = order[next++]
            var k = 0
            for (i in 0 until activeCount) if (y1[active[i]] > y) active[k++] = active[i]
            activeCount = k
            if (activeCount == 0) continue
            var from = Int.MAX_VALUE
            var to = Int.MIN_VALUE
            for (s in 0 until SUBROWS) {
                val sy = y + (s + 0.5) / SUBROWS
                var c = 0
                for (i in 0 until activeCount) {
                    val e = active[i]
                    if (sy < y0[e] || sy >= y1[e]) continue
                    if (c == crossX.size) { crossX = crossX.copyOf(c * 2); crossDir = crossDir.copyOf(c * 2) }
                    val dy = y1[e] - y0[e]
                    val x = x0[e] + (sy - y0[e]) * (x1[e] - x0[e]) / dy
                    crossX[c] = if (x.isFinite() && dy.isFinite()) x else hugeCrossing(e, sy)
                    crossDir[c] = dir[e]
                    c++
                }
                if (c < 2) continue
                sortCrossings(c)
                var winding = 0
                for (i in 0 until c - 1) {
                    winding += crossDir[i]
                    val inside = if (evenOdd) winding and 1 != 0 else winding != 0
                    if (!inside) continue
                    val a = max(crossX[i], lo)
                    val b = min(crossX[i + 1], hi)
                    if (b <= a) continue
                    span(a, b, 1.0 / SUBROWS)
                    from = min(from, floor(a).toInt())
                    to = max(to, min(right - 1, floor(b).toInt()))
                }
            }
            if (from > to) continue
            var run = 0.0
            for (x in from..to) {
                run += runs[x]
                val v = cover[x] + run
                cover[x] = if (v > 1.0) 1.0 else if (v < 0.0) 0.0 else v
                runs[x] = 0.0
            }
            runs[to + 1] = 0.0
            row(y, from, to, cover)
            for (x in from..to) cover[x] = 0.0
            cover[to + 1] = 0.0
        }
    }

    /** Where edge [e] crosses [sy], for an edge so long that the direct sum overflows. */
    private fun hugeCrossing(e: Int, sy: Double): Double {
        val t = (sy / 2 - y0[e] / 2) / (y1[e] / 2 - y0[e] / 2)
        return x0[e] * (1 - t) + x1[e] * t
    }

    /** Adds [w] times the part of each pixel that the span from [a] to [b] covers. */
    private fun span(a: Double, b: Double, w: Double) {
        val ia = floor(a).toInt()
        val ib = floor(b).toInt()
        if (ia == ib) {
            cover[ia] += (b - a) * w
            return
        }
        cover[ia] += (ia + 1 - a) * w
        // The whole pixels between go into a running sum, so a wide span costs two writes.
        runs[ia + 1] += w
        runs[ib] -= w
        if (ib < width) cover[ib] += (b - ib) * w
    }

    /** Edge indices and scratch space, kept between fills so a fill allocates nothing for them. */
    private var order = IntArray(64)
    private var scratch = IntArray(64)
    private var active = IntArray(64)

    /**
     * The indices of the first [n] edges in order of their top, stable for equal tops: a merge sort
     * on int arrays, so no index is boxed.
     */
    private fun sortByTop(n: Int): IntArray {
        if (order.size < n) { order = IntArray(n); scratch = IntArray(n) }
        var a = order
        var b = scratch
        for (i in 0 until n) a[i] = i
        var width = 1
        while (width < n) {
            var start = 0
            while (start < n) {
                val mid = min(start + width, n)
                val end = min(start + 2 * width, n)
                var i = start; var j = mid; var k = start
                while (i < mid && j < end) b[k++] = if (y0[a[j]] < y0[a[i]]) a[j++] else a[i++]
                while (i < mid) b[k++] = a[i++]
                while (j < end) b[k++] = a[j++]
                start = end
            }
            val t = a; a = b; b = t
            width *= 2
        }
        order = a
        scratch = b
        return a
    }

    private fun sortCrossings(c: Int) {
        for (i in 1 until c) {
            val x = crossX[i]
            val d = crossDir[i]
            var j = i - 1
            while (j >= 0 && crossX[j] > x) {
                crossX[j + 1] = crossX[j]; crossDir[j + 1] = crossDir[j]; j--
            }
            crossX[j + 1] = x; crossDir[j + 1] = d
        }
    }

    private fun steps(estimate: Double): Int =
        if (estimate.isFinite()) ceil(estimate).toInt().coerceIn(1, 1024) else 1024

    companion object {
        /** Lines a pixel row is cut into, so an edge across a row has this many steps of coverage. */
        const val SUBROWS = 16
    }
}
