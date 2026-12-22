/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceCanvas
import java.awt.EventQueue
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Robot
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.extension.ExtendWith

/** The AWT client in a real window. The window tests skip on a headless JVM. */
@ExtendWith(ScreenLock::class)
class PixelSurfaceClientJvmTest {

    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun settle() {
        repeat(5) {
            Thread.sleep(100)
            EventQueue.invokeAndWait {}
        }
    }

    private fun window(canvas: KiteSurfaceCanvas, width: Int, height: Int): Frame = onEdt {
        Frame("PixelSurfaceClientJvmTest").apply {
            isUndecorated = true
            add(canvas)
            setSize(width, height)
            setLocation(100, 100)
            isVisible = true
        }
    }

    @Test
    fun aWrittenFrameShowsOnScreen() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val client = PixelSurfaceClient()
        // The frame comes before the surface, so the ready surface shows the kept frame.
        client.write(FramePattern.create())
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = client } }
        val frame = window(canvas, FramePattern.WIDTH, FramePattern.HEIGHT)
        settle()
        val origin = onEdt { canvas.locationOnScreen }
        val shot = Robot().createScreenCapture(java.awt.Rectangle(origin.x, origin.y, canvas.width, canvas.height))
        val bad = FramePattern.mismatches(canvas.width, canvas.height, tolerance = 3) { x, y -> shot.getRGB(x, y) }
        // A paint of the window system clears the canvas, and the client draws the frame again.
        onEdt {
            canvas.graphics.run { clearRect(0, 0, canvas.width, canvas.height); dispose() }
            canvas.update(canvas.graphics)
        }
        settle()
        val again = Robot().createScreenCapture(java.awt.Rectangle(origin.x, origin.y, canvas.width, canvas.height))
        val badAgain = FramePattern.mismatches(canvas.width, canvas.height, tolerance = 3) { x, y -> again.getRGB(x, y) }
        onEdt { frame.dispose() }
        client.close()
        assertEquals(emptyList(), bad)
        assertEquals(emptyList(), badAgain, "after a paint")
    }

    @Test
    fun writesWhileTheCanvasComesAndGoesTwentyTimesDoNotFail() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val client = PixelSurfaceClient(FrameScale.Fill)
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = client } }
        val frame = window(canvas, 200, 120)
        val stop = AtomicBoolean(false)
        val failure = arrayOfNulls<Throwable>(1)
        val writes = AtomicInteger()
        val writer = thread {
            val pixels = FramePattern.create()
            try {
                while (!stop.get()) {
                    client.write(pixels)
                    writes.incrementAndGet()
                }
            } catch (t: Throwable) {
                failure[0] = t
            }
        }
        repeat(20) {
            onEdt { frame.remove(canvas) }
            Thread.sleep(20)
            onEdt { frame.add(canvas); frame.validate() }
            Thread.sleep(20)
        }
        stop.set(true)
        writer.join()
        onEdt { frame.dispose() }
        client.close()
        failure[0]?.let { throw it }
        assertTrue(writes.get() > 0)
    }

    @Test
    fun timeForOneFullHdWrite() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val client = PixelSurfaceClient()
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = client } }
        val frame = window(canvas, 960, 540)
        settle()
        val pixels = PixelBuffer.ofInts(IntArray(1920 * 1080) { 0xFF000000.toInt() or it }, 1920, 1080, AlphaKind.Opaque)
        repeat(30) { client.write(pixels) }
        val runs = 120
        val start = System.nanoTime()
        repeat(runs) { client.write(pixels) }
        val ms = (System.nanoTime() - start) / 1e6 / runs
        onEdt { frame.dispose() }
        client.close()
        println("PixelSurfaceClient JVM: %.2f ms for each 1920x1080 write, drawn at 960x540 AWT units".format(ms))
    }
}
