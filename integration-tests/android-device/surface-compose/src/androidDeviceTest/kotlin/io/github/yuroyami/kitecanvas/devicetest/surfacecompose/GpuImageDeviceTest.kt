/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surfacecompose

import android.graphics.Color
import android.opengl.GLES20
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import io.github.yuroyami.kitecanvas.surface.compose.GpuImage
import io.github.yuroyami.kitecanvas.surface.compose.GpuImageView
import io.github.yuroyami.kitecanvas.surface.compose.ReleaseGpuImageFrames
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/** GpuImage in a Compose activity on a real device: frames on the GPU from API 31, copied to CPU memory below. */
@RunWith(AndroidJUnit4::class)
class GpuImageDeviceTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    /** Fills each frame with red and blue in turn, and asks for the next frame at once. */
    private class Alternating : GlSurfaceClient {
        val frames = AtomicInteger()
        val contexts = AtomicInteger()
        @Volatile var drawnSize = ""
        override fun onContextReady(surface: GlSurface) {
            contexts.incrementAndGet()
            surface.requestFrame()
        }
        override fun onSurfaceResized(surface: GlSurface) = surface.requestFrame()
        override fun onDrawFrame(surface: GlSurface): Boolean {
            val red = frames.getAndIncrement() % 2 == 0
            drawnSize = "${surface.widthPx}x${surface.heightPx}"
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, surface.framebuffer)
            GLES20.glViewport(0, 0, surface.widthPx, surface.heightPx)
            GLES20.glClearColor(if (red) 1f else 0f, 0f, if (red) 0f else 1f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            surface.requestFrame()
            return true
        }
        override fun onContextLost() = Unit
    }

    private fun show(image: GpuImage): ActivityScenario<ComponentActivity> {
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity { it.setContent { GpuImageView(image, Modifier.size(200.dp)) } }
        return scenario
    }

    @Test
    fun everyScreenshotHoldsOneColourOnly() {
        val client = Alternating()
        val image = GpuImage(256, 256, client)
        val scenario = show(image)
        try {
            Thread.sleep(500)
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            var checked = 0
            repeat(20) {
                val shot = automation.takeScreenshot() ?: return@repeat
                // The view sits at the top left corner, 200 dp wide. Read a block inside it.
                val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
                val inside = (100 * density).toInt()
                val colours = HashSet<Int>()
                for (y in inside - 40 until inside + 40 step 8) for (x in inside - 40 until inside + 40 step 8) {
                    val p = shot.getPixel(x, y + (40 * density).toInt())
                    colours += if (Color.red(p) > 128) 1 else if (Color.blue(p) > 128) 2 else 3
                }
                assertTrue(colours.size == 1 && 3 !in colours, "a screenshot shows $colours (1 red, 2 blue, 3 other)")
                checked++
                Thread.sleep(37)
            }
            assertTrue(checked > 0, "no screenshot")
            // Frames follow the draws, and a slow emulator draws fewer than 60 per second.
            waitFor("60 frames") { client.frames.get() > 60 }
        } finally {
            scenario.close()
            image.close()
        }
    }

    @Test
    fun tenThousandFramesRunAndCloseReturns() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        val client = Alternating()
        val image = GpuImage(64, 64, client)
        val scenario = show(image)
        try {
            val end = System.nanoTime() + 300_000_000_000L
            while (client.frames.get() < 10_000) {
                assertTrue(System.nanoTime() < end, "only ${client.frames.get()} frames in five minutes")
                Thread.sleep(100)
            }
        } finally {
            scenario.close()
            image.close()
        }
    }

    @Test
    fun aResizeKeepsTheContextAndDrawsAtTheNewSize() {
        val client = Alternating()
        val image = GpuImage(64, 64, client)
        assertTrue(image.staysOnGpu == (Build.VERSION.SDK_INT >= 31), "staysOnGpu is ${image.staysOnGpu} on API ${Build.VERSION.SDK_INT}")
        val scenario = show(image)
        try {
            waitFor("ten frames") { client.frames.get() >= 10 }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { image.resize(128, 96) }
            val afterResize = client.frames.get()
            waitFor("ten frames at 128x96") { client.drawnSize == "128x96" && client.frames.get() >= afterResize + 10 }
            assertTrue(client.contexts.get() == 1, "the resize made ${client.contexts.get()} contexts")
            assertTrue(image.widthPx == 128 && image.heightPx == 96, "the image is ${image.widthPx}x${image.heightPx}")
        } finally {
            scenario.close()
            image.close()
        }
    }

    // A composable that draws newestFrame itself must keep getting frames once every buffer has been on screen.
    @Test
    fun anOwnDrawWithNewestFrameKeepsGettingFrames() {
        val client = Alternating()
        val image = GpuImage(64, 64, client)
        val drawn = AtomicInteger()
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity {
            it.setContent {
                val view = LocalView.current
                ReleaseGpuImageFrames(image)
                Canvas(Modifier.size(100.dp)) {
                    val frame = image.newestFrame(view.drawingTime) ?: return@Canvas
                    drawImage(frame)
                    drawn.incrementAndGet()
                }
            }
        }
        try {
            waitFor("200 frames") { client.frames.get() >= 200 }
            waitFor("100 draws") { drawn.get() >= 100 }
        } finally {
            scenario.close()
            image.close()
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            assertTrue(image.newestFrame(0L) == null, "a closed image still gives a frame")
        }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000L
        while (!condition()) {
            assertTrue(System.nanoTime() < end, "no $what in 20 seconds")
            Thread.sleep(20)
        }
    }
}
