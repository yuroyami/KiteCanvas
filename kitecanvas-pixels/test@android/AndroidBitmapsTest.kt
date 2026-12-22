/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard
import io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import kotlin.random.Random
import org.junit.Assume.assumeTrue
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
        for ((layout, alphaKind) in TestPattern.formats) {
            val bitmap = TestPattern.create(layout, alphaKind).toAndroidBitmap()
            assertEquals(Bitmap.Config.ARGB_8888, bitmap.config, "$layout $alphaKind")
            assertEquals(alphaKind != AlphaKind.Opaque, bitmap.hasAlpha(), "$layout $alphaKind")
            assertSamePixels(expectedStored(alphaKind), bitmap.stored(), tolerance = 0)
        }
    }

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in TestPattern.formats) {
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
    fun premultipliedIntsNeedNoConversion() {
        assertTrue(storesRawInts)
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
    fun offsetAndRowStrideLargerThanTheRowGiveTheRightPixels() {
        for ((layout, alphaKind) in TestPattern.formats) {
            for (source in TestPattern.createShapes(layout, alphaKind)) {
                assertSamePixels(expectedStored(alphaKind), source.toAndroidBitmap().stored(), tolerance = 0)
            }
        }
    }

    @Test
    fun readIntoGivesThePixelsInEveryFormat() {
        for (kind in AlphaKind.entries) {
            val image = TestPattern.create(PixelLayout.ArgbInt, kind).toAndroidBitmap()
            val copy = image.toPixelBuffer()
            for ((layout, alphaKind) in TestPattern.formats) for (target in TestPattern.createShapes(layout, alphaKind)) {
                image.readInto(target)
                assertSamePixels(copy.converted(layout, alphaKind), target)
            }
            assertFailsWith<IllegalArgumentException> { image.readInto(PixelBuffer.allocate(1, 1, PixelLayout.ArgbInt, kind)) }
        }
    }

    @Test
    fun recycledBitmapThrows() {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        bitmap.recycle()
        assertFailsWith<IllegalArgumentException> { bitmap.toPixelBuffer() }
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
        assertEquals(ColorSpace.get(ColorSpace.Named.SRGB), reuse.colorSpace)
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
            "Display P3" to Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true, ColorSpace.get(ColorSpace.Named.DISPLAY_P3)),
        )
        for ((name, reuse) in misfits) {
            if (name == "immutable") assertFalse(reuse.isMutable)
            val bitmap = pattern.toAndroidBitmap(reuse)
            assertNotSame(reuse, bitmap, name)
            assertEquals(Bitmap.Config.ARGB_8888, bitmap.config, name)
            assertEquals(ColorSpace.get(ColorSpace.Named.SRGB), bitmap.colorSpace, name)
            assertTrue(bitmap.isMutable, name)
            assertSamePixels(expectedStored(AlphaKind.Straight), bitmap.stored(), tolerance = 0)
        }
    }

    @Test
    fun patternDrawsOverACheckerboardLikeSourceOver() {
        for ((layout, alphaKind) in TestPattern.formats) {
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

    /** A 1920 by 1080 opaque buffer in the stored byte order, with any stored alpha and its own colour in each pixel. */
    private fun fullHdOpaqueStored(): PixelBuffer {
        val width = 1920
        val height = 1080
        val random = Random(72)
        val argb = IntArray(width * height) { random.nextInt() }
        return PixelBuffer.ofInts(argb, width, height, AlphaKind.Straight).converted(probedLayout, AlphaKind.Straight)
            .let { PixelBuffer.ofBytes(it.bytes, width, height, probedLayout, AlphaKind.Opaque) }
    }

    @Test
    fun opaqueBytesInTheStoredOrderShowTheSamePixelsAsTheBands() {
        val buffer = fullHdOpaqueStored()
        val copied = buffer.toAndroidBitmap()
        val banded = Bitmap.createBitmap(buffer.width, buffer.height, Bitmap.Config.ARGB_8888)
        banded.setHasAlpha(false)
        buffer.writeInBands(banded, opaque = true)
        assertFalse(copied.hasAlpha())
        val a = copied.stored().bytes
        val b = banded.stored().bytes
        val alphaAt = alphaByte(probedLayout)
        for (i in a.indices) {
            if (i % 4 == alphaAt) assertEquals(255, a[i].toInt() and 0xFF, "alpha byte $i")
            if (a[i] != b[i]) throw AssertionError("byte $i: the byte copy has ${a[i]}, the bands have ${b[i]}")
        }
    }

    @Test
    fun opaqueBytesInTheStoredOrderAllocateNoBand() {
        val buffer = fullHdOpaqueStored()
        val reuse = Bitmap.createBitmap(buffer.width, buffer.height, Bitmap.Config.ARGB_8888)
        val mx = ManagementFactory.getThreadMXBean()
        // The build compiles against the JDK 11 API, which lacks this method, so call it by reflection.
        val allocatedBytes = com.sun.management.ThreadMXBean::class.java.getMethod("getCurrentThreadAllocatedBytes")
        fun allocatedBy(block: () -> Unit): Long {
            repeat(3) { block() }
            val before = allocatedBytes.invoke(mx) as Long
            block()
            return allocatedBytes.invoke(mx) as Long - before
        }
        // Robolectric swaps red and blue through a frame copy on some hosts and SDKs. A device does not, so skip there.
        val hostCopy = allocatedBy { reuse.copyPixelsFromBuffer(ByteBuffer.wrap(buffer.bytes)) }
        assumeTrue("This host copies the frame in copyPixelsFromBuffer ($hostCopy bytes)", hostCopy < 64 * 1024)
        val allocated = allocatedBy { buffer.toAndroidBitmap(reuse) }
        println("toAndroidBitmap 1920x1080 opaque ${buffer.layout}: $allocated bytes on the JVM heap")
        // The band path holds one band of 65,536 ints, 256 KiB.
        assertTrue(allocated < 64 * 1024, "The opaque byte copy allocated $allocated bytes")
    }

    @Test
    fun opaqueByteCopyIsFasterThanTheBands() {
        assumeTrue("Set KITECANVAS_BENCH=1 to run the benchmark", System.getenv("KITECANVAS_BENCH") == "1")
        val buffer = fullHdOpaqueStored()
        val reuse = Bitmap.createBitmap(buffer.width, buffer.height, Bitmap.Config.ARGB_8888)
        val copy = { buffer.toAndroidBitmap(reuse); Unit }
        val bands = { reuse.setHasAlpha(false); buffer.writeInBands(reuse, opaque = true) }
        repeat(5) { copy(); bands() }
        val copyTimes = LongArray(20)
        val bandTimes = LongArray(20)
        for (run in 0..<20) {
            // Alternate which one goes first.
            if (run % 2 == 0) {
                copyTimes[run] = micros(copy)
                bandTimes[run] = micros(bands)
            } else {
                bandTimes[run] = micros(bands)
                copyTimes[run] = micros(copy)
            }
        }
        copyTimes.sort()
        bandTimes.sort()
        println("toAndroidBitmap 1920x1080 opaque ${buffer.layout}: byte copy median ${copyTimes[10] / 1000.0} ms, bands median ${bandTimes[10] / 1000.0} ms")
        assertTrue(copyTimes[10] < bandTimes[10], "The byte copy is not faster than the bands")
    }

    private fun micros(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000
    }
}
