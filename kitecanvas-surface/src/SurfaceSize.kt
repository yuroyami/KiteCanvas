/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * The size of a surface.
 *
 * @throws IllegalArgumentException when a side is below 1 or [scale] is not above 0.
 */
public class SurfaceSize(
    /** The width in physical pixels. */
    public val widthPx: Int,
    /** The height in physical pixels. */
    public val heightPx: Int,
    /** The number of surface pixels in one layout unit: a dp, a point, an AWT unit or a CSS pixel. */
    public val scale: Float = 1f,
) {
    init {
        require(widthPx > 0 && heightPx > 0) { "A surface cannot be ${widthPx}x$heightPx pixels" }
        require(scale > 0f) { "The scale of a surface must be above 0, not $scale" }
    }

    override fun equals(other: Any?): Boolean =
        other is SurfaceSize && widthPx == other.widthPx && heightPx == other.heightPx && scale == other.scale

    override fun hashCode(): Int = (widthPx * 31 + heightPx) * 31 + scale.hashCode()

    override fun toString(): String = "${widthPx}x$heightPx@$scale"

    internal companion object {
        /** The size, or null when a side is empty. A surface with no pixels is not ready. */
        fun orNull(widthPx: Int, heightPx: Int, scale: Float): SurfaceSize? =
            if (widthPx > 0 && heightPx > 0) SurfaceSize(widthPx, heightPx, if (scale > 0f) scale else 1f) else null
    }
}
