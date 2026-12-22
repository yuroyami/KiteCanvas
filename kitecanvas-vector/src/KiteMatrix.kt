/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A 2D affine transform. It maps a point (x, y) to (a·x + c·y + e, b·x + d·y + f).
 *
 * The matrix is immutable: every operation returns a new one.
 */
public data class KiteMatrix(
    public val a: Double,
    public val b: Double,
    public val c: Double,
    public val d: Double,
    public val e: Double,
    public val f: Double,
) {

    /**
     * The transform that applies [other] first and this matrix after it. For example,
     * `transform.concat(KiteMatrix.scaling(2.0, 2.0))` doubles a point, then applies `transform`.
     */
    public fun concat(other: KiteMatrix): KiteMatrix = KiteMatrix(
        a = other.a * a + other.b * c,
        b = other.a * b + other.b * d,
        c = other.c * a + other.d * c,
        d = other.c * b + other.d * d,
        e = other.e * a + other.f * c + e,
        f = other.e * b + other.f * d + f,
    )

    /** The x coordinate of the point (x, y) after this transform. Use it with [transformY] in loops, as it allocates nothing. */
    public fun transformX(x: Double, y: Double): Double = a * x + c * y + e

    /** The y coordinate of the point (x, y) after this transform. */
    public fun transformY(x: Double, y: Double): Double = b * x + d * y + f

    /** Both coordinates of the point (x, y) after this transform. */
    public fun transformPoint(x: Double, y: Double): Pair<Double, Double> =
        transformX(x, y) to transformY(x, y)

    /** The length of the x unit vector after this transform. */
    public fun scaleX(): Double = sqrt(a * a + b * b)

    /** The length of the y unit vector after this transform. */
    public fun scaleY(): Double = sqrt(c * c + d * d)

    /**
     * Whether this matrix maps every circle onto a circle: it only moves, turns, mirrors and
     * scales both axes by one factor. A round pen stays round under such a matrix. See [strokePen].
     */
    public fun keepsCircles(): Boolean {
        val xx = a * a + b * b
        val yy = c * c + d * d
        val tolerance = maxOf(xx, yy) * 1e-6
        return abs(xx - yy) <= tolerance && abs(a * c + b * d) <= tolerance
    }

    /** This transform, then a move by ([tx], [ty]). */
    public fun translate(tx: Double, ty: Double): KiteMatrix = translation(tx, ty).concat(this)

    /** This transform, then a scale by ([sx], [sy]). */
    public fun scale(sx: Double, sy: Double): KiteMatrix = scaling(sx, sy).concat(this)

    /**
     * The inverse transform, or null when the matrix has none: its determinant is 0, or no larger
     * than the rounding of its own terms, or the inverse is not finite. A small scale has an inverse.
     */
    public fun invert(): KiteMatrix? {
        val det = a * d - b * c
        if (!(abs(det) > (abs(a * d) + abs(b * c)) * SINGULAR)) return null
        val ia = d / det
        val ib = -b / det
        val ic = -c / det
        val id = a / det
        val inverse = KiteMatrix(ia, ib, ic, id, -(e * ia + f * ic), -(e * ib + f * id))
        return inverse.takeIf { det.isFinite() && (ia + ib + ic + id + inverse.e + inverse.f).isFinite() }
    }

    public companion object {
        /** A determinant this small next to its terms is the rounding error of a singular matrix. */
        private const val SINGULAR = 1e-15

        /** The transform that changes nothing. */
        public val IDENTITY: KiteMatrix = KiteMatrix(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

        /** A move by ([tx], [ty]). */
        public fun translation(tx: Double, ty: Double): KiteMatrix = KiteMatrix(1.0, 0.0, 0.0, 1.0, tx, ty)

        /** A scale by [sx] on x and [sy] on y. */
        public fun scaling(sx: Double, sy: Double): KiteMatrix = KiteMatrix(sx, 0.0, 0.0, sy, 0.0, 0.0)

        /**
         * The transform for [RasterSurface.drawPixels] that draws a buffer of [width] by [height]
         * pixels upright at its own size, with its top left corner at (0, 0).
         */
        public fun forPixels(width: Int, height: Int): KiteMatrix =
            KiteMatrix(width.toDouble(), 0.0, 0.0, -height.toDouble(), 0.0, height.toDouble())
    }
}
