/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The area that stroking this path with [style] paints, as a path to fill with the nonzero rule.
 * The pen is round in path units, so the outline filled under a matrix that stretches one axis
 * gives an elliptical pen.
 *
 * - A [StrokeStyle.width] that is not positive gives an empty path. This function works in path
 *   units, so it ignores [StrokeStyle.zeroWidthPx] and [StrokeStyle.minWidthPx].
 * - A miter longer than [StrokeStyle.miterLimit] times the width becomes a bevel.
 * - Each subpath starts the dash pattern again, and each dash gets its own caps. A pattern that
 *   splits the path into 100,000 dashes and gaps or more draws solid. [RasterSurface.stroke] has
 *   no such limit, because it skips the dashes outside the surface.
 * - Curves become lines that stay within [tolerance] path units of the curve. [StrokeStyle.join] applies where two
 *   segments meet. A turn inside one curve is round.
 *
 * A subpath whose points all coincide paints a dot with round caps and nothing otherwise,
 * because its direction is unknown.
 */
public fun KitePath.strokeOutline(style: StrokeStyle, tolerance: Double = 0.1): KitePath = strokeOutline(style, tolerance, null)

/**
 * What a surface knows about its dashes: only those that reach [visible], in the units of the
 * stroke, can show, and one unit is at most [pxPerUnit] pixels long.
 */
internal class DashLimits(val visible: Bounds, val pxPerUnit: Double)

internal fun KitePath.strokeOutline(style: StrokeStyle, tolerance: Double, limits: DashLimits?): KitePath {
    val lineWidth = style.width
    if (!(lineWidth > 0.0) || !lineWidth.isFinite()) return KitePath(emptyList())
    val tol = if (tolerance > 0.0 && tolerance.isFinite()) tolerance else 0.1
    val out = OutlineBuilder(lineWidth / 2, style.cap, style.join, style.miterLimit)
    val lines = flatten(this, tol)
    // Entries that are each finite can still add up to infinity, and such a total draws solid too.
    val pattern = style.dashes?.toList()
        ?.takeIf { d -> d.all { it >= 0.0 && it.isFinite() } && d.sum().let { it > 0.0 && it.isFinite() } }
        ?.let { if (it.size % 2 == 1) it + it else it }
        ?.takeIf { d ->
            val total = d.sum()
            if (limits == null) lines.sumOf { it.length() } / total * d.size < MAX_DASHES
            // MuPDF also draws a pattern under half a pixel solid. On a longer line a dash has no exact place.
            else total * limits.pxPerUnit >= MIN_PATTERN_PX && lines.all { it.length() / total < MAX_CYCLES }
        }
    // A dash reaches past its line by its joins and caps.
    val reach = lineWidth / 2 * max(2.0, if (style.join == Join.Miter && style.miterLimit.isFinite()) style.miterLimit else 0.0)
    val visible = limits?.visible?.let { Bounds(it.minX - reach, it.minY - reach, it.maxX + reach, it.maxY + reach) }
    val phase = if (style.dashPhase.isFinite()) style.dashPhase else 0.0
    for (line in lines) {
        if (line.size == 1) {
            if (style.cap == Cap.Round) out.disc(line.xs[0], line.ys[0])
            continue
        }
        if (pattern == null) out.polyline(line) else dash(line, pattern, phase, visible, out)
    }
    return out.build()
}

/** This many dashes and gaps in one path draw a solid line instead, when no surface limits them. */
private const val MAX_DASHES = 100_000

/** A shorter dash pattern draws solid on a surface. */
private const val MIN_PATTERN_PX = 0.5

/** A line of more dash patterns than this draws solid: the place of a dash would be lost in rounding. */
private const val MAX_CYCLES = 1e9

/** Points closer than this part of the tolerance count as one. */
private const val NEAR = 1e-3

/** The cosine of half a turn, above which the tip of a miter passes a round join by at most a ninth of half the width. */
private const val SMALL_TURN = 0.9

/** Most lines that one curve becomes. */
private const val MAX_CURVE_STEPS = 1024

/** One flattened subpath: its points without repeats, which of them lie [inside] a curve, and whether it closes. */
private class Polyline(val xs: DoubleArray, val ys: DoubleArray, val inside: BooleanArray, val size: Int, val closed: Boolean) {
    /** Unit direction of a lone point, for the square caps of a zero-length dash. */
    var dirX = 1.0
    var dirY = 0.0

    fun length(): Double {
        var sum = 0.0
        for (i in 1 until size) sum += exactHypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        if (closed) sum += exactHypot(xs[0] - xs[size - 1], ys[0] - ys[size - 1])
        return sum
    }
}

