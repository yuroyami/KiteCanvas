/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The triangles, lines and points that [RasterSurface.drawScene] draws by depth. */
class DepthSceneTest {

    private val red = 0xFFFF0000.toInt()
    private val green = 0xFF00FF00.toInt()
    private val blue = 0xFF0000FF.toInt()

    private fun draw(width: Int, height: Int, block: DepthScene.() -> Unit): PixelBuffer =
        RasterSurface(width, height).apply { drawScene(DepthScene().apply(block)) }.toPixelBuffer()

    private fun DepthScene.quad(l: Double, t: Double, r: Double, b: Double, depth: (Double, Double) -> Double, color: Int) = addTriangles(
        doubleArrayOf(l, t, depth(l, t), r, t, depth(r, t), r, b, depth(r, b), l, b, depth(l, b)), IntArray(4) { color }, intArrayOf(0, 1, 2, 0, 2, 3),
    )

    @Test
    fun eachPixelOfTwoCrossingTrianglesTakesTheNearerOne() {
        for (order in 0..1) {
            val p = draw(40, 20) {
                // Red gets farther to the right and blue gets nearer. They meet at x = 20.
                val planes = listOf({ quad(0.0, 0.0, 40.0, 20.0, { x, _ -> x / 40 }, red) }, { quad(0.0, 0.0, 40.0, 20.0, { x, _ -> 1 - x / 40 }, blue) })
                planes[order]()
                planes[1 - order]()
            }
            for (y in 0 until 20) for (x in 0 until 40) assertEquals(if (x < 20) red else blue, p.argbAt(x, y), "pixel ($x, $y), order $order")
        }
    }

    @Test
    fun theCrossingLineOfTwoPlanesIsAntiAliased() {
        val p = draw(20, 20) {
            quad(0.0, 0.0, 20.0, 20.0, { x, _ -> x }, red)
            quad(0.0, 0.0, 20.0, 20.0, { _, y -> y * 0.5 + 5.2 }, blue)
        }
        val mixed = (0 until 400).count { p.argbAt(it % 20, it / 20) !in listOf(red, blue) }
        assertTrue(mixed >= 15, "only $mixed mixed pixels")
        for (i in 0 until 400) assertEquals(255, p.argbAt(i % 20, i / 20) ushr 24, "no pixel lets the background through")
    }

    @Test
    fun aMeshOfOneColorHasNoSeam() {
        val random = Random(5)
        val n = 12
        val color = 0xFF3A7BD5.toInt()
        // A grid over the whole surface whose inner vertices sit anywhere near their place.
        val points = DoubleArray(3 * (n + 1) * (n + 1))
        for (j in 0..n) for (i in 0..n) {
            val edge = i == 0 || j == 0 || i == n || j == n
            val at = 3 * (j * (n + 1) + i)
            points[at] = i * 5.0 + if (edge) 0.0 else random.nextDouble(-1.5, 1.5)
            points[at + 1] = j * 5.0 + if (edge) 0.0 else random.nextDouble(-1.5, 1.5)
            points[at + 2] = random.nextDouble()
        }
        val indices = (0 until n * n).flatMap { val v = it / n * (n + 1) + it % n; listOf(v, v + 1, v + n + 2, v, v + n + 2, v + n + 1) }
        val opaque = draw(60, 60) { addTriangles(points, IntArray(points.size / 3) { color }, indices.toIntArray()) }
        for (y in 0 until 60) for (x in 0 until 60) assertEquals(color, opaque.argbAt(x, y), "pixel ($x, $y)")
        // A clear mesh shows an overlap or a gap that an opaque one hides.
        val clear = draw(60, 60) { addTriangles(points, IntArray(points.size / 3) { 0x80FF0000.toInt() }, indices.toIntArray()) }
        for (y in 0 until 60) for (x in 0 until 60) assertEquals(0x80FF0000.toInt(), clear.argbAt(x, y), "clear pixel ($x, $y)")
    }

    @Test
    fun aTriangleHasSoftEdgesOfTheRightWeight() {
        // The same triangle as a path, whose edges use the area of each pixel.
        val corners = doubleArrayOf(3.3, 2.1, 0.0, 28.7, 11.4, 0.0, 9.2, 27.9, 0.0)
        val p = draw(32, 32) { addTriangles(corners, IntArray(3) { red }) }
        val path = KitePath.Builder().apply { moveTo(3.3, 2.1); lineTo(28.7, 11.4); lineTo(9.2, 27.9); close() }.build()
        val q = RasterSurface(32, 32).apply { fill(path, Paint.Solid(KiteColor.argb(red))) }.toPixelBuffer()
        for (y in 0 until 32) for (x in 0 until 32) {
            assertTrue(abs((p.argbAt(x, y) ushr 24) - (q.argbAt(x, y) ushr 24)) <= TWO_SAMPLES, "pixel ($x, $y): ${p.argbAt(x, y) ushr 24}, the path ${q.argbAt(x, y) ushr 24}")
        }
    }

