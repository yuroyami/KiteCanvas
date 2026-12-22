/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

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
    private val red = Paint.Solid(KiteColor.argb(0xFFE02020.toInt()))
    private val blue = Paint.Solid(KiteColor.argb(0xFF2040E0.toInt()))
    private val green = Paint.Solid(KiteColor.argb(0xB020A040.toInt()))

    private fun path(block: KitePath.Builder.() -> Unit) = KitePath.Builder().apply(block).build()
    private fun rect(x: Double, y: Double, w: Double, h: Double) = path { rectangle(x, y, w, h) }

    private val star = path {
        moveTo(32.0, 4.0); lineTo(49.3, 58.6); lineTo(4.7, 24.2); lineTo(59.3, 24.2); lineTo(14.7, 58.6); close()
    }

    private val zigzag = path {
        moveTo(6.0, 12.5); lineTo(20.0, 4.25); lineTo(34.0, 20.0); lineTo(48.0, 6.5); lineTo(58.0, 18.0)
    }

    private val stops = GradientColors.Stops(
        GradientStop(0.0, KiteColor.argb(0xFF000080.toInt())),
        GradientStop(0.4, KiteColor.argb(0xC0F04000.toInt())),
        GradientStop(1.0, KiteColor.argb(0x40FFFF00)),
    )

    private val pixels = PixelBuffer.ofInts(
        IntArray(20) { i -> (0x40 + i * 10 shl 24) or (i * 13 shl 16) or (255 - i * 11 shl 8) or (i * 7) },
        5, 4, AlphaKind.Straight,
    )

    val exact: List<Scene> = listOf(
        Scene("fillNonzero") { fill(star, red) },
        Scene("fillEvenOdd") {
            fill(path { addPath(star); rectangle(20.3, 20.7, 24.0, 24.0) }, blue, rule = FillRule.EvenOdd)
        },
        Scene("strokeButtAndSquareCaps") {
            stroke(path { moveTo(8.0, 10.3); lineTo(56.0, 10.3) }, red, StrokeStyle(5.0, Cap.Butt))
            stroke(path { moveTo(8.0, 24.6); lineTo(56.0, 30.1) }, blue, StrokeStyle(4.5, Cap.Square))
        },
        Scene("strokeMiterAndBevelJoins") {
            stroke(zigzag, red, StrokeStyle(5.0, join = Join.Miter, miterLimit = 10.0))
            stroke(zigzag, blue, StrokeStyle(5.0, join = Join.Bevel), KiteMatrix.translation(0.0, 22.5))
            // A limit of 1.5 turns the sharp corners into bevels.
            stroke(zigzag, green, StrokeStyle(5.0, join = Join.Miter, miterLimit = 1.5), KiteMatrix.translation(0.25, 41.0))
        },
        Scene("strokeDashes") {
            stroke(rect(6.5, 6.5, 51.0, 30.0), red, StrokeStyle(3.0, dashes = doubleArrayOf(9.0, 4.0, 2.0, 4.0), dashPhase = 3.5))
            stroke(path { moveTo(4.0, 58.0); lineTo(60.0, 42.0) }, blue, StrokeStyle(4.0, Cap.Square, dashes = doubleArrayOf(6.0, 5.0)))
        },
        Scene("strokeEllipticalPen") {
            stroke(zigzag, red, StrokeStyle(2.0, join = Join.Miter), KiteMatrix(1.0, 0.0, 0.6, 2.5, 0.0, 4.0))
        },
        Scene("clips") {
            pushClip(path { moveTo(4.0, 60.0); lineTo(32.3, 3.6); lineTo(60.0, 60.0); close() })
            pushClip(rect(10.5, 10.25, 44.0, 40.5), rule = FillRule.EvenOdd)
            fill(rect(0.0, 0.0, 64.0, 64.0), green)
            popClip()
            fill(rect(0.0, 52.0, 64.0, 12.0), blue)
            popClip()
            fill(rect(0.0, 60.0, 64.0, 4.0), red)
        },
        Scene("layers") {
            clear(KiteColor.argb(0x80FFFFFF.toInt()))
            pushLayer(alpha = 0.6)
            fill(rect(4.0, 4.0, 30.0, 30.0), red)
            fill(rect(18.5, 18.5, 30.0, 30.0), blue)
            popLayer()
            pushLayer(isolated = false, bounds = Bounds(30.0, 30.0, 60.0, 60.0))
            fill(rect(24.0, 24.0, 36.0, 36.0), Paint.Solid(KiteColor(0.9, 0.8, 0.1, 0.7)), blendMode = KiteBlendMode.Multiply)
            popLayer()
            pushLayer(knockout = true)
            fill(rect(2.0, 40.0, 26.0, 20.0), red)
            fill(rect(10.0, 44.0, 26.0, 12.0), Paint.Solid(KiteColor(0.1, 0.2, 0.9, 0.5)))
            popLayer(AlphaMask(PixelRect.ofSize(0, 40, 64, 20), FloatArray(64 * 20) { (it % 64) / 63f }))
        },
        Scene("blendModes") {
            for ((i, mode) in (KiteBlendMode.entries - KiteBlendMode.Plus).withIndex()) {
                val x = (i % 4) * 16.0
                val y = (i / 4) * 16.0
                fill(rect(x, y, 16.0, 10.0), Paint.Solid(KiteColor(0.9, 0.5, 0.2, 0.8)))
                fill(rect(x, y + 10.0, 16.0, 6.0), Paint.Solid(KiteColor(0.2, 0.3, 0.7, 1.0)))
                fill(rect(x + 3.5, y + 2.5, 9.0, 11.0), Paint.Solid(KiteColor(0.3, 0.8, 0.6, 0.75)), blendMode = mode)
            }
        },
        Scene("linearGradientSpreads") {
            val spreads = listOf(
                Spread.Pad to Spread.Pad, Spread.None to Spread.None, Spread.Repeat to Spread.Repeat,
                Spread.Reflect to Spread.Reflect, Spread.None to Spread.Reflect,
            )
            for ((i, s) in spreads.withIndex()) {
                val y = i * 12.8
                fill(rect(0.0, y, 64.0, 12.8), Paint.LinearGradient(22.0, y, 38.0, y + 5.0, stops, s.first, s.second))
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
                fill(rect(x, y, 32.0, 32.0), paint)
            }
        },
        Scene("drawPixelsNearest") { drawPixels(pixels, KiteMatrix(40.0, 6.0, -8.0, -44.0, 14.0, 50.0).concat(KiteMatrix.forUnitSquare(5, 4)), smooth = false) },
        Scene("drawPixelsSmooth") { drawPixels(pixels, KiteMatrix(40.0, 6.0, -8.0, -44.0, 14.0, 50.0).concat(KiteMatrix.forUnitSquare(5, 4)), alpha = 0.8, smooth = true) },
        Scene("colorTableGradient") {
            val table = GradientColors.Table(List(1024) { i -> KiteColor(i / 1023.0, (i * 7 % 1024) / 1023.0, 1 - i / 1023.0, 0.5 + i / 2046.0) })
            fill(rect(0.0, 0.0, 64.0, 32.0), Paint.LinearGradient(3.0, 0.0, 61.0, 9.0, table))
            fill(rect(0.0, 32.0, 64.0, 32.0), Paint.RadialGradient(32.0, 48.0, 3.0, 36.0, 46.0, 20.0, table, Spread.Pad, Spread.Reflect))
        },
        Scene("depthCrossing") {
            val red = 0xFFE02020.toInt()
            val blue = 0xFF2040E0.toInt()
            val scene = DepthScene()
            scene.addTriangles(doubleArrayOf(4.0, 6.0, 0.0, 60.0, 14.0, 1.0, 10.0, 58.0, 0.2), intArrayOf(red, 0xFFFFC000.toInt(), red))
            scene.addTriangles(doubleArrayOf(60.0, 4.0, 0.0, 4.0, 30.0, 1.0, 56.0, 60.0, 0.3), intArrayOf(blue, blue, 0xFF20C080.toInt()))
            scene.addTriangles(doubleArrayOf(20.0, 2.0, 0.4, 44.0, 20.0, 0.4, 24.0, 62.0, 0.4), intArrayOf(0x80FFFFFF.toInt(), 0x80FFFFFF.toInt(), 0x20000000))
            scene.addLine(2.0, 32.0, 0.0, 62.0, 34.0, 1.0, 2.5, 0xFF000000.toInt())
            drawScene(scene)
        },
        // Half a pixel high: 128 with 16 sub-rows, 119 with 15, so the scene sees a change of the sub-row count.
        Scene("halfPixelStrip") { fill(rect(4.0, 10.0, 56.0, 0.5), Paint.Solid(KiteColor.argb(0xFF000000.toInt()))) },
        Scene("plus") {
            fill(rect(4.0, 4.0, 36.0, 36.0), red, blendMode = KiteBlendMode.Plus)
            fill(rect(20.5, 12.5, 36.0, 36.0), green, blendMode = KiteBlendMode.Plus)
            pushLayer(alpha = 0.7, blendMode = KiteBlendMode.Plus)
            fill(rect(12.0, 24.0, 36.0, 36.0), blue)
            popLayer()
        },
    )

    val tolerant: List<Scene> = listOf(
        Scene("roundCapsAndJoins") {
            stroke(zigzag, red, StrokeStyle(6.0, Cap.Round, Join.Round))
            stroke(path { moveTo(8.0, 34.0); lineTo(56.0, 42.0) }, blue, StrokeStyle(5.0, Cap.Round, dashes = doubleArrayOf(7.0, 6.0)))
            stroke(path { moveTo(20.0, 54.0); lineTo(20.0, 54.0) }, red, StrokeStyle(8.0, Cap.Round))
        },
        Scene("arcs") {
            fill(path { arc(22.0, 22.0, 17.5, 0.0, 360.0); close() }, blue)
            stroke(path { arc(42.0, 42.0, 15.0, -30.0, 250.0) }, red, StrokeStyle(4.0, Cap.Butt))
            fill(path { moveTo(48.0, 16.0); arc(48.0, 16.0, 12.0, 200.0, 120.0); close() }, green)
        },
        Scene("depthSphere") {
            val scene = DepthScene()
            sphere(scene, 32.0, 32.0, 27.0)
            for (i in 0 until 8) scene.addPoint(8.0 + 7 * i, 50.0 - 5 * i, 0.12 * i - 0.6, 6.0, 0xFF202020.toInt())
            scene.addLine(4.0, 12.0, -0.9, 60.0, 40.0, 0.2, 3.0, 0xFFFFFFFF.toInt(), 0xFF208040.toInt(), Cap.Round)
            drawScene(scene)
        },
        Scene("closedArcFrom330Degrees") {
            stroke(path { arc(24.0, 26.0, 16.0, 330.0, 360.0); close() }, red, StrokeStyle(6.0))
            stroke(path { arc(42.0, 42.0, 14.0, 330.0, 360.0); close() }, blue, StrokeStyle(5.0, dashes = doubleArrayOf(8.0, 5.0)))
        },
    )

    /** Adds a ball of radius [r] at ([cx], [cy]), lit from the top left. Its depths go from -1 at the front to 1. */
    private fun sphere(scene: DepthScene, cx: Double, cy: Double, r: Double) {
        val rows = 12
        val columns = 24
        val points = ArrayList<Double>()
        val colors = ArrayList<Int>()
        for (i in 0..rows) for (j in 0..columns) {
            val a = PI * i / rows
            val b = 2 * PI * j / columns
            val x = sin(a) * cos(b)
            val y = -cos(a)
            val z = sin(a) * sin(b)
            points += listOf(cx + r * x, cy + r * y, z)
            val light = (0.25 + 0.75 * maxOf(0.0, (-x - y - z) / sqrt(3.0)))
            colors += (0xFF shl 24) or ((light * 230).toInt() shl 16) or ((light * 120).toInt() shl 8) or (light * 60).toInt()
        }
        val indices = ArrayList<Int>()
        for (i in 0 until rows) for (j in 0 until columns) {
            val v = i * (columns + 1) + j
            indices += listOf(v, v + 1, v + columns + 1, v + 1, v + columns + 2, v + columns + 1)
        }
        scene.addTriangles(points.toDoubleArray(), colors.toIntArray(), indices.toIntArray())
    }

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
}
