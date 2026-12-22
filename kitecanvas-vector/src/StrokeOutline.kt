/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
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
public fun KitePath.strokeOutline(style: StrokeStyle, tolerance: Double = 0.1): KitePath {
    val segments = ArrayList<KitePath.Segment>()
    val sink = object : PathSink {
        override fun moveTo(x: Double, y: Double) { segments.add(KitePath.Segment.MoveTo(x, y)) }
        override fun lineTo(x: Double, y: Double) { segments.add(KitePath.Segment.LineTo(x, y)) }
        override fun curveTo(x1: Double, y1: Double, x2: Double, y2: Double, x3: Double, y3: Double) {
            segments.add(KitePath.Segment.CurveTo(x1, y1, x2, y2, x3, y3))
        }
        override fun close() { segments.add(KitePath.Segment.Close) }
    }
    val tol = if (tolerance > 0.0 && tolerance.isFinite()) tolerance else 0.1
    Stroker().stroke(this, KiteMatrix.IDENTITY, style, tol, null, sink)
    return KitePath(segments)
}

/**
 * What a surface knows about its strokes: only what reaches [visible], in the units of the
 * stroke, can show, and one unit is at most [pxPerUnit] pixels long.
 */
internal class StrokeLimits(val visible: Bounds, val pxPerUnit: Double)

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

/**
 * One subpath as straight lines: its points without repeats, and which of them lie [inside] a
 * curve. Points within [near] of each other count as one: they differ by rounding, and a line
 * between them has a random direction. The arrays stay for the next subpath.
 */
private class PointList {
    var near = 0.0
    var xs = DoubleArray(16)
    var ys = DoubleArray(16)
    var inside = BooleanArray(16)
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

    /** Drops an end that lies on the start: a closed subpath needs no line between them. */
    fun dropClosingPoint() {
        if (size > 1 && abs(xs[size - 1] - xs[0]) <= near && abs(ys[size - 1] - ys[0]) <= near) size--
    }

    fun length(closed: Boolean): Double {
        var sum = 0.0
        for (i in 1 until size) sum += exactHypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        if (closed) sum += exactHypot(xs[0] - xs[size - 1], ys[0] - ys[size - 1])
        return sum
    }
}

/**
 * Turns strokes into closed pieces that wind the same way, so the nonzero rule fills their union:
 * one piece for each line, join and cap. It keeps its arrays, so a stroke allocates nothing for
 * each segment. Use one instance on one thread.
 */
internal class Stroker {
    private val points = PointList()
    private val piece = PointList()
    private val corners = DoubleArray(8)

    private lateinit var sink: PathSink
    private var hw = 0.0
    private var cap = Cap.Butt
    private var join = Join.Miter
    private var miterLimit = 0.0

    /** The dash pattern, an even number of entries, or null for a solid line. */
    private var pattern: DoubleArray? = null
    private var patternLength = 0.0
    private var phase = 0.0

    /** Where the lines of a stroke can show: the visible box, grown by the reach of the pen. */
    private var minX = 0.0
    private var minY = 0.0
    private var maxX = 0.0
    private var maxY = 0.0

    /** Whether [finish] only measures the subpaths, and what it found. */
    private var measuring = false
    private var totalLength = 0.0
    private var tooManyCycles = false

