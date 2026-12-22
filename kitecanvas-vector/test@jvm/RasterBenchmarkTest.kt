/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import java.io.File
import java.lang.management.ManagementFactory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Measures the time and the allocated bytes of fixed drawings on [RasterSurface]. The gate fails
 * when a case allocates more than its baseline in [BenchmarkBaseline] plus 5 percent. It prints
 * the time and never checks it, because machine load moves the time.
 *
 * To record the baseline again, set `KITECANVAS_RECORD_BENCHMARK` to the path of `BenchmarkBaseline.kt`.
 */
class RasterBenchmarkTest {

    private class Case(val name: String, val draw: () -> Unit)

    private val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private val I = KiteMatrix.IDENTITY

    private fun rect(x: Double, y: Double, w: Double, h: Double) = KitePath.Builder().apply { rectangle(x, y, w, h) }.build()

    /** A closed path of [n] segments around ([cx], [cy]) whose radius moves between two values. */
    private fun wavy(n: Int, cx: Double, cy: Double, r: Double, depth: Double) = KitePath.Builder().apply {
        for (i in 0 until n) {
            val a = 2 * PI * i / n
            val radius = r + if (i % 2 == 0) depth else -depth
            if (i == 0) moveTo(cx + radius * cos(a), cy + radius * sin(a)) else lineTo(cx + radius * cos(a), cy + radius * sin(a))
        }
        close()
    }.build()

    /** A star of [n] points that joins every [step]-th point of a circle, so its edges cross often. */
    private fun denseStar(n: Int, step: Int, cx: Double, cy: Double, r: Double) = KitePath.Builder().apply {
        for (i in 0 until n) {
            val a = 2 * PI * (i * step % n) / n
            if (i == 0) moveTo(cx + r * cos(a), cy + r * sin(a)) else lineTo(cx + r * cos(a), cy + r * sin(a))
        }
        close()
    }.build()

    private fun cases(): List<Case> {
        val frame = RasterSurface(1920, 1080)
        val path = wavy(1000, 960.0, 540.0, 420.0, 30.0)
        val gradient = Paint.LinearGradient(
            0.0, 0.0, 1920.0, 1080.0,
            listOf(GradientStop(0.0, 0xFF102040.toInt()), GradientStop(0.5, 0x80F0A020.toInt()), GradientStop(1.0, 0xFF20C080.toInt())),
        )
        val small = RasterSurface(256, 256)
        val image = PixelBuffer.ofInts(IntArray(64 * 64) { (0xFF shl 24) or (it * 2654435761L).toInt() and 0xFFFFFF }, 64, 64, AlphaKind.Straight)
        val mask = AlphaMask(0, 0, 256, 256, FloatArray(256 * 256) { (it % 256) / 255f })
        val bars = KitePath.Builder().apply { for (i in 499 downTo 0) rectangle(i * 3.5, 40.0, 1.7, 1000.0) }.build()
        val blob = KitePath.Builder().apply { arc(20.0, 20.0, 15.0, 0.0, 360.0); close() }.build()
        val star = denseStar(211, 97, 128.0, 128.0, 120.0)
        return listOf(
            Case("frameFill1000Segments") { frame.fill(path, I, Paint.Solid(0xFF3060C0.toInt())) },
            Case("frameStroke3pxRoundJoins") { frame.stroke(path, I, Paint.Solid(0xFFC03030.toInt()), StrokeStyle(3.0, join = Join.Round)) },
            Case("frameGradient") { frame.fill(rect(0.0, 0.0, 1920.0, 1080.0), I, gradient) },
            Case("frame50Layers") {
                for (i in 0 until 50) {
                    val x = (i % 10) * 190.0
                    val y = (i / 10) * 210.0
                    frame.pushLayer(alpha = 0.6, bounds = Bounds(x, y, x + 300.0, y + 200.0))
                    frame.fill(rect(x, y, 300.0, 200.0), I, Paint.Solid(0xFF80A040.toInt()))
                    frame.popLayer()
                }
            },
            Case("blendModes") {
                for (mode in KiteBlendMode.entries) small.fill(rect(10.0, 10.0, 236.0, 236.0), I, Paint.Solid(0.3, 0.6, 0.9, 0.7), blendMode = mode)
            },
            Case("smoothImage") { small.drawPixels(image, KiteMatrix(240.0, 20.0, -30.0, -230.0, 20.0, 240.0), smooth = true) },
            Case("smallLayers") {
                for (i in 0 until 256) {
                    val x = (i % 16) * 16.0
                    val y = (i / 16) * 16.0
                    small.pushLayer(alpha = 0.5, bounds = Bounds(x, y, x + 12.0, y + 12.0))
                    small.fill(rect(x, y, 12.0, 12.0), I, Paint.Solid(0xFF2080F0.toInt()))
                    small.popLayer()
                }
            },
            Case("mask") {
                small.pushLayer()
                small.fill(rect(0.0, 0.0, 256.0, 256.0), I, Paint.Solid(0xFFF02080.toInt()))
                small.popLayer(mask)
            },
            Case("frameOpaqueFill") { frame.fill(rect(0.0, 0.0, 1920.0, 1080.0), I, Paint.Solid(0xFF3060C0.toInt())) },
            Case("frameClippedFill") {
                frame.pushClip(path, I)
                frame.fill(rect(0.0, 0.0, 1920.0, 1080.0), I, Paint.Solid(0xFF3060C0.toInt()))
                frame.popClip()
            },
            Case("frame100PageClips") { repeat(100) { frame.pushClip(rect(0.0, 0.0, 1920.0, 1080.0), I); frame.popClip() } },
            Case("frame100RectangleClips") { repeat(100) { frame.pushClip(rect(10.3, 20.4, 1800.5, 1000.6), I); frame.popClip() } },
            Case("bars500RightToLeft") { frame.fill(bars, I, Paint.Solid(0xFF3060C0.toInt())) },
            Case("paths10000RightOfTheSurface") { for (i in 0 until 10_000) small.fill(blob, KiteMatrix.translation(300.0 + i % 100, i % 200.0), gradient) },
            Case("denseCrossings") { small.fill(star, I, Paint.Solid(0xFF000000.toInt()), evenOdd = true) },
        )
    }

