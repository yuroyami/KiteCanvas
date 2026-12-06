/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalKiteCanvasApi::class, ExperimentalWasmJsInterop::class)

package io.github.yuroyami.kitecanvas.pixels.browser

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import kotlin.test.Test
import kotlin.test.assertTrue

class ImageDataSpeedTest {

    @Test
    fun fullHdFrameIsNotFarSlowerThanAJavaScriptCopy() {
        val width = 1920
        val height = 1080
        val frame = PixelBuffer.ofBytes(ByteArray(width * height * 4) { it.toByte() }, width, height, PixelLayout.RgbaBytes, AlphaKind.Straight)
        prepareJavaScriptFrame(width, height)
        // Warm up both paths, then run them in turns so that both see the same state of the page.
        repeat(3) {
            frame.toImageData()
            copyJavaScriptFrame()
        }
        val ours = DoubleArray(RUNS)
        val reference = DoubleArray(RUNS)
        for (run in 0..<RUNS) {
            var start = now()
            frame.toImageData()
            ours[run] = now() - start
            start = now()
            copyJavaScriptFrame()
            reference[run] = now() - start
        }
        // The smallest time of each side: a busy machine makes runs slower, never faster.
        val oursMs = ours.min()
        val referenceMs = reference.min()
        val ratio = oursMs / referenceMs
        println("wasmJs toImageData 1920x1080: fastest $oursMs ms, JavaScript bulk copy $referenceMs ms, ratio $ratio")
        assertTrue(ratio < MAX_RATIO, "toImageData took $oursMs ms, $ratio times the $referenceMs ms of a JavaScript copy")
    }

    private companion object {
        const val RUNS = 7

        // The bound catches a transfer with one JavaScript call for each byte, about 200 times a bulk copy.
        // It also catches a return to a copy of one byte at a time, which gave ratios of 20.0 to 21.3.
        // The copy of four bytes at a time through the linear memory, in Chrome 156 on a MacBook Air M2:
        // fastest runs of 9.6 to 9.8 ms against 0.8 to 0.9 ms, ratios of 10.7 to 12.0. The timer steps by 0.1 ms.
        const val MAX_RATIO = 17.0
    }
}

private fun now(): Double = js("performance.now()")

private fun prepareJavaScriptFrame(width: Int, height: Int): Unit = js(
    """(() => {
        const data = new Uint8ClampedArray(width * height * 4);
        for (let i = 0; i < data.length; i++) data[i] = i & 0xFF;
        globalThis.kiteCanvasSpeedFrame = { data, width, height };
    })()""",
)

/** The JavaScript form of the same work: one bulk copy of the bytes into a new ImageData. */
private fun copyJavaScriptFrame(): Unit = js(
    """(() => {
        const frame = globalThis.kiteCanvasSpeedFrame;
        new ImageData(frame.data.slice(), frame.width, frame.height, { colorSpace: 'srgb' });
    })()""",
)