    /** Strokes [path], with its points mapped by [matrix], into [out]. Curves stray from their lines by at most [tolerance]. */
    fun stroke(path: KitePath, matrix: KiteMatrix, style: StrokeStyle, tolerance: Double, limits: StrokeLimits?, out: PathSink) {
        if (!(style.width > 0.0) || !style.width.isFinite()) return
        sink = out
        hw = style.width / 2
        cap = style.cap
        join = style.join
        miterLimit = style.miterLimit
        // A line reaches past its points by its joins and caps.
        val reach = hw * max(2.0, if (join == Join.Miter && miterLimit.isFinite()) miterLimit else 0.0)
        minX = (limits?.visible?.minX ?: Double.NEGATIVE_INFINITY) - reach
        minY = (limits?.visible?.minY ?: Double.NEGATIVE_INFINITY) - reach
        maxX = (limits?.visible?.maxX ?: Double.POSITIVE_INFINITY) + reach
        maxY = (limits?.visible?.maxY ?: Double.POSITIVE_INFINITY) + reach
        points.near = tolerance * NEAR
        phase = if (style.dashPhase.isFinite()) style.dashPhase else 0.0
        pattern = style.dashes?.let(::patternOf)
        patternLength = pattern?.sum() ?: 0.0
        if (pattern != null) {
            measuring = true
            totalLength = 0.0
            tooManyCycles = false
            flatten(path, matrix, tolerance)
            measuring = false
            val dashed = if (limits == null) totalLength / patternLength * pattern!!.size < MAX_DASHES
            // MuPDF also draws a pattern under half a pixel solid. On a longer line a dash has no exact place.
            else patternLength * limits.pxPerUnit >= MIN_PATTERN_PX && !tooManyCycles
            if (!dashed) pattern = null
        }
        flatten(path, matrix, tolerance)
    }

    /** The [dashes] with an even count, or null when they draw a solid line. Entries that are each finite can still add up to infinity. */
    private fun patternOf(dashes: DoubleArray): DoubleArray? {
        val total = dashes.sum()
        if (!(total > 0.0) || !total.isFinite() || dashes.any { it < 0.0 }) return null
        val even = if (dashes.size % 2 == 1) dashes + dashes else dashes
        return even.takeIf { it.sum().isFinite() }
    }

    /** Splits [path] into subpaths of straight lines, and gives each one to [finish]. A lone move is not a subpath. */
    private fun flatten(path: KitePath, m: KiteMatrix, tol: Double) {
        points.size = 0
        drawn = false
        // A path with no first move starts at its own origin.
        var x = m.e
        var y = m.f
        var startX = x
        var startY = y
        val segments = path.segments
        for (at in segments.indices) when (val s = segments[at]) {
            is KitePath.Segment.MoveTo -> {
                finish(closed = false)
                x = m.transformX(s.x, s.y); y = m.transformY(s.x, s.y)
                startX = x; startY = y
                points.add(x, y)
            }
            is KitePath.Segment.LineTo -> {
                begin(x, y)
                x = m.transformX(s.x, s.y); y = m.transformY(s.x, s.y)
                points.add(x, y)
            }
            is KitePath.Segment.CurveTo -> {
                begin(x, y)
                val x1 = m.transformX(s.x1, s.y1); val y1 = m.transformY(s.x1, s.y1)
                val x2 = m.transformX(s.x2, s.y2); val y2 = m.transformY(s.x2, s.y2)
                val x3 = m.transformX(s.x3, s.y3); val y3 = m.transformY(s.x3, s.y3)
                val dd = max(exactHypot(x - 2 * x1 + x2, y - 2 * y1 + y2), exactHypot(x1 - 2 * x2 + x3, y1 - 2 * y2 + y3))
                // A cubic strays from its chords by at most 3/4 of dd over the square of the step count.
                val n = curveSteps(sqrt(0.75 * dd / tol))
                for (i in 1..n) {
                    val t = i.toDouble() / n
                    val u = 1 - t
                    val a = u * u * u
                    val b = 3 * u * u * t
                    val c = 3 * u * t * t
                    val d = t * t * t
                    points.add(a * x + b * x1 + c * x2 + d * x3, a * y + b * y1 + c * y2 + d * y3, insideCurve = i < n)
                }
                x = x3; y = y3
            }
            is KitePath.Segment.QuadTo -> {
                begin(x, y)
                val x1 = m.transformX(s.x1, s.y1); val y1 = m.transformY(s.x1, s.y1)
                val x2 = m.transformX(s.x2, s.y2); val y2 = m.transformY(s.x2, s.y2)
                val dd = exactHypot(x - 2 * x1 + x2, y - 2 * y1 + y2)
                val n = curveSteps(sqrt(dd / (4 * tol)))
                for (i in 1..n) {
                    val t = i.toDouble() / n
                    val u = 1 - t
                    points.add(u * u * x + 2 * u * t * x1 + t * t * x2, u * u * y + 2 * u * t * y1 + t * t * y2, insideCurve = i < n)
                }
                x = x2; y = y2
            }
            KitePath.Segment.Close -> {
                if (points.size > 0) drawn = true
                finish(closed = true)
                x = startX; y = startY
            }
        }
        finish(closed = false)
    }

