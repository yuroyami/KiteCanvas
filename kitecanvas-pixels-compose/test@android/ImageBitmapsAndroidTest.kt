/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.largestDifference
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Compose hand-off on Android, on real bitmaps from Robolectric's native graphics. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [26, 29, 35])
class ImageBitmapsAndroidTest {

    /** An image with no platform bitmap behind it, as a third-party ImageBitmap could be. */
    private val foreignImage = object : ImageBitmap {
        override val width: Int = 2
        override val height: Int = 2
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha: Boolean = true
        override val config: ImageBitmapConfig = ImageBitmapConfig.Argb8888
        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) {}
        override fun prepareToDraw() {}
    }

    @Test
    fun imageWithNoPlatformBitmapThrows() {
        assertFailsWith<IllegalArgumentException> { foreignImage.toPixelBuffer() }
    }

    private fun imageKind(alphaKind: AlphaKind) = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        var largest = 0
        for ((layout, alphaKind) in TestPattern.formats) for (source in TestPattern.createShapes(layout, alphaKind)) {
            val back = source.toImageBitmap().toPixelBuffer()
            val kind = imageKind(alphaKind)
            // The result is straight ARGB ints, so both sides are compared in the stored form of the bitmap.
            val expected = TestPattern.create(layout, alphaKind).converted(PixelLayout.ArgbInt, kind)
            val actual = back.converted(PixelLayout.ArgbInt, kind)
            largest = maxOf(largest, largestDifference(expected, actual))
            assertSamePixels(expected, actual, tolerance = 0)
        }
        println("Android round trip: largest difference $largest")
    }

    @Test
    fun readIntoGivesThePixelsInEveryFormat() {
        for (kind in AlphaKind.entries) {
            val image = TestPattern.create(PixelLayout.ArgbInt, kind).toImageBitmap()
            val copy = image.toPixelBuffer()
            for ((layout, alphaKind) in TestPattern.formats) for (target in TestPattern.createShapes(layout, alphaKind)) {
                image.readInto(target)
                assertSamePixels(copy.converted(layout, alphaKind), target)
            }
            assertFailsWith<IllegalArgumentException> { image.readInto(PixelBuffer.allocate(1, 1, PixelLayout.ArgbInt, kind)) }
        }
    }

    @Test
    fun sizeAndAlphaFollowTheBuffer() {
        for ((layout, alphaKind) in TestPattern.formats) {
            val image = TestPattern.create(layout, alphaKind).toImageBitmap()
            assertEquals(TestPattern.WIDTH, image.width, "$layout $alphaKind")
            assertEquals(TestPattern.HEIGHT, image.height, "$layout $alphaKind")
            assertEquals(alphaKind != AlphaKind.Opaque, image.hasAlpha, "$layout $alphaKind")
        }
    }

    @Test
    fun composeReadsTheRightChannelsAndAlpha() {
        var largest = 0
        for ((layout, alphaKind) in TestPattern.formats) {
            val image = TestPattern.create(layout, alphaKind).toImageBitmap()
            val ints = IntArray(image.width * image.height)
            // Compose gives straight ARGB ints.
            image.readPixels(ints)
            val readKind = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Straight
            val kind = imageKind(alphaKind)
            val actual = PixelBuffer.ofInts(ints, image.width, image.height, readKind).converted(PixelLayout.ArgbInt, kind)
            val expected = TestPattern.create(layout, alphaKind).converted(PixelLayout.ArgbInt, kind)
            largest = maxOf(largest, largestDifference(expected, actual))
            assertSamePixels(expected, actual, tolerance = 1)
        }
        println("Android readPixels: largest difference $largest")
    }
}
