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
     * into the space of the path, so the gradient moves with the path. When the two points are
     * the same, every pixel takes the colour at offset 0.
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
        /** The colours, made once for all fills. Null when there is no colour. */
        internal val colors: PreparedColors? by lazy(LazyThreadSafetyMode.PUBLICATION) { PreparedColors.of(stops, table) }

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
        /** The colours, made once for all fills. Null when there is no colour. */
        internal val colors: PreparedColors? by lazy(LazyThreadSafetyMode.PUBLICATION) { PreparedColors.of(stops, table) }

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

/**
 * The premultiplied colours of a gradient, ready to read at any t. [at] holds the offset of each
 * colour, in order, or is null for a [ColorTable], whose entries are evenly spaced. It never
 * changes, so a paint keeps one for all its fills.
 */
internal class PreparedColors private constructor(
    private val at: DoubleArray?,
    private val red: DoubleArray, private val green: DoubleArray, private val blue: DoubleArray, private val alpha: DoubleArray,
) {
    /**
     * Writes the colour at [t] into [out] from index [to] as premultiplied red, green, blue and alpha. Between two
     * stops it moves in premultiplied channels, as CSS gradients do, so a clear stop adds no dark
     * fringe. A t outside the stops gives the first or the last colour.
     */
    fun put(t: Double, out: DoubleArray, to: Int) {
        val last = red.size - 1
        if (at == null) {
            put((t.coerceIn(0.0, 1.0) * last + 0.5).toInt(), out, to)
            return
        }
        // The first stop whose offset is past t; a stop at t itself is behind it.
        var next = 0
        var end = at.size
        while (next < end) {
            val mid = (next + end) ushr 1
            if (at[mid] <= t) next = mid + 1 else end = mid
        }
        if (next == 0 || next > last) {
            put(if (next == 0) 0 else last, out, to)
            return
        }
        val a = next - 1
        val f = (t - at[a]) / (at[next] - at[a])
        out[to] = red[a] + (red[next] - red[a]) * f
        out[to + 1] = green[a] + (green[next] - green[a]) * f
        out[to + 2] = blue[a] + (blue[next] - blue[a]) * f
        out[to + 3] = alpha[a] + (alpha[next] - alpha[a]) * f
    }

    private fun put(i: Int, out: DoubleArray, to: Int) {
        out[to] = red[i]; out[to + 1] = green[i]; out[to + 2] = blue[i]; out[to + 3] = alpha[i]
    }

    companion object {
        /** The colours of [table], or of [stops] when there is no table. Null when neither has a colour. */
        fun of(stops: List<GradientStop>, table: ColorTable?): PreparedColors? {
            if (table != null) {
                val c = table.colors
                return premultiplied(null, c.size, { c[it].red }, { c[it].green }, { c[it].blue }, { c[it].alpha })
            }
            if (stops.isEmpty()) return null
            // Each offset is at least the one before it, so stops out of order make a hard step (SVG 1.1, 13.2.4).
            val at = DoubleArray(stops.size)
            var floorOffset = 0.0
            for (i in at.indices) { floorOffset = max(floorOffset, unit(stops[i].offset)); at[i] = floorOffset }
            return premultiplied(at, stops.size, { stops[it].red }, { stops[it].green }, { stops[it].blue }, { stops[it].alpha })
        }

        private inline fun premultiplied(
            at: DoubleArray?, n: Int, red: (Int) -> Double, green: (Int) -> Double, blue: (Int) -> Double, alpha: (Int) -> Double,
        ): PreparedColors {
            val a = DoubleArray(n) { unit(alpha(it)) }
            return PreparedColors(
                at, DoubleArray(n) { unit(red(it)) * a[it] }, DoubleArray(n) { unit(green(it)) * a[it] }, DoubleArray(n) { unit(blue(it)) * a[it] }, a,
            )
        }
    }
}

/**
 * [t] as [start] changes it below 0 and [end] above 1, or NaN where nothing paints. A padded t stays
 * outside 0 to 1, so [PreparedColors.put] can tell the pad from a stop that sits on the end.
 */
internal fun spreadT(t: Double, start: Spread, end: Spread): Double {
    if (t.isNaN() || t in 0.0..1.0) return t
    return when (if (t < 0.0) start else end) {
        Spread.None -> Double.NaN
        Spread.Pad -> t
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
