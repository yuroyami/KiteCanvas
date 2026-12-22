/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/**
 * An sRGB colour with straight alpha: the colour channels are not multiplied by [alpha]. Channels run from 0 to 1.
 * A paint takes a channel outside that range as the nearest end of it, and NaN as 0.
 */
public class KiteColor(
    /** The red channel, from 0 to 1. */
    public val red: Double,
    /** The green channel, from 0 to 1. */
    public val green: Double,
    /** The blue channel, from 0 to 1. */
    public val blue: Double,
    /** The alpha, from 0, which is clear, to 1, which is opaque. */
    public val alpha: Double = 1.0,
) {
    override fun equals(other: Any?): Boolean = this === other || other is KiteColor &&
        same(red, other.red) && same(green, other.green) && same(blue, other.blue) && same(alpha, other.alpha)

    override fun hashCode(): Int = hashOf(red, green, blue, alpha)

    override fun toString(): String = "KiteColor($red, $green, $blue, $alpha)"

    /** Ways to make a colour, and the clear one. */
    public companion object {
        /** No colour at all: every channel is 0. */
        public val TRANSPARENT: KiteColor = KiteColor(0.0, 0.0, 0.0, 0.0)

        /** The straight colour [argb], read as 0xAARRGGBB. */
        public fun argb(argb: Int): KiteColor =
            KiteColor((argb ushr 16 and 255) / 255.0, (argb ushr 8 and 255) / 255.0, (argb and 255) / 255.0, (argb ushr 24) / 255.0)
    }
}

/** Whether two values are the same for a cache key: NaN equals NaN, and 0.0 differs from -0.0, as their hash codes do. */
internal fun same(a: Double, b: Double): Boolean = a.compareTo(b) == 0

internal fun hashOf(vararg values: Double): Int = values.contentHashCode()
