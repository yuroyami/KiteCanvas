/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Takes a path one segment at a time. The first segment of each contour is a move. */
internal interface PathSink {
    fun moveTo(x: Double, y: Double)
    fun lineTo(x: Double, y: Double)
    fun curveTo(x1: Double, y1: Double, x2: Double, y2: Double, x3: Double, y3: Double)
    fun close()
}

/** Takes the pixels that [RasterScan] covers, as runs of one coverage. */
internal interface CoverageSink {
    /** The pixels [from] until [to] of row [y] are covered by [coverage], above 0 and at most 1. The runs of a row come from left to right. */
    fun run(y: Int, from: Int, to: Int, coverage: Double)

    /** Row [y] is covered like the row before it. Answers false to get the runs of the row instead. */
    fun repeatRow(y: Int): Boolean = false
}

/**
 * Turns paths into the coverage of each pixel. Each pixel row is cut
 * into [SUBROWS] lines. On each line the span inside the path counts by its exact width, so a
 * pixel's coverage is exact across a row and has [SUBROWS] steps down it.
 *
 * [start] sets the box and the transform of a drawing, [add] and the functions of [PathSink] add
 * edges to it, and [fill] hands over its coverage.
 */
internal class RasterScan(private val width: Int) : PathSink {

    private var x0 = DoubleArray(64)
    private var y0 = DoubleArray(64)
    private var x1 = DoubleArray(64)
    private var y1 = DoubleArray(64)
    private var dir = IntArray(64)
    private var count = 0

    /** The first edge of the contour being added, and whether that contour has a point that is not finite. */
    private var contourStart = 0
    private var broken = false

    /** The box that the coverage is wanted in. */
    private var left = 0
    private var top = 0
    private var right = 0
    private var bottom = 0

    private var ctm = KiteMatrix.IDENTITY
    private var tolerance = TOLERANCE

    /** The start of the contour and the end of its last segment, in pixels, and whether the contour has a segment. */
    private var startX = 0.0
    private var startY = 0.0
    private var lastX = 0.0
    private var lastY = 0.0
    private var open = false

    /** Whether an edge of the drawing is not wholly left of the box. */
    private var reaches = false

    // Doubles, not floats: Kotlin/JS does not round a Float to 32 bits between steps, so float
    // sums would differ from the JVM in the last bit.
    private val cover = DoubleArray(width + 2)
    private val runs = DoubleArray(width + 2)

    /** One bit for each pixel of the row where the coverage can change. */
    private val changes = IntArray((width + 2 + 31) / 32)

    /** Starts a drawing over the pixels from ([left], [top]) to ([right], [bottom]), with each point mapped by [ctm]. */
    fun start(left: Int, top: Int, right: Int, bottom: Int, ctm: KiteMatrix, tolerance: Double = TOLERANCE) {
        this.left = left; this.top = top; this.right = right; this.bottom = bottom
        this.ctm = ctm
        this.tolerance = tolerance
        count = 0
        contourStart = 0
        broken = false
        open = false
        reaches = false
        // A path with no first move starts at its own origin.
        startX = ctm.e; startY = ctm.f; lastX = ctm.e; lastY = ctm.f
    }

    /**
     * Adds the edges of [path], with curves cut into lines within the tolerance.
     * A contour with a point that is not finite adds nothing: dropping only its broken edges would
     * leave it open, and its other edges would pair with other contours and fill the wrong area.
     */
    fun add(path: KitePath) {
        val segments = path.segments
        for (i in segments.indices) when (val s = segments[i]) {
            is KitePath.Segment.MoveTo -> moveTo(s.x, s.y)
            is KitePath.Segment.LineTo -> lineTo(s.x, s.y)
            is KitePath.Segment.QuadTo -> quadTo(s.x1, s.y1, s.x2, s.y2)
            is KitePath.Segment.CurveTo -> curveTo(s.x1, s.y1, s.x2, s.y2, s.x3, s.y3)
            KitePath.Segment.Close -> close()
        }
    }

    override fun moveTo(x: Double, y: Double) {
        endContour()
        startX = ctm.transformX(x, y); startY = ctm.transformY(x, y)
        lastX = startX; lastY = startY
        open = true
    }

    override fun lineTo(x: Double, y: Double) {
        val nx = ctm.transformX(x, y); val ny = ctm.transformY(x, y)
        line(lastX, lastY, nx, ny)
        lastX = nx; lastY = ny; open = true
    }

