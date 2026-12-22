/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Triangles, lines and points that hide each other by their depth, for a 3D drawing without a GPU.
 * [RasterSurface.drawScene] draws them.
 *
 * Every point has an `x` and a `y` in pixels of the surface and a depth. **A smaller depth is nearer.** The projection from 3D to
 * these three numbers is the work of the caller. The nearest shape wins at each of 16 samples per pixel, so the edges and the lines
 * where two shapes cross are anti-aliased, and the triangles of a mesh show no seam. At the same depth, the shape added last wins.
 *
 * A colour is a straight `0xAARRGGBB` int. A triangle with an alpha under 255 draws after all the opaque ones. It hides nothing, so
 * add such triangles from back to front. A shape with a number that is not finite draws nothing.
 *
 * ```kotlin
 * val scene = DepthScene()
 * scene.addTriangles(points = doubleArrayOf(2.0, 2.0, 0.0, 30.0, 4.0, 1.0, 8.0, 28.0, 0.5), colors = intArrayOf(red, green, blue))
 * surface.drawScene(scene)
 * ```
 */
public class DepthScene {
    // Nine numbers for each triangle: x, y and depth of its corners. And three colours.
    internal var points = DoubleArray(9 * 16)
        private set
    internal var colors = IntArray(3 * 16)
        private set

    /** The number of triangles, with those that the lines and points are made of. */
    public var triangleCount: Int = 0
        private set

    /** Drops every shape. The scene keeps its arrays, so the next drawing of the same size allocates nothing. */
    public fun clear() {
        triangleCount = 0
    }

    /**
     * Adds a mesh. [points] holds `x, y, depth` for each vertex, and [colors] one colour for each vertex, which blends across the
     * triangle. [indices] names three vertices for each triangle. Without it, each three vertices in a row are one triangle.
     *
     * Two triangles that share an edge must share both of its vertices, so that the mesh has no gap.
     * Throws [IllegalArgumentException] when the sizes do not fit together or an index names no vertex.
     */
    public fun addTriangles(points: DoubleArray, colors: IntArray, indices: IntArray? = null) {
        val vertices = colors.size
        require(points.size.toLong() == 3L * vertices) { "$vertices colours need ${3L * vertices} numbers for the points, not ${points.size}" }
        val corners = indices?.size ?: vertices
        require(corners % 3 == 0) { "$corners corners do not make whole triangles" }
        indices?.forEach { require(it in 0 until vertices) { "the index $it names none of the $vertices vertices" } }
        reserve(corners / 3)
        for (i in 0 until corners) {
            val v = indices?.get(i) ?: i
            points.copyInto(this.points, 9 * triangleCount + 3 * i, 3 * v, 3 * v + 3)
            this.colors[3 * triangleCount + i] = colors[v]
        }
        triangleCount += corners / 3
    }

    /**
     * Adds a line of [width] pixels from ([x0], [y0]) at depth [z0] to ([x1], [y1]) at depth [z1], with the ends of [cap].
     *
     * [bias] moves the line nearer by this depth. A line on a surface needs a small one, because the surface goes up and down
     * across the width of the line.
     */
    public fun addLine(
        x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double, width: Double, color: Int, color1: Int = color,
        cap: Cap = Cap.Butt, bias: Double = 0.0,
    ) {
        val length = exactHypot(x1 - x0, y1 - y0)
        if (!(width > 0.0)) return
        val r = width / 2
        // A line of no length has no direction, so its caps lie along x, as those of a stroke do.
        val ux = if (length > 0.0) (x1 - x0) / length * r else r
        val uy = if (length > 0.0) (y1 - y0) / length * r else 0.0
        val a = z0 - bias
        val b = z1 - bias
        val out = if (cap == Cap.Square) 1.0 else 0.0
        val sx = x0 - ux * out; val sy = y0 - uy * out
        val ex = x1 + ux * out; val ey = y1 + uy * out
        triangle(sx - uy, sy + ux, a, color, sx + uy, sy - ux, a, color, ex + uy, ey - ux, b, color1)
        triangle(sx - uy, sy + ux, a, color, ex + uy, ey - ux, b, color1, ex - uy, ey + ux, b, color1)
        if (cap == Cap.Round) {
            // Both halves start and end on the corners of the line, so they share its short edges.
            fan(x0, y0, a, -uy, ux, r, PI, color)
            fan(x1, y1, b, uy, -ux, r, PI, color1)
        }
    }

