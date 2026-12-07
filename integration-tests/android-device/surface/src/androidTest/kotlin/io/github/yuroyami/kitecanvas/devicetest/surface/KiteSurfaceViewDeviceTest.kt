/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surface

import android.content.pm.ActivityInfo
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The Android host on a real device, for both kinds of surface. */
@RunWith(AndroidJUnit4::class)
class KiteSurfaceViewDeviceTest {

    private val fill = Color.rgb(0x20, 0xC0, 0x60)

    /** Fills each surface with [colour] from a thread of its own until that surface goes. */
    private class DrawingClient(private val colour: Int) : SurfaceClient<Surface> {
        val ready = AtomicInteger()
        val gone = AtomicInteger()
        @Volatile var size = 0 to 0
        @Volatile var firstFrame = CountDownLatch(1)
        private val drawers = HashMap<Surface, Drawer>()

        private inner class Drawer(private val surface: Surface) : Thread() {
            @Volatile var running = true
            override fun run() {
                while (running) {
                    val canvas = try { surface.lockCanvas(null) } catch (e: Exception) { break }
                    canvas.drawColor(colour)
                    surface.unlockCanvasAndPost(canvas)
                    firstFrame.countDown()
                }
            }
        }

        override fun onSurfaceReady(surface: Surface, widthPx: Int, heightPx: Int) {
            ready.incrementAndGet()
            size = widthPx to heightPx
            drawers[surface] = Drawer(surface).also { it.start() }
        }

        override fun onSurfaceResized(surface: Surface, widthPx: Int, heightPx: Int) {
            size = widthPx to heightPx
        }

        // Returns only after the drawing thread of this surface has stopped.
        override fun onSurfaceGone(surface: Surface) {
            gone.incrementAndGet()
            drawers.remove(surface)?.let { it.running = false; it.join() }
        }
    }

    private fun show(kind: SurfaceKind, client: SurfaceClient<Surface>): Pair<ActivityScenario<ComponentActivity>, () -> KiteSurfaceView> {
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        var view: KiteSurfaceView? = null
        scenario.onActivity { activity ->
            view = KiteSurfaceView(activity, kind).also { it.client = client }
            activity.setContentView(view)
        }
        return scenario to { view!! }
    }

    private fun rotations(kind: SurfaceKind) {
        val client = DrawingClient(fill)
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity { it.setContentView(KiteSurfaceView(it, kind).also { v -> v.client = client }) }
        repeat(20) { k ->
            client.firstFrame = CountDownLatch(1)
            scenario.onActivity { activity ->
                activity.requestedOrientation = if (k % 2 == 0) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            // The activity is made again: give the new view the client.
            scenario.onActivity { it.setContentView(KiteSurfaceView(it, kind).also { v -> v.client = client }) }
            assertTrue(client.firstFrame.await(5, TimeUnit.SECONDS), "no frame after rotation ${k + 1}")
        }
        scenario.close()
        assertEquals(client.ready.get(), client.gone.get(), "each ready surface went")
        assertTrue(client.ready.get() >= 20, "the client got ${client.ready.get()} surfaces")
    }

    @Test
    fun twentyRotationsWhileDrawingOverlay() = rotations(SurfaceKind.Overlay)

    @Test
    fun twentyRotationsWhileDrawingTexture() = rotations(SurfaceKind.Texture)

    private fun readback(kind: SurfaceKind) {
        var shown: Surface? = null
        val client = DrawingClient(fill)
        val recorder = object : SurfaceClient<Surface> by client {
            override fun onSurfaceReady(surface: Surface, widthPx: Int, heightPx: Int) {
                shown = surface
                client.onSurfaceReady(surface, widthPx, heightPx)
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
                val near = abs(Color.red(p) - Color.red(fill)) <= 2 && abs(Color.green(p) - Color.green(fill)) <= 2 && abs(Color.blue(p) - Color.blue(fill)) <= 2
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
