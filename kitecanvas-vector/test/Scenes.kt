/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer

/** One drawing on a [Scenes.SIZE] by [Scenes.SIZE] surface. */
internal class Scene(val name: String, val draw: RasterSurface.() -> Unit)

/**
 * The scenes that every target must draw the same. [exact] scenes use no trigonometry, so their
 * pixels are the same to the bit. [tolerant] scenes draw arcs, round caps or round joins, which
 * use `sin` and `cos`, so a target can differ by one step per premultiplied channel. [SceneGoldens] holds the
 * recorded result of each scene.
 */
internal object Scenes {
    const val SIZE = 64

    private val I = KiteMatrix.IDENTITY
    private val red = Paint.Solid(0xFFE02020.toInt())
    private val blue = Paint.Solid(0xFF2040E0.toInt())
    private val green = Paint.Solid(0xB020A040.toInt())

    private fun path(block: KitePath.Builder.() -> Unit) = KitePath.Builder().apply(block).build()
    private fun rect(x: Double, y: Double, w: Double, h: Double) = path { rectangle(x, y, w, h) }

    private val star = path {
        moveTo(32.0, 4.0); lineTo(49.3, 58.6); lineTo(4.7, 24.2); lineTo(59.3, 24.2); lineTo(14.7, 58.6); close()
    }

    private val zigzag = path {
        moveTo(6.0, 12.5); lineTo(20.0, 4.25); lineTo(34.0, 20.0); lineTo(48.0, 6.5); lineTo(58.0, 18.0)
    }

    private val stops = listOf(
        GradientStop(0.0, 0xFF000080.toInt()),
        GradientStop(0.4, 0xC0F04000.toInt()),
        GradientStop(1.0, 0x40FFFF00),
    )

    private val pixels = PixelBuffer.ofInts(
        IntArray(20) { i -> (0x40 + i * 10 shl 24) or (i * 13 shl 16) or (255 - i * 11 shl 8) or (i * 7) },
        5, 4, AlphaKind.Straight,
    )

    val exact: List<Scene> = listOf(
        Scene("fillNonzero") { fill(star, I, red) },
        Scene("fillEvenOdd") {
            fill(path { star.segments.forEach { addSegment(it) }; rectangle(20.3, 20.7, 24.0, 24.0) }, I, blue, evenOdd = true)
        },
        Scene("strokeButtAndSquareCaps") {
            stroke(path { moveTo(8.0, 10.3); lineTo(56.0, 10.3) }, I, red, StrokeStyle(5.0, Cap.Butt))
            stroke(path { moveTo(8.0, 24.6); lineTo(56.0, 30.1) }, I, blue, StrokeStyle(4.5, Cap.Square))
        },
        Scene("strokeMiterAndBevelJoins") {
            stroke(zigzag, I, red, StrokeStyle(5.0, join = Join.Miter, miterLimit = 10.0))
            stroke(zigzag, KiteMatrix.translation(0.0, 22.5), blue, StrokeStyle(5.0, join = Join.Bevel))
            // A limit of 1.5 turns the sharp corners into bevels.
            stroke(zigzag, KiteMatrix.translation(0.25, 41.0), green, StrokeStyle(5.0, join = Join.Miter, miterLimit = 1.5))
        },
        Scene("strokeDashes") {
            stroke(rect(6.5, 6.5, 51.0, 30.0), I, red, StrokeStyle(3.0, dashes = doubleArrayOf(9.0, 4.0, 2.0, 4.0), dashPhase = 3.5))
            stroke(path { moveTo(4.0, 58.0); lineTo(60.0, 42.0) }, I, blue, StrokeStyle(4.0, Cap.Square, dashes = doubleArrayOf(6.0, 5.0)))
        },
        Scene("strokeEllipticalPen") {
            stroke(zigzag, KiteMatrix(1.0, 0.0, 0.6, 2.5, 0.0, 4.0), red, StrokeStyle(2.0, join = Join.Miter))
        },
        Scene("clips") {
            pushClip(path { moveTo(4.0, 60.0); lineTo(32.3, 3.6); lineTo(60.0, 60.0); close() }, I)
            pushClip(rect(10.5, 10.25, 44.0, 40.5), I, evenOdd = true)
            fill(rect(0.0, 0.0, 64.0, 64.0), I, green)
            popClip()
            fill(rect(0.0, 52.0, 64.0, 12.0), I, blue)
            popClip()
            fill(rect(0.0, 60.0, 64.0, 4.0), I, red)
        },
        Scene("layers") {
            clear(0x80FFFFFF.toInt())
            pushLayer(alpha = 0.6)
            fill(rect(4.0, 4.0, 30.0, 30.0), I, red)
            fill(rect(18.5, 18.5, 30.0, 30.0), I, blue)
            popLayer()
            pushLayer(isolated = false, bounds = Bounds(30.0, 30.0, 60.0, 60.0))
            fill(rect(24.0, 24.0, 36.0, 36.0), I, Paint.Solid(0.9, 0.8, 0.1, 0.7), blendMode = KiteBlendMode.Multiply)
            popLayer()
            pushLayer(knockout = true)
            fill(rect(2.0, 40.0, 26.0, 20.0), I, red)
            fill(rect(10.0, 44.0, 26.0, 12.0), I, Paint.Solid(0.1, 0.2, 0.9, 0.5))
            popLayer(AlphaMask(0, 40, 64, 20, FloatArray(64 * 20) { (it % 64) / 63f }))
        },
        Scene("blendModes") {
            for ((i, mode) in KiteBlendMode.entries.withIndex()) {
                val x = (i % 4) * 16.0
                val y = (i / 4) * 16.0
                fill(rect(x, y, 16.0, 10.0), I, Paint.Solid(0.9, 0.5, 0.2, 0.8))
                fill(rect(x, y + 10.0, 16.0, 6.0), I, Paint.Solid(0.2, 0.3, 0.7, 1.0))
                fill(rect(x + 3.5, y + 2.5, 9.0, 11.0), I, Paint.Solid(0.3, 0.8, 0.6, 0.75), blendMode = mode)
            }
        },
        Scene("linearGradientSpreads") {
            val spreads = listOf(
                Spread.Pad to Spread.Pad, Spread.None to Spread.None, Spread.Repeat to Spread.Repeat,
                Spread.Reflect to Spread.Reflect, Spread.None to Spread.Reflect,
            )
            for ((i, s) in spreads.withIndex()) {
                val y = i * 12.8
                fill(rect(0.0, y, 64.0, 12.8), I, Paint.LinearGradient(22.0, y, 38.0, y + 5.0, stops, s.first, s.second))
            }
        },
        Scene("radialGradientSpreads") {
            val spreads = listOf(Spread.Pad to Spread.Pad, Spread.None to Spread.None, Spread.Repeat to Spread.Repeat, Spread.Reflect to Spread.Pad)
            for ((i, s) in spreads.withIndex()) {
                val x = (i % 2) * 32.0
                val y = (i / 2) * 32.0
                val paint = Paint.RadialGradient(
                    x + 12.0, y + 14.0, 2.0, x + 16.0, y + 16.0, 9.0, stops, s.first, s.second,
                    transform = KiteMatrix(1.0, 0.0, 0.25, 1.0, -4.0, 0.0),
                )
                fill(rect(x, y, 32.0, 32.0), I, paint)
            }
        },
        Scene("drawPixelsNearest") { drawPixels(pixels, KiteMatrix(40.0, 6.0, -8.0, -44.0, 14.0, 50.0), smooth = false) },
        Scene("drawPixelsSmooth") { drawPixels(pixels, KiteMatrix(40.0, 6.0, -8.0, -44.0, 14.0, 50.0), alpha = 0.8, smooth = true) },
        Scene("colorTableGradient") {
            val table = ColorTable(List(1024) { i -> Paint.Solid(i / 1023.0, (i * 7 % 1024) / 1023.0, 1 - i / 1023.0, 0.5 + i / 2046.0) })
            fill(rect(0.0, 0.0, 64.0, 32.0), I, Paint.LinearGradient(3.0, 0.0, 61.0, 9.0, table))
            fill(rect(0.0, 32.0, 64.0, 32.0), I, Paint.RadialGradient(32.0, 48.0, 3.0, 36.0, 46.0, 20.0, table, Spread.Pad, Spread.Reflect))
        },
        // Half a pixel high: 128 with 16 sub-rows, 119 with 15, so the scene sees a change of the sub-row count.
        Scene("halfPixelStrip") { fill(rect(4.0, 10.0, 56.0, 0.5), I, Paint.Solid(0xFF000000.toInt())) },
    )

