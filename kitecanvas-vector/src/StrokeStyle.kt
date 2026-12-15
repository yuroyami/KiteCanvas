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

/**
 * How to stroke a path.
 *
 * [width], [dashes] and [dashPhase] are in path units. [zeroWidthPx] and [minWidthPx] are device
 * widths, so only code that knows the transform applies them: [strokePen] does, [strokeOutline]
 * does not.
 */
public class StrokeStyle(
    /** The width of the pen. */
    public val width: Double,
    /** The shape of the open ends. */
    public val cap: Cap = Cap.Butt,
    /** The shape of the corners. */
    public val join: Join = Join.Miter,
    /** The longest miter, as a multiple of [width]. A longer one becomes a bevel. */
    public val miterLimit: Double = 10.0,
    /**
     * The lengths of the dashes and gaps, starting with a dash, or null for a solid line. An odd
     * count repeats once. A negative length, an empty array, or a total that is 0 or not finite,
     * draws a solid line.
     */
    public val dashes: DoubleArray? = null,
    /** How far into the dash pattern each subpath starts. */
    public val dashPhase: Double = 0.0,
    /** The device width of a stroke of width 0. 0 draws nothing. */
    public val zeroWidthPx: Double = 0.0,
    /** The thinnest device width of any other stroke. 0 sets no floor. */
    public val minWidthPx: Double = 0.0,
)
