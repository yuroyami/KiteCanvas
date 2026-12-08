/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.get
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.useContents
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.IOSurface.IOSurfaceGetBaseAddress
import platform.IOSurface.IOSurfaceGetBytesPerRow
import platform.IOSurface.IOSurfaceGetHeight
import platform.IOSurface.IOSurfaceLock
import platform.IOSurface.IOSurfaceRef
import platform.IOSurface.IOSurfaceUnlock
import platform.IOSurface.kIOSurfaceLockReadOnly
import platform.OpenGL3.GL_COLOR_BUFFER_BIT
import platform.OpenGL3.GL_FRAMEBUFFER
import platform.OpenGL3.GL_SCISSOR_TEST
import platform.OpenGL3.glBindFramebuffer
import platform.OpenGL3.glClear
import platform.OpenGL3.glClearColor
import platform.OpenGL3.glDisable
import platform.OpenGL3.glEnable
import platform.OpenGL3.glScissor
import platform.OpenGL3.glViewport
import kotlin.concurrent.AtomicInt
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The AppKit GL host in an offscreen window. */
@OptIn(ExperimentalForeignApi::class)
class KiteGlNSViewTest {

    /** Clears the top half red and the bottom half blue, in GL coordinates. */
    private class HalfClient : GlSurfaceClient {
        val events = mutableListOf<String>()
        val draws = AtomicInt(0)
        override fun onContextReady(surface: GlSurface) {
            events += "ready ${surface.widthPx}x${surface.heightPx} ${surface.api} ${surface.majorVersion}"
            surface.requestFrame()
        }
        override fun onSurfaceResized(surface: GlSurface) {
            events += "resized ${surface.widthPx}x${surface.heightPx}"
            surface.requestFrame()
        }
        override fun onDrawFrame(surface: GlSurface): Boolean {
            glBindFramebuffer(GL_FRAMEBUFFER.toUInt(), surface.framebuffer.toUInt())
            glViewport(0, 0, surface.widthPx, surface.heightPx)
            glEnable(GL_SCISSOR_TEST.toUInt())
            glScissor(0, surface.heightPx / 2, surface.widthPx, surface.heightPx - surface.heightPx / 2)
            glClearColor(1f, 0f, 0f, 1f)
            glClear(GL_COLOR_BUFFER_BIT.toUInt())
            glScissor(0, 0, surface.widthPx, surface.heightPx / 2)
            glClearColor(0f, 0f, 1f, 1f)
            glClear(GL_COLOR_BUFFER_BIT.toUInt())
            glDisable(GL_SCISSOR_TEST.toUInt())
            draws.incrementAndGet()
            return true
        }
        override fun onContextLost() {
            events += "lost"
        }
    }

    private fun offscreenWindow(): NSWindow {
        NSApplication.sharedApplication
        return NSWindow(
            contentRect = CGRectMake(-10_000.0, -10_000.0, 100.0, 60.0),
            styleMask = NSWindowStyleMaskBorderless,
            backing = NSBackingStoreBuffered,
            defer = false,
        ).also { it.releasedWhenClosed = false }
    }

    /** Runs the main run loop until [done] or five seconds pass. */
    private fun runUntil(done: () -> Boolean) {
        repeat(100) {
            if (done()) return
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
        }
    }

    /** The BGRA bytes of memory row [row] (0 is the first row in memory), first pixel. */
    private fun pixel(surface: IOSurfaceRef, row: Int): List<Int> {
        IOSurfaceLock(surface, kIOSurfaceLockReadOnly, null)
        try {
            val base = IOSurfaceGetBaseAddress(surface)!!.reinterpret<UByteVar>()
            val offset = row * IOSurfaceGetBytesPerRow(surface).toInt() + 4
            return (0 until 4).map { base[offset + it].toInt() }
        } finally {
            IOSurfaceUnlock(surface, kIOSurfaceLockReadOnly, null)
        }
    }

    /** A virtual machine, such as a macOS CI runner, can have no OpenGL. kotlin.test has no skip, so the test returns. */
    private fun hasNoGl(client: HalfClient, window: NSWindow): Boolean {
        if (client.events.any { it.startsWith("ready") }) return false
        println("skipped: no OpenGL context on this machine")
        window.close()
        return true
    }

    @Test
    fun aClientClearShowsInTheLayerWithTheGlOriginAtTheBottom() {
        val window = offscreenWindow()
        val view = KiteGlNSView()
        val client = HalfClient()
        view.client = client
        window.contentView = view
        val scale = window.backingScaleFactor
        runUntil { view.frameLayerForTest.contents != null }
        if (hasNoGl(client, window)) return

        val contents = view.frameLayerForTest.contents
        assertTrue(contents != null, "a frame shows in the layer")
        val surface: IOSurfaceRef = interpretCPointer(contents.objcPtr())!!
        val height = IOSurfaceGetHeight(surface).toInt()
        assertEquals((60 * scale).roundToInt(), height)
        // GL row 0 is the bottom, and it is memory row 0. The layer flips the image to show it upright.
        assertEquals(listOf(255, 0, 0, 255), pixel(surface, 1), "memory row 1 is the bottom: blue")
        assertEquals(listOf(0, 0, 255, 255), pixel(surface, height - 2), "the last memory row is the top: red")
        assertEquals(-1.0, view.frameLayerForTest.affineTransform().useContents { d })

        window.close()
        assertEquals(listOf("ready ${(100 * scale).roundToInt()}x${(60 * scale).roundToInt()} OpenGl ${client.events.first().split(' ')[3]}", "lost"), client.events)
    }

    @Test
    fun aWindowResizeGivesOneResizeAtTheNewPixelSize() {
        val window = offscreenWindow()
        val view = KiteGlNSView()
        val client = HalfClient()
        view.client = client
        window.contentView = view
        val scale = window.backingScaleFactor
        runUntil { client.draws.value >= 1 }
        if (hasNoGl(client, window)) return

        window.setContentSize(CGSizeMake(180.0, 90.0))
        runUntil { client.draws.value >= 2 }
        window.close()

        val resizes = client.events.filter { it.startsWith("resized") }
        assertEquals(listOf("resized ${(180 * scale).roundToInt()}x${(90 * scale).roundToInt()}"), resizes)
        assertEquals("lost", client.events.last())
    }
}
