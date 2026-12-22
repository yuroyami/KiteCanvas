/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * One colour of a gradient at [offset], from 0 at the start to 1 at the end. Channels run from 0
 * to 1 with straight alpha. The `Int` constructor reads 0xAARRGGBB.
 */
public class GradientStop(
    /** Where the colour sits, from 0 at the start of the gradient to 1 at its end. */
    public val offset: Double,
    /** The red channel, from 0 to 1. */
    public val red: Double,
    /** The green channel, from 0 to 1. */
    public val green: Double,
    /** The blue channel, from 0 to 1. */
    public val blue: Double,
    /** The alpha, from 0 to 1. The colour channels are not multiplied by it. */
    public val alpha: Double = 1.0,
) {
    /** A stop at [offset] with the straight colour [argb], read as 0xAARRGGBB. */
    public constructor(offset: Double, argb: Int) : this(
        offset, (argb ushr 16 and 255) / 255.0, (argb ushr 8 and 255) / 255.0, (argb and 255) / 255.0, (argb ushr 24) / 255.0,
    )
}

/** How a gradient continues past one of its ends. */
public enum class Spread {
    /** Nothing is painted past the end. */
    None,

    /** The colour of the end continues. */
    Pad,

    /** The gradient starts again. */
    Repeat,

    /** The gradient runs back and forth. */
    Reflect,
}

/** What a fill or a stroke paints with. */
public sealed interface Paint {

    /** One colour. Channels run from 0 to 1 with straight alpha. The `Int` constructor reads 0xAARRGGBB. */
    public class Solid(
        /** The red channel, from 0 to 1. */
        public val red: Double,
        /** The green channel, from 0 to 1. */
        public val green: Double,
        /** The blue channel, from 0 to 1. */
        public val blue: Double,
        /** The alpha, from 0 to 1. The colour channels are not multiplied by it. */
        public val alpha: Double = 1.0,
    ) : Paint {
        /** The straight colour [argb], read as 0xAARRGGBB. */
        public constructor(argb: Int) : this(
            (argb ushr 16 and 255) / 255.0, (argb ushr 8 and 255) / 255.0, (argb and 255) / 255.0, (argb ushr 24) / 255.0,
        )
    }

    /**
     * A gradient along the line from ([x0], [y0]) to ([x1], [y1]). [transform] maps these points
     * into the space of the path, so the gradient moves with the path.
     *
     * The colours come from [stops], or from [table] when the gradient was made with one.
     */
    public class LinearGradient private constructor(
        /** The x of the start point. */
        public val x0: Double,
        /** The y of the start point. */
        public val y0: Double,
        /** The x of the end point. */
        public val x1: Double,
        /** The y of the end point. */
        public val y1: Double,
        /** The colours, blended between stops. Empty when [table] gives the colours. An empty list paints nothing. */
        public val stops: List<GradientStop>,
        /** The colours as a table with no blend between entries, or null when [stops] gives them. */
        public val table: ColorTable?,
        /** How the gradient continues before the start point. */
        public val spreadStart: Spread,
        /** How the gradient continues after the end point. */
        public val spreadEnd: Spread,
        /** Maps the gradient into the space of the path. */
        public val transform: KiteMatrix,
    ) : Paint {
        /** A gradient whose colours blend between [stops]. */
        public constructor(
            x0: Double, y0: Double, x1: Double, y1: Double, stops: List<GradientStop>,
            spreadStart: Spread = Spread.Pad, spreadEnd: Spread = Spread.Pad, transform: KiteMatrix = KiteMatrix.IDENTITY,
        ) : this(x0, y0, x1, y1, stops, null, spreadStart, spreadEnd, transform)

        /** A gradient whose colours come from [table], with no blend between entries. */
        public constructor(
            x0: Double, y0: Double, x1: Double, y1: Double, table: ColorTable,
            spreadStart: Spread = Spread.Pad, spreadEnd: Spread = Spread.Pad, transform: KiteMatrix = KiteMatrix.IDENTITY,
        ) : this(x0, y0, x1, y1, emptyList(), table, spreadStart, spreadEnd, transform)
    }

