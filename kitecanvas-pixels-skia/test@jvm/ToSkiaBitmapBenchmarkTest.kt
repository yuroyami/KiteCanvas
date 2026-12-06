/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.skia

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.random.Random
import kotlin.test.Test

/** Compares [toSkiaBitmap] with a hand-written loop. Runs only when `KITECANVAS_BENCH` is `1`. */
class ToSkiaBitmapBenchmarkTest {

    @Test
    fun straightArgbPhotoIsNotSlowerThanTheHandWrittenLoop() {
        assumeTrue(System.getenv("KITECANVAS_BENCH") == "1", "Set KITECANVAS_BENCH=1 to run the benchmark")
        val width = 4000
        val height = 3000
        val random = Random(42)
        // Most pixels are opaque, as in a photo, and some have alpha.
        val argb = IntArray(width * height) {
            val a = if (random.nextInt(8) == 0) random.nextInt(256) else 255
            (a shl 24) or (random.nextInt() and 0xFFFFFF)
        }
        val buffer = PixelBuffer.ofInts(argb, width, height, AlphaKind.Straight)

        repeat(5) {
            buffer.toSkiaBitmap().close()
            handWritten(argb, width, height).close()
        }
        val ours = LongArray(10)
        val loop = LongArray(10)
        for (run in 0..<10) {
            // Alternate which one goes first, so neither always runs on a warmer heap.
            if (run % 2 == 0) {
                ours[run] = time { buffer.toSkiaBitmap() }
                loop[run] = time { handWritten(argb, width, height) }
            } else {
                loop[run] = time { handWritten(argb, width, height) }
                ours[run] = time { buffer.toSkiaBitmap() }
            }
        }
        println("toSkiaBitmap median: ${median(ours)} ms, hand-written loop median: ${median(loop)} ms")
    }

    @Test
    fun everyLayoutAndAlphaKindOfAFullHdFrame() {
        assumeTrue(System.getenv("KITECANVAS_BENCH") == "1", "Set KITECANVAS_BENCH=1 to run the benchmark")
        val width = 1920
        val height = 1080
        val random = Random(7)
        val argb = IntArray(width * height) {
            val a = if (random.nextInt(8) == 0) random.nextInt(256) else 255
            (a shl 24) or (random.nextInt() and 0xFFFFFF)
        }
        val master = PixelBuffer.ofInts(argb, width, height, AlphaKind.Straight)
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val buffer = master.converted(layout, alphaKind)
            repeat(5) { buffer.toSkiaBitmap().close() }
            val times = LongArray(20) { timeMicros { buffer.toSkiaBitmap() } }
            println("toSkiaBitmap 1920x1080 $layout $alphaKind: median ${median(times) / 1000} ms")
        }
    }

    private fun timeMicros(block: () -> Bitmap): Long {
        val start = System.nanoTime()
        val bitmap = block()
        val micros = (System.nanoTime() - start) / 1_000
        bitmap.close()
        return micros
    }

    private fun time(block: () -> Bitmap): Long {
        val start = System.nanoTime()
        val bitmap = block()
        val ms = (System.nanoTime() - start) / 1_000_000
        bitmap.close()
        return ms
    }

    private fun median(values: LongArray): Double {
        val sorted = values.sorted()
        return (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
    }

    /** A private copy of the reference loop: straight ARGB to premultiplied N32 bytes. */
    private fun handWritten(argb: IntArray, width: Int, height: Int): Bitmap {
        val redAt = if (ColorType.N32 == ColorType.BGRA_8888) 2 else 0
        val blueAt = 2 - redAt
        val bytes = ByteArray(argb.size * 4)
        var at = 0
        for (p in argb) {
            val a = p ushr 24
            if (a != 0) {
                var r = (p ushr 16) and 0xFF
                var g = (p ushr 8) and 0xFF
                var b = p and 0xFF
                if (a != 0xFF) {
                    r = mulDiv255(r, a)
                    g = mulDiv255(g, a)
                    b = mulDiv255(b, a)
                }
                bytes[at + redAt] = r.toByte()
                bytes[at + 1] = g.toByte()
                bytes[at + blueAt] = b.toByte()
                bytes[at + 3] = a.toByte()
            }
            at += 4
        }
        val info = ImageInfo(width, height, ColorType.N32, ColorAlphaType.PREMUL)
        val bitmap = Bitmap()
        check(bitmap.installPixels(info, bytes, width * 4)) { "Skia refused a ${width}x$height raster" }
        bitmap.setImmutable()
        return bitmap
    }

    private fun mulDiv255(c: Int, a: Int): Int {
        val t = c * a + 128
        return (t + (t ushr 8)) ushr 8
    }
}