    val tolerant: List<Scene> = listOf(
        Scene("roundCapsAndJoins") {
            stroke(zigzag, I, red, StrokeStyle(6.0, Cap.Round, Join.Round))
            stroke(path { moveTo(8.0, 34.0); lineTo(56.0, 42.0) }, I, blue, StrokeStyle(5.0, Cap.Round, dashes = doubleArrayOf(7.0, 6.0)))
            stroke(path { moveTo(20.0, 54.0); lineTo(20.0, 54.0) }, I, red, StrokeStyle(8.0, Cap.Round))
        },
        Scene("arcs") {
            fill(path { arc(22.0, 22.0, 17.5, 0.0, 360.0); close() }, I, blue)
            stroke(path { arc(42.0, 42.0, 15.0, -30.0, 250.0) }, I, red, StrokeStyle(4.0, Cap.Butt))
            fill(path { moveTo(48.0, 16.0); arc(48.0, 16.0, 12.0, 200.0, 120.0); close() }, I, green)
        },
    )

    fun render(scene: Scene): PixelBuffer = RasterSurface(SIZE, SIZE).apply(scene.draw).toPixelBuffer()

    /** The premultiplied pixels as the surface keeps them, where one step of a channel is one step of coverage. */
    fun renderPremultiplied(scene: Scene): PixelBuffer = RasterSurface(SIZE, SIZE).apply(scene.draw).snapshot()

    /** The 64-bit FNV-1a hash of the straight ARGB pixels, four bytes each, alpha first. */
    fun hash(pixels: PixelBuffer): Long {
        var h = -0x340d631b7bdddcdbL
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val p = pixels.argbAt(x, y)
            var shift = 24
            while (shift >= 0) {
                h = (h xor (p ushr shift and 255).toLong()) * 0x100000001b3L
                shift -= 8
            }
        }
        return h
    }

    /** The ARGB ints of an `ArgbInt` buffer as hex, eight digits each, row by row. */
    fun hex(pixels: PixelBuffer): String = buildString(pixels.width * pixels.height * 8) {
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val p = pixels.ints[pixels.offset + y * pixels.rowStride + x]
            var shift = 28
            while (shift >= 0) {
                append("0123456789abcdef"[p ushr shift and 15])
                shift -= 4
            }
        }
    }

    private fun KitePath.Builder.addSegment(s: KitePath.Segment) {
        when (s) {
            is KitePath.Segment.MoveTo -> moveTo(s.x, s.y)
            is KitePath.Segment.LineTo -> lineTo(s.x, s.y)
            is KitePath.Segment.QuadTo -> quadTo(s.x1, s.y1, s.x2, s.y2)
            is KitePath.Segment.CurveTo -> curveTo(s.x1, s.y1, s.x2, s.y2, s.x3, s.y3)
            KitePath.Segment.Close -> close()
        }
    }
}