    /**
     * A gradient from the circle at ([x0], [y0]) with radius [r0] to the circle at ([x1], [y1])
     * with radius [r1]. It covers SVG focal gradients and PDF type 3 shadings. [transform] maps
     * the circles into the space of the path.
     *
     * The colours come from [stops], or from [table] when the gradient was made with one.
     */
    public class RadialGradient private constructor(
        /** The x of the centre of the start circle. */
        public val x0: Double,
        /** The y of the centre of the start circle. */
        public val y0: Double,
        /** The radius of the start circle. */
        public val r0: Double,
        /** The x of the centre of the end circle. */
        public val x1: Double,
        /** The y of the centre of the end circle. */
        public val y1: Double,
        /** The radius of the end circle. */
        public val r1: Double,
        /** The colours, blended between stops. Empty when [table] gives the colours. An empty list paints nothing. */
        public val stops: List<GradientStop>,
        /** The colours as a table with no blend between entries, or null when [stops] gives them. */
        public val table: ColorTable?,
        /** How the gradient continues inside the start circle, toward smaller circles. */
        public val spreadStart: Spread,
        /** How the gradient continues past the end circle. */
        public val spreadEnd: Spread,
        /** Maps the circles into the space of the path. */
        public val transform: KiteMatrix,
    ) : Paint {
        /** A gradient whose colours blend between [stops]. */
        public constructor(
            x0: Double, y0: Double, r0: Double, x1: Double, y1: Double, r1: Double, stops: List<GradientStop>,
            spreadStart: Spread = Spread.Pad, spreadEnd: Spread = Spread.Pad, transform: KiteMatrix = KiteMatrix.IDENTITY,
        ) : this(x0, y0, r0, x1, y1, r1, stops, null, spreadStart, spreadEnd, transform)

        /** A gradient whose colours come from [table], with no blend between entries. */
        public constructor(
            x0: Double, y0: Double, r0: Double, x1: Double, y1: Double, r1: Double, table: ColorTable,
            spreadStart: Spread = Spread.Pad, spreadEnd: Spread = Spread.Pad, transform: KiteMatrix = KiteMatrix.IDENTITY,
        ) : this(x0, y0, r0, x1, y1, r1, emptyList(), table, spreadStart, spreadEnd, transform)
    }
}

/**
 * The colours of a gradient as a table: entry 0 at offset 0, the last entry at offset 1, and the
 * others evenly spaced between. A pixel takes the nearest entry, with no blend between entries,
 * so a table sampled from a function gives the same pixels as the function's own sampler.
 * Throws [IllegalArgumentException] for an empty list.
 */
public class ColorTable(
    /** The entries, with channels from 0 to 1 and straight alpha. */
    public val colors: List<Paint.Solid>,
) {
    init {
        require(colors.isNotEmpty()) { "a colour table needs at least one colour" }
    }
}

/** A channel from 0 to 1; NaN is 0. */
internal fun unit(v: Double): Double = if (v > 0.0) min(v, 1.0) else 0.0