/**
 * Collects points, drops repeats, and ends each subpath as a [Polyline]. Points within [near] of
 * each other count as one: they differ by rounding, and a line between them has a random direction.
 */
private class PointList(private val near: Double) {
    var xs = DoubleArray(16)
    var ys = DoubleArray(16)
    private var inside = BooleanArray(16)
    var size = 0

    /** Adds a point. [insideCurve] is false for a point where a segment of the path starts or ends. */
    fun add(x: Double, y: Double, insideCurve: Boolean = false) {
        if (size > 0 && abs(xs[size - 1] - x) <= near && abs(ys[size - 1] - y) <= near) {
            // The end of a segment keeps its join when it merges with a point of a curve.
            if (!insideCurve) inside[size - 1] = false
            return
        }
        if (size == xs.size) {
            xs = xs.copyOf(size * 2)
            ys = ys.copyOf(size * 2)
            inside = inside.copyOf(size * 2)
        }
        xs[size] = x
        ys[size] = y
        inside[size] = insideCurve
        size++
    }

    fun take(closed: Boolean): Polyline {
        // A closed subpath that already ends on its start needs no closing line.
        if (closed && size > 1 && abs(xs[size - 1] - xs[0]) <= near && abs(ys[size - 1] - ys[0]) <= near) size--
        val line = Polyline(xs.copyOf(size), ys.copyOf(size), inside.copyOf(size), size, closed && size > 1)
        size = 0
        return line
    }
}

/** Splits [path] into subpaths of straight lines. A lone move is not a subpath. */
private fun flatten(path: KitePath, tol: Double): List<Polyline> {
    val out = ArrayList<Polyline>()
    val points = PointList(tol * NEAR)
    var drawn = false
    var x = 0.0
    var y = 0.0
    var startX = 0.0
    var startY = 0.0
    fun finish(closed: Boolean) {
        if (drawn && points.size > 0) out.add(points.take(closed)) else points.size = 0
        drawn = false
    }
    fun begin() {
        // A segment after a close starts a new subpath at the start of the closed one.
        if (points.size == 0) points.add(x, y)
        drawn = true
    }
    for (s in path.segments) when (s) {
        is KitePath.Segment.MoveTo -> {
            finish(closed = false)
            x = s.x; y = s.y
            startX = x; startY = y
            points.add(x, y)
        }
        is KitePath.Segment.LineTo -> {
            begin()
            x = s.x; y = s.y
            points.add(x, y)
        }
        is KitePath.Segment.CurveTo -> {
            begin()
            val dd = max(
                exactHypot(x - 2 * s.x1 + s.x2, y - 2 * s.y1 + s.y2),
                exactHypot(s.x1 - 2 * s.x2 + s.x3, s.y1 - 2 * s.y2 + s.y3),
            )
            // A cubic strays from its chords by at most 3/4 of dd over the square of the step count.
            val n = steps(sqrt(0.75 * dd / tol))
            for (i in 1..n) {
                val t = i.toDouble() / n
                val u = 1 - t
                val a = u * u * u
                val b = 3 * u * u * t
                val c = 3 * u * t * t
                val d = t * t * t
                points.add(a * x + b * s.x1 + c * s.x2 + d * s.x3, a * y + b * s.y1 + c * s.y2 + d * s.y3, insideCurve = i < n)
            }
            x = s.x3; y = s.y3
        }
        is KitePath.Segment.QuadTo -> {
            begin()
            val dd = exactHypot(x - 2 * s.x1 + s.x2, y - 2 * s.y1 + s.y2)
            val n = steps(sqrt(dd / (4 * tol)))
            for (i in 1..n) {
                val t = i.toDouble() / n
                val u = 1 - t
                points.add(u * u * x + 2 * u * t * s.x1 + t * t * s.x2, u * u * y + 2 * u * t * s.y1 + t * t * s.y2, insideCurve = i < n)
            }
            x = s.x2; y = s.y2
        }
        KitePath.Segment.Close -> {
            if (points.size > 0) drawn = true
            finish(closed = true)
            x = startX; y = startY
        }
    }
    finish(closed = false)
    return out
}

private fun steps(estimate: Double): Int =
    if (estimate.isFinite()) ceil(estimate).toInt().coerceIn(1, MAX_CURVE_STEPS) else MAX_CURVE_STEPS

/**
 * Walks [line] through [pattern] and strokes each dash as an open line. The pattern
 * has an even number of entries, so even entries are dashes and odd ones gaps. Whole patterns
 * outside [visible] are skipped.
 */
