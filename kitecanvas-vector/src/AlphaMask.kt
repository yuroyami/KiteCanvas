/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/**
 * One coverage value from 0 to 1 for each device pixel of a box of the surface: [width] by
 * [height] pixels from ([left], [top]), row by row in [values]. Pixels outside the box are 0.
 * [RasterSurface.popLayer] multiplies a layer by it. Throws [IllegalArgumentException] for a
 * negative size, or for fewer values than the box has pixels.
 */
public class AlphaMask(
    /** The x of the left column of the box. */
    public val left: Int,
    /** The y of the top row of the box. */
    public val top: Int,
    /** The width of the box in pixels. */
    public val width: Int,
    /** The height of the box in pixels. */
    public val height: Int,
    /** The coverage of each pixel of the box, row by row. Values outside 0 to 1 are clamped. */
    public val values: FloatArray,
) {
    init {
        require(width >= 0 && height >= 0 && width.toLong() * height <= values.size) {
            "a mask of $width by $height pixels needs ${width.toLong() * height} values, not ${values.size}"
        }
    }

    internal fun at(x: Int, y: Int): Double {
        val dx = x - left
        val dy = y - top
        if (dx < 0 || dx >= width || dy < 0 || dy >= height) return 0.0
        return unit(values[dy * width + dx].toDouble())
    }
}