    /** Whether the subpath in [points] has a segment. */
    private var drawn = false

    private fun begin(x: Double, y: Double) {
        // A segment after a close starts a new subpath at the start of the closed one.
        if (points.size == 0) points.add(x, y)
        drawn = true
    }

    /** Ends the subpath in [points]: measures it or strokes it. */
    private fun finish(closed: Boolean) {
        if (drawn && points.size > 0) {
            if (closed) points.dropClosingPoint()
            val ring = closed && points.size > 1
            val dashes = pattern
            if (measuring) {
                val length = points.length(ring)
                totalLength += length
                if (!(length / patternLength < MAX_CYCLES)) tooManyCycles = true
            } else if (points.size == 1) {
                if (cap == Cap.Round) disc(points.xs[0], points.ys[0])
            } else if (dashes == null) {
                polyline(points, ring)
            } else {
                dash(dashes, ring)
            }
        }
        points.size = 0
        drawn = false
    }

    /**
     * Walks the line in [points] through [pattern] and strokes each dash as an open line. Even
     * entries are dashes and odd ones gaps. Whole patterns that cannot show are skipped.
     */
    private fun dash(pattern: DoubleArray, closed: Boolean) {
        val line = points
        val total = patternLength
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
        piece.size = 0
        if (index % 2 == 0) piece.add(line.xs[0], line.ys[0])
        val count = if (closed) line.size else line.size - 1
        for (i in 0 until count) {
            val ax = line.xs[i]
            val ay = line.ys[i]
            val bx = line.xs[(i + 1) % line.size]
            val by = line.ys[(i + 1) % line.size]
            val length = exactHypot(bx - ax, by - ay)
            var along = 0.0
            // The part of the line that can show, and an empty part past the end when none of it can.
            val skips = length >= total * 2
            if (skips) findShown(ax, ay, bx, by, length)
            while (length - along >= left) {
                along += left
                val px = ax + (bx - ax) * along / length
                val py = ay + (by - ay) * along / length
                piece.add(px, py)
                if (index % 2 == 0) {
                    dashPiece((bx - ax) / length, (by - ay) / length)
                    piece.size = 0
                }
                index = (index + 1) % pattern.size
                left = pattern[index]
                if (!skips) continue
                val hiddenEnd = if (along < shownFrom) min(shownFrom, length) else if (along > shownTo) length else along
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
        if (index % 2 == 0 && piece.size > 1) dashPiece(1.0, 0.0)
        piece.size = 0
    }

    /** From where to where a line runs through the box where it can show. */
    private var shownFrom = 0.0
    private var shownTo = 0.0

    /** Sets [shownFrom] and [shownTo] for the line from (ax, ay) to (bx, by), [length] long. Both are past its end when it never shows. */
    private fun findShown(ax: Double, ay: Double, bx: Double, by: Double, length: Double) {
        shownFrom = 0.0
        shownTo = 1.0
        cutShown(ax, bx, minX, maxX)
        cutShown(ay, by, minY, maxY)
        if (shownFrom > shownTo) {
            shownFrom = length * 2
            shownTo = length * 2
        } else {
            shownFrom *= length
            shownTo *= length
        }
    }

    private fun cutShown(a: Double, b: Double, low: Double, high: Double) {
        if (a == b) {
            if (a < low || a > high) shownFrom = 2.0
            return
        }
        val t0 = (low - a) / (b - a)
        val t1 = (high - a) / (b - a)
        shownFrom = max(shownFrom, min(t0, t1))
        shownTo = min(shownTo, max(t0, t1))
    }

    /** Whether a line between two points, with its joins and caps, lies past one side of the box where it can show. */
    private fun hidden(ax: Double, ay: Double, bx: Double, by: Double): Boolean =
        (ax < minX && bx < minX) || (ax > maxX && bx > maxX) || (ay < minY && by < minY) || (ay > maxY && by > maxY)

    /** Strokes the dash in [piece], which runs in the direction (dirX, dirY) at its end. A lone point gets the caps that its direction allows. */
    private fun dashPiece(dirX: Double, dirY: Double) {
        if (piece.size > 1) return polyline(piece, closed = false)
        val x = piece.xs[0]
        val y = piece.ys[0]
        when (cap) {
            Cap.Butt -> Unit
            Cap.Round -> disc(x, y)
            Cap.Square -> {
                val dx = dirX * hw
                val dy = dirY * hw
                quad(x - dx - dy, y - dy + dx, x + dx - dy, y + dy + dx, x + dx + dy, y + dy - dx, x - dx + dy, y - dy - dx)
            }
        }
    }

    private fun polyline(line: PointList, closed: Boolean) {
        val n = line.size
        val xs = line.xs
        val ys = line.ys
        for (i in 0 until if (closed) n else n - 1) {
            val j = if (i + 1 == n) 0 else i + 1
            if (hidden(xs[i], ys[i], xs[j], ys[j])) continue
            val length = exactHypot(xs[j] - xs[i], ys[j] - ys[i])
            // The left normal of the line, half a pen long.
            val nx = -(ys[j] - ys[i]) / length * hw
            val ny = (xs[j] - xs[i]) / length * hw
            quad(xs[i] + nx, ys[i] + ny, xs[j] + nx, ys[j] + ny, xs[j] - nx, ys[j] - ny, xs[i] - nx, ys[i] - ny)
        }
        for (i in (if (closed) 0 else 1)..(if (closed) n - 1 else n - 2)) {
            if (hidden(xs[i], ys[i], xs[i], ys[i])) continue
            val p = if (i == 0) n - 1 else i - 1
            val q = if (i + 1 == n) 0 else i + 1
            joint(xs[p], ys[p], xs[i], ys[i], xs[q], ys[q], line.inside[i])
        }
        if (!closed) {
            capAt(xs[0], ys[0], xs[1], ys[1])
            capAt(xs[n - 1], ys[n - 1], xs[n - 2], ys[n - 2])
        }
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
                quad(x - dy, y + dx, x - dy + dx, y + dx + dy, x + dy + dx, y - dx + dy, x + dy, y - dx)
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
                return quad(x, y, ax, ay, x + mx / m * reach, y + my / m * reach, bx, by)
            }
        }
        val c = corners
        c[0] = x; c[1] = y; c[2] = ax; c[3] = ay; c[4] = bx; c[5] = by
        polygon(3)
    }

