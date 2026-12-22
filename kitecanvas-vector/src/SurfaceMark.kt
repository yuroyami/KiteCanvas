/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/**
 * The clips and layers that were open on a [RasterSurface] at one moment, from [RasterSurface.mark]. Two marks are equal when the same
 * clips and layers are open. A mark keeps the pixels of its layer in memory.
 */
public class SurfaceMark internal constructor(
    internal val layer: Any, internal val layerCount: Int, internal val clip: Any?, internal val clipCount: Int,
) {
    // The objects themselves: another clip with the same pixels is not the same clip.
    override fun equals(other: Any?): Boolean = this === other || other is SurfaceMark &&
        layer === other.layer && layerCount == other.layerCount && clip === other.clip && clipCount == other.clipCount

    override fun hashCode(): Int = 31 * layerCount + clipCount
}