private fun dash(line: Polyline, pattern: List<Double>, phase: Double, visible: Bounds?, out: OutlineBuilder) {
    val total = pattern.sum()
    var offset = phase % total
    if (offset < 0) offset += total
    var index = 0
    // Skip the entries the phase has passed. A dash of zero length at the start still draws.
    // The offset is under one cycle, so the walk stops after one cycle, whatever the rounding.
    var skipped = 0
    while (skipped < pattern.size && (offset > pattern[index] || (offset == pattern[index] && pattern[index] > 0.0))) {
        offset -= pattern[index]
        index = (index + 1) % pattern.size
        skipped++
    }
    var left = max(pattern[index] - offset, 0.0)
    val piece = PointList(0.0)
    if (index % 2 == 0) piece.add(line.xs[0], line.ys[0])
    val count = if (line.closed) line.size else line.size - 1
    for (i in 0 until count) {
        val ax = line.xs[i]
        val ay = line.ys[i]
        val bx = line.xs[(i + 1) % line.size]
        val by = line.ys[(i + 1) % line.size]
        val length = exactHypot(bx - ax, by - ay)
        var along = 0.0
        // The part of the line that can show, and an empty part past the end when none of it can.
        val shown = if (visible == null || length < total * 2) null else visibleSpan(ax, ay, bx, by, length, visible)
        while (length - along >= left) {
            along += left
            val px = ax + (bx - ax) * along / length
            val py = ay + (by - ay) * along / length
            if (index % 2 == 0) {
                piece.add(px, py)
                val dash = piece.take(closed = false)
                dash.dirX = (bx - ax) / length
                dash.dirY = (by - ay) / length
                out.dashPiece(dash)
            } else {
                piece.add(px, py)
            }
            index = (index + 1) % pattern.size
            left = pattern[index]
            if (shown == null) continue
            val hiddenEnd = if (along < shown.first) min(shown.first, length) else if (along > shown.second) length else along
            val cycles = floor((hiddenEnd - along) / total) - 1
            if (cycles < 1) continue
            along += cycles * total
            // Only a dash that starts here has a point yet, and it moves along.
            if (index % 2 == 0) {
                piece.size = 0
                piece.add(ax + (bx - ax) * along / length, ay + (by - ay) * along / length)
            }
        }
        left -= length - along
        if (index % 2 == 0) piece.add(bx, by, line.inside[(i + 1) % line.size])
    }
    // A dash that starts exactly at the end of the line has nothing to draw.
    if (index % 2 == 0 && piece.size > 1) out.dashPiece(piece.take(closed = false))
}

/** From where to where the line from (ax, ay) to (bx, by), [length] long, runs through [box]. Past its end when it never does. */
private fun visibleSpan(ax: Double, ay: Double, bx: Double, by: Double, length: Double, box: Bounds): Pair<Double, Double> {
    var from = 0.0
    var to = 1.0
    fun cut(a: Double, b: Double, low: Double, high: Double) {
        if (a == b) {
            if (a < low || a > high) from = 2.0
            return
        }
        val t0 = (low - a) / (b - a)
        val t1 = (high - a) / (b - a)
        from = max(from, min(t0, t1))
        to = min(to, max(t0, t1))
    }
    cut(ax, bx, box.minX, box.maxX)
    cut(ay, by, box.minY, box.maxY)
    return if (from > to) length * 2 to length * 2 else from * length to to * length
}

/** Emits every piece of the outline counter-clockwise, so the nonzero rule fills their union. */
private class OutlineBuilder(val hw: Double, val cap: Cap, val join: Join, val miterLimit: Double) {
    private val segments = ArrayList<KitePath.Segment>()

    fun build(): KitePath = KitePath(segments)

    /** A dash: a lone point gets the caps its direction allows, a longer one strokes as an open line. */
    fun dashPiece(line: Polyline) {
        if (line.size > 1) return polyline(line)
        when (cap) {
            Cap.Butt -> Unit
            Cap.Round -> disc(line.xs[0], line.ys[0])
            Cap.Square -> {
                val x = line.xs[0]
                val y = line.ys[0]
                val dx = line.dirX * hw
                val dy = line.dirY * hw
                polygon(x - dx - dy, y - dy + dx, x + dx - dy, y + dy + dx, x + dx + dy, y + dy - dx, x - dx + dy, y - dy - dx)
            }
        }
    }