    @Test
    fun theColorsOfTheCornersBlendAcrossTheTriangle() {
        val p = draw(40, 40) { addTriangles(doubleArrayOf(0.0, 0.0, 0.0, 80.0, 0.0, 0.0, 0.0, 80.0, 0.0), intArrayOf(red, green, blue)) }
        for ((x, y) in listOf(0 to 0, 10 to 5, 20 to 20, 39 to 39, 3 to 31)) {
            val g = (x + 0.5) / 80
            val b = (y + 0.5) / 80
            val c = p.argbAt(x, y)
            for ((shift, want) in listOf(16 to 1 - g - b, 8 to g, 0 to b)) assertTrue(abs((c ushr shift and 255) - want * 255) <= 1.5, "pixel ($x, $y): ${c.toUInt().toString(16)}")
        }
    }

    @Test
    fun aClearTriangleShowsWhatIsBehindItAndHidesNothing() {
        val glass = 0x80FFFFFF.toInt()
        val p = draw(4, 1) {
            // The glass comes first and is still drawn over the red one. The green one in front hides it.
            quad(0.0, 0.0, 3.0, 1.0, { _, _ -> 0.5 }, glass)
            quad(0.0, 0.0, 2.0, 1.0, { _, _ -> 0.8 }, red)
            quad(0.0, 0.0, 1.0, 1.0, { _, _ -> 0.2 }, green)
        }
        assertEquals(listOf(green, 0xFFFF8080.toInt(), glass, 0), List(4) { p.argbAt(it, 0) })
    }

    @Test
    fun theLastShapeWinsAtTheSameDepth() {
        assertEquals(blue, draw(2, 2) { quad(0.0, 0.0, 2.0, 2.0, { _, _ -> 0.5 }, red); quad(0.0, 0.0, 2.0, 2.0, { _, _ -> 0.5 }, blue) }.argbAt(1, 1))
    }

    @Test
    fun aLineGoesBehindAndInFrontOfASurface() {
        val p = draw(30, 9) {
            quad(0.0, 0.0, 30.0, 9.0, { _, _ -> 0.5 }, red)
            addLine(0.0, 4.5, 0.0, 30.0, 4.5, 1.0, 3.0, blue)
        }
        for (y in 0 until 9) for (x in 0 until 30) assertEquals(if (x < 15 && y in 3..5) blue else red, p.argbAt(x, y), "pixel ($x, $y)")
    }

    @Test
    fun aBiasLiftsALineOffASlopeThatItLiesOn() {
        fun blues(bias: Double): Int = draw(20, 20) {
            quad(0.0, 0.0, 20.0, 20.0, { _, y -> y / 20 }, red)
            addLine(0.0, 10.0, 0.5, 20.0, 10.0, 0.5, 4.0, blue, bias = bias)
        }.let { p -> (0 until 20).count { p.argbAt(10, it) == blue } }
        assertEquals(2, blues(0.0), "the slope hides the upper half of the line")
        assertEquals(4, blues(0.2))
    }

    @Test
    fun theCapsOfALineAreThoseOfAStroke() {
        val path = KitePath.Builder().apply { moveTo(9.0, 9.0); lineTo(31.0, 21.0) }.build()
        for (cap in Cap.entries) {
            // A clear colour shows where two parts of the line overlap.
            val p = draw(40, 30) { addLine(9.0, 9.0, 0.0, 31.0, 21.0, 1.0, 9.0, 0x80FF0000.toInt(), cap = cap) }
            val q = RasterSurface(40, 30).apply { stroke(path, Paint.Solid(KiteColor.argb(0x80FF0000.toInt())), StrokeStyle(9.0, cap)) }.toPixelBuffer()
            for (y in 0 until 30) for (x in 0 until 40) {
                assertTrue(abs((p.argbAt(x, y) ushr 24) - (q.argbAt(x, y) ushr 24)) <= TWO_SAMPLES, "$cap pixel ($x, $y): ${p.argbAt(x, y) ushr 24}, the stroke ${q.argbAt(x, y) ushr 24}")
            }
        }
    }

    @Test
    fun aPointIsADiscAtOneDepth() {
        val p = draw(20, 20) {
            quad(10.0, 0.0, 20.0, 20.0, { _, _ -> 0.5 }, red)
            addPoint(10.0, 10.0, 0.6, 12.0, blue)
        }
        assertEquals(blue, p.argbAt(6, 10))
        assertEquals(red, p.argbAt(12, 10), "the surface in front hides the other half")
        assertEquals(0, p.argbAt(4, 4), "outside the disc")
    }

