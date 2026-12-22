/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlin.math.floor

/** What a paint lays down on the pixels of a surface. */
internal abstract class RasterSource {
    /**
     * Writes the colours of the [count] pixels from ([x], [y]) to the right into [out], four values for each pixel:
     * premultiplied red, green, blue and alpha. A pixel that gets nothing has a NaN alpha.
     */
    abstract fun row(x: Int, y: Int, count: Int, out: DoubleArray)
}

/** One premultiplied colour. */
internal class SolidSource(val r: Double, val g: Double, val b: Double, val a: Double) : RasterSource() {
    override fun row(x: Int, y: Int, count: Int, out: DoubleArray) {
        for (i in 0 until count) { out[4 * i] = r; out[4 * i + 1] = g; out[4 * i + 2] = b; out[4 * i + 3] = a }
    }
}

/** A gradient times [alpha]. [t] places a point of the gradient space on it, and [inverse] maps a pixel into that space. */
internal abstract class GradientSource(private val inverse: KiteMatrix, private val colors: PreparedColors, private val alpha: Double) : RasterSource() {
    /** The place of the point ([u], [v]) on the gradient, or NaN where it paints nothing. */
    abstract fun t(u: Double, v: Double): Double

    override fun row(x: Int, y: Int, count: Int, out: DoubleArray) {
        var last = Double.NaN
        for (i in 0 until count) {
            val px = x + i + 0.5
            val py = y + 0.5
            val t = t(inverse.transformX(px, py), inverse.transformY(px, py))
            val at = 4 * i
            if (t.isNaN()) out[at + 3] = Double.NaN
            // A gradient that runs down the page has one colour in each row.
            else if (t == last) for (ch in 0..3) out[at + ch] = out[at - 4 + ch]
            else {
                colors.put(t, out, at)
                if (alpha != 1.0) for (ch in 0..3) out[at + ch] *= alpha
            }
            last = t
        }
    }
}

internal class LinearSource(private val paint: Paint.LinearGradient, inverse: KiteMatrix, colors: PreparedColors, alpha: Double) :
    GradientSource(inverse, colors, alpha) {
    private val dx = paint.x1 - paint.x0
    private val dy = paint.y1 - paint.y0
    private val len2 = dx * dx + dy * dy

    override fun t(u: Double, v: Double): Double =
        spreadT(if (len2 == 0.0) 0.0 else ((u - paint.x0) * dx + (v - paint.y0) * dy) / len2, paint.spreadStart, paint.spreadEnd)
}

internal class RadialSource(private val paint: Paint.RadialGradient, inverse: KiteMatrix, colors: PreparedColors, alpha: Double) :
    GradientSource(inverse, colors, alpha) {
    override fun t(u: Double, v: Double): Double {
        val raw = radialT(paint.x0, paint.y0, paint.r0, paint.x1, paint.y1, paint.r1, u, v, paint.spreadStart, paint.spreadEnd)
        return spreadT(raw, paint.spreadStart, paint.spreadEnd)
    }
}

/** The premultiplied `ArgbInt` buffer [pixels] times [alpha], where [inverse] maps device space to the pixels of the buffer. */
internal class ImageSource(
    private val pixels: PixelBuffer, private val inverse: KiteMatrix, private val smooth: Boolean, private val alpha: Double,
) : RasterSource() {
    private val ints = pixels.ints
    private val offset = pixels.offset
    private val stride = pixels.rowStride
    private val w = pixels.width
    private val h = pixels.height

    override fun row(x: Int, y: Int, count: Int, out: DoubleArray) {
        val k = alpha / 255.0
        for (i in 0 until count) {
            val px = x + i + 0.5
            val py = y + 0.5
            val u = inverse.transformX(px, py)
            val v = inverse.transformY(px, py)
            val p = if (smooth) bilinear(u - 0.5, v - 0.5) else px(u.toInt(), v.toInt())
            out[4 * i] = (p ushr 16 and 255) * k
            out[4 * i + 1] = (p ushr 8 and 255) * k
            out[4 * i + 2] = (p and 255) * k
            out[4 * i + 3] = (p ushr 24) * k
        }
    }

    private fun bilinear(u: Double, v: Double): Int {
        val x0 = floor(u).toInt()
        val y0 = floor(v).toInt()
        val fx = u - x0
        val fy = v - y0
        val a = px(x0, y0); val b = px(x0 + 1, y0); val c = px(x0, y0 + 1); val d = px(x0 + 1, y0 + 1)
        var out = 0
        var shift = 24
        while (shift >= 0) {
            val top = (a ushr shift and 255) * (1 - fx) + (b ushr shift and 255) * fx
            val bottom = (c ushr shift and 255) * (1 - fx) + (d ushr shift and 255) * fx
            out = out or (((top * (1 - fy) + bottom * fy) + 0.5).toInt().coerceIn(0, 255) shl shift)
            shift -= 8
        }
        return out
    }

    private fun px(x: Int, y: Int): Int = ints[offset + y.coerceIn(0, h - 1) * stride + x.coerceIn(0, w - 1)]
}
