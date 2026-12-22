/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The blend modes of W3C Compositing and Blending Level 1, on premultiplied colours from 0 to 1.
 * The math is in `Double`, so every target gives the same pixels: Kotlin/JS keeps a `Float` as a
 * double, which would round differently from the JVM. One instance keeps one scratch array, so a
 * blend allocates nothing. Use one instance on one thread.
 */
internal class RasterBlend {

    private val mixed = DoubleArray(3)

    /**
     * Composites the premultiplied source ([sr], [sg], [sb], [sa]) onto the premultiplied pixel
     * [dst] in [mode], and answers the new pixel, premultiplied ARGB.
     */
    fun over(dst: Int, sr: Double, sg: Double, sb: Double, sa: Double, mode: KiteBlendMode): Int {
        val da = UNIT[dst ushr 24]
        val dr = UNIT[dst ushr 16 and 255]
        val dg = UNIT[dst ushr 8 and 255]
        val db = UNIT[dst and 255]
        if (mode == KiteBlendMode.Normal || da == 0.0) {
            val k = 1.0 - sa
            return pack(sr + dr * k, sg + dg * k, sb + db * k, sa + da * k)
        }
        if (sa == 0.0) return dst
        // Each side unpremultiplied, for the blend function.
        blend(mode, dr / da, dg / da, db / da, sr / sa, sg / sa, sb / sa, mixed)
        val both = sa * da
        val r = (1 - da) * sr + (1 - sa) * dr + both * mixed[0]
        val g = (1 - da) * sg + (1 - sa) * dg + both * mixed[1]
        val b = (1 - da) * sb + (1 - sa) * db + both * mixed[2]
        return pack(r, g, b, sa + da - both)
    }

    internal companion object {
        /** Each byte as a channel from 0 to 1: a table, because a division for each channel is slow. */
        val UNIT = DoubleArray(256) { it / 255.0 }

        /** B(backdrop, source) for each channel into [out], all unpremultiplied. */
        fun blend(mode: KiteBlendMode, br: Double, bg: Double, bb: Double, sr: Double, sg: Double, sb: Double, out: DoubleArray) {
            when (mode) {
                KiteBlendMode.Hue -> { setSat(sr, sg, sb, sat(br, bg, bb), out); setLum(out, lum(br, bg, bb)) }
                KiteBlendMode.Saturation -> { setSat(br, bg, bb, sat(sr, sg, sb), out); setLum(out, lum(br, bg, bb)) }
                KiteBlendMode.Color -> { out[0] = sr; out[1] = sg; out[2] = sb; setLum(out, lum(br, bg, bb)) }
                KiteBlendMode.Luminosity -> { out[0] = br; out[1] = bg; out[2] = bb; setLum(out, lum(sr, sg, sb)) }
                else -> {
                    out[0] = separable(mode, br, sr)
                    out[1] = separable(mode, bg, sg)
                    out[2] = separable(mode, bb, sb)
                }
            }
        }

        private fun separable(mode: KiteBlendMode, b: Double, s: Double): Double = when (mode) {
            KiteBlendMode.Multiply -> b * s
            KiteBlendMode.Screen -> b + s - b * s
            KiteBlendMode.Overlay -> hardLight(s, b)
            KiteBlendMode.Darken -> min(b, s)
            KiteBlendMode.Lighten -> max(b, s)
            KiteBlendMode.ColorDodge -> when {
                b == 0.0 -> 0.0
                s >= 1.0 -> 1.0
                else -> min(1.0, b / (1 - s))
            }
            KiteBlendMode.ColorBurn -> when {
                b >= 1.0 -> 1.0
                s <= 0.0 -> 0.0
                else -> 1 - min(1.0, (1 - b) / s)
            }
            KiteBlendMode.HardLight -> hardLight(b, s)
            KiteBlendMode.SoftLight -> if (s <= 0.5) {
                b - (1 - 2 * s) * b * (1 - b)
            } else {
                val d = if (b <= 0.25) ((16 * b - 12) * b + 4) * b else sqrt(b)
                b + (2 * s - 1) * (d - b)
            }
            KiteBlendMode.Difference -> abs(b - s)
            KiteBlendMode.Exclusion -> b + s - 2 * b * s
            else -> s
        }

        private fun hardLight(b: Double, s: Double): Double =
            if (s <= 0.5) b * 2 * s else { val t = 2 * s - 1; b + t - b * t }

        private fun lum(r: Double, g: Double, b: Double): Double = 0.3 * r + 0.59 * g + 0.11 * b

        private fun sat(r: Double, g: Double, b: Double): Double = max(r, max(g, b)) - min(r, min(g, b))

        /** SetLum: the colour in [c] moved to luminosity [l] and clipped into range, in place. */
        private fun setLum(c: DoubleArray, l: Double) {
            val d = l - lum(c[0], c[1], c[2])
            var r = c[0] + d; var g = c[1] + d; var b = c[2] + d
            val lu = lum(r, g, b)
            val n = min(r, min(g, b))
            val x = max(r, max(g, b))
            if (n < 0.0) {
                r = lu + (r - lu) * lu / (lu - n); g = lu + (g - lu) * lu / (lu - n); b = lu + (b - lu) * lu / (lu - n)
            }
            if (x > 1.0) {
                r = lu + (r - lu) * (1 - lu) / (x - lu); g = lu + (g - lu) * (1 - lu) / (x - lu); b = lu + (b - lu) * (1 - lu) / (x - lu)
            }
            c[0] = r; c[1] = g; c[2] = b
        }

        /** SetSat: ([r], [g], [b]) with saturation [s], into [out]. */
        private fun setSat(r: Double, g: Double, b: Double, s: Double, out: DoubleArray) {
            val x = max(r, max(g, b))
            val n = min(r, min(g, b))
            fun scale(c: Double): Double = when {
                x == n -> 0.0
                c == x -> s
                c == n -> 0.0
                else -> (c - n) * s / (x - n)
            }
            out[0] = scale(r); out[1] = scale(g); out[2] = scale(b)
        }

        /** A premultiplied pixel from channels from 0 to 1, each rounded to a byte and kept under the alpha. */
        fun pack(r: Double, g: Double, b: Double, a: Double): Int {
            val ai = (a.coerceIn(0.0, 1.0) * 255).roundToInt()
            val ri = (r * 255).roundToInt().coerceIn(0, ai)
            val gi = (g * 255).roundToInt().coerceIn(0, ai)
            val bi = (b * 255).roundToInt().coerceIn(0, ai)
            return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
        }

        /** A straight ARGB pixel as premultiplied, each channel rounded. */
        fun premultiply(argb: Int): Int {
            val a = argb ushr 24
            if (a == 255) return argb
            if (a == 0) return 0
            val r = ((argb ushr 16 and 255) * a + 127) / 255
            val g = ((argb ushr 8 and 255) * a + 127) / 255
            val b = ((argb and 255) * a + 127) / 255
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        /** A premultiplied pixel as straight ARGB, each channel rounded. */
        fun unpremultiply(p: Int): Int {
            val a = p ushr 24
            if (a == 255 || a == 0) return if (a == 0) 0 else p
            val r = min(255, ((p ushr 16 and 255) * 255 + a / 2) / a)
            val g = min(255, ((p ushr 8 and 255) * 255 + a / 2) / a)
            val b = min(255, ((p and 255) * 255 + a / 2) / a)
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