    @Test
    fun aSceneFollowsTheClipTheLayerAndTheAlpha() {
        val scene = DepthScene().apply { quad(0.0, 0.0, 8.0, 8.0, { _, _ -> 0.0 }, red) }
        val rect = KitePath.Builder().apply { rectangle(1.5, 2.0, 3.0, 3.0) }.build()
        val s = RasterSurface(8, 8)
        s.pushClip(rect)
        s.drawScene(scene, alpha = 0.5)
        val q = RasterSurface(8, 8).apply { fill(rect, Paint.Solid(KiteColor.argb(red)), alpha = 0.5) }
        assertEquals(q.snapshot().ints.toList(), s.snapshot().ints.toList())
        val knockout = RasterSurface(8, 8)
        knockout.pushLayer(knockout = true)
        knockout.fill(rect, Paint.Solid(KiteColor.argb(blue)))
        knockout.drawScene(scene, alpha = 0.5)
        knockout.popLayer()
        assertEquals(0x80FF0000.toInt(), knockout.toPixelBuffer().argbAt(3, 3), "the scene replaces the paint before it")
    }

    @Test
    fun theSceneDrawsTheSameInsideASmallerBox() {
        val random = Random(11)
        val scene = DepthScene()
        repeat(60) { scene.addTriangles(DoubleArray(9) { i -> if (i % 3 == 2) random.nextDouble() else random.nextDouble(-20.0, 60.0) }, IntArray(3) { random.nextInt() or 0xFF000000.toInt() }) }
        val all = RasterSurface(40, 40).apply { drawScene(scene) }.snapshot()
        val part = RasterSurface(40, 40).apply { pushClip(KitePath.Builder().apply { rectangle(7.0, 9.0, 20.0, 13.0) }.build()); drawScene(scene) }.snapshot()
        for (y in 0 until 40) for (x in 0 until 40) assertEquals(if (x in 7..26 && y in 9..21) all.argbAt(x, y) else 0, part.argbAt(x, y), "pixel ($x, $y)")
    }

    @Test
    fun shapesWithoutASizeOrANumberDrawNothing() {
        val p = draw(8, 8) {
            addTriangles(doubleArrayOf(0.0, 0.0, 0.0, 8.0, 0.0, Double.NaN, 0.0, 8.0, 0.0), IntArray(3) { red })
            addTriangles(doubleArrayOf(0.0, 0.0, 0.0, Double.POSITIVE_INFINITY, 0.0, 0.0, 0.0, 8.0, 0.0), IntArray(3) { red })
            addTriangles(doubleArrayOf(0.0, 0.0, 0.0, 4.0, 4.0, 0.0, 8.0, 8.0, 0.0), IntArray(3) { red })
            addTriangles(doubleArrayOf(-1e300, -1e300, 0.0, 1e300, -1e300, 0.0, 0.0, -9e299, 0.0), IntArray(3) { red })
            addLine(0.0, 0.0, 0.0, 8.0, 8.0, 0.0, 0.0, red)
            addLine(0.0, 0.0, Double.NaN, 8.0, 8.0, 0.0, 4.0, red, cap = Cap.Round)
            addPoint(4.0, 4.0, 0.0, -2.0, red)
            addPoint(4.0, Double.NaN, 0.0, 4.0, red)
        }
        for (i in 0 until 64) assertEquals(0, p.argbAt(i % 8, i / 8))
        RasterSurface(0, 0).drawScene(DepthScene().apply { addPoint(0.0, 0.0, 0.0, 4.0, red) })
    }

    @Test
    fun aClearedSceneIsEmptyAndTakesNewShapes() {
        val scene = DepthScene().apply { addPoint(4.0, 4.0, 0.0, 6.0, red) }
        scene.clear()
        assertEquals(0, scene.triangleCount)
        scene.quad(0.0, 0.0, 2.0, 2.0, { _, _ -> 0.0 }, blue)
        assertEquals(2, scene.triangleCount)
        val p = RasterSurface(8, 8).apply { drawScene(scene) }.toPixelBuffer()
        assertEquals(listOf(blue, 0), listOf(p.argbAt(1, 1), p.argbAt(4, 4)))
    }

    @Test
    fun aMeshWithSizesThatDoNotFitIsRefused() {
        val scene = DepthScene()
        assertFailsWith<IllegalArgumentException> { scene.addTriangles(DoubleArray(8), IntArray(3)) }
        assertFailsWith<IllegalArgumentException> { scene.addTriangles(DoubleArray(12), IntArray(4)) }
        assertFailsWith<IllegalArgumentException> { scene.addTriangles(DoubleArray(9), IntArray(3), intArrayOf(0, 1)) }
        assertFailsWith<IllegalArgumentException> { scene.addTriangles(DoubleArray(9), IntArray(3), intArrayOf(0, 1, 3)) }
        assertEquals(0, scene.triangleCount)
    }

    private companion object {
        /** The alpha of 2 of the 16 samples of a pixel. A path counts areas along a line, so its edges are a little finer. */
        const val TWO_SAMPLES = 32
    }
}
