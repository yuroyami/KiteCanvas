/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Frame
import java.awt.GridLayout
import java.awt.Panel
import java.awt.Robot
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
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
    private open class HalfClient : GlSurfaceClient {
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
        override fun onContextGone(surface: GlSurface, isCurrent: Boolean) {
            events += "gone"
        }
        override fun onContextFailed(cause: Throwable) {
            events += "failed ${cause.message}"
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
        assertEquals("gone", client.events.last())
    }

    private fun showGl(decorated: Boolean = false, build: Frame.() -> Unit): Frame = onEdt {
        Frame("AwtGlClientTest").apply {
            isUndecorated = !decorated
            build()
            isVisible = true
        }
    }

    // A canvas that does not start at the corner of its window, in a window with a title bar.
    @Test
    fun aCanvasInsideAPanelShowsItsFramesInItsOwnPlace() {
        assumeTrue(AwtGlClient.isSupported(), "no OpenGL context for AWT here")
        val client = HalfClient()
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = AwtGlClient(client) } }
        val toolbar = Panel().apply { background = Color.GREEN; preferredSize = Dimension(10, 60) }
        val side = Panel().apply { background = Color.GREEN; preferredSize = Dimension(50, 10) }
        val frame = showGl(decorated = true) {
            layout = BorderLayout()
            add(toolbar, BorderLayout.NORTH)
            add(Panel(BorderLayout()).apply {
                add(side, BorderLayout.WEST)
                add(canvas, BorderLayout.CENTER)
            }, BorderLayout.CENTER)
            setBounds(180, 180, 320, 280)
        }
        try {
            settle()
            assumeTrue(client.events.any { it.startsWith("ready ") }, "no OpenGL context on this machine")
            fun check(what: String) {
                val (w, h) = onEdt { canvas.width to canvas.height }
                val top = colorWhen(canvas, 6, 6, red)
                val bottom = colorWhen(canvas, w - 12, h - 12, blue)
                assertTrue(red(top), "$what: the top left of the canvas shows $top, not red")
                assertTrue(blue(bottom), "$what: the bottom right of the canvas shows $bottom, not blue")
                val over = colorAt(canvas, 6, -20)
                assertTrue(over.green > 180 && over.red < 120 && over.blue < 120, "$what: the toolbar shows $over, not green")
            }
            check("first")
            onEdt { frame.setSize(320, 360); frame.validate() }
            settle()
            check("after the window grew")
            onEdt { toolbar.preferredSize = Dimension(10, 100); toolbar.invalidate(); frame.validate() }
            settle()
            check("after the toolbar grew")
        } finally {
            onEdt { frame.dispose() }
        }
    }

    @Test
    fun oneClientOnTwoCanvasesDrawsOnTheNewestOnly() {
        assumeTrue(AwtGlClient.isSupported(), "no OpenGL context for AWT here")
        val client = HalfClient()
        val gl = AwtGlClient(client)
        val (first, second) = onEdt { KiteSurfaceCanvas() to KiteSurfaceCanvas() }
        val frame = showGl {
            layout = GridLayout(1, 2)
            add(first)
            add(second)
            setBounds(180, 180, 300, 120)
        }
        try {
            settle()
            onEdt { first.client = gl }
            settle()
            assumeTrue(client.events.any { it.startsWith("ready ") }, "no OpenGL context on this machine")
            onEdt { second.client = gl }
            settle()
            val states = client.events.map { it.substringBefore(' ') }.filter { it == "ready" || it == "gone" }
            assertEquals(listOf("ready", "gone", "ready"), states)
            onEdt { first.client = null }
            settle()
            assertEquals("ready", client.events.map { it.substringBefore(' ') }.last { it == "ready" || it == "gone" })
            val top = colorWhen(second, 40, 10, red)
            assertTrue(red(top), "the second canvas shows $top, not red")
        } finally {
            onEdt { frame.dispose() }
        }
        assertEquals("gone", client.events.last())
    }

    // The JDK crashed on a layer that was removed and set again on the same canvas.
    @Test
    fun aCanvasThatChangesItsGlClientManyTimesKeepsDrawing() {
        assumeTrue(AwtGlClient.isSupported(), "no OpenGL context for AWT here")
        val canvas = onEdt { KiteSurfaceCanvas() }
        val frame = showGl {
            add(canvas)
            setBounds(180, 180, 200, 120)
        }
        try {
            settle()
            repeat(20) { round ->
                onEdt { canvas.client = AwtGlClient(HalfClient()) }
                Thread.sleep(30)
                onEdt { canvas.client = null }
                onEdt { frame.setSize(200 + round % 3, 120) ; frame.validate() }
            }
            val last = HalfClient()
            onEdt { canvas.client = AwtGlClient(last) }
            settle()
            assumeTrue(last.events.any { it.startsWith("ready ") }, "no OpenGL context on this machine")
            val top = colorWhen(canvas, 100, 10, red)
            assertTrue(red(top), "the canvas shows $top, not red")
        } finally {
            onEdt { frame.dispose() }
        }
    }

    @Test
    fun aClientThatAsksForAFrameInEachDrawFollowsTheDisplay() {
        assumeTrue(NativeBridge.platform.orEmpty().startsWith("macos") && AwtGlClient.isSupported(), "only macOS draws with no swap interval")
        val draws = AtomicInteger()
        val client = object : HalfClient() {
            override fun onDrawFrame(surface: GlSurface): Boolean {
                draws.incrementAndGet()
                surface.requestFrame()
                return true
            }
        }
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = AwtGlClient(client) } }
        val frame = showGl {
            add(canvas)
            setBounds(180, 180, 200, 120)
        }
        try {
            settle()
            assumeTrue(client.events.any { it.startsWith("ready ") }, "no OpenGL context on this machine")
            val before = draws.get()
            Thread.sleep(1000)
            val rate = draws.get() - before
            println("AwtGlClient: $rate draws in one second")
            assertTrue(rate in 5..260, "$rate draws in one second")
        } finally {
            onEdt { frame.dispose() }
        }
    }

    @Test
    fun theDepthBufferIsThereOnlyWhenTheClientAsksForIt() {
        assumeTrue(AwtGlClient.isSupported(), "no OpenGL context for AWT here")
        val none = depthAndStencil(GlOptions())
        val both = depthAndStencil(GlOptions(depthBits = 24, stencilBits = 8))
        assumeTrue(none != null && both != null, "no OpenGL context on this machine")
        assertEquals(24 to 8, both)
        if (NativeBridge.platform.orEmpty().startsWith("macos")) assertEquals(0 to 0, none)
    }

    private fun depthAndStencil(options: GlOptions): Pair<Int, Int>? {
        var bits: Pair<Int, Int>? = null
        val client = object : HalfClient() {
            override fun onContextReady(surface: GlSurface) {
                bits = surface.depthBits to surface.stencilBits
            }
        }
        val canvas = onEdt { KiteSurfaceCanvas().also { it.client = AwtGlClient(client, options) } }
        val frame = showGl {
            add(canvas)
            setBounds(180, 180, 200, 120)
        }
        settle()
        onEdt { frame.dispose() }
        return bits
    }
}
