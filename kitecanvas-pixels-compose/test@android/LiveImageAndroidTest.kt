/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalKiteCanvasApi::class)

package io.github.yuroyami.kitecanvas.pixels.compose

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.convertInto
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.largestDifference
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The live image on Android, on real bitmaps from Robolectric's native graphics. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [26, 29, 35])
class LiveImageAndroidTest {

    /** The newest frame, as the platform image holds it. */
    private fun LiveImage.shown(): PixelBuffer = withFrame { image, _ -> image.toPixelBuffer() }!!

    private fun LiveImage.bitmap(): Bitmap = withFrame { image, _ -> image.asAndroidBitmap() }!!

    private fun imageKind(alphaKind: AlphaKind) = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    /** The test pattern with each colour channel inverted, so every pixel differs from the pattern. */
    private fun secondFrame(layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer {
        val master = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight).ints.map { it xor 0x00FFFFFF }.toIntArray()
        return PixelBuffer.ofInts(master, TestPattern.WIDTH, TestPattern.HEIGHT, AlphaKind.Straight).converted(layout, alphaKind)
    }

    @Test
    fun everyWriteShowsForEveryLayoutAndAlphaKind() {
        var largest = 0
        for ((layout, alphaKind) in TestPattern.formats) {
            val live = LiveImage(opaque = alphaKind == AlphaKind.Opaque)
            for (frame in listOf(TestPattern.create(layout, alphaKind), secondFrame(layout, alphaKind))) {
                live.write(frame)
                val kind = imageKind(alphaKind)
                // The read gives straight ARGB ints, so both sides are compared in the stored form of the bitmap.
                val expected = frame.converted(PixelLayout.ArgbInt, kind)
                val actual = live.shown().converted(PixelLayout.ArgbInt, kind)
                largest = maxOf(largest, largestDifference(expected, actual))
                assertSamePixels(expected, actual, tolerance = 0)
            }
            assertEquals(alphaKind != AlphaKind.Opaque, live.bitmap().hasAlpha(), "$layout $alphaKind")
        }
        println("Android LiveImage: largest difference $largest")
    }

    @Test
    fun aNewSizeAndCloseRecycleTheBitmap() {
        val live = LiveImage()
        live.write(PixelBuffer.ofInts(IntArray(12) { -1 }, 4, 3, AlphaKind.Straight))
        val first = live.bitmap()
        live.write(PixelBuffer.ofInts(IntArray(12) { -1 }, 3, 4, AlphaKind.Straight), tag = 5)
        val second = live.bitmap()
        assertEquals(listOf(3, 4), listOf(second.width, second.height))
        assertEquals(5L, live.withFrame { _, tag -> tag })
        assertTrue(first.isRecycled, "The bitmap of the old size is not recycled")
        live.close()
        assertTrue(second.isRecycled, "The bitmap is not recycled after close")
        assertFalse(live.write(PixelBuffer.ofInts(IntArray(12), 4, 3, AlphaKind.Straight)))
        assertNull(live.withFrame { _, _ -> })
        live.close()
        assertEquals(2, live.version)
    }

    @Test
    fun aFrameWrittenInPlaceShowsForEachAlphaKind() {
        for (opaque in listOf(false, true)) {
            val live = LiveImage(opaque)
            val kind = if (opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
            val frame = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight)
            live.write(TestPattern.WIDTH, TestPattern.HEIGHT) { target ->
                assertEquals(PixelLayout.RgbaBytes, target.layout)
                assertEquals(kind, target.alphaKind)
                frame.convertInto(target)
                // An opaque image ignores the alpha that the producer writes.
                if (opaque) for (i in 3..<target.bytes.size step 4) target.bytes[i] = 0
            }
            val expected = frame.converted(PixelLayout.ArgbInt, kind)
            val actual = live.shown().converted(PixelLayout.ArgbInt, kind)
            assertSamePixels(expected, actual, tolerance = 0)
            assertEquals(!opaque, live.bitmap().hasAlpha())
        }
    }
}
