/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/** A box with sides parallel to the axes, from ([minX], [minY]) to ([maxX], [maxY]). */
public data class Bounds(
    public val minX: Double,
    public val minY: Double,
    public val maxX: Double,
    public val maxY: Double,
) {
    /** The size of the box on x. */
    public val width: Double get() = maxX - minX

    /** The size of the box on y. */
    public val height: Double get() = maxY - minY

    /** The box around this box under [matrix]. */
    internal fun under(matrix: KiteMatrix): Bounds? =
        KitePath.Builder().apply { rectangle(minX, minY, width, height) }.build().bounds(matrix)
}
