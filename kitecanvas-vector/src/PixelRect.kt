/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/**
 * A box of whole pixels: the columns from [left] until [right] and the rows from [top] until [bottom]. The right column and
 * the bottom row are not in it. Throws [IllegalArgumentException] when a side ends before it starts.
 */
public class PixelRect(
    /** The first column. */
    public val left: Int,
    /** The first row. */
    public val top: Int,
    /** The column after the last one. */
    public val right: Int,
    /** The row after the last one. */
    public val bottom: Int,
) {
    init {
        require(left <= right && top <= bottom && right.toLong() - left <= Int.MAX_VALUE && bottom.toLong() - top <= Int.MAX_VALUE) {
            "a pixel box from ($left, $top) to ($right, $bottom) has no size"
        }
    }

    /** The number of columns. */
    public val width: Int get() = right - left

    /** The number of rows. */
    public val height: Int get() = bottom - top

    /** Whether the box holds no pixel. */
    public fun isEmpty(): Boolean = left == right || top == bottom

    /** The pixels that are in both boxes. [EMPTY] when there are none. */
    public fun intersect(other: PixelRect): PixelRect {
        val l = maxOf(left, other.left); val t = maxOf(top, other.top); val r = minOf(right, other.right); val b = minOf(bottom, other.bottom)
        return if (l >= r || t >= b) EMPTY else PixelRect(l, t, r, b)
    }

    /** The same box as [Bounds], for example for [RasterSurface.pushLayer]. */
    public fun toBounds(): Bounds = Bounds(left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble())

    override fun equals(other: Any?): Boolean =
        this === other || other is PixelRect && left == other.left && top == other.top && right == other.right && bottom == other.bottom

    override fun hashCode(): Int = ((left * 31 + top) * 31 + right) * 31 + bottom

    override fun toString(): String = "PixelRect($left, $top, $right, $bottom)"

    /** Boxes that need no four sides. */
    public companion object {
        /** A box with no pixel, at (0, 0). */
        public val EMPTY: PixelRect = PixelRect(0, 0, 0, 0)

        /** The box of [width] by [height] pixels whose top left pixel is at ([left], [top]). */
        public fun ofSize(left: Int, top: Int, width: Int, height: Int): PixelRect = PixelRect(left, top, left + width, top + height)
    }
}
