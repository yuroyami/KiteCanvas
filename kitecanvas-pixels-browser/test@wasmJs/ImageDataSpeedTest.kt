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

        // The bound catches a transfer with one JavaScript call for each byte. KitePlayer measured such a transfer
        // at 160 to 240 ms for a 1080p frame, about 200 times a bulk copy.
        // Recorded on 2026-12-04 in Chrome 156 on a MacBook Air M2, with other builds running: fastest runs of
        // 19.2 to 20.3 ms against 0.9 to 1.0 ms, ratios of 20.0 to 21.3. The bound leaves room for a loaded machine,
        // and the timer steps by 0.1 ms.
        const val MAX_RATIO = 60.0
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
