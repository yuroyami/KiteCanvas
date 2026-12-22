/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surface

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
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

/** The Android host on a real device, for both kinds of surface. */
@RunWith(AndroidJUnit4::class)
class KiteSurfaceViewDeviceTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    private val fill = Color.rgb(0x20, 0xC0, 0x60)

    /** Fills each surface with [colour] from a thread of its own until that surface goes. */
    private class DrawingClient(private val colour: Int) : SurfaceClient {
        val ready = AtomicInteger()
        val gone = AtomicInteger()
        @Volatile var size = 0 to 0
        @Volatile var firstFrame = CountDownLatch(1)
        private val drawers = HashMap<Surface, Drawer>()
        private val frameOf = ConcurrentHashMap<Int, CountDownLatch>()

        /** Counts down after the first frame on the surface of ready call number [generation], from 1. */
        fun frameLatch(generation: Int): CountDownLatch = frameOf.computeIfAbsent(generation) { CountDownLatch(1) }

        private inner class Drawer(private val surface: Surface, private val generation: Int) : Thread() {
            @Volatile var running = true
            override fun run() {
                while (running) {
                    val canvas = try { surface.lockCanvas(null) } catch (e: Exception) { break }
                    canvas.drawColor(colour)
                    // The platform can release the surface between the lock and the post, as in a rotation.
                    try { surface.unlockCanvasAndPost(canvas) } catch (e: Exception) { break }
                    firstFrame.countDown()
                    frameLatch(generation).countDown()
                }
            }
        }

        override fun onSurfaceReady(surface: Surface, size: SurfaceSize) {
            val generation = ready.incrementAndGet()
            this.size = size.widthPx to size.heightPx
            drawers[surface] = Drawer(surface, generation).also { it.start() }
        }

        override fun onSurfaceResized(surface: Surface, size: SurfaceSize) {
            this.size = size.widthPx to size.heightPx
        }

        // Returns only after the drawing thread of this surface has stopped.
        override fun onSurfaceGone(surface: Surface) {
            gone.incrementAndGet()
            drawers.remove(surface)?.let { it.running = false; it.join() }
        }
    }

    private fun show(kind: SurfaceKind, client: SurfaceClient): Pair<ActivityScenario<ComponentActivity>, () -> KiteSurfaceView> {
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        var view: KiteSurfaceView? = null
        scenario.onActivity { activity ->
            view = KiteSurfaceView(activity, kind).also { it.client = client }
            activity.setContentView(view)
        }
        return scenario to { view!! }
    }

    private fun awaitReady(client: DrawingClient, count: Int) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (client.ready.get() < count) {
            assertTrue(System.nanoTime() < end, "the client got ${client.ready.get()} surfaces, not $count")
            Thread.sleep(20)
        }
    }

    private fun rotations(kind: SurfaceKind) {
        val client = DrawingClient(fill)
        SurfaceTestActivity.kind = kind
        SurfaceTestActivity.client = client
        val scenario = ActivityScenario.launch(SurfaceTestActivity::class.java)
        try {
            awaitReady(client, 1)
            assertTrue(client.frameLatch(1).await(5, TimeUnit.SECONDS), "no frame on the first surface")
            repeat(20) { k ->
                val before = client.ready.get()
                scenario.onActivity { activity ->
                    val landscape = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                    activity.requestedOrientation =
                        if (landscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
                // The relaunched activity makes a new view, so a new surface comes. A frame must show on the newest one.
                awaitReady(client, before + 1)
                var newest = client.ready.get()
                while (!client.frameLatch(newest).await(5, TimeUnit.SECONDS)) {
                    assertTrue(client.ready.get() != newest, "no frame on the new surface after rotation ${k + 1}")
                    newest = client.ready.get()
                }
            }
        } finally {
            scenario.close()
            SurfaceTestActivity.client = null
        }
        // The window can detach a TextureView after close returns, so the last gone call can come a little later.
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (client.gone.get() < client.ready.get() && System.nanoTime() < end) Thread.sleep(20)
        assertEquals(client.ready.get(), client.gone.get(), "each ready surface went")
        assertTrue(client.ready.get() >= 21, "the client got ${client.ready.get()} surfaces")
    }

    @Test
    fun twentyRotationsWhileDrawingOverlay() = rotations(SurfaceKind.Overlay)

    @Test
    fun twentyRotationsWhileDrawingTexture() = rotations(SurfaceKind.Texture)

    private fun readback(kind: SurfaceKind) {
        var shown: Surface? = null
        val client = DrawingClient(fill)
        val recorder = object : SurfaceClient by client {
            override fun onSurfaceReady(surface: Surface, size: SurfaceSize) {
                shown = surface
                client.onSurfaceReady(surface, size)
            }
        }
        val (scenario, _) = show(kind, recorder)
        try {
            assertTrue(client.firstFrame.await(5, TimeUnit.SECONDS), "no frame")
            Thread.sleep(300)
            val (w, h) = client.size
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
                // The emulator composes an overlay with a colour error of up to 3.
                val near = abs(Color.red(p) - Color.red(fill)) <= 4 && abs(Color.green(p) - Color.green(fill)) <= 4 && abs(Color.blue(p) - Color.blue(fill)) <= 4
                assertTrue(near, "pixel $x,$y is ${Integer.toHexString(p)} at the reported size ${w}x$h")
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun aFillReadsBackAtTheReportedSizeOverlay() = readback(SurfaceKind.Overlay)

    @Test
    fun aFillReadsBackAtTheReportedSizeTexture() = readback(SurfaceKind.Texture)

    @Test
    fun aClientSwapGivesOneGoneAndOneReady() {
        val first = DrawingClient(fill)
        val second = DrawingClient(Color.BLUE)
        val (scenario, view) = show(SurfaceKind.Overlay, first)
        try {
            assertTrue(first.firstFrame.await(5, TimeUnit.SECONDS))
            scenario.onActivity { view().client = second }
            assertTrue(second.firstFrame.await(5, TimeUnit.SECONDS))
            assertEquals(1, first.ready.get())
            assertEquals(1, first.gone.get())
            assertEquals(1, second.ready.get())
            assertEquals(0, second.gone.get())
        } finally {
            scenario.close()
        }
    }
}
