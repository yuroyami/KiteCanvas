/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.round
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** [RasterScan] gives each pixel the part of it that a path covers. */
class RasterScanTest {

    private fun coverage(width: Int, height: Int, path: KitePath, evenOdd: Boolean = false): Array<DoubleArray> {
        val out = Array(height) { DoubleArray(width) }
        val scan = RasterScan(width)
        scan.start(PixelRect(0, 0, width, height), KiteMatrix.IDENTITY)
        scan.add(path)
        scan.fill(if (evenOdd) FillRule.EvenOdd else FillRule.NonZero, object : CoverageSink {
            override fun run(y: Int, from: Int, to: Int, coverage: Double) = out[y].fill(coverage, from, to)
        })
        return out
    }

    private fun path(block: KitePath.Builder.() -> Unit) = KitePath.Builder().apply(block).build()

    @Test
    fun aRectangleOnWholePixelsFillsThemAndNothingElse() {
        val c = coverage(6, 6, path { rectangle(1.0, 2.0, 3.0, 2.0) })
        for (y in 0 until 6) for (x in 0 until 6) {
            val inside = x in 1..3 && y in 2..3
            assertEquals(if (inside) 1.0 else 0.0, c[y][x], "pixel ($x, $y)")
        }
    }

    @Test
    fun anEdgeThroughTheMiddleOfAPixelCoversHalfOfIt() {
        val c = coverage(4, 4, path { rectangle(0.5, 0.0, 2.0, 4.0) })
        assertEquals(0.5, c[1][0], 1e-6)
        assertEquals(1.0, c[1][1])
        assertEquals(0.5, c[1][2], 1e-6)
    }

    @Test
    fun theEvenOddRuleLeavesAHoleWhereTheNonzeroRuleDoesNot() {
        val nested = path { rectangle(0.0, 0.0, 6.0, 6.0); rectangle(2.0, 2.0, 2.0, 2.0) }
        assertEquals(1.0, coverage(6, 6, nested)[3][3])
        assertEquals(0.0, coverage(6, 6, nested, evenOdd = true)[3][3])
    }

    @Test
    fun aContourWithAPointThatIsNotFinitePaintsNothing() {
        // Dropping only the edges at the NaN corner would leave the left edge of that square, and
        // the nonzero rule would fill from it to the other square.
        val p = path {
            moveTo(2.0, 2.0); lineTo(10.0, 2.0); lineTo(Double.NaN, 6.0); lineTo(10.0, 10.0); lineTo(2.0, 10.0); close()
            moveTo(20.0, 2.0); lineTo(28.0, 2.0); lineTo(28.0, 10.0); lineTo(20.0, 10.0); close()
        }
        val c = coverage(32, 12, p)
        assertEquals(0.0, c[6][5], "the square with the NaN corner paints nothing")
        assertEquals(0.0, c[6][15], "the gap between the squares stays empty")
        assertEquals(1.0, c[6][24], "the other square still paints")
    }

    /** The coverage of [path] on every line of its own, from the crossings of all its edges: slow, but with no shortcut. */
    private fun plainCoverage(width: Int, height: Int, path: KitePath, evenOdd: Boolean): Array<DoubleArray> {
        val out = Array(height) { DoubleArray(width) }
        val points = path.segments.mapNotNull { (it as? KitePath.Segment.LineTo)?.let { p -> p.x to p.y } ?: (it as? KitePath.Segment.MoveTo)?.let { p -> p.x to p.y } }
        for (y in 0 until height) for (s in 0 until RasterScan.SUBROWS) {
            val sy = y + (s + 0.5) / RasterScan.SUBROWS
            val crossings = points.indices.mapNotNull { i ->
                val (ax, ay) = points[i]
                val (bx, by) = points[(i + 1) % points.size]
                if ((ay <= sy) == (by <= sy)) null else (ax + (sy - ay) * (bx - ax) / (by - ay)) to (if (ay < by) 1 else -1)
            }.sortedBy { it.first }
            var winding = 0
            for (i in 0 until crossings.size - 1) {
                winding += crossings[i].second
                if (if (evenOdd) winding and 1 == 0 else winding == 0) continue
                for (x in 0 until width) {
                    val inside = minOf(crossings[i + 1].first, x + 1.0) - maxOf(crossings[i].first, x.toDouble())
                    if (inside > 0) out[y][x] += inside / RasterScan.SUBROWS
                }
            }
        }
        return out
    }

    @Test
    fun aPathThatLeavesTheBoxOnAnySideCoversThePixelsInsideAsItShould() {
        val random = Random(7)
        repeat(200) { round ->
            val p = path {
                var x = random.nextDouble(-20.0, 40.0)
                var y = random.nextDouble(-20.0, 40.0)
                moveTo(x, y)
                repeat(random.nextInt(2, 40)) {
                    // Some edges are upright, and some corners sit on whole pixels, where the shortcuts are.
                    if (random.nextInt(3) != 0) x = random.nextDouble(-20.0, 40.0)
                    y = random.nextDouble(-20.0, 40.0)
                    if (random.nextInt(3) == 0) { x = round(x); y = round(y) }
                    lineTo(x, y)
                }
            }
            for (evenOdd in listOf(false, true)) {
                val expected = plainCoverage(20, 20, p, evenOdd)
                val actual = coverage(20, 20, p, evenOdd)
                for (y in 0 until 20) for (x in 0 until 20) assertEquals(expected[y][x], actual[y][x], 1e-9, "round $round, pixel ($x, $y), even-odd $evenOdd")
            }
        }
    }

    @Test
    fun manyBarsInAnyOrderCoverTheSamePixels() {
        val bars = (0 until 300).map { it * 0.7 }
        fun drawing(order: List<Double>) = path { for (x in order) rectangle(x, 0.3 + x % 3, 0.35, 5.0 + x % 5) }
        val inOrder = coverage(220, 12, drawing(bars))
        for (order in listOf(bars.reversed(), bars.shuffled(Random(3)))) {
            val c = coverage(220, 12, drawing(order))
            for (y in 0 until 12) for (x in 0 until 220) assertEquals(inOrder[y][x], c[y][x], 1e-12, "pixel ($x, $y)")
        }
    }

    @Test
    fun aRowThatThrowsLeavesTheNextDrawingClean() {
        val scan = RasterScan(8)
        scan.start(PixelRect(0, 0, 8, 8), KiteMatrix.IDENTITY)
        scan.add(path { rectangle(1.5, 1.0, 5.0, 5.0) })
        assertFailsWith<IllegalStateException> {
            scan.fill(FillRule.NonZero, object : CoverageSink {
                override fun run(y: Int, from: Int, to: Int, coverage: Double) = error("stop")
            })
        }
        var runs = 0
        scan.start(PixelRect(0, 0, 8, 8), KiteMatrix.IDENTITY)
        scan.add(path { rectangle(2.0, 2.0, 2.0, 1.0) })
        scan.fill(FillRule.NonZero, object : CoverageSink {
            override fun run(y: Int, from: Int, to: Int, coverage: Double) {
                runs++
                assertEquals(listOf(2, 2, 4), listOf(y, from, to))
                assertEquals(1.0, coverage)
            }
        })
        assertEquals(1, runs)
    }
}
