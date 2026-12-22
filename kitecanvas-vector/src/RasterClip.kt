/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.max
import kotlin.math.min

/**
 * One clip of a [RasterSurface]: how much of each pixel it lets through, combined with the clips
 * under it in the same layer. Outside the box from ([left], [top]) to ([right], [bottom]) it lets
 * nothing through. Rows that are the same share their values, so a rectangle keeps few rows.
 */
internal class RasterClip(
    val left: Int, val top: Int, val right: Int, val bottom: Int,
    /** The coverage of the pixels, or null when the whole box is covered. */
    val values: FloatArray?,
    private val rows: IntArray, private val rowsLeft: Int, private val rowsTop: Int,
) {
    /**
     * The index in [values] of the pixel ([x], [y]) inside the box, or a negative number when nothing of that row
     * is covered. The next pixels of the row follow it.
     */
    fun index(x: Int, y: Int): Int {
        val row = rows[y - rowsTop]
        return if (row < 0) -1 else row + x - rowsLeft
    }

    /** Whether row [y] and row [other] inside the box have the same values. */
    fun sameRow(y: Int, other: Int): Boolean = values == null || rows[y - rowsTop] == rows[other - rowsTop]

    companion object {
        /** A clip that lets nothing through. */
        val EMPTY = RasterClip(0, 0, 0, 0, null, IntArray(0), 0, 0)
    }
}

/** Makes a [RasterClip] over a box of pixels from the coverage of its path, multiplied by the clip [under] it. The box lies inside the box of [under]. */
internal class RasterClipBuilder(
    private val under: RasterClip?, private val boxLeft: Int, private val boxTop: Int, boxRight: Int, private val boxBottom: Int,
) : CoverageSink {
    private val stride = boxRight - boxLeft
    private val rows = IntArray(boxBottom - boxTop) { -1 }
    private var values = FloatArray(0)
    private var used = 0

    /** The box of the pixels that are covered. */
    private var left = Int.MAX_VALUE
    private var top = Int.MAX_VALUE
    private var right = Int.MIN_VALUE
    private var bottom = Int.MIN_VALUE

    override fun run(y: Int, from: Int, to: Int, coverage: Double) {
        val underValues = under?.values
        var j = 0
        if (underValues != null) {
            j = under.index(from, y)
            if (j < 0) return
        }
        if (rows[y - boxTop] < 0) rows[y - boxTop] = newRow()
        val i = rows[y - boxTop] + from - boxLeft
        val n = to - from
        // The float rounds once, at the store, on every target.
        if (underValues == null) {
            val c = coverage.toFloat()
            if (c <= 0f) return
            values.fill(c, i, i + n)
            cover(y, from, to)
            return
        }
        for (x in 0 until n) {
            val c = (coverage * underValues[j + x].toDouble()).toFloat()
            if (c <= 0f) continue
            values[i + x] = c
            cover(y, from + x, from + x + 1)
        }
    }

    override fun repeatRow(y: Int): Boolean {
        if (under != null && !under.sameRow(y, y - 1)) return false
        rows[y - boxTop] = rows[y - 1 - boxTop]
        if (bottom == y) bottom = y + 1
        return true
    }

    private fun cover(y: Int, from: Int, to: Int) {
        left = min(left, from); right = max(right, to); top = min(top, y); bottom = max(bottom, y + 1)
    }

    private fun newRow(): Int {
        // A rectangle has at most three different rows. Any other shape gets the whole box at once.
        if (used == values.size) values = values.copyOf(stride * if (used == 0) min(FEW_ROWS, boxBottom - boxTop) else boxBottom - boxTop)
        used += stride
        return used - stride
    }

    fun build(): RasterClip = when {
        left >= right -> RasterClip.EMPTY
        coversItsBox() -> RasterClip(left, top, right, bottom, null, rows, boxLeft, boxTop)
        else -> RasterClip(left, top, right, bottom, values, rows, boxLeft, boxTop)
    }

    private fun coversItsBox(): Boolean {
        // One row for all: a box that is not covered in full has at least one row or value that differs.
        if (used != stride) return false
        for (y in top until bottom) if (rows[y - boxTop] < 0) return false
        for (x in left until right) if (values[x - boxLeft] != 1f) return false
        return true
    }

    private companion object {
        const val FEW_ROWS = 4
    }
}