    /** A circle of the pen's radius, as four cubic arcs. */
    private fun disc(cx: Double, cy: Double) {
        if (hidden(cx, cy, cx, cy)) return
        val r = hw
        val k = 0.5522847498307936 * r
        sink.moveTo(cx + r, cy)
        sink.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        sink.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        sink.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        sink.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        sink.close()
    }

    private fun quad(x0: Double, y0: Double, x1: Double, y1: Double, x2: Double, y2: Double, x3: Double, y3: Double) {
        val c = corners
        c[0] = x0; c[1] = y0; c[2] = x1; c[3] = y1; c[4] = x2; c[5] = y2; c[6] = x3; c[7] = y3
        polygon(4)
    }

    /** The polygon of the first [n] pairs in [corners], turned counter-clockwise. One with no area adds nothing. */
    private fun polygon(n: Int) {
        val c = corners
        var twice = 0.0
        for (i in 0 until n) {
            val j = if (i + 1 == n) 0 else i + 1
            twice += c[2 * i] * c[2 * j + 1] - c[2 * j] * c[2 * i + 1]
        }
        if (twice == 0.0 || !twice.isFinite()) return
        for (k in 0 until n) {
            val i = if (twice > 0) k else n - 1 - k
            if (k == 0) sink.moveTo(c[2 * i], c[2 * i + 1]) else sink.lineTo(c[2 * i], c[2 * i + 1])
        }
        sink.close()
    }
}