    /** Adds a round point of [diameter] pixels at ([x], [y]). All of it has the depth [z], moved nearer by [bias]. */
    public fun addPoint(x: Double, y: Double, z: Double, diameter: Double, color: Int, bias: Double = 0.0) {
        if (diameter > 0.0) fan(x, y, z - bias, diameter / 2, 0.0, diameter / 2, 2 * PI, color)
    }

    /** A part of a disc of radius [r] around ([x], [y]), over [angle] from the arm ([dx], [dy]), as triangles from its first point. */
    private fun fan(x: Double, y: Double, z: Double, dx: Double, dy: Double, r: Double, angle: Double, color: Int) {
        if (!(x + y + z + r).isFinite()) return
        // Chords of a circle that stay within the tolerance of the fills.
        val n = max(3, curveSteps(angle * sqrt(r / (8 * RasterScan.TOLERANCE))))
        var px = dx
        var py = dy
        for (i in 1..n) {
            val t = angle * i / n
            // The last point of a half is the exact end of the arm, which the line has as a corner.
            val half = i == n && angle == PI
            val qx = if (half) -dx else dx * cos(t) - dy * sin(t)
            val qy = if (half) -dy else dx * sin(t) + dy * cos(t)
            if (i > 1) triangle(x + dx, y + dy, z, color, x + px, y + py, z, color, x + qx, y + qy, z, color)
            px = qx
            py = qy
        }
    }

    private fun triangle(
        x0: Double, y0: Double, z0: Double, c0: Int, x1: Double, y1: Double, z1: Double, c1: Int, x2: Double, y2: Double, z2: Double, c2: Int,
    ) {
        reserve(1)
        val p = points
        val i = 9 * triangleCount
        p[i] = x0; p[i + 1] = y0; p[i + 2] = z0
        p[i + 3] = x1; p[i + 4] = y1; p[i + 5] = z1
        p[i + 6] = x2; p[i + 7] = y2; p[i + 8] = z2
        colors[3 * triangleCount] = c0; colors[3 * triangleCount + 1] = c1; colors[3 * triangleCount + 2] = c2
        triangleCount++
    }

    private fun reserve(more: Int) {
        val need = triangleCount.toLong() + more
        require(need <= Int.MAX_VALUE / 9) { "a scene of $need triangles is too large" }
        val have = colors.size / 3
        if (need <= have) return
        val size = min(max(need, 2L * have), (Int.MAX_VALUE / 9).toLong()).toInt()
        points = points.copyOf(9 * size)
        colors = colors.copyOf(3 * size)
    }
}

/** Takes one row of a [DepthScene]. */
internal fun interface DepthRow {
    /**
     * The pixels from [from] until [to] of row [y]. [covered] counts the samples of a pixel that a shape covers, up to
     * [DepthScan.SAMPLES], and [sums] adds up their premultiplied red, green, blue and alpha. Both start at pixel [left].
     */
    fun row(y: Int, from: Int, to: Int, left: Int, covered: IntArray, sums: DoubleArray)
}

/**
 * Finds the nearest triangle of a [DepthScene] at each sample of [box]. Each pixel row has 16 lines, and each line has one sample in
 * a pixel, at another place across it. One line of depths is enough, because the lines do not depend on each other.
 */
internal class DepthScan(private val scene: DepthScene, private val box: PixelRect) {
    private val width = box.width
    private val depth = DoubleArray(width)
    private val line = DoubleArray(4 * width)
    private val hit = BooleanArray(width)
    private val covered = IntArray(width)
    private val sums = DoubleArray(4 * width)

    // The two places where a line crosses a triangle: x, depth and the four premultiplied channels.
    private val left = DoubleArray(6)
    private val right = DoubleArray(6)

