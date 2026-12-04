/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

import android.graphics.Bitmap
import android.graphics.Canvas
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard
import io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver
import java.nio.ByteBuffer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The Android hand-off, on real bitmaps from Robolectric's native graphics. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [26, 29, 35])
class AndroidBitmapsTest {

    private fun pairs(): List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    /** The byte layout that this SDK stores, probed here apart from the code under test. */
    private val probedLayout: PixelLayout by lazy {
        val probe = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        probe.setPixel(0, 0, 0xFF112233.toInt())
        val bytes = ByteArray(4)
        probe.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
        when (bytes.map { it.toInt() and 0xFF }) {
            listOf(0x11, 0x22, 0x33, 0xFF) -> PixelLayout.RgbaBytes
            listOf(0x33, 0x22, 0x11, 0xFF) -> PixelLayout.BgraBytes
            listOf(0xFF, 0x11, 0x22, 0x33) -> PixelLayout.ArgbBytes
            listOf(0xFF, 0x33, 0x22, 0x11) -> PixelLayout.AbgrBytes
            else -> throw AssertionError("Unknown stored byte order ${bytes.joinToString()}")
        }
    }

    /** The bytes that the bitmap stores, as a buffer: premultiplied, or opaque for an opaque bitmap. */
    private fun Bitmap.stored(): PixelBuffer {
        val bytes = ByteArray(byteCount)
        copyPixelsToBuffer(ByteBuffer.wrap(bytes))
        val kind = if (hasAlpha()) AlphaKind.Premultiplied else AlphaKind.Opaque
        return PixelBuffer.ofBytes(bytes, width, height, probedLayout, kind, rowBytes)
    }

    /** The pattern as an ARGB_8888 bitmap stores it: premultiplied, or opaque. */
    private fun expectedStored(alphaKind: AlphaKind): PixelBuffer {
        val kind = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
        return TestPattern.create(PixelLayout.RgbaBytes, kind)
    }

