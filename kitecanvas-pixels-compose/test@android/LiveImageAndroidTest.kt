/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalKiteCanvasApi::class)

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.ui.graphics.asAndroidBitmap
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.convertInto
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    private fun pairs(): List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    private fun imageKind(alphaKind: AlphaKind) = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    /** The test pattern with each colour channel inverted, so every pixel differs from the pattern. */
    private fun secondFrame(layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer {
        val master = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight).ints.map { it xor 0x00FFFFFF }.toIntArray()
        return PixelBuffer.ofInts(master, TestPattern.WIDTH, TestPattern.HEIGHT, AlphaKind.Straight).converted(layout, alphaKind)
    }

    @Test
    fun everyWriteShowsForEveryLayoutAndAlphaKind() {
        var largest = 0
        for ((layout, alphaKind) in pairs()) {
            val live = LiveImage(TestPattern.WIDTH, TestPattern.HEIGHT, opaque = alphaKind == AlphaKind.Opaque)
            for (frame in listOf(TestPattern.create(layout, alphaKind), secondFrame(layout, alphaKind))) {
                live.write(frame)
                val kind = imageKind(alphaKind)
                // The read gives straight ARGB ints, so both sides are compared in the stored form of the bitmap.
                val expected = frame.converted(PixelLayout.ArgbInt, kind)
                val actual = live.bitmap.toPixelBuffer().converted(PixelLayout.ArgbInt, kind)
                largest = maxOf(largest, largestDifference(expected, actual))
                assertSamePixels(expected, actual, tolerance = 0)
            }
            assertEquals(alphaKind != AlphaKind.Opaque, live.bitmap.asAndroidBitmap().hasAlpha(), "$layout $alphaKind")
        }
        println("Android LiveImage: largest difference $largest")
    }

    @Test
    fun versionCountsWrites() {
        for (alphaKind in AlphaKind.entries) {
            val live = LiveImage(4, 3, opaque = alphaKind == AlphaKind.Opaque)
            val first = live.bitmap
            assertEquals(0, live.version)
            assertEquals(alphaKind != AlphaKind.Opaque, first.asAndroidBitmap().hasAlpha(), "$alphaKind")
            val before = first.toPixelBuffer()
            val empty = if (alphaKind == AlphaKind.Opaque) 0xFF000000.toInt() else 0
            for (y in 0..<3) for (x in 0..<4) assertEquals(empty, before.argbAt(x, y), "$alphaKind ($x, $y)")
            for (n in 1..3) {
                live.write(PixelBuffer.ofInts(IntArray(12) { 0x80FF0000.toInt() }, 4, 3, AlphaKind.Straight))
                assertEquals(n, live.version)
            }
        }
    }

    @Test
    fun aFrameOfAnotherSizeThrows() {
        val live = LiveImage(4, 3)
        assertFailsWith<IllegalArgumentException> { live.write(PixelBuffer.ofInts(IntArray(12), 3, 4, AlphaKind.Straight)) }
        assertFailsWith<IllegalArgumentException> { live.write(PixelBuffer.ofInts(IntArray(15), 5, 3, AlphaKind.Straight)) }
        assertEquals(0, live.version)
    }

    @Test
    fun closeRecyclesTheBitmapAndAWriteAfterCloseThrows() {
        val live = LiveImage(4, 3)
        val frame = PixelBuffer.ofInts(IntArray(12) { 0xFFFF0000.toInt() }, 4, 3, AlphaKind.Straight)
        live.write(frame)
        val android = live.bitmap.asAndroidBitmap()
        live.close()
        assertTrue(android.isRecycled, "The bitmap is not recycled after close")
        assertFailsWith<IllegalStateException> { live.write(frame) }
        assertFailsWith<IllegalStateException> { live.bitmap }
        live.close()
        assertEquals(1, live.version)
    }

    @Test
    fun aFrameWrittenInPlaceShowsForEachAlphaKind() {
        for (opaque in listOf(false, true)) {
            val live = LiveImage(TestPattern.WIDTH, TestPattern.HEIGHT, opaque)
            val kind = if (opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
            val frame = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight)
            live.write { target ->
                assertEquals(PixelLayout.RgbaBytes, target.layout)
                assertEquals(kind, target.alphaKind)
                frame.convertInto(target)
                // An opaque image ignores the alpha that the producer writes.
                if (opaque) for (i in 3..<target.bytes.size step 4) target.bytes[i] = 0
            }
            val expected = frame.converted(PixelLayout.ArgbInt, kind)
            val actual = live.bitmap.toPixelBuffer().converted(PixelLayout.ArgbInt, kind)
            assertSamePixels(expected, actual, tolerance = 0)
            assertEquals(!opaque, live.bitmap.asAndroidBitmap().hasAlpha())
        }
    }

    /** The largest difference of one stored channel between two tight int buffers. Skips alpha for opaque buffers. */
    private fun largestDifference(expected: PixelBuffer, actual: PixelBuffer): Int {
        val e = expected.ints
        val a = actual.ints
        val firstShift = if (expected.alphaKind == AlphaKind.Opaque) 16 else 24
        var largest = 0
        for (i in 0..<expected.width * expected.height) for (shift in firstShift downTo 0 step 8) {
            largest = maxOf(largest, abs(((e[i] ushr shift) and 0xFF) - ((a[i] ushr shift) and 0xFF)))
        }
        return largest
    }
}
