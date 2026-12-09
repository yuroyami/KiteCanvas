/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.compose

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.compose.toImageBitmap
import io.github.yuroyami.kitecanvas.pixels.compose.toPixelBuffer
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard
import io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/** The Compose hand-off of kitecanvas-pixels-compose, on the bitmaps of a real device. */
@RunWith(AndroidJUnit4::class)
class ImageBitmapsDeviceTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    private fun pairs(): List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    private fun imageKind(alphaKind: AlphaKind) = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in pairs()) for (padded in listOf(false, true)) {
            val source = if (padded) TestPattern.createPadded(layout, alphaKind) else TestPattern.create(layout, alphaKind)
            val image = source.toImageBitmap()
            assertEquals(TestPattern.WIDTH, image.width)
            assertEquals(TestPattern.HEIGHT, image.height)
            assertEquals(alphaKind != AlphaKind.Opaque, image.hasAlpha, "$layout $alphaKind padded $padded")
            val kind = imageKind(alphaKind)
            // The read-back gives straight ints, so both sides are compared in the stored form of the bitmap.
            assertSamePixels(
                TestPattern.create(layout, alphaKind).converted(PixelLayout.ArgbInt, kind),
                image.toPixelBuffer().converted(PixelLayout.ArgbInt, kind),
                tolerance = 0,
            )
        }
    }

    @Test
    fun composeReadsTheRightChannelsAndAlpha() {
        for ((layout, alphaKind) in pairs()) {
            val image = TestPattern.create(layout, alphaKind).toImageBitmap()
            val ints = IntArray(image.width * image.height)
            // Compose gives straight ARGB ints.
            image.readPixels(ints)
            val readKind = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Straight
            val kind = imageKind(alphaKind)
            assertSamePixels(
                TestPattern.create(layout, alphaKind).converted(PixelLayout.ArgbInt, kind),
                PixelBuffer.ofInts(ints, image.width, image.height, readKind).converted(PixelLayout.ArgbInt, kind),
                tolerance = 1,
            )
        }
    }

    @Test
    fun patternDrawsOverACheckerboardLikeSourceOver() {
        for ((layout, alphaKind) in pairs()) {
            val pattern = TestPattern.create(layout, alphaKind)
            val expected = sourceOver(pattern, checkerboard(TestPattern.WIDTH, TestPattern.HEIGHT))
            val target = checkerboard(TestPattern.WIDTH, TestPattern.HEIGHT).toImageBitmap()
            Canvas(target).drawImage(pattern.toImageBitmap(), Offset.Zero, Paint())
            val back = target.toPixelBuffer()
            assertEquals(AlphaKind.Opaque, back.alphaKind)
            assertSamePixels(expected, back, tolerance = 1)
        }
    }

    @Test
    fun hardwareImageThrows() {
        assumeTrue("HARDWARE bitmaps start at API 26", Build.VERSION.SDK_INT >= 26)
        val software = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val hardware = software.copy(Bitmap.Config.HARDWARE, false).asImageBitmap()
        assertFailsWith<IllegalArgumentException> { hardware.toPixelBuffer() }
    }
}