    @Test
    fun storedPixelsEqualThePatternForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in pairs()) {
            val bitmap = TestPattern.create(layout, alphaKind).toAndroidBitmap()
            assertEquals(Bitmap.Config.ARGB_8888, bitmap.config, "$layout $alphaKind")
            assertEquals(alphaKind != AlphaKind.Opaque, bitmap.hasAlpha(), "$layout $alphaKind")
            assertSamePixels(expectedStored(alphaKind), bitmap.stored(), tolerance = 0)
        }
    }

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in pairs()) {
            val back = TestPattern.create(layout, alphaKind).toAndroidBitmap().toPixelBuffer()
            assertEquals(PixelLayout.ArgbInt, back.layout)
            assertEquals(if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Straight, back.alphaKind)
            val kind = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
            assertSamePixels(
                TestPattern.create(layout, alphaKind).converted(PixelLayout.ArgbInt, kind),
                back.converted(PixelLayout.ArgbInt, kind),
                tolerance = 0,
            )
        }
    }

    @Test
    fun premultipliedBytesInBothOrdersGiveTheRightPixels() {
        // The layout that matches the stored order takes the byte copy, the others take the bands.
        for (layout in PixelLayout.entries.filter { it != PixelLayout.ArgbInt }) {
            val bitmap = TestPattern.create(layout, AlphaKind.Premultiplied).toAndroidBitmap()
            assertSamePixels(expectedStored(AlphaKind.Premultiplied), bitmap.stored(), tolerance = 0)
            assertSamePixels(
                TestPattern.create(layout, AlphaKind.Premultiplied).converted(PixelLayout.ArgbInt, AlphaKind.Premultiplied),
                bitmap.toPixelBuffer().converted(PixelLayout.ArgbInt, AlphaKind.Premultiplied),
                tolerance = 0,
            )
        }
    }

    @Test
    fun opaqueBufferWithStoredAlphaZeroGivesAnOpaqueBitmap() {
        for (layout in PixelLayout.entries) {
            val buffer = TestPattern.create(layout, AlphaKind.Opaque)
            if (layout == PixelLayout.ArgbInt) {
                val ints = buffer.ints
                for (i in ints.indices) ints[i] = ints[i] and 0x00FFFFFF
            } else {
                val bytes = buffer.bytes
                for (i in alphaByte(layout)..<bytes.size step 4) bytes[i] = 0
            }
            val bitmap = buffer.toAndroidBitmap()
            assertFalse(bitmap.hasAlpha(), "$layout")
            val stored = bitmap.stored()
            for (i in alphaByte(stored.layout)..<stored.bytes.size step 4) assertEquals(255, stored.bytes[i].toInt() and 0xFF, "$layout byte $i")
            assertSamePixels(expectedStored(AlphaKind.Opaque), stored, tolerance = 0)
        }
    }

    /** The byte of each pixel that holds alpha in a byte layout. */
    private fun alphaByte(layout: PixelLayout): Int = when (layout) {
        PixelLayout.RgbaBytes, PixelLayout.BgraBytes -> 3
        PixelLayout.ArgbBytes, PixelLayout.AbgrBytes -> 0
        PixelLayout.ArgbInt -> error("ArgbInt stores ints")
    }

    @Test
    fun rowStrideLargerThanTheRowGivesTheRightPixels() {
        for ((layout, alphaKind) in pairs()) {
            val bitmap = padded(TestPattern.create(layout, alphaKind)).toAndroidBitmap()
            assertSamePixels(expectedStored(alphaKind), bitmap.stored(), tolerance = 0)
        }
    }

    /** A copy of [buffer] with padding at the end of each row, filled with a value that must not show. */
    private fun padded(buffer: PixelBuffer): PixelBuffer {
        val w = buffer.width
        val h = buffer.height
        if (buffer.layout == PixelLayout.ArgbInt) {
            val stride = w + 3
            val ints = IntArray(stride * h) { 0x5A5A5A5A }
            for (y in 0..<h) buffer.ints.copyInto(ints, y * stride, y * w, y * w + w)
            return PixelBuffer.ofInts(ints, w, h, buffer.alphaKind, stride)
        }
        val stride = w * 4 + 5
        val bytes = ByteArray(stride * h) { 0x5A }
        for (y in 0..<h) buffer.bytes.copyInto(bytes, y * stride, y * w * 4, y * w * 4 + w * 4)
        return PixelBuffer.ofBytes(bytes, w, h, buffer.layout, buffer.alphaKind, stride)
    }

    @Test
    fun imageLargerThanOneBandGivesTheRightPixels() {
        // 90,000 pixels, more than one band of 65,536. Every pixel has its own colour.
        val size = 300
        val opaqueColours = IntArray(size * size) { (it and 0xFF shl 16) or (it shr 8 and 0xFF shl 8) or (it shr 16) }
        val cases = listOf(
            PixelBuffer.ofInts(IntArray(opaqueColours.size) { opaqueColours[it] or -0x1000000 }, size, size, AlphaKind.Straight)
                .converted(PixelLayout.BgraBytes, AlphaKind.Straight),
            PixelBuffer.ofInts(IntArray(opaqueColours.size) { opaqueColours[it] or -0x1000000 }, size, size, AlphaKind.Premultiplied),
            // Stored alpha 0, so the plain opaque loop must set 255.
            PixelBuffer.ofInts(opaqueColours.copyOf(), size, size, AlphaKind.Opaque),
            PixelBuffer.ofInts(opaqueColours.copyOf(), size, size, AlphaKind.Opaque).converted(PixelLayout.RgbaBytes, AlphaKind.Opaque)
                .also { b -> for (i in 3..<b.bytes.size step 4) b.bytes[i] = 0 },
        )
        for (buffer in cases) {
            val back = buffer.toAndroidBitmap().toPixelBuffer()
            for (y in 0..<size) for (x in 0..<size) {
                val expected = buffer.argbAt(x, y)
                val actual = back.argbAt(x, y)
                if (expected != actual) {
                    throw AssertionError("$buffer pixel ($x, $y): expected ${expected.toUInt().toString(16)}, actual ${actual.toUInt().toString(16)}")
                }
            }
        }
    }

    @Test
    fun reuseBitmapThatFitsComesBack() {
        val reuse = Bitmap.createBitmap(TestPattern.WIDTH, TestPattern.HEIGHT, Bitmap.Config.ARGB_8888)
        // An opaque write first, so the second write must set hasAlpha again.
        assertSame(reuse, TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Opaque).toAndroidBitmap(reuse))
        assertFalse(reuse.hasAlpha())
        val bitmap = TestPattern.create(PixelLayout.BgraBytes, AlphaKind.Straight).toAndroidBitmap(reuse)
        assertSame(reuse, bitmap)
        assertTrue(bitmap.hasAlpha())
        assertSamePixels(expectedStored(AlphaKind.Straight), bitmap.stored(), tolerance = 0)
    }

    @Test
    fun reuseBitmapThatDoesNotFitIsNotUsed() {
        val pattern = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight)
        val w = TestPattern.WIDTH
        val h = TestPattern.HEIGHT
        val misfits = mapOf(
            "other size" to Bitmap.createBitmap(w + 1, h, Bitmap.Config.ARGB_8888),
            "immutable" to Bitmap.createBitmap(IntArray(w * h), w, h, Bitmap.Config.ARGB_8888),
            "RGB_565" to Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565),
        )
        for ((name, reuse) in misfits) {
            if (name == "immutable") assertFalse(reuse.isMutable)
            val bitmap = pattern.toAndroidBitmap(reuse)
            assertNotSame(reuse, bitmap, name)
            assertEquals(Bitmap.Config.ARGB_8888, bitmap.config, name)
            assertSamePixels(expectedStored(AlphaKind.Straight), bitmap.stored(), tolerance = 0)
        }
    }

    @Test
    fun patternDrawsOverACheckerboardLikeSourceOver() {
        for ((layout, alphaKind) in pairs()) {
            val pattern = TestPattern.create(layout, alphaKind)
            val expected = sourceOver(pattern, checkerboard(TestPattern.WIDTH, TestPattern.HEIGHT))
            val target = checkerboard(TestPattern.WIDTH, TestPattern.HEIGHT).toAndroidBitmap()
            Canvas(target).drawBitmap(pattern.toAndroidBitmap(), 0f, 0f, null)
            val back = target.toPixelBuffer()
            assertEquals(AlphaKind.Opaque, back.alphaKind)
            assertSamePixels(expected, back, tolerance = 1)
        }
    }

    @Test
    fun emptyBufferThrows() {
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofInts(IntArray(0), 0, 5, AlphaKind.Straight).toAndroidBitmap()
        }
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(0), 5, 0, PixelLayout.RgbaBytes, AlphaKind.Premultiplied).toAndroidBitmap()
        }
    }
}
