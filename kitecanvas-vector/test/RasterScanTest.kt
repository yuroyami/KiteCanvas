/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.test.Test
import kotlin.test.assertEquals

/** [RasterScan] gives each pixel the part of it that a path covers. */
class RasterScanTest {

    private fun coverage(width: Int, height: Int, path: KitePath, evenOdd: Boolean = false): Array<DoubleArray> {
        val out = Array(height) { DoubleArray(width) }
        val scan = RasterScan(width, height)
        scan.add(path, KiteMatrix.IDENTITY)
        scan.fill(evenOdd, 0, 0, width, height) { y, from, to, cover -> for (x in from..to) out[y][x] = cover[x] }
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
}
