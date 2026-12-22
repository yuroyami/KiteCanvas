/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surfacepixels

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.PixelCopy
import android.view.Surface
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import io.github.yuroyami.kitecanvas.surface.pixels.FramePattern
import io.github.yuroyami.kitecanvas.surface.pixels.FrameScale
import io.github.yuroyami.kitecanvas.surface.pixels.PixelSurfaceClient
import io.github.yuroyami.kitecanvas.surface.pixels.placeFrame
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/** The pixel client on a real device, for both kinds of surface. */
@RunWith(AndroidJUnit4::class)
class PixelSurfaceClientDeviceTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    /** Records the newest surface and its size, then hands each call to [target]. */
    private class Spy(private val target: SurfaceClient) : SurfaceClient by target {
        @Volatile var surface: Surface? = null
        @Volatile var size = 0 to 0
        val ready = AtomicInteger()
        val gone = AtomicInteger()
        override fun onSurfaceReady(surface: Surface, size: SurfaceSize) {
            this.surface = surface
            this.size = size.widthPx to size.heightPx
            ready.incrementAndGet()
            target.onSurfaceReady(surface, size)
        }
        override fun onSurfaceResized(surface: Surface, size: SurfaceSize) {
            this.size = size.widthPx to size.heightPx
            target.onSurfaceResized(surface, size)
        }
        override fun onSurfaceGone(surface: Surface) {
            gone.incrementAndGet()
            target.onSurfaceGone(surface)
        }
    }

    private fun show(kind: SurfaceKind, client: SurfaceClient): Pair<ActivityScenario<ComponentActivity>, () -> KiteSurfaceView> {
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        var view: KiteSurfaceView? = null
        scenario.onActivity { activity ->
            view = KiteSurfaceView(activity, kind).also { it.client = client }
            activity.setContentView(FrameLayout(activity).apply { addView(view) })
        }
        return scenario to { view!! }
    }

    private fun awaitReady(spy: Spy, count: Int) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (spy.ready.get() < count) {
            assertTrue(SystemClock.uptimeMillis() < end, "the client got ${spy.ready.get()} surfaces, not $count")
            Thread.sleep(20)
        }
    }

    private fun readback(kind: SurfaceKind) {
        val client = PixelSurfaceClient(FrameScale.Fit)
        val spy = Spy(client)
        val pattern = FramePattern.create()
        client.write(pattern)
        val (scenario, _) = show(kind, spy)
        try {
            awaitReady(spy, 1)
            Thread.sleep(300)
            val (w, h) = spy.size
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val handler = HandlerThread("readback").also { it.start() }
            // An overlay can report no frame on a slow emulator: ERROR_SOURCE_NO_DATA. Write the frame again, like
            // a decoder does, and try again.
            var result = -1
            val end = SystemClock.uptimeMillis() + 5_000
            do {
                if (result != -1) {
                    client.write(pattern)
                    Thread.sleep(100)
                }
                val done = CountDownLatch(1)
                PixelCopy.request(spy.surface!!, bitmap, { result = it; done.countDown() }, Handler(handler.looper))
                assertTrue(done.await(5, TimeUnit.SECONDS))
            } while (result == PixelCopy.ERROR_SOURCE_NO_DATA && SystemClock.uptimeMillis() < end)
            handler.quitSafely()
            assertEquals(PixelCopy.SUCCESS, result)
            val place = placeFrame(FramePattern.WIDTH, FramePattern.HEIGHT, w.toDouble(), h.toDouble(), FrameScale.Fit)
            val bad = FramePattern.mismatches(place.width.toInt(), place.height.toInt(), tolerance = 4) { x, y ->
                bitmap.getPixel(place.left.toInt() + x, place.top.toInt() + y)
            }
            assertEquals(emptyList(), bad, "surface ${w}x$h")
        } finally {
            scenario.close()
            client.close()
        }
    }

    @Test
    fun theTestPatternReadsBackOverlay() = readback(SurfaceKind.Overlay)

    @Test
    fun theTestPatternReadsBackTexture() = readback(SurfaceKind.Texture)

    private fun comeAndGo(kind: SurfaceKind) {
        val client = PixelSurfaceClient(FrameScale.Fill)
        val spy = Spy(client)
        val (scenario, view) = show(kind, spy)
        val stop = AtomicBoolean(false)
        var failure: Throwable? = null
        val writer = thread {
            val pixels = FramePattern.create()
            try {
                while (!stop.get()) client.write(pixels)
            } catch (t: Throwable) {
                failure = t
            }
        }
        try {
            awaitReady(spy, 1)
            repeat(20) { k ->
                scenario.onActivity { (view().parent as FrameLayout).removeView(view()) }
                scenario.onActivity { activity -> (activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as FrameLayout).addView(view()) }
                awaitReady(spy, k + 2)
            }
        } finally {
            stop.set(true)
            writer.join()
            scenario.close()
            client.close()
        }
        failure?.let { throw it }
        // The window can detach a TextureView after close returns, so the last gone call can come a little later.
        val end = SystemClock.uptimeMillis() + 5_000
        while (spy.gone.get() < spy.ready.get() && SystemClock.uptimeMillis() < end) Thread.sleep(20)
        assertEquals(spy.ready.get(), spy.gone.get(), "each ready surface went")
    }

    @Test
    fun writesWhileTheSurfaceComesAndGoesTwentyTimesOverlay() = comeAndGo(SurfaceKind.Overlay)

    @Test
    fun writesWhileTheSurfaceComesAndGoesTwentyTimesTexture() = comeAndGo(SurfaceKind.Texture)

    @Test
    fun timeForOneFullHdWrite() {
        val client = PixelSurfaceClient()
        val spy = Spy(client)
        val (scenario, _) = show(SurfaceKind.Overlay, spy)
        try {
            awaitReady(spy, 1)
            val pixels = PixelBuffer.ofInts(IntArray(1920 * 1080) { -0x1000000 or it }, 1920, 1080, AlphaKind.Opaque)
            repeat(10) { client.write(pixels) }
            val runs = 60
            val start = System.nanoTime()
            repeat(runs) { client.write(pixels) }
            val ms = (System.nanoTime() - start) / 1e6 / runs
            println("PixelSurfaceClient Android: %.2f ms for each 1920x1080 write on a ${spy.size.first}x${spy.size.second} surface".format(ms))
        } finally {
            scenario.close()
            client.close()
        }
    }
}
