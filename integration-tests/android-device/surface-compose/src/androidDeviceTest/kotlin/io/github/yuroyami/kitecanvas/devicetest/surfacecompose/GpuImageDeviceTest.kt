/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surfacecompose

import android.graphics.Color
import android.opengl.GLES20
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import io.github.yuroyami.kitecanvas.surface.compose.GpuImage
import io.github.yuroyami.kitecanvas.surface.compose.GpuImageView
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** GpuImage in a Compose activity on a real device, from API 31. */
@RunWith(AndroidJUnit4::class)
class GpuImageDeviceTest {

    /** Fills each frame with red and blue in turn, and asks for the next frame at once. */
    private class Alternating : GlSurfaceClient {
        val frames = AtomicInteger()
        override fun onContextReady(surface: GlSurface) = surface.requestFrame()
        override fun onSurfaceResized(surface: GlSurface) = surface.requestFrame()
        override fun onDrawFrame(surface: GlSurface): Boolean {
            val red = frames.getAndIncrement() % 2 == 0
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
        assumeTrue(Build.VERSION.SDK_INT >= 31)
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
            assertTrue(client.frames.get() > 60, "only ${client.frames.get()} frames")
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
}