    // The pixels that the current line and the current row changed.
    private var lineFrom = 0
    private var lineTo = 0

    fun draw(out: DepthRow) {
        if (box.isEmpty()) return
        val n = scene.triangleCount
        val first = IntArray(n)
        val end = IntArray(n)
        val order = IntArray(n)
        var count = 0
        for (t in 0 until n) if (place(t, first, end)) order[count++] = t
        val byLine = order.copyOf(count).sortedWith { a, b -> first[a].compareTo(first[b]) }
        val active = IntArray(count)
        var size = 0
        var next = 0
        var s = 0
        while (size > 0 || next < count) {
            // Go straight to the row of the next triangle when nothing is open.
            if (size == 0) s = first[byLine[next]]
            val y = s.floorDiv(SAMPLES)
            val rowEnd = (y + 1) * SAMPLES
            var from = width
            var to = 0
            while (s < rowEnd && (size > 0 || next < count && first[byLine[next]] < rowEnd)) {
                while (next < count && first[byLine[next]] <= s) {
                    // The open triangles stay in the order of the scene, so the last one wins at the same depth.
                    val t = byLine[next++]
                    var i = size++
                    while (i > 0 && active[i - 1] > t) { active[i] = active[i - 1]; i-- }
                    active[i] = t
                }
                drawLine(s, active, size)
                if (lineFrom < lineTo) {
                    from = min(from, lineFrom)
                    to = max(to, lineTo)
                    addLine()
                }
                s++
                var kept = 0
                for (i in 0 until size) if (end[active[i]] > s) active[kept++] = active[i]
                size = kept
            }
            if (from < to) {
                out.row(y, box.left + from, box.left + to, box.left, covered, sums)
                covered.fill(0, from, to)
                sums.fill(0.0, 4 * from, 4 * to)
            }
            s = max(s, rowEnd)
        }
    }

    /** Finds the lines that triangle [t] crosses inside the box. False when there are none. */
    private fun place(t: Int, first: IntArray, end: IntArray): Boolean {
        val p = scene.points
        val i = 9 * t
        var finite = 0.0
        for (at in i until i + 9) finite += p[at] * 0.0
        if (finite != 0.0) return false
        if (max(p[i], max(p[i + 3], p[i + 6])) <= box.left || min(p[i], min(p[i + 3], p[i + 6])) >= box.right) return false
        val top = min(p[i + 1], min(p[i + 4], p[i + 7]))
        val bottom = max(p[i + 1], max(p[i + 4], p[i + 7]))
        // The lines at (s + 0.5) / 16 that are at or under the top and over the bottom.
        first[t] = ceil(top * SAMPLES - 0.5).coerceIn(box.top.toDouble() * SAMPLES, box.bottom.toDouble() * SAMPLES).toInt()
        end[t] = ceil(bottom * SAMPLES - 0.5).coerceIn(box.top.toDouble() * SAMPLES, box.bottom.toDouble() * SAMPLES).toInt()
        return first[t] < end[t]
    }

    /** Draws line [s] of the open triangles: the opaque ones first, then the ones that the light passes through. */
    private fun drawLine(s: Int, active: IntArray, size: Int) {
        lineFrom = width
        lineTo = 0
        var clear = false
        for (i in 0 until size) if (isOpaque(active[i])) span(s, active[i], opaque = true) else clear = true
        if (clear) for (i in 0 until size) if (!isOpaque(active[i])) span(s, active[i], opaque = false)
    }

    private fun isOpaque(t: Int): Boolean {
        val c = scene.colors
        return (c[3 * t] and c[3 * t + 1] and c[3 * t + 2]) ushr 24 == 255
    }

