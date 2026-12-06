/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalKiteCanvasApi::class)

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.unit.dp
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.convertInto
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import java.lang.management.ManagementFactory
import kotlinx.atomicfu.locks.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorType

/** The live image on the JVM, where Compose draws with Skia. */
class LiveImageTest {

    private fun pairs(): List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    private fun imageKind(alphaKind: AlphaKind) = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    /** The test pattern with each colour channel inverted, so every pixel differs from the pattern. */
    private fun secondFrame(layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer {
        val master = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight).ints.map { it xor 0x00FFFFFF }.toIntArray()
        return PixelBuffer.ofInts(master, TestPattern.WIDTH, TestPattern.HEIGHT, AlphaKind.Straight).converted(layout, alphaKind)
    }

    private fun solid(size: Int, argb: Int): PixelBuffer =
        PixelBuffer.ofInts(IntArray(size * size) { argb }, size, size, AlphaKind.Straight)

    @Test
    fun everyWriteShowsForEveryLayoutAndAlphaKind() {
        var largest = 0
        for ((layout, alphaKind) in pairs()) {
            val live = LiveImage(TestPattern.WIDTH, TestPattern.HEIGHT, opaque = alphaKind == AlphaKind.Opaque)
            for (frame in listOf(TestPattern.create(layout, alphaKind), secondFrame(layout, alphaKind))) {
                live.write(frame)
                val back = live.bitmap.toPixelBuffer()
                val expected = frame.converted(layout, imageKind(alphaKind))
                largest = maxOf(largest, largestDifference(expected, back))
                assertSamePixels(expected, back, tolerance = 0)
            }
            assertEquals(alphaKind != AlphaKind.Opaque, live.bitmap.hasAlpha, "$layout $alphaKind")
        }
        println("JVM LiveImage: largest difference $largest")
    }