/** Premultiplied colours at even steps from 0 to 1; a pixel takes the nearest. */
internal class GradientSamples private constructor(
    private val red: DoubleArray, private val green: DoubleArray, private val blue: DoubleArray, private val alpha: DoubleArray,
) {
    /** Writes the colour at [t], from 0 to 1, into [out] as premultiplied red, green, blue and alpha. */
    fun put(t: Double, out: DoubleArray) {
        val i = (t.coerceIn(0.0, 1.0) * (red.size - 1) + 0.5).toInt()
        out[0] = red[i]; out[1] = green[i]; out[2] = blue[i]; out[3] = alpha[i]
    }

    companion object {
        /** Colours a gradient of stops is sampled at, enough that a step is under one level of a byte. */
        const val STEPS = 1024

        /** The samples of [table], or of [stops] when there is no table. Null when neither has a colour. */
        fun of(stops: List<GradientStop>, table: ColorTable?): GradientSamples? = when {
            table != null -> {
                val c = table.colors
                val a = DoubleArray(c.size) { unit(c[it].alpha) }
                GradientSamples(
                    DoubleArray(c.size) { unit(c[it].red) * a[it] }, DoubleArray(c.size) { unit(c[it].green) * a[it] },
                    DoubleArray(c.size) { unit(c[it].blue) * a[it] }, a,
                )
            }
            stops.isEmpty() -> null
            else -> ofStops(stops)
        }

        /**
         * Between two stops the colour moves in premultiplied channels, as CSS gradients do, so a
         * clear stop adds no dark fringe.
         */
        private fun ofStops(stops: List<GradientStop>): GradientSamples {
            val red = DoubleArray(STEPS)
            val green = DoubleArray(STEPS)
            val blue = DoubleArray(STEPS)
            val alpha = DoubleArray(STEPS)
            // Each offset is at least the one before it, so stops out of order make a hard step (SVG 1.1, 13.2.4).
            val n = stops.size
            val at = DoubleArray(n)
            var floorOffset = 0.0
            for (i in 0 until n) { floorOffset = max(floorOffset, unit(stops[i].offset)); at[i] = floorOffset }
            val pa = DoubleArray(n) { unit(stops[it].alpha) }
            val pr = DoubleArray(n) { unit(stops[it].red) * pa[it] }
            val pg = DoubleArray(n) { unit(stops[it].green) * pa[it] }
            val pb = DoubleArray(n) { unit(stops[it].blue) * pa[it] }
            var next = 0
            for (i in 0 until STEPS) {
                val t = i / (STEPS - 1.0)
                // The first stop whose offset is past t; a stop at t itself is behind it.
                while (next < n && at[next] <= t) next++
                val j = when {
                    next == 0 -> 0
                    next == n -> n - 1
                    else -> -1
                }
                if (j >= 0) {
                    red[i] = pr[j]; green[i] = pg[j]; blue[i] = pb[j]; alpha[i] = pa[j]
                    continue
                }
                val a = next - 1
                val span = at[next] - at[a]
                val f = if (span > 0.0) (t - at[a]) / span else 1.0
                red[i] = pr[a] + (pr[next] - pr[a]) * f
                green[i] = pg[a] + (pg[next] - pg[a]) * f
                blue[i] = pb[a] + (pb[next] - pb[a]) * f
                alpha[i] = pa[a] + (pa[next] - pa[a]) * f
            }
            return GradientSamples(red, green, blue, alpha)
        }
    }
}

/** [t] brought into 0 to 1 by [start] below 0 and by [end] above 1, or NaN where nothing paints. */
internal fun spreadT(t: Double, start: Spread, end: Spread): Double {
    if (t.isNaN() || t in 0.0..1.0) return t
    return when (if (t < 0.0) start else end) {
        Spread.None -> Double.NaN
        Spread.Pad -> if (t < 0.0) 0.0 else 1.0
        Spread.Repeat -> t - floor(t)
        Spread.Reflect -> {
            val m = t - 2 * floor(t / 2)
            if (m > 1.0) 2 - m else m
        }
    }
}

/**
 * The t of the circle that holds ([x], [y]) between the circle at ([cx0], [cy0]) with radius
 * [r0] and the one at ([cx1], [cy1]) with radius [r1]: of the t that solve the point, the
 * largest whose radius is 0 or more and that the spreads allow (ISO 32000-1, 8.7.4.5.4). NaN
 * where no circle paints.
 */
internal fun radialT(
    cx0: Double, cy0: Double, r0: Double, cx1: Double, cy1: Double, r1: Double,
    x: Double, y: Double, start: Spread, end: Spread,
): Double {
    val cdx = cx1 - cx0
    val cdy = cy1 - cy0
    val dr = r1 - r0
    val px = x - cx0
    val py = y - cy0
    // |p - (c0 + t·cd)| = r0 + t·dr, solved for t.
    val a = cdx * cdx + cdy * cdy - dr * dr
    val b = px * cdx + py * cdy + r0 * dr
    val cc = px * px + py * py - r0 * r0
    fun ok(t: Double): Boolean = t.isFinite() && r0 + t * dr >= 0 && (t in 0.0..1.0 || (t < 0 && start != Spread.None) || (t > 1 && end != Spread.None))
    // Next to its own terms, an a this small is the rounding error of circles that touch.
    if (abs(a) <= (cdx * cdx + cdy * cdy + dr * dr) * 1e-12) {
        if (b == 0.0) return Double.NaN
        val t = cc / (2 * b)
        return if (ok(t)) t else Double.NaN
    }
    val disc = b * b - a * cc
    if (disc < 0) return Double.NaN
    val root = sqrt(disc)
    val t1 = (b + root) / a
    val t2 = (b - root) / a
    val hi = max(t1, t2)
    val lo = min(t1, t2)
    return if (ok(hi)) hi else if (ok(lo)) lo else Double.NaN
}