    fun polyline(line: Polyline) {
        val n = line.size
        val count = if (line.closed) n else n - 1
        for (i in 0 until count) {
            val j = (i + 1) % n
            val (nx, ny) = normal(line.xs[i], line.ys[i], line.xs[j], line.ys[j])
            polygon(
                line.xs[i] + nx, line.ys[i] + ny, line.xs[j] + nx, line.ys[j] + ny,
                line.xs[j] - nx, line.ys[j] - ny, line.xs[i] - nx, line.ys[i] - ny,
            )
        }
        val first = if (line.closed) 0 else 1
        val last = if (line.closed) n - 1 else n - 2
        for (i in first..last) {
            val p = (i + n - 1) % n
            val q = (i + 1) % n
            joint(line.xs[p], line.ys[p], line.xs[i], line.ys[i], line.xs[q], line.ys[q], line.inside[i])
        }
        if (!line.closed) {
            capAt(line.xs[0], line.ys[0], line.xs[1], line.ys[1])
            capAt(line.xs[n - 1], line.ys[n - 1], line.xs[n - 2], line.ys[n - 2])
        }
    }

    /** The left normal of the line from (ax, ay) to (bx, by), half a pen long. */
    private fun normal(ax: Double, ay: Double, bx: Double, by: Double): Pair<Double, Double> {
        val length = exactHypot(bx - ax, by - ay)
        return -(by - ay) / length * hw to (bx - ax) / length * hw
    }

    /** The cap at the end (x, y) of a line whose next point inward is (ix, iy). */
    private fun capAt(x: Double, y: Double, ix: Double, iy: Double) {
        when (cap) {
            Cap.Butt -> Unit
            Cap.Round -> disc(x, y)
            Cap.Square -> {
                val length = exactHypot(x - ix, y - iy)
                val dx = (x - ix) / length * hw
                val dy = (y - iy) / length * hw
                polygon(x - dy, y + dx, x - dy + dx, y + dx + dy, x + dy + dx, y - dx + dy, x + dy, y - dx)
            }
        }
    }

    /** The join at (x, y) between the line from (px, py) and the line on to (qx, qy). [inside] a curve, it is round. */
    private fun joint(px: Double, py: Double, x: Double, y: Double, qx: Double, qy: Double, inside: Boolean) {
        val l0 = exactHypot(x - px, y - py)
        val l1 = exactHypot(qx - x, qy - y)
        val d0x = (x - px) / l0
        val d0y = (y - py) / l0
        val d1x = (qx - x) / l1
        val d1y = (qy - y) / l1
        val cross = d0x * d1y - d0y * d1x
        val dot = d0x * d1x + d0y * d1y
        if (join == Join.Round && dot < 0.995) return disc(x, y)
        // The outer side is the one the line turns away from.
        val side = if (cross > 0) -1.0 else 1.0
        val ax = x - d0y * hw * side
        val ay = y + d0x * hw * side
        val bx = x - d1y * hw * side
        val by = y + d1x * hw * side
        val cosHalf = sqrt(max(0.0, (1 + dot) / 2))
        // On a small turn the tip of a miter and a round join look the same, and the tip needs no arcs.
        val smooth = inside && join != Join.Round
        if (smooth && cosHalf < SMALL_TURN) return disc(x, y)
        if (smooth || join == Join.Miter && cosHalf > 0.0 && 1 / cosHalf <= miterLimit) {
            // The tip lies on the bisector of the two outer normals.
            val mx = (ax - x) + (bx - x)
            val my = (ay - y) + (by - y)
            val m = exactHypot(mx, my)
            if (m > 0.0) {
                val reach = hw / cosHalf
                return polygon(x, y, ax, ay, x + mx / m * reach, y + my / m * reach, bx, by)
            }
        }
        polygon(x, y, ax, ay, bx, by)
    }

    /** A circle of the pen's radius, as four cubic arcs. */
    fun disc(cx: Double, cy: Double) {
        val r = hw
        val k = 0.5522847498307936 * r
        segments.add(KitePath.Segment.MoveTo(cx + r, cy))
        segments.add(KitePath.Segment.CurveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r))
        segments.add(KitePath.Segment.CurveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy))
        segments.add(KitePath.Segment.CurveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r))
        segments.add(KitePath.Segment.CurveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy))
        segments.add(KitePath.Segment.Close)
    }

    /** A polygon from x, y pairs, turned counter-clockwise. One with no area adds nothing. */
    private fun polygon(vararg c: Double) {
        val n = c.size / 2
        var twice = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            twice += c[2 * i] * c[2 * j + 1] - c[2 * j] * c[2 * i + 1]
        }
        if (twice == 0.0 || !twice.isFinite()) return
        for (k in 0 until n) {
            val i = if (twice > 0) k else n - 1 - k
            val x = c[2 * i]
            val y = c[2 * i + 1]
            segments.add(if (k == 0) KitePath.Segment.MoveTo(x, y) else KitePath.Segment.LineTo(x, y))
        }
        segments.add(KitePath.Segment.Close)
    }
}