    private fun quadTo(x1: Double, y1: Double, x2: Double, y2: Double) {
        val cx = lastX; val cy = lastY
        val ax = ctm.transformX(x1, y1); val ay = ctm.transformY(x1, y1)
        val bx = ctm.transformX(x2, y2); val by = ctm.transformY(x2, y2)
        lastX = bx; lastY = by; open = true
        if (outside(cx, cy, ax, ay, ax, ay, bx, by)) return line(cx, cy, bx, by)
        val n = curveSteps(sqrt(exactHypot(cx - 2 * ax + bx, cy - 2 * ay + by) / (4 * tolerance)))
        var px = cx; var py = cy
        for (i in 1..n) {
            val t = i.toDouble() / n; val u = 1 - t
            val qx = u * u * cx + 2 * u * t * ax + t * t * bx
            val qy = u * u * cy + 2 * u * t * ay + t * t * by
            line(px, py, qx, qy); px = qx; py = qy
        }
    }

    override fun curveTo(x1: Double, y1: Double, x2: Double, y2: Double, x3: Double, y3: Double) {
        val cx = lastX; val cy = lastY
        val ax = ctm.transformX(x1, y1); val ay = ctm.transformY(x1, y1)
        val bx = ctm.transformX(x2, y2); val by = ctm.transformY(x2, y2)
        val ex = ctm.transformX(x3, y3); val ey = ctm.transformY(x3, y3)
        lastX = ex; lastY = ey; open = true
        if (outside(cx, cy, ax, ay, bx, by, ex, ey)) return line(cx, cy, ex, ey)
        val dd = max(exactHypot(cx - 2 * ax + bx, cy - 2 * ay + by), exactHypot(ax - 2 * bx + ex, ay - 2 * by + ey))
        val n = curveSteps(sqrt(0.75 * dd / tolerance))
        var px = cx; var py = cy
        for (i in 1..n) {
            val t = i.toDouble() / n; val u = 1 - t
            val a = u * u * u; val b = 3 * u * u * t; val c = 3 * u * t * t; val d = t * t * t
            val qx = a * cx + b * ax + c * bx + d * ex
            val qy = a * cy + b * ay + c * by + d * ey
            line(px, py, qx, qy); px = qx; py = qy
        }
    }

    override fun close() {
        line(lastX, lastY, startX, startY)
        lastX = startX; lastY = startY
    }

    /**
     * Whether the four points all lie past one side of the box. A curve between them then counts
     * like the line from its start to its end: past the left side both turn the winding of a
     * row the same way, and past the other sides neither does anything.
     */
    private fun outside(
        ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double, dx: Double, dy: Double,
    ): Boolean {
        val past = (ay <= top && by <= top && cy <= top && dy <= top) || (ay >= bottom && by >= bottom && cy >= bottom && dy >= bottom) ||
            (ax >= right && bx >= right && cx >= right && dx >= right) || (ax <= left && bx <= left && cx <= left && dx <= left)
        // The other points must be finite too, or the contour is broken.
        return past && bx.isFinite() && by.isFinite() && cx.isFinite() && cy.isFinite()
    }

    /** Closes the contour. When it is broken, drops its edges. */
    private fun endContour() {
        if (open) line(lastX, lastY, startX, startY)
        if (broken) count = contourStart
        contourStart = count
        broken = false
        open = false
    }

