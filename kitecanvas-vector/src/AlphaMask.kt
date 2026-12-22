/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/**
 * One coverage value from 0 to 1 for each pixel of [box] on a surface, row by row in [values]. Pixels outside the box are 0.
 * [RasterSurface.popLayer] multiplies a layer by it. Throws [IllegalArgumentException] for fewer values than the box has
 * pixels.
 */
public class AlphaMask(
    /** The pixels that the mask has values for. */
    public val box: PixelRect,
    /** The coverage of each pixel of the box, row by row. The mask shares the array. Values outside 0 to 1 are clamped. */
    public val values: FloatArray,
) {
    init {
        require(box.width.toLong() * box.height <= values.size) {
            "a mask of ${box.width} by ${box.height} pixels needs ${box.width.toLong() * box.height} values, not ${values.size}"
        }
    }

    internal fun at(x: Int, y: Int): Double {
        if (x < box.left || x >= box.right || y < box.top || y >= box.bottom) return 0.0
        return unit(values[(y - box.top) * box.width + x - box.left].toDouble())
    }
}
