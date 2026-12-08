/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.Canvas
import java.awt.Color
import java.awt.EventQueue
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Robot
import org.junit.jupiter.api.Assumptions.assumeFalse
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.extension.ExtendWith

/** The AWT host in a real window. The test skips on a headless JVM. */
@ExtendWith(ScreenLock::class)
class KiteSurfaceCanvasTest {

    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    // Lets the event thread deliver the events that the last step queued.
    private fun settle() {
        repeat(5) {
            Thread.sleep(100)
            EventQueue.invokeAndWait {}
        }
    }

    @Test
    fun aRealWindowGivesReadyResizedAndGoneAtThePixelSize() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val client = Recording()
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = client } }
        val frame = onEdt {
            Frame("KiteSurfaceCanvasTest").apply {
                isUndecorated = true
                add(canvas)
                setSize(200, 100)
                isVisible = true
            }
        }
        settle()
        val scale = onEdt { canvas.graphicsConfiguration.defaultTransform.scaleX }
        val first = onEdt { "ready ${(canvas.width * scale).roundToInt()}x${(canvas.height * scale).roundToInt()}" }

        onEdt { frame.setSize(300, 150) }
        settle()
        val second = onEdt { "resized ${(canvas.width * scale).roundToInt()}x${(canvas.height * scale).roundToInt()}" }

        onEdt { frame.dispose() }
        settle()

        assertEquals(listOf(first, second, "gone"), client.events)
    }

    @Test
    fun aClientFillShowsOnScreenAtTheReportedSize() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val fill = Color(0x20, 0xC0, 0x60)
        var reported = 0 to 0
        val client = object : SurfaceClient<Canvas> {
            override fun onSurfaceReady(surface: Canvas, widthPx: Int, heightPx: Int) {
                reported = widthPx to heightPx
                paint(surface)
            }
            override fun onSurfaceResized(surface: Canvas, widthPx: Int, heightPx: Int) {
                reported = widthPx to heightPx
                paint(surface)
            }
            override fun onSurfaceGone(surface: Canvas) = Unit
            private fun paint(surface: Canvas) {
                val g = surface.graphics ?: return
                g.color = fill
                g.fillRect(0, 0, surface.width, surface.height)
                g.dispose()
            }
        }
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = client; it.ignoreRepaint = true } }
        val frame = onEdt {
            Frame("KiteSurfaceCanvasTest").apply {
                isUndecorated = true
                add(canvas)
                setBounds(100, 100, 120, 80)
                isVisible = true
            }
        }
        try {
            settle()
            // Paint once more after the window shows, as a client does on each frame.
            onEdt { client.onSurfaceResized(canvas, reported.first, reported.second) }
            settle()
            val (scale, origin, size) = onEdt {
                Triple(canvas.graphicsConfiguration.defaultTransform.scaleX, canvas.locationOnScreen, canvas.size)
            }
            assertEquals((size.width * scale).roundToInt() to (size.height * scale).roundToInt(), reported)
            val shot = Robot().createScreenCapture(java.awt.Rectangle(origin.x, origin.y, size.width, size.height))
            val center = Color(shot.getRGB(shot.width / 2, shot.height / 2))
            assertTrue(
                center.distanceTo(fill) < 12,
                "the screen shows $center at the centre, not $fill. On macOS the test runner needs the screen recording permission.",
            )
        } finally {
            onEdt { frame.dispose() }
        }
    }

    private fun Color.distanceTo(other: Color): Int =
        maxOf(kotlin.math.abs(red - other.red), kotlin.math.abs(green - other.green), kotlin.math.abs(blue - other.blue))

    private class Recording : SurfaceClient<Canvas> {
        val events = mutableListOf<String>()
        override fun onSurfaceReady(surface: Canvas, widthPx: Int, heightPx: Int) {
            events += "ready ${widthPx}x$heightPx"
        }
        override fun onSurfaceResized(surface: Canvas, widthPx: Int, heightPx: Int) {
            events += "resized ${widthPx}x$heightPx"
        }
        override fun onSurfaceGone(surface: Canvas) {
            events += "gone"
        }
    }
}
