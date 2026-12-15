/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * How to stroke a path under a transform. A stroke width is in path units, so the pen is a
 * circle there. A transform that scales x and y differently, or skews, turns the circle into an
 * ellipse on the device, and one device width cannot draw it. [strokePen] picks the space to
 * stroke in.
 */
public class KiteStrokePen internal constructor(
    /** The matrix to map the points of the path with before the stroke. */
    public val pathMatrix: KiteMatrix,
    /**
     * The matrix to add to the device transform during the stroke, or null to stroke in device
     * space. Only an elliptical pen has one, and its path stays in path units.
     */
    public val strokeMatrix: KiteMatrix?,
    /** The line width in the space of the stroke. */
    public val width: Double,
    /** The factor from path units to the space of the stroke, for the dash lengths and the dash phase. */
    public val dashScale: Double,
)

/**
 * The pen for a stroke [lineWidth] path units wide under [transform].
 *
 * - A transform that keeps circles round strokes in device space, with the width and the
 *   dashes scaled by the transform.
 * - Any other invertible transform strokes the path in path units under the transform, so the
 *   stroker draws the elliptical pen.
 * - A singular transform strokes in device space, scaled by the mean length of its columns.
 *
 * Two floors, both in device pixels and both 0 by default:
 *
 * - A [lineWidth] of 0 or less is [zeroWidthPx] wide. With the default, it draws nothing.
 * - Any other pen thinner than [minWidthPx] widens to it.
 *
 * An elliptical pen is measured by the square root of the determinant of [transform].
 */
public fun strokePen(transform: KiteMatrix, lineWidth: Double, zeroWidthPx: Double = 0.0, minWidthPx: Double = 0.0): KiteStrokePen {
    val floorPx = if (lineWidth <= 0.0) zeroWidthPx else minWidthPx
    val width = max(lineWidth, 0.0)
    val expansion = sqrt(abs(transform.a * transform.d - transform.b * transform.c))
    if (!transform.keepsCircles() && expansion >= MIN_EXPANSION && expansion.isFinite()) {
        return KiteStrokePen(KiteMatrix.IDENTITY, transform, max(width, floorPx / expansion), 1.0)
    }
    val scale = (transform.scaleX() + transform.scaleY()) * 0.5
    return KiteStrokePen(transform, null, max(width * scale, floorPx), scale)
}

/** Below this, a matrix is singular, as [KiteMatrix.invert] decides. */
private const val MIN_EXPANSION = 1e-6
