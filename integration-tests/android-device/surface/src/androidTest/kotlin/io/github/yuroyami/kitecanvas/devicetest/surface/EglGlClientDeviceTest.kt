/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surface

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.yuroyami.kitecanvas.surface.EglGlClient
import io.github.yuroyami.kitecanvas.surface.EglOffscreenGl
import io.github.yuroyami.kitecanvas.surface.GlApi
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/** The OpenGL ES host on a real device. */
@RunWith(AndroidJUnit4::class)
class EglGlClientDeviceTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    private val fill = Color.rgb(0x20, 0xC0, 0x60)

    /** Clears each frame to [colour] and asks for the next frame, until the context goes. */
    private class ClearingClient(private val colour: Int, private val continuous: Boolean) : GlSurfaceClient {
        val ready = AtomicInteger()
        val lost = AtomicInteger()
        val firstFrame = CountDownLatch(1)
        @Volatile var size = 0 to 0
        @Volatile var api: GlApi? = null
        @Volatile var readBack = 0
        private val frameOf = ConcurrentHashMap<Int, CountDownLatch>()

        /** Counts down after the first frame of context number [generation], from 1. */
        fun frameLatch(generation: Int): CountDownLatch = frameOf.computeIfAbsent(generation) { CountDownLatch(1) }

        override fun onContextReady(surface: GlSurface) {
            ready.incrementAndGet()
            api = surface.api
            size = surface.widthPx to surface.heightPx
            surface.requestFrame()
        }

        override fun onSurfaceResized(surface: GlSurface) {
            size = surface.widthPx to surface.heightPx
            surface.requestFrame()
        }

        override fun onDrawFrame(surface: GlSurface): Boolean {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, surface.framebuffer)
            GLES20.glViewport(0, 0, surface.widthPx, surface.heightPx)
            GLES20.glClearColor(Color.red(colour) / 255f, Color.green(colour) / 255f, Color.blue(colour) / 255f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            val pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(surface.widthPx / 2, surface.heightPx / 2, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixel)
            readBack = Color.rgb(pixel.get(0).toInt() and 0xFF, pixel.get(1).toInt() and 0xFF, pixel.get(2).toInt() and 0xFF)
            firstFrame.countDown()
            frameLatch(ready.get()).countDown()
            if (continuous) surface.requestFrame()
            return true
        }

        override fun onContextLost() {
            lost.incrementAndGet()
        }
    }

    private fun near(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) <= 2 && abs(Color.green(a) - Color.green(b)) <= 2 && abs(Color.blue(a) - Color.blue(b)) <= 2

    private fun awaitReady(client: ClearingClient, count: Int) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (client.ready.get() < count) {
            assertTrue(System.nanoTime() < end, "the client got ${client.ready.get()} contexts, not $count")
            Thread.sleep(20)
        }
    }

    @Test
    fun aClearReadsBackFromTheWindow() {
        val gl = ClearingClient(fill, continuous = false)
        var shown: Surface? = null
        val host = EglGlClient(gl)
        val recorder = object : SurfaceClient<Surface> by host {
            override fun onSurfaceReady(surface: Surface, widthPx: Int, heightPx: Int) {
                shown = surface
                host.onSurfaceReady(surface, widthPx, heightPx)
            }
        }
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            scenario.onActivity { it.setContentView(KiteSurfaceView(it, SurfaceKind.Overlay).also { v -> v.client = recorder }) }
            assertTrue(gl.firstFrame.await(5, TimeUnit.SECONDS), "no frame")
            assertEquals(GlApi.OpenGlEs, gl.api)
            Thread.sleep(300)
            val (w, h) = gl.size
            assertTrue(w > 0 && h > 0)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val done = CountDownLatch(1)
            var result = -1
            val handler = HandlerThread("readback").also { it.start() }
            PixelCopy.request(shown!!, bitmap, { result = it; done.countDown() }, Handler(handler.looper))
            assertTrue(done.await(5, TimeUnit.SECONDS))
            handler.quitSafely()
            assertEquals(PixelCopy.SUCCESS, result)
            for ((x, y) in listOf(0 to 0, w - 1 to h - 1, w / 2 to h / 2)) {
                val p = bitmap.getPixel(x, y)
                assertTrue(near(p, fill), "pixel $x,$y is ${Integer.toHexString(p)} at the reported size ${w}x$h")
            }
        } finally {
            scenario.close()
        }
        assertEquals(1, gl.ready.get())
        assertEquals(1, gl.lost.get())
    }

    @Test
    fun twentyRotationsWhileDrawing() {
        val gl = ClearingClient(fill, continuous = true)
        SurfaceTestActivity.kind = SurfaceKind.Overlay
        SurfaceTestActivity.client = EglGlClient(gl)
        val scenario = ActivityScenario.launch(SurfaceTestActivity::class.java)
        try {
            awaitReady(gl, 1)
            assertTrue(gl.frameLatch(1).await(5, TimeUnit.SECONDS), "no frame in the first context")
            repeat(20) { k ->
                val before = gl.ready.get()
                scenario.onActivity { activity ->
                    val landscape = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                    activity.requestedOrientation =
                        if (landscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
                awaitReady(gl, before + 1)
                var newest = gl.ready.get()
                while (!gl.frameLatch(newest).await(5, TimeUnit.SECONDS)) {
                    assertTrue(gl.ready.get() != newest, "no frame in the new context after rotation ${k + 1}")
                    newest = gl.ready.get()
                }
            }
        } finally {
            scenario.close()
            SurfaceTestActivity.client = null
        }
        assertEquals(gl.ready.get(), gl.lost.get(), "each context went")
        assertTrue(gl.ready.get() >= 21, "the client got ${gl.ready.get()} contexts")
    }

    @Test
    fun aClearReadsBackWithNoWindow() {
        val gl = ClearingClient(fill, continuous = false)
        val offscreen = EglOffscreenGl(gl, 64, 32)
        try {
            assertTrue(gl.firstFrame.await(5, TimeUnit.SECONDS), "no frame")
            assertEquals(64 to 32, gl.size)
            assertTrue(near(gl.readBack, fill), "the pbuffer reads ${Integer.toHexString(gl.readBack)}")
        } finally {
            offscreen.close()
        }
        assertEquals(1, gl.lost.get())
    }
}
