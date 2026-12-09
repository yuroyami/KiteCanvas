/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.Color
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Robot
import java.util.Collections
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The JVM GL host in a real window. The test skips where AwtGlClient has no context. */
@ExtendWith(ScreenLock::class)
class AwtGlClientTest {

    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun settle() {
        repeat(10) {
            Thread.sleep(100)
            EventQueue.invokeAndWait {}
        }
    }

    /** Clears the top half red and the bottom half blue, in GL coordinates. */
    private class HalfClient : GlSurfaceClient {
        val events: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override fun onContextReady(surface: GlSurface) {
            events += "ready ${surface.widthPx}x${surface.heightPx} ${surface.api}"
            surface.requestFrame()
        }
        override fun onSurfaceResized(surface: GlSurface) {
            events += "resized ${surface.widthPx}x${surface.heightPx}"
            surface.requestFrame()
        }
        override fun onDrawFrame(surface: GlSurface): Boolean {
            val w = surface.widthPx
            val h = surface.heightPx
            assertEquals(NativeBridge.OK, NativeBridge.glClearForTest(0, h / 2, w, h - h / 2, 0xFF0000))
            assertEquals(NativeBridge.OK, NativeBridge.glClearForTest(0, 0, w, h / 2, 0x0000FF))
            events += "draw"
            return true
        }
        override fun onContextLost() {
            events += "lost"
        }
    }

    private fun colorAt(canvas: KiteSurfaceCanvas, x: Int, y: Int): Color {
        val origin = onEdt { canvas.locationOnScreen }
        return Robot().getPixelColor(origin.x + x, origin.y + y)
    }

    // A slow runner shows the GL frame later than settle() waits. Read until the colour comes, up to five seconds.
    private fun colorWhen(canvas: KiteSurfaceCanvas, x: Int, y: Int, wanted: (Color) -> Boolean): Color {
        val end = System.nanoTime() + 5_000_000_000L
        while (true) {
            val color = colorAt(canvas, x, y)
            if (wanted(color) || System.nanoTime() > end) return color
            Thread.sleep(50)
        }
    }

    private val red: (Color) -> Boolean = { it.red > 180 && it.blue < 90 }
    private val blue: (Color) -> Boolean = { it.blue > 180 && it.red < 90 }

    @Test
    fun aClientClearShowsOnScreenWithTheGlOriginAtTheBottom() {
        assumeTrue(AwtGlClient.isSupported(), "no OpenGL context for AWT here")
        val client = HalfClient()
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = AwtGlClient(client) } }
        val frame = onEdt {
            Frame("AwtGlClientTest").apply {
                isUndecorated = true
                add(canvas)
                setBounds(160, 160, 200, 120)
                isVisible = true
            }
        }
        try {
            settle()
            // A virtual machine, such as a macOS CI runner, can have no OpenGL at all.
            assumeTrue(client.events.any { it.startsWith("ready ") }, "no OpenGL context on this machine")
            val top = colorWhen(canvas, 100, 10, red)
            val bottom = colorWhen(canvas, 100, 110, blue)
            assertTrue(red(top), "the top shows $top, not red")
            assertTrue(blue(bottom), "the bottom shows $bottom, not blue")

            onEdt { frame.setBounds(160, 160, 300, 180) }
            settle()
            val grown = colorWhen(canvas, 280, 170, blue)
            assertTrue(blue(grown), "the grown bottom shows $grown, not blue")
        } finally {
            onEdt { frame.dispose() }
        }
        assertTrue(client.events.first().startsWith("ready ") && client.events.first().endsWith(" OpenGl"), client.events.toString())
        assertEquals(1, client.events.count { it.startsWith("resized") }, client.events.toString())
        assertEquals("lost", client.events.last())
    }
}
