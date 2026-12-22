/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Checks two rules of the vector code against pages that MuPDF drew ([MupdfFixtures]). Each test
 * computes both candidate rules and looks only at the pixels where they differ by more than twice
 * [TOLERANCE], so a pass shows which rule MuPDF follows.
 */
class MupdfRulesTest {

    private fun path(block: KitePath.Builder.() -> Unit) = KitePath.Builder().apply(block).build()

    private fun coverage(page: MupdfPage, path: KitePath): Array<DoubleArray> {
        val out = Array(page.height) { DoubleArray(page.width) }
        val scan = RasterScan(page.width)
        scan.start(0, 0, page.width, page.height, KiteMatrix.IDENTITY)
        scan.add(path)
        scan.fill(evenOdd = false, object : CoverageSink {
            override fun run(y: Int, from: Int, to: Int, coverage: Double) = out[y].fill(coverage, from, to)
        })
        return out
    }

    /** The gray level of black painted with [cover] over white. */
    private fun gray(cover: Double): Int = (255 * (1 - cover)).roundToInt()

    /**
     * Asserts that [ours] is within [TOLERANCE] of MuPDF at every pixel where it differs from
     * [other] by more than twice the tolerance, and that there are at least [minimum] such pixels.
     */
    private fun assertFollowsMupdf(page: MupdfPage, ours: (Int, Int) -> Int, other: (Int, Int) -> Int, minimum: Int) {
        var checked = 0
        for (y in 0 until page.height) for (x in 0 until page.width) {
            val a = ours(x, y)
            val b = other(x, y)
            if (abs(a - b) <= 2 * TOLERANCE) continue
            checked++
            val mupdf = page.gray(x, y)
            assertTrue(
                abs(a - mupdf) <= TOLERANCE,
                "pixel ($x, $y): MuPDF ${MupdfFixtures.MUPDF_VERSION} drew $mupdf, this rule gives $a, the other rule $b",
            )
        }
        assertTrue(checked >= minimum, "only $checked pixels tell the rules apart")
    }

    @Test
    fun nestedClipsMultiplyTheirCoverage() {
        val page = MupdfFixtures.nestedClips
        val outer = coverage(page, path {
            moveTo(2.0, 2.0); lineTo(10.3, 2.0); lineTo(10.3, 10.4); lineTo(2.0, 10.4); lineTo(1.0, 6.0); close()
        })
        val inner = coverage(page, path {
            moveTo(3.0, 3.0); lineTo(10.6, 3.0); lineTo(10.6, 10.7); lineTo(3.0, 10.7); lineTo(2.5, 7.0); close()
        })
        // Inside one pixel the part of one clip lies within the part of the other on this page,
        // so the intersection of the two shapes covers the smaller of the two coverages.
        assertFollowsMupdf(
            page,
            ours = { x, y -> gray(outer[y][x] * inner[y][x]) },
            other = { x, y -> gray(min(outer[y][x], inner[y][x])) },
            minimum = 10,
        )
    }

    @Test
    fun aDashOnAcrossTheStartOfAClosedPathEndsInTwoCaps() {
        val page = MupdfFixtures.dashAcrossStart
        val style = StrokeStyle(6.0, Cap.Butt, Join.Miter, 10.0, doubleArrayOf(30.0, 10.0), dashPhase = 10.0)
        val split = coverage(page, path {
            moveTo(5.0, 5.0); lineTo(35.0, 5.0); lineTo(35.0, 35.0); lineTo(5.0, 35.0); close()
        }.strokeOutline(style))
        // The same dashes from a start inside the gap, so the dash across the corner is one piece.
        val joined = coverage(page, path {
            moveTo(30.0, 5.0); lineTo(35.0, 5.0); lineTo(35.0, 35.0); lineTo(5.0, 35.0); lineTo(5.0, 5.0); close()
        }.strokeOutline(StrokeStyle(6.0, Cap.Butt, Join.Miter, 10.0, doubleArrayOf(30.0, 10.0), dashPhase = 35.0)))
        assertFollowsMupdf(page, { x, y -> gray(split[y][x]) }, { x, y -> gray(joined[y][x]) }, minimum = 9)
        // MuPDF joins the corner when it is inside a dash, so the test can tell the two drawings apart.
        assertFollowsMupdf(MupdfFixtures.dashInsideCorner, { x, y -> gray(joined[y][x]) }, { x, y -> gray(split[y][x]) }, minimum = 9)
    }

    @Test
    fun theDashedSquaresMatchMupdfAtEveryPixel() {
        val across = StrokeStyle(6.0, Cap.Butt, Join.Miter, 10.0, doubleArrayOf(30.0, 10.0), dashPhase = 10.0)
        val inside = StrokeStyle(6.0, Cap.Butt, Join.Miter, 10.0, doubleArrayOf(30.0, 10.0), dashPhase = 35.0)
        val cases = listOf(
            MupdfFixtures.dashAcrossStart to path {
                moveTo(5.0, 5.0); lineTo(35.0, 5.0); lineTo(35.0, 35.0); lineTo(5.0, 35.0); close()
            }.strokeOutline(across),
            MupdfFixtures.dashInsideCorner to path {
                moveTo(30.0, 5.0); lineTo(35.0, 5.0); lineTo(35.0, 35.0); lineTo(5.0, 35.0); lineTo(5.0, 5.0); close()
            }.strokeOutline(inside),
        )
        for ((page, outline) in cases) {
            val c = coverage(page, outline)
            val off = ArrayList<String>()
            for (y in 0 until page.height) for (x in 0 until page.width) {
                val ours = gray(c[y][x])
                if (abs(ours - page.gray(x, y)) > PAGE_TOLERANCE) off += "($x, $y) ${page.gray(x, y)}/$ours"
            }
            assertTrue(off.isEmpty(), "MuPDF/ours: $off")
        }
    }

    private companion object {
        /** MuPDF samples a pixel on a 17 by 15 grid and this module on 16 lines, so edges differ by a few levels. */
        const val TOLERANCE = 8

        /**
         * One of MuPDF's 15 sample lines in a pixel row. MuPDF leaves one line out of the row where
         * the left dash of both squares starts, at y = 15, and draws gray 16 there instead of 0.
         */
        const val PAGE_TOLERANCE = 17
    }
}
