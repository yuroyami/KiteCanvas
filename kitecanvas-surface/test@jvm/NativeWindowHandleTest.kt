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
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.extension.ExtendWith

/** The native window handle of the AWT host. The tests with a window skip on a headless JVM. */
@ExtendWith(ScreenLock::class)
class NativeWindowHandleTest {

    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun settle() {
        repeat(8) {
            Thread.sleep(100)
            EventQueue.invokeAndWait {}
        }
    }

    /** Gets the handle in each onSurfaceReady and fills the window through it. */
    private class Filling(private val rgb: Int) : SurfaceClient<Canvas> {
        val events = mutableListOf<String>()
        val handles = mutableListOf<NativeWindowHandle>()
        override fun onSurfaceReady(surface: Canvas, widthPx: Int, heightPx: Int) {
            events += "ready"
            handles += surface.nativeWindowHandle()
            assertEquals(NativeBridge.OK, NativeBridge.fillForTest(surface, rgb))
            // Like a real renderer, fill again after each paint: on X11 and Windows a paint clears the window.
            (surface as KiteSurfaceCanvas).onPaint = { NativeBridge.fillForTest(surface, rgb) }
        }
        override fun onSurfaceResized(surface: Canvas, widthPx: Int, heightPx: Int) {
            assertEquals(NativeBridge.OK, NativeBridge.fillForTest(surface, rgb))
        }
        override fun onSurfaceGone(surface: Canvas) {
            events += "gone"
            (surface as KiteSurfaceCanvas).onPaint = null
        }
    }

    private fun colorAt(canvas: Canvas, x: Int, y: Int): Color {
        val origin = onEdt { canvas.locationOnScreen }
        return Robot().getPixelColor(origin.x + x, origin.y + y)
    }

    private fun assertBlue(color: Color, where: String) {
        assertTrue(color.blue > 180 && color.red < 90 && color.green < 90, "$where shows $color, not blue")
    }

    @Test
    fun theLibraryOfThisSystemLoadsAndAnswers() {
        NativeBridge.load()
        assertEquals(1, NativeBridge.ping())
    }

    @Test
    fun aClientFillsTheWindowThroughItsHandle() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val client = Filling(0x0000FF)
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = client } }
        val frame = onEdt {
            Frame("NativeWindowHandleTest").apply {
                isUndecorated = true
                add(canvas)
                setBounds(120, 120, 200, 120)
                isVisible = true
            }
        }
        try {
            settle()
            val handle = client.handles.single()
            when {
                NativeBridge.platform!!.startsWith("macos") -> assertIs<NativeWindowHandle.MacLayerHost>(handle)
                NativeBridge.platform!!.startsWith("windows") -> assertNotEquals(0L, assertIs<NativeWindowHandle.Win32>(handle).hwnd)
                else -> {
                    val x11 = assertIs<NativeWindowHandle.X11>(handle)
                    assertNotEquals(0L, x11.window)
                    assertNotEquals(0L, x11.display)
                }
            }
            assertBlue(colorAt(canvas, 100, 60), "the canvas")

            // The fill, or on macOS the layer, covers the new area after a resize.
            onEdt { frame.setBounds(120, 120, 320, 200) }
            settle()
            assertBlue(colorAt(canvas, 280, 170), "the grown canvas")
        } finally {
            onEdt { frame.dispose() }
        }
    }

    @Test
    fun aCanvasThatLeavesItsWindowAndComesBackGetsANewHandle() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val client = Filling(0x0000FF)
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = client } }
        val frame = onEdt {
            Frame("NativeWindowHandleTest").apply {
                isUndecorated = true
                add(canvas)
                setBounds(140, 140, 200, 120)
                isVisible = true
            }
        }
        try {
            settle()
            onEdt {
                frame.remove(canvas)
                frame.validate()
            }
            settle()
            onEdt {
                frame.add(canvas)
                frame.validate()
            }
            settle()
            assertEquals(listOf("ready", "gone", "ready"), client.events)
            assertEquals(2, client.handles.size)
            assertBlue(colorAt(canvas, 100, 60), "the canvas after it came back")
        } finally {
            onEdt { frame.dispose() }
        }
    }

    @Test
    fun aCanvasWithNoNativeWindowGivesAClearError() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val canvas = Canvas()
        val error = runCatching { onEdt { canvas.nativeWindowHandle().also { if (it is NativeWindowHandle.MacLayerHost) it.removeLayer() } } }
            .exceptionOrNull()
        assertIs<IllegalStateException>(error)
        assertTrue("drawing surface" in error.message.orEmpty(), error.message)
    }
}