    @Test
    fun versionCountsWrites() {
        for (alphaKind in AlphaKind.entries) {
            val live = LiveImage(4, 3, opaque = alphaKind == AlphaKind.Opaque)
            val first = live.bitmap
            assertEquals(0, live.version)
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
    fun writeAndInstallAllocateLessThanOneFrame() {
        val mx = ManagementFactory.getThreadMXBean()
        // The build compiles against the JDK 11 API, which lacks this method, so call it by reflection.
        val allocatedBytes = com.sun.management.ThreadMXBean::class.java.getMethod("getCurrentThreadAllocatedBytes")
        val size = 256
        val frame = PixelBuffer.ofBytes(ByteArray(size * size * 4) { it.toByte() }, size, size, PixelLayout.RgbaBytes, AlphaKind.Straight)
        val live = LiveImage(size, size)

        // Warm up, so the JIT and class loading do not count.
        repeat(50) {
            live.write(frame)
            live.bitmap
            allocatedBytes.invoke(mx)
        }

        val before = allocatedBytes.invoke(mx) as Long
        repeat(100) {
            live.write(frame)
            live.bitmap
        }
        val allocated = allocatedBytes.invoke(mx) as Long - before
        println("JVM LiveImage: 100 writes and installs allocated $allocated bytes")
        assertTrue(allocated < size * size * 4, "100 writes and installs allocated $allocated bytes")
    }

    @Test
    fun aDrawNeverShowsPartsOfTwoFrames() {
        val size = 256
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val frames = listOf(solid(size, red), solid(size, blue))
        val live = LiveImage(size, size)
        live.write(frames[0])

        val stop = AtomicBoolean(false)
        val failure = AtomicReference<Throwable?>(null)
        val writer = Thread {
            try {
                var i = 0
                while (!stop.get()) {
                    live.write(frames[i and 1])
                    i++
                }
            } catch (t: Throwable) {
                failure.set(t)
            }
        }
        writer.start()
        val seen = HashSet<Int>()
        try {
            repeat(1_000) { read ->
                val pixels = live.bitmap.toPixelBuffer()
                val first = pixels.argbAt(0, 0)
                assertTrue(first == red || first == blue, "read $read: pixel (0, 0) is ${first.toUInt().toString(16)}")
                for (y in 0..<size) for (x in 0..<size) {
                    val p = pixels.argbAt(x, y)
                    if (p != first) fail("read $read: pixel ($x, $y) is ${p.toUInt().toString(16)}, (0, 0) is ${first.toUInt().toString(16)}")
                }
                seen += first
            }
        } finally {
            stop.set(true)
            writer.join(10_000)
        }
        failure.get()?.let { throw AssertionError("The writer thread failed", it) }
        assertTrue(!writer.isAlive, "The writer thread did not stop")
        println("JVM LiveImage: ${live.version} writes during 1,000 reads, colours seen ${seen.size}")
        assertEquals(setOf(red, blue), seen)
    }

    @Test
    fun aSceneDrawsAgainAfterEachWrite() {
        val size = 16
        val live = LiveImage(size, size, opaque = true)
        var draws = 0
        val scene = ImageComposeScene(size, size) {
            Canvas(Modifier.size(size.dp)) {
                draws++
                drawImage(live.bitmap)
            }
        }
        try {
            assertEquals(0xFF000000.toInt(), centre(scene.render()), "Before the first write")
            assertEquals(1, draws)
            val colours = listOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt(), 0xFF00FF00.toInt(), 0xFFFF0000.toInt())
            for ((n, colour) in colours.withIndex()) {
                live.write(solid(size, colour))
                val rendered = centre(scene.render())
                assertEquals(n + 2, draws, "Draws after write ${n + 1}")
                assertEquals(colour, rendered, "Colour after write ${n + 1}")
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun anImageWithThePainterShowsEachWrite() {
        val size = 16
        val live = LiveImage(size, size)
        val scene = ImageComposeScene(size, size) {
            Image(painter = live.painter, contentDescription = null, modifier = Modifier.size(size.dp))
        }
        try {
            assertEquals(Size(size.toFloat(), size.toFloat()), live.painter.intrinsicSize)
            assertEquals(0, centre(scene.render()), "Before the first write")
            val colours = listOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt(), 0xFF00FF00.toInt(), 0xFFFF0000.toInt())
            for ((n, colour) in colours.withIndex()) {
                live.write(solid(size, colour))
                assertEquals(colour, centre(scene.render()), "Colour after write ${n + 1}")
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun aWriteAfterCloseThrows() {
        val live = LiveImage(4, 3)
        val frame = PixelBuffer.ofInts(IntArray(12) { 0xFFFF0000.toInt() }, 4, 3, AlphaKind.Straight)
        live.write(frame)
        live.close()
        assertFailsWith<IllegalStateException> { live.write(frame) }
        assertFailsWith<IllegalStateException> { live.bitmap }
        // A second close does nothing.
        live.close()
        assertEquals(1, live.version)
    }

    @Test
    fun closeFreesTheSkiaBitmap() {
        val live = LiveImage(4, 3)
        val skia = live.bitmap.asSkiaBitmap()
        assertTrue(!skia.isClosed)
        live.close()
        assertTrue(skia.isClosed, "The Skia bitmap is still open after close")
    }

    @Test
    fun thePainterDrawsNothingAfterClose() {
        val size = 16
        val live = LiveImage(size, size, opaque = true)
        val scene = ImageComposeScene(size, size) {
            Image(painter = live.painter, contentDescription = null, modifier = Modifier.size(size.dp))
        }
        try {
            live.write(solid(size, 0xFF0000FF.toInt()))
            assertEquals(0xFF0000FF.toInt(), centre(scene.render()))
            live.close()
            assertEquals(0, centre(scene.render()), "After close")
        } finally {
            scene.close()
        }
    }

    @Test
    fun aWriterThatWaitsForTheLockDoesNotSpin() {
        val live = LiveImage(4, 3)
        val frame = PixelBuffer.ofInts(IntArray(12) { 0xFFFF0000.toInt() }, 4, 3, AlphaKind.Straight)
        val mx = ManagementFactory.getThreadMXBean()
        val holdMillis = 500L
        var waitedNanos = 0L
        var cpuNanos = 0L
        val writer = Thread {
            val wall = System.nanoTime()
            val cpu = mx.currentThreadCpuTime
            live.write(frame)
            cpuNanos = mx.currentThreadCpuTime - cpu
            waitedNanos = System.nanoTime() - wall
        }
        // The test holds the frame lock, as a long install would, while the writer waits for it.
        live.frameLock.withLock {
            writer.start()
            Thread.sleep(holdMillis)
        }
        writer.join(10_000)
        println("JVM LiveImage: the writer waited ${waitedNanos / 1_000_000} ms and used ${cpuNanos / 1_000_000} ms of CPU")
        assertTrue(waitedNanos >= holdMillis * 1_000_000 / 2, "The writer did not wait for the lock")
        assertTrue(cpuNanos < waitedNanos / 4, "The writer used ${cpuNanos / 1_000_000} ms of CPU while it waited")
        assertEquals(1, live.version)
    }

    @Test
    fun aFrameWrittenInPlaceShowsForEachAlphaKind() {
        val n32 = if (ColorType.N32 == ColorType.BGRA_8888) PixelLayout.BgraBytes else PixelLayout.RgbaBytes
        for (opaque in listOf(false, true)) {
            val live = LiveImage(TestPattern.WIDTH, TestPattern.HEIGHT, opaque)
            val kind = if (opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
            for (frame in listOf(TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight), secondFrame(PixelLayout.ArgbInt, AlphaKind.Straight))) {
                live.write { target ->
                    assertEquals(n32, target.layout, "opaque $opaque")
                    assertEquals(kind, target.alphaKind, "opaque $opaque")
                    assertEquals(0, target.offset)
                    assertEquals(target.width * 4, target.rowStride)
                    frame.convertInto(target)
                    // An opaque image ignores the alpha that the producer writes.
                    if (opaque) for (i in 3..<target.bytes.size step 4) target.bytes[i] = 0
                }
                assertSamePixels(frame.converted(n32, kind), live.bitmap.toPixelBuffer(), tolerance = 0)
            }
            assertEquals(2, live.version)
        }
    }

    @Test
    fun aFillThatThrowsKeepsTheShownFrame() {
        val live = LiveImage(4, 3)
        live.write(PixelBuffer.ofInts(IntArray(12) { 0xFFFF0000.toInt() }, 4, 3, AlphaKind.Straight))
        assertFailsWith<IllegalStateException> {
            live.write { target ->
                PixelBuffer.ofInts(IntArray(12) { 0xFF0000FF.toInt() }, 4, 3, AlphaKind.Straight).convertInto(target)
                throw IllegalStateException("The producer failed")
            }
        }
        assertEquals(1, live.version)
        val shown = live.bitmap.toPixelBuffer()
        for (y in 0..<3) for (x in 0..<4) assertEquals(0xFFFF0000.toInt(), shown.argbAt(x, y), "($x, $y)")
        live.close()
        assertFailsWith<IllegalStateException> { live.write { } }
    }

    private fun centre(image: org.jetbrains.skia.Image): Int {
        val bitmap = Bitmap.makeFromImage(image)
        return try {
            bitmap.getColor(image.width / 2, image.height / 2)
        } finally {
            bitmap.close()
        }
    }
}