    /** The least allocated bytes and the least time over 5 runs, after 3 runs to warm up. */
    private fun measure(case: Case): Pair<Long, Long> {
        repeat(3) { case.draw() }
        val id = Thread.currentThread().id
        var bytes = Long.MAX_VALUE
        var nanos = Long.MAX_VALUE
        repeat(5) {
            val before = threads.getThreadAllocatedBytes(id)
            val start = System.nanoTime()
            case.draw()
            nanos = minOf(nanos, System.nanoTime() - start)
            bytes = minOf(bytes, threads.getThreadAllocatedBytes(id) - before)
        }
        return bytes to nanos
    }

    @Test
    fun noCaseAllocatesMoreThanItsBaseline() {
        val results = cases().map { it.name to measure(it) }
        for ((name, r) in results) {
            val baseline = BenchmarkBaseline.bytes[name]
            println("benchmark $name: ${r.second / 1_000} µs, ${r.first} bytes (baseline $baseline)")
        }
        System.getenv("KITECANVAS_RECORD_BENCHMARK")?.let { out ->
            File(out).writeText(buildString {
                appendLine("/* Generated by RasterBenchmarkTest. Do not edit. */")
                appendLine()
                appendLine("package io.github.yuroyami.kitecanvas.vector")
                appendLine()
                appendLine("/** The bytes that each case of [RasterBenchmarkTest] allocated when the baseline was taken. */")
                appendLine("internal object BenchmarkBaseline {")
                appendLine("    val bytes: Map<String, Long> = mapOf(")
                for ((name, r) in results) appendLine("        \"$name\" to ${r.first}L,")
                appendLine("    )")
                appendLine("}")
            })
            return
        }
        val over = results.filter { (name, r) ->
            val baseline = BenchmarkBaseline.bytes[name]
            baseline == null || r.first > baseline + baseline / 20
        }
        assertTrue(over.isEmpty(), "cases over their baseline plus 5 percent, or with none: ${over.map { (n, r) -> "$n ${r.first}" }}")
    }
}
