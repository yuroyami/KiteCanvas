/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalKiteCanvasApi::class)

package io.github.yuroyami.kitecanvas.devicetest.compose

import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.compose.LiveImage
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.test.assertTrue
import kotlin.test.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/**
 * A LiveImage on screen under the real renderer, while a writer thread writes frames at full rate.
 *
 * Each frame has one colour. A screenshot of a drawn frame that shows two colours is a mix of two writes.
 */
@RunWith(AndroidJUnit4::class)
class LiveImageTearTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    private val size = 512
    private val screenshots = 60

    /** 16 opaque colours that differ in every channel by 16 steps or more. */
    private val colours = IntArray(16) { k -> -0x1000000 or ((k * 16 + 8) shl 16) or ((255 - k * 16) shl 8) or ((k * 37 + 64) and 0xFF) }

    @Test
    fun noDrawnFrameMixesTwoWrites() {
        val live = LiveImage(size, size, opaque = true)
        val frames = colours.map { colour -> PixelBuffer.ofInts(IntArray(size * size) { colour }, size, size, AlphaKind.Opaque) }
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        var content: View? = null
        scenario.onActivity { activity ->
            activity.setContent {
                Image(painter = live.painter, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            }
            content = activity.findViewById(android.R.id.content)
        }
        val running = AtomicBoolean(true)
        val writes = AtomicInteger(0)
        val writer = Thread {
            var k = 0
            while (running.get()) {
                live.write(frames[k])
                k = (k + 1) % frames.size
                writes.incrementAndGet()
            }
        }
        writer.start()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val seen = mutableSetOf<Int>()
        try {
            Thread.sleep(500)
            val view = content ?: fail("The activity has no content view")
            val origin = IntArray(2)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { view.getLocationOnScreen(origin) }
            // The middle half of the view. An edge-to-edge window draws under the system bars, and on
            // API 37 the old inset API reports less than the bars cover, so the check stays clear of every edge.
            val left = origin[0] + view.width / 4
            val top = origin[1] + view.height / 4
            val right = origin[0] + view.width * 3 / 4
            val bottom = origin[1] + view.height * 3 / 4
            // The first frame of the window can take seconds on an emulator. Until it is on screen, a
            // screenshot shows the starting window. The check starts once the screen shows a frame.
            val deadline = System.nanoTime() + 10_000_000_000L
            while (true) {
                val screen: Bitmap = automation.takeScreenshot() ?: fail("No screenshot")
                val first = screen.getPixel(left, top)
                screen.recycle()
                if (colours.any { near(it, first) }) break
                if (System.nanoTime() > deadline) {
                    fail("After 10 s the screen shows ${hex(first)}, not a frame of the LiveImage. ${diagnosis(view, live, left, top, right, bottom)}")
                }
                Thread.sleep(100)
            }
            repeat(screenshots) { shot ->
                val screen: Bitmap = automation.takeScreenshot() ?: fail("No screenshot")
                val first = screen.getPixel(left, top)
                val colour = colours.firstOrNull { near(it, first) }
                    ?: fail("Screenshot $shot shows ${hex(first)}, which no frame holds")
                seen += colour
                for (y in top until minOf(bottom, screen.height) step 2) for (x in left until minOf(right, screen.width) step 2) {
                    val pixel = screen.getPixel(x, y)
                    if (!near(colour, pixel)) {
                        fail("Screenshot $shot mixes two writes: ${hex(first)} at ($left, $top) and ${hex(pixel)} at ($x, $y)")
                    }
                }
                screen.recycle()
            }
        } finally {
            running.set(false)
            writer.join()
            scenario.close()
        }
        println("LiveImage tear test: ${writes.get()} writes, $screenshots screenshots, ${seen.size} colours seen")
        // The screenshots must catch several frames, or the writer did not race the renderer.
        assertTrue(seen.size > 1, "All $screenshots screenshots show one frame")
    }

    /** What is on screen when no frame shows: the focused window, the samples and the state of the image. */
    private fun diagnosis(view: View, live: LiveImage, left: Int, top: Int, right: Int, bottom: Int): String {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val screen = instrumentation.uiAutomation.takeScreenshot()
        val points = listOf(left to top, right to top, (left + right) / 2 to (top + bottom) / 2, left to bottom, right to bottom)
        val samples = points.joinToString { (x, y) ->
            if (screen != null && x in 0 until screen.width && y in 0 until screen.height) "($x, $y) ${hex(screen.getPixel(x, y))}" else "($x, $y) outside"
        }
        val focus = instrumentation.uiAutomation.executeShellCommand("dumpsys window windows").use { fd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().readLines()
                .filter { "mCurrentFocus" in it || "mFocusedApp" in it }.joinToString(" | ") { it.trim() }
        }
        var focused = false
        var shown = false
        instrumentation.runOnMainSync { focused = view.hasWindowFocus(); shown = view.isShown }
        return "Screen ${screen?.width}x${screen?.height}, view ${view.width}x${view.height}, shown $shown, focus $focused, " +
            "version ${live.version}. Samples: $samples. Windows: $focus"
    }

    private fun near(a: Int, b: Int): Boolean =
        (0..16 step 8).all { shift -> abs(((a ushr shift) and 0xFF) - ((b ushr shift) and 0xFF)) <= 2 }

    private fun hex(value: Int) = "0x" + value.toUInt().toString(16).uppercase().padStart(8, '0')
}