    private fun span(s: Int, t: Int, opaque: Boolean) {
        val y = (s + 0.5) / SAMPLES
        var found = 0
        for (e in 0..2) if (cross(t, e, (e + 1) % 3, y, if (found == 0) left else right)) found++
        if (found < 2) return
        val a = if (left[0] <= right[0]) left else right
        val b = if (a === left) right else left
        // The sample of this line in each pixel. A line further down has it at another place, so upright edges get 16 levels too.
        val at = box.left + (ACROSS[s.mod(SAMPLES)] + 0.5) / SAMPLES
        val from = ceil(a[0] - at).coerceIn(0.0, width.toDouble()).toInt()
        val to = ceil(b[0] - at).coerceIn(0.0, width.toDouble()).toInt()
        if (from >= to) return
        for (x in from until to) if (!hit[x]) {
            hit[x] = true
            depth[x] = Double.POSITIVE_INFINITY
            line.fill(0.0, 4 * x, 4 * x + 4)
        }
        val x0 = a[0]
        val scale = 1 / (b[0] - x0)
        val z0 = a[1]; val r0 = a[2]; val g0 = a[3]; val b0 = a[4]; val a0 = a[5]
        val dz = b[1] - z0; val dr = b[2] - r0; val dg = b[3] - g0; val db = b[4] - b0; val da = b[5] - a0
        for (x in from until to) {
            val u = ((x + at - x0) * scale).coerceIn(0.0, 1.0)
            val z = z0 + dz * u
            if (z > depth[x]) continue
            val i = 4 * x
            if (opaque) {
                depth[x] = z
                line[i] = r0 + dr * u
                line[i + 1] = g0 + dg * u
                line[i + 2] = b0 + db * u
                line[i + 3] = 1.0
            } else {
                val rest = 1 - (a0 + da * u)
                line[i] = r0 + dr * u + line[i] * rest
                line[i + 1] = g0 + dg * u + line[i + 1] * rest
                line[i + 2] = b0 + db * u + line[i + 2] * rest
                line[i + 3] = 1 - rest + line[i + 3] * rest
            }
        }
        lineFrom = min(lineFrom, from)
        lineTo = max(lineTo, to)
    }

    /**
     * Where the edge between corners [c0] and [c1] of triangle [t] crosses the line at [y], into [out]. The upper corner comes first
     * in the arithmetic, so two triangles that share the edge get the same numbers.
     */
    private fun cross(t: Int, c0: Int, c1: Int, y: Double, out: DoubleArray): Boolean {
        val p = scene.points
        var a = 9 * t + 3 * c0
        var b = 9 * t + 3 * c1
        if ((p[a + 1] <= y) == (p[b + 1] <= y)) return false
        var ca = scene.colors[3 * t + c0]
        var cb = scene.colors[3 * t + c1]
        if (p[a + 1] > p[b + 1]) {
            val swap = a; a = b; b = swap
            val color = ca; ca = cb; cb = color
        }
        val u = (y - p[a + 1]) / (p[b + 1] - p[a + 1])
        out[0] = p[a] + (p[b] - p[a]) * u
        out[1] = p[a + 2] + (p[b + 2] - p[a + 2]) * u
        for (ch in 0..3) {
            val from = channel(ca, ch)
            out[2 + ch] = if (ca == cb) from else from + (channel(cb, ch) - from) * u
        }
        return true
    }

    /** Red, green, blue or alpha of the straight colour [c], premultiplied. */
    private fun channel(c: Int, ch: Int): Double {
        val a = RasterBlend.UNIT[c ushr 24]
        return if (ch == 3) a else a * RasterBlend.UNIT[c ushr (16 - 8 * ch) and 255]
    }

    /** Adds the samples of the line to the pixels of the row. */
    private fun addLine() {
        for (x in lineFrom until lineTo) {
            if (!hit[x]) continue
            hit[x] = false
            covered[x]++
            val i = 4 * x
            sums[i] += line[i]; sums[i + 1] += line[i + 1]; sums[i + 2] += line[i + 2]; sums[i + 3] += line[i + 3]
        }
    }

    companion object {
        /** The lines of a pixel row, and so the samples of a pixel. */
        const val SAMPLES = 16

        /** The place of the sample of each line across its pixel, in sixteenths. Each place comes once, far from the ones next to it. */
        private val ACROSS = intArrayOf(5, 13, 1, 9, 6, 14, 2, 10, 4, 12, 0, 8, 7, 15, 3, 11)
    }
}