    private fun line(ax: Double, ay: Double, bx: Double, by: Double) {
        if (!ax.isFinite() || !ay.isFinite() || !bx.isFinite() || !by.isFinite()) {
            broken = true
            return
        }
        if (ay == by) return
        // An edge above or below the box crosses no row of it. One right of the box ends no span
        // inside it: a span with no end runs to the right side. One left of the box turns the winding.
        if ((ay <= top && by <= top) || (ay >= bottom && by >= bottom)) return
        if (ax > left || bx > left) reaches = true
        if (ax >= right && bx >= right) return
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

    /** Ends the drawing, and answers whether it has an edge that can cover a pixel of the box. */
    fun finish(): Boolean {
        endContour()
        if (left >= right || top >= bottom || !reaches) count = 0
        return count > 0
    }

    /** Hands the coverage of the drawing to [sink], row by row. When [sink] throws, the next drawing still starts clean. */
    fun fill(evenOdd: Boolean, sink: CoverageSink) {
        if (!finish()) return
        var done = false
        try {
            sweep(evenOdd, sink)
            done = true
        } finally {
            if (!done) { cover.fill(0.0); runs.fill(0.0); changes.fill(0) }
        }
    }

    private fun sweep(evenOdd: Boolean, sink: CoverageSink) {
        val n = count
        // The edges in order of their top, so a row walks only the edges it crosses.
        val order = sortByTop(n)
        var maxY = -Double.MAX_VALUE
        for (i in 0 until n) maxY = max(maxY, y1[i])
        val yStart = max(top, floor(y0[order[0]]).toInt())
        val yEnd = min(bottom, ceil(maxY).toInt())
        if (active.size < n) active = IntArray(n)
        if (crossing.size < n) crossing = DoubleArray(n)
        activeCount = 0
        var next = 0
        var y = yStart
        while (y < yEnd) {
            // When only upright edges cross a row, and none starts or ends in it, its lines are all alike.
            next = enter(next, n, order, y + 0.5 / SUBROWS)
            if (activeCount == 0) {
                // Nothing crosses the row up to the next edge.
                if (next == n) return
                if (y0[order[next]] >= y + 1) { y = min(yEnd, floor(y0[order[next]]).toInt()); continue }
            }
            var alike = min(uprightUntil(), if (next < n) y0[order[next]] else Double.MAX_VALUE)
            if (alike >= y + 1) {
                cross(y + 0.5 / SUBROWS)
                repeat(SUBROWS) { spans(evenOdd) }
                emit(y, sink)
                y++
                // The rows down to the end of the first of these edges look the same.
                alike = min(alike, yEnd.toDouble())
                while (y + 1 <= alike) { if (!sink.repeatRow(y)) emit(y, sink); y++ }
                forget()
                continue
            }
            for (s in 0 until SUBROWS) {
                val sy = y + (s + 0.5) / SUBROWS
                if (s > 0) next = enter(next, n, order, sy)
                if (activeCount == 0) continue
                cross(sy)
                spans(evenOdd)
            }
            emit(y, sink)
            forget()
            y++
        }
    }

    /** Drops the active edges that end above the line at [sy], and adds those that start by then. Answers the next edge to add. */
    private fun enter(from: Int, n: Int, order: IntArray, sy: Double): Int {
        var kept = 0
        for (i in 0 until activeCount) {
            val e = active[i]
            if (y1[e] > sy) active[kept++] = e
        }
        var next = from
        while (next < n && y0[order[next]] <= sy) {
            val e = order[next++]
            if (y1[e] > sy) active[kept++] = e
        }
        activeCount = kept
        return next
    }

    /** The y where the first active edge ends, or minus infinity when one of them is not upright. */
    private fun uprightUntil(): Double {
        var end = Double.MAX_VALUE
        for (i in 0 until activeCount) {
            val e = active[i]
            if (x0[e] != x1[e]) return Double.NEGATIVE_INFINITY
            end = min(end, y1[e])
        }
        return end
    }

    /** Finds where each active edge crosses the line at [sy], and puts the edges in the order of their crossings. */
    private fun cross(sy: Double) {
        for (i in 0 until activeCount) {
            val e = active[i]
            val dx = x1[e] - x0[e]
            if (dx == 0.0) { crossing[e] = x0[e]; continue }
            val dy = y1[e] - y0[e]
            val x = x0[e] + (sy - y0[e]) * dx / dy
            crossing[e] = if (x.isFinite() && dy.isFinite()) x else hugeCrossing(e, sy)
        }
        sortCrossings()
    }

    /** Adds the spans inside the path on one line, from the sorted crossings. */
    private fun spans(evenOdd: Boolean) {
        val lo = left.toDouble()
        val hi = right.toDouble()
        val last = activeCount - 1
        var winding = 0
        for (i in 0..last) {
            winding += dir[active[i]]
            val inside = if (evenOdd) winding and 1 != 0 else winding != 0
            if (!inside) continue
            val a = max(crossing[active[i]], lo)
            val b = if (i < last) min(crossing[active[i + 1]], hi) else hi
            if (b > a) span(a, b, 1.0 / SUBROWS)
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
        change(ia)
        change(ia + 1)
        if (ia == ib) {
            cover[ia] += (b - a) * w
            return
        }
        cover[ia] += (ia + 1 - a) * w
        // The whole pixels between go into a running sum, so a wide span costs two writes.
        runs[ia + 1] += w
        runs[ib] -= w
        cover[ib] += (b - ib) * w
        change(ib)
        change(ib + 1)
    }

    private fun change(x: Int) {
        changes[x ushr 5] = changes[x ushr 5] or (1 shl (x and 31))
    }

    /** Hands the row over as runs. The coverage is the same from one marked pixel to the next. */
    private fun emit(y: Int, sink: CoverageSink) {
        var run = 0.0
        var from = left
        var value = 0.0
        for (word in (left ushr 5)..(right ushr 5)) {
            var bits = changes[word]
            while (bits != 0) {
                val x = (word shl 5) + bits.countTrailingZeroBits()
                bits = bits and (bits - 1)
                if (x >= right) break
                run += runs[x]
                val next = min(cover[x] + run, 1.0)
                if (next == value) continue
                if (value > 0.0 && x > from) sink.run(y, from, x, value)
                value = next
                from = x
            }
        }
        if (value > 0.0 && from < right) sink.run(y, from, right, value)
    }

    /** Clears the marked pixels for the next row. */
    private fun forget() {
        for (word in (left ushr 5)..((right + 1) ushr 5)) {
            var bits = changes[word]
            changes[word] = 0
            while (bits != 0) {
                val x = (word shl 5) + bits.countTrailingZeroBits()
                bits = bits and (bits - 1)
                cover[x] = 0.0
                runs[x] = 0.0
            }
        }
    }

    /** Edge indices and scratch space, kept between fills so a fill allocates nothing for them. */
    private var order = IntArray(64)
    private var scratch = IntArray(64)

    /** The edges that cross the current line, in the order of their crossings on the line before. */
    private var active = IntArray(64)
    private var activeCount = 0

    /** Where each active edge crosses the current line. */
    private var crossing = DoubleArray(64)

    /**
     * The indices of the first [n] edges in order of their top, then of their x there, which puts
     * edges that start together in the order of their crossings.
     */
    private fun sortByTop(n: Int): IntArray {
        if (order.size < n) order = IntArray(n)
        if (scratch.size < n) scratch = IntArray(n)
        for (i in 0 until n) order[i] = i
        val sorted = mergeSort(order, scratch, n) { a, b -> y0[a] < y0[b] || (y0[a] == y0[b] && x0[a] < x0[b]) }
        if (sorted !== order) { scratch = order; order = sorted }
        return sorted
    }

    /**
     * Puts the active edges in the order of their crossings. They are almost sorted from the line
     * before, so an insertion sort takes linear time. When many are out of place, a merge sort goes on.
     */
    private fun sortCrossings() {
        var moves = 0
        for (i in 1 until activeCount) {
            val e = active[i]
            val x = crossing[e]
            var j = i - 1
            while (j >= 0 && crossing[active[j]] > x) { active[j + 1] = active[j]; j-- }
            active[j + 1] = e
            moves += i - 1 - j
            if (moves > 8 * activeCount) {
                val sorted = mergeSort(active, scratch, activeCount) { a, b -> crossing[a] < crossing[b] }
                if (sorted !== active) { scratch = active; active = sorted }
                return
            }
        }
    }

    companion object {
        /** Lines a pixel row is cut into, so an edge across a row has this many steps of coverage. */
        const val SUBROWS = 16

        /** How far, in pixels, a line can stray from its curve. */
        const val TOLERANCE = 0.05
    }
}

/** Sorts the first [n] entries of [a] by [before], with [b] as scratch space. Answers the array that holds the result, [a] or [b]. */
private inline fun mergeSort(a: IntArray, b: IntArray, n: Int, before: (Int, Int) -> Boolean): IntArray {
    var from = a
    var to = b
    var width = 1
    while (width < n) {
        var start = 0
        while (start < n) {
            val mid = min(start + width, n)
            val end = min(start + 2 * width, n)
            var i = start; var j = mid; var k = start
            while (i < mid && j < end) to[k++] = if (before(from[j], from[i])) from[j++] else from[i++]
            while (i < mid) to[k++] = from[i++]
            while (j < end) to[k++] = from[j++]
            start = end
        }
        val t = from; from = to; to = t
        width *= 2
    }
    return from
}

/** Most lines that one curve becomes. */
private const val MAX_CURVE_STEPS = 1024

/** The number of lines for a curve whose [estimate] can be anything. */
internal fun curveSteps(estimate: Double): Int =
    if (estimate.isFinite()) ceil(estimate).toInt().coerceIn(1, MAX_CURVE_STEPS) else MAX_CURVE_STEPS
