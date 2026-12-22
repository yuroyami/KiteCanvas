/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/** The shape at the open ends of a stroke, and at both ends of each dash. */
public enum class Cap {
    /** The stroke ends at the end point. */
    Butt,

    /** A half circle of the stroke width around the end point. */
    Round,

    /** A square half the stroke width past the end point. */
    Square,
}

/** The shape where two lines of a stroke meet. */
public enum class Join {
    /** The outer edges meet in a point, until the point is longer than [StrokeStyle.miterLimit]. */
    Miter,

    /** A circle of the stroke width around the corner. */
    Round,

    /** A straight line across the outer corner. */
    Bevel,
}

/** How to stroke a path. [width], [dashes] and [dashPhase] are in path units. A style never changes, and two styles with the same values are equal. */
public class StrokeStyle(
    /** The width of the pen. */
    public val width: Double,
    /** The shape of the open ends. */
    public val cap: Cap = Cap.Butt,
    /** The shape of the corners. */
    public val join: Join = Join.Miter,
    /** The longest miter, as a multiple of [width]. A longer one becomes a bevel. */
    public val miterLimit: Double = 10.0,
    dashes: DoubleArray? = null,
    /** How far into the dash pattern each subpath starts. */
    public val dashPhase: Double = 0.0,
) {
    internal val pattern: DoubleArray? = dashes?.copyOf()

    /**
     * The lengths of the dashes and gaps, starting with a dash, or null for a solid line. Each read gives a new array.
     *
     * An odd count repeats once. A negative length, an empty array, or a total that is 0 or not finite,
     * draws a solid line.
     */
    public val dashes: DoubleArray? get() = pattern?.copyOf()

    /** This style with some values changed. */
    public fun copy(
        width: Double = this.width, cap: Cap = this.cap, join: Join = this.join, miterLimit: Double = this.miterLimit,
        dashes: DoubleArray? = pattern, dashPhase: Double = this.dashPhase,
    ): StrokeStyle = StrokeStyle(width, cap, join, miterLimit, dashes, dashPhase)

    override fun equals(other: Any?): Boolean = this === other || other is StrokeStyle &&
        same(width, other.width) && cap == other.cap && join == other.join && same(miterLimit, other.miterLimit) &&
        pattern.contentEquals(other.pattern) && same(dashPhase, other.dashPhase)

    override fun hashCode(): Int = 31 * (31 * (31 * hashOf(width, miterLimit, dashPhase) + cap.hashCode()) + join.hashCode()) + pattern.contentHashCode()

    override fun toString(): String = "StrokeStyle($width, $cap, $join, $miterLimit, ${pattern?.contentToString()}, $dashPhase)"
}

/** The thinnest pen of a stroke on the device, in pixels. [RasterSurface.stroke] and [strokePen] take it. */
public class StrokeFloor(
    /** The width of a stroke of width 0. With 0, it draws nothing. */
    public val zeroWidthPx: Double = 0.0,
    /** The thinnest width of any other stroke. With 0, a stroke has no limit. */
    public val minWidthPx: Double = 0.0,
) {
    override fun equals(other: Any?): Boolean =
        this === other || other is StrokeFloor && same(zeroWidthPx, other.zeroWidthPx) && same(minWidthPx, other.minWidthPx)

    override fun hashCode(): Int = hashOf(zeroWidthPx, minWidthPx)

    override fun toString(): String = "StrokeFloor($zeroWidthPx, $minWidthPx)"

    /** The floor that changes nothing. */
    public companion object {
        /** No floor: a stroke of width 0 draws nothing, and any other is as thin as its width says. */
        public val NONE: StrokeFloor = StrokeFloor()
    }
}
