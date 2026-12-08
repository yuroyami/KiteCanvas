/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalAtomicApi::class)

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIWindow
import platform.gles3.GL_COLOR_BUFFER_BIT
import platform.gles3.GL_FRAMEBUFFER
import platform.gles3.GL_RGBA
import platform.gles3.GL_UNSIGNED_BYTE
import platform.gles3.glBindFramebuffer
import platform.gles3.glClear
import platform.gles3.glClearColor
import platform.gles3.glReadPixels
import platform.gles3.glViewport
import platform.posix.usleep
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.plusAssign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The OpenGL ES host of UIKit in a window. These tests need an iOS or tvOS simulator. */
@OptIn(ExperimentalForeignApi::class)
class KiteGlUIViewTest {

    /** Clears each frame to green, reads the middle pixel back, and asks for the next frame. */
    private class Clearing(private val continuous: Boolean) : GlSurfaceClient {
        val ready = AtomicInt(0)
        val lost = AtomicInt(0)
        val frames = AtomicInt(0)
        val middle = AtomicInt(0)

        override fun onContextReady(surface: GlSurface) {
            ready += 1
            surface.requestFrame()
        }

        override fun onSurfaceResized(surface: GlSurface) = surface.requestFrame()

        override fun onDrawFrame(surface: GlSurface): Boolean {
            glBindFramebuffer(GL_FRAMEBUFFER.toUInt(), surface.framebuffer.toUInt())
            glViewport(0, 0, surface.widthPx, surface.heightPx)
            glClearColor(0f, 1f, 0f, 1f)
            glClear(GL_COLOR_BUFFER_BIT.toUInt())
            memScoped {
                val pixel = allocArray<UByteVar>(4)
                glReadPixels(surface.widthPx / 2, surface.heightPx / 2, 1, 1, GL_RGBA.toUInt(), GL_UNSIGNED_BYTE.toUInt(), pixel)
                middle.store((pixel[0].toInt() shl 16) or (pixel[1].toInt() shl 8) or pixel[2].toInt())
            }
            frames += 1
            if (continuous) surface.requestFrame()
            return true
        }

        override fun onContextLost() {
            lost += 1
        }
    }

    private fun awaitTrue(what: String, condition: () -> Boolean) {
        repeat(500) {
            if (condition()) return
            usleep(10_000u)
        }
        assertTrue(condition(), what)
    }

    private fun show(client: GlSurfaceClient): Pair<UIWindow, KiteGlUIView> {
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 64.0, 64.0))
        val view = KiteGlUIView()
        view.client = client
        view.setFrame(CGRectMake(0.0, 0.0, 32.0, 32.0))
        window.addSubview(view)
        view.layoutIfNeeded()
        return window to view
    }

    @Test
    fun aClearReadsBackGreen() {
        val client = Clearing(continuous = false)
        val (_, view) = show(client)
        awaitTrue("no frame") { client.frames.load() > 0 }
        assertEquals(0x00FF00, client.middle.load())
        assertEquals(GlApi.OpenGlEs, view.loopForTest?.api)
        view.removeFromSuperview()
        assertEquals(1, client.ready.load())
        assertEquals(1, client.lost.load())
    }

    @Test
    fun theBackgroundStopsDrawsAndTheForegroundStartsThem() {
        val client = Clearing(continuous = true)
        val (_, view) = show(client)
        awaitTrue("no frame") { client.frames.load() > 0 }
        val center = NSNotificationCenter.defaultCenter
        repeat(3) {
            center.postNotificationName(UIApplicationDidEnterBackgroundNotification, null)
            // The post returns after the pause, so no draw runs from here on.
            val stopped = client.frames.load()
            usleep(100_000u)
            assertEquals(stopped, client.frames.load(), "a draw ran in the background")
            center.postNotificationName(UIApplicationWillEnterForegroundNotification, null)
            awaitTrue("no draw in the foreground") { client.frames.load() > stopped }
        }
        view.removeFromSuperview()
        assertEquals(1, client.lost.load())
    }
}
