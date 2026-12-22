/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.Canvas
import java.awt.Color
import java.awt.EventQueue
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Robot
import org.junit.jupiter.api.Assumptions.assumeFalse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
        val first = onEdt { "ready ${windowPixels(canvas.width, scale)}x${windowPixels(canvas.height, scale)}" }

        onEdt { frame.setSize(300, 150) }
        settle()
        val second = onEdt { "resized ${windowPixels(canvas.width, scale)}x${windowPixels(canvas.height, scale)}" }

        onEdt { frame.dispose() }
        settle()

        assertEquals(listOf(first, second, "gone"), client.events)
    }

    @Test
    fun aClientFillShowsOnScreenAtTheReportedSize() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val fill = Color(0x20, 0xC0, 0x60)
        var reported = SurfaceSize(1, 1)
        val client = object : SurfaceClient {
            override fun onSurfaceReady(surface: Canvas, size: SurfaceSize) {
                reported = size
                paint(surface)
            }
            override fun onSurfaceResized(surface: Canvas, size: SurfaceSize) {
                reported = size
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
            onEdt { client.onSurfaceResized(canvas, reported) }
            settle()
            val (scale, origin, size) = onEdt {
                Triple(canvas.graphicsConfiguration.defaultTransform.scaleX, canvas.locationOnScreen, canvas.size)
            }
            assertEquals(SurfaceSize(windowPixels(size.width, scale), windowPixels(size.height, scale), scale.toFloat()), reported)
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

    private class Recording : SurfaceClient {
        val events = mutableListOf<String>()
        var redraws = 0
        override fun onSurfaceReady(surface: Canvas, size: SurfaceSize) {
            events += "ready ${size.widthPx}x${size.heightPx}"
        }
        override fun onSurfaceResized(surface: Canvas, size: SurfaceSize) {
            events += "resized ${size.widthPx}x${size.heightPx}"
        }
        override fun onSurfaceRedrawNeeded(surface: Canvas) {
            redraws++
        }
        override fun onSurfaceGone(surface: Canvas) {
            events += "gone"
        }
    }

    @Test
    fun theSizeInPixelsFollowsTheRuleOfAwt() {
        assertEquals(151, windowPixels(101, 1.5))
        assertEquals(150, windowPixels(100, 1.5))
        assertEquals(126, windowPixels(101, 1.25))
        assertEquals(202, windowPixels(101, 2.0))
        assertEquals(0, windowPixels(0, 1.5))
    }

    @Test
    fun aPaintOfTheCanvasAsksTheClientToDrawAgain() {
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
        try {
            settle()
            val before = client.redraws
            onEdt { canvas.update(canvas.graphics) }
            assertEquals(before + 1, client.redraws)
        } finally {
            onEdt { frame.dispose() }
        }
    }

    @Test
    fun aClientThatThrowsInGoneDoesNotKeepTheNativeWindow() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val canvas = onEdt {
            KiteSurfaceCanvas().also {
                it.client = object : SurfaceClient {
                    override fun onSurfaceReady(surface: Canvas, size: SurfaceSize) = Unit
                    override fun onSurfaceResized(surface: Canvas, size: SurfaceSize) = Unit
                    override fun onSurfaceGone(surface: Canvas) = error("client failed")
                }
            }
        }
        val frame = onEdt {
            Frame("KiteSurfaceCanvasTest").apply {
                isUndecorated = true
                add(canvas)
                setSize(200, 100)
                isVisible = true
            }
        }
        try {
            settle()
            assertFailsWith<IllegalStateException> { onEdt { frame.remove(canvas) } }
            assertFalse(canvas.isDisplayable, "the canvas kept its native window")
        } finally {
            onEdt { frame.dispose() }
        }
    }

    @Test
    fun aSubclassOfSurfaceCanvasGetsEachEvent() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val events = mutableListOf<String>()
        val canvas = onEdt {
            object : SurfaceCanvas() {
                override fun onSurfaceReady(size: SurfaceSize) { events += "ready" }
                override fun onSurfaceResized(size: SurfaceSize) { events += "resized" }
                override fun onSurfaceRedrawNeeded() { events += "redraw" }
                override fun onSurfaceGone() { events += "gone $isDisplayable" }
            }
        }
        val frame = onEdt {
            Frame("KiteSurfaceCanvasTest").apply {
                isUndecorated = true
                add(canvas)
                setSize(200, 100)
                isVisible = true
            }
        }
        settle()
        onEdt { frame.setSize(300, 150) }
        settle()
        onEdt { canvas.update(canvas.graphics) }
        onEdt { frame.dispose() }
        assertEquals(listOf("ready", "resized", "gone true"), events.filter { it != "redraw" })
        assertTrue("redraw" in events)
    }
}
