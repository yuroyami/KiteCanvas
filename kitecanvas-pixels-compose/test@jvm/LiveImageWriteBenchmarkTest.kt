/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalKiteCanvasApi::class)

package io.github.yuroyami.kitecanvas.pixels.compose

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import org.jetbrains.skia.ColorType
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.Test

/**
 * Compares the two writes of [LiveImage] for a producer that renders 1080p frames, such as a software video renderer.
 * Runs only when `KITECANVAS_BENCH` is `1`.
 */
class LiveImageWriteBenchmarkTest {

    private val width = 1920
    private val height = 1080

    /** A stand-in for a renderer: it writes every byte of a frame. */
    private fun render(bytes: ByteArray, frame: Int) {
        val seed = frame * 31
        for (i in bytes.indices) bytes[i] = (i + seed).toByte()
    }

    @Test
    fun aFrameWrittenInPlaceSavesTheCopy() {
        assumeTrue(System.getenv("KITECANVAS_BENCH") == "1", "Set KITECANVAS_BENCH=1 to run the benchmark")
        val layout = if (ColorType.N32 == ColorType.BGRA_8888) PixelLayout.BgraBytes else PixelLayout.RgbaBytes
        val live = LiveImage(opaque = true)
        val own = ByteArray(width * height * 4)
        val ownBuffer = PixelBuffer.ofBytes(own, width, height, layout, AlphaKind.Opaque)
        var frame = 0
        val copied = {
            render(own, frame++)
            live.write(ownBuffer)
            live.withFrame { _, _ -> }
        }
        val inPlace = {
            live.write(width, height) { target -> render(target.bytes, frame++) }
            live.withFrame { _, _ -> }
        }
        repeat(20) { copied(); inPlace() }
        val copiedTimes = LongArray(40)
        val inPlaceTimes = LongArray(40)
        for (run in 0..<40) {
            // Alternate which one goes first.
            if (run % 2 == 0) {
                copiedTimes[run] = micros { copied() }
                inPlaceTimes[run] = micros { inPlace() }
            } else {
                inPlaceTimes[run] = micros { inPlace() }
                copiedTimes[run] = micros { copied() }
            }
        }
        copiedTimes.sort()
        inPlaceTimes.sort()
        println(
            "LiveImage 1920x1080 opaque $layout, render, write and install, median per frame: " +
                "write(pixels) ${copiedTimes[20] / 1000.0} ms, write(fill) ${inPlaceTimes[20] / 1000.0} ms",
        )
        live.close()
    }

    private fun micros(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000
    }
}
