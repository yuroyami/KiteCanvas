/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.convertInto
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard
import io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver
import io.github.yuroyami.kitecanvas.pixels.toAndroidBitmap
import io.github.yuroyami.kitecanvas.pixels.toPixelBuffer
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/** The Android hand-off of kitecanvas-pixels, on the bitmaps of a real device. */
@RunWith(AndroidJUnit4::class)
class AndroidBitmapsDeviceTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    private fun pairs(): List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    private fun imageKind(alphaKind: AlphaKind) = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    /** The byte layout that this device stores, probed here apart from the code under test. */
    private val probedLayout: PixelLayout by lazy {
        val probe = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        probe.setPixel(0, 0, 0xFF112233.toInt())
        val bytes = ByteArray(4)
        probe.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
        when (bytes.map { it.toInt() and 0xFF }) {
            listOf(0x11, 0x22, 0x33, 0xFF) -> PixelLayout.RgbaBytes
            listOf(0x33, 0x22, 0x11, 0xFF) -> PixelLayout.BgraBytes
            else -> throw AssertionError("Unknown stored byte order ${bytes.joinToString()}")
        }
    }

    /** The bytes that the bitmap stores, as a buffer: premultiplied, or opaque for an opaque bitmap. */
    private fun Bitmap.stored(): PixelBuffer {
        val bytes = ByteArray(rowBytes * height)
        copyPixelsToBuffer(ByteBuffer.wrap(bytes))
        val kind = if (hasAlpha()) AlphaKind.Premultiplied else AlphaKind.Opaque
        return PixelBuffer.ofBytes(bytes, width, height, probedLayout, kind, rowBytes)
    }

    private fun source(layout: PixelLayout, alphaKind: AlphaKind, padded: Boolean): PixelBuffer =
        if (padded) TestPattern.createPadded(layout, alphaKind) else TestPattern.create(layout, alphaKind)

    @Test
    fun storedPixelsEqualThePatternForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in pairs()) for (padded in listOf(false, true)) {
            val name = "$layout $alphaKind padded $padded"
            val bitmap = source(layout, alphaKind, padded).toAndroidBitmap()
            assertEquals(Bitmap.Config.ARGB_8888, bitmap.config, name)
            assertEquals(alphaKind != AlphaKind.Opaque, bitmap.hasAlpha(), name)
            assertTrue(bitmap.isMutable, name)
            assertSamePixels(TestPattern.create(PixelLayout.RgbaBytes, imageKind(alphaKind)), bitmap.stored(), tolerance = 0)
        }
    }

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in pairs()) for (padded in listOf(false, true)) {
            val back = source(layout, alphaKind, padded).toAndroidBitmap().toPixelBuffer()
            assertEquals(PixelLayout.ArgbInt, back.layout)
            assertEquals(if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Straight, back.alphaKind)
            val kind = imageKind(alphaKind)
            // The read-back gives straight ints, so both sides are compared in the stored form of the bitmap.
            assertSamePixels(
                TestPattern.create(layout, alphaKind).converted(PixelLayout.ArgbInt, kind),
                back.converted(PixelLayout.ArgbInt, kind),
                tolerance = 0,
            )
        }
    }

    @Test
    fun bitmapThatAndroidFilledReadsBackExact() {
        // The read-back alone: Android fills the bitmap with setPixels, so toAndroidBitmap is not under test.
        for (alphaKind in listOf(AlphaKind.Straight, AlphaKind.Opaque)) {
            val pattern = TestPattern.create(PixelLayout.ArgbInt, alphaKind)
            val ints = pattern.ints.copyOf()
            if (alphaKind == AlphaKind.Opaque) for (i in ints.indices) ints[i] = ints[i] or -0x1000000
            val bitmap = Bitmap.createBitmap(TestPattern.WIDTH, TestPattern.HEIGHT, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(ints, 0, TestPattern.WIDTH, 0, 0, TestPattern.WIDTH, TestPattern.HEIGHT)
            bitmap.setHasAlpha(alphaKind != AlphaKind.Opaque)
            val kind = imageKind(alphaKind)
            assertSamePixels(pattern.converted(PixelLayout.ArgbInt, kind), bitmap.toPixelBuffer().converted(PixelLayout.ArgbInt, kind), tolerance = 0)
        }
    }

    @Test
    fun everyPremultipliedValueIsStoredAsItIs() {
        // Every colour that fits under every alpha, so a detour through straight colours shows.
        val ints = IntArray(256 * 256) { i -> val a = i ushr 8; val c = (i and 255) * a / 255; (a shl 24) or (c shl 16) or ((a - c) shl 8) or c }
        for (layout in PixelLayout.entries) for (stride in listOf(256, 259)) {
            val tight = PixelBuffer.ofInts(ints, 256, 256, AlphaKind.Premultiplied)
            val source = if (layout == PixelLayout.ArgbInt) {
                PixelBuffer.ofInts(IntArray(stride * 256), 256, 256, AlphaKind.Premultiplied, stride)
            } else {
                PixelBuffer.ofBytes(ByteArray(stride * 4 * 256), 256, 256, layout, AlphaKind.Premultiplied, stride * 4)
            }
            tight.convertInto(source)
            val bitmap = source.toAndroidBitmap()
            assertTrue(bitmap.isPremultiplied, "$layout")
            assertSamePixels(tight, bitmap.stored(), tolerance = 0)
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
                val alphaByte = if (layout == PixelLayout.RgbaBytes || layout == PixelLayout.BgraBytes) 3 else 0
                for (i in alphaByte..<bytes.size step 4) bytes[i] = 0
            }
            val bitmap = buffer.toAndroidBitmap()
            assertFalse(bitmap.hasAlpha(), "$layout")
            assertSamePixels(TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Opaque), bitmap.stored(), tolerance = 0)
        }
    }

    @Test
    fun imageLargerThanOneBandGivesTheRightPixels() {
        // 90,000 pixels, more than one band of 65,536. Every pixel has its own colour.
        val size = 300
        val colours = IntArray(size * size) { (it and 0xFF shl 16) or (it shr 8 and 0xFF shl 8) or (it shr 16) }
        val cases = listOf(
            PixelBuffer.ofInts(IntArray(colours.size) { colours[it] or -0x1000000 }, size, size, AlphaKind.Straight)
                .converted(PixelLayout.BgraBytes, AlphaKind.Straight),
            PixelBuffer.ofInts(IntArray(colours.size) { colours[it] or -0x1000000 }, size, size, AlphaKind.Premultiplied),
            PixelBuffer.ofInts(colours.copyOf(), size, size, AlphaKind.Opaque),
        )
        for (buffer in cases) {
            val back = buffer.toAndroidBitmap().toPixelBuffer()
            for (y in 0..<size) for (x in 0..<size) {
                if (buffer.argbAt(x, y) != back.argbAt(x, y)) throw AssertionError("$buffer pixel ($x, $y)")
            }
        }
    }

    @Test
    fun reuseBitmapThatFitsComesBack() {
        val reuse = Bitmap.createBitmap(TestPattern.WIDTH, TestPattern.HEIGHT, Bitmap.Config.ARGB_8888)
        assertSame(reuse, TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Opaque).toAndroidBitmap(reuse))
        assertFalse(reuse.hasAlpha())
        val bitmap = TestPattern.create(PixelLayout.BgraBytes, AlphaKind.Straight).toAndroidBitmap(reuse)
        assertSame(reuse, bitmap)
        assertTrue(bitmap.hasAlpha())
        assertSamePixels(TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Premultiplied), bitmap.stored(), tolerance = 0)
    }

    @Test
    fun reuseBitmapThatDoesNotFitIsNotUsed() {
        val w = TestPattern.WIDTH
        val h = TestPattern.HEIGHT
        val misfits = mutableMapOf(
            "other size" to Bitmap.createBitmap(w + 1, h, Bitmap.Config.ARGB_8888),
            "immutable" to Bitmap.createBitmap(IntArray(w * h), w, h, Bitmap.Config.ARGB_8888),
            "RGB_565" to Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565),
        )
        if (Build.VERSION.SDK_INT >= 26) {
            misfits["Display P3"] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true, ColorSpace.get(ColorSpace.Named.DISPLAY_P3))
        }
        for ((name, reuse) in misfits) {
            val bitmap = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight).toAndroidBitmap(reuse)
            assertNotSame(reuse, bitmap, name)
            assertEquals(Bitmap.Config.ARGB_8888, bitmap.config, name)
            if (Build.VERSION.SDK_INT >= 26) assertEquals(ColorSpace.get(ColorSpace.Named.SRGB), bitmap.colorSpace, name)
            assertSamePixels(TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Premultiplied), bitmap.stored(), tolerance = 0)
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
    fun hardwareBitmapThrows() {
        assumeTrue("HARDWARE bitmaps start at API 26", Build.VERSION.SDK_INT >= 26)
        val software = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight).toAndroidBitmap()
        val hardware = software.copy(Bitmap.Config.HARDWARE, false)
        assertEquals(Bitmap.Config.HARDWARE, hardware.config)
        assertFailsWith<IllegalArgumentException> { hardware.toPixelBuffer() }
    }

    @Test
    fun recycledBitmapThrows() {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        bitmap.recycle()
        assertFailsWith<IllegalArgumentException> { bitmap.toPixelBuffer() }
    }
}
