/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.skia

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/** The JVM heap that [toSkiaBitmap] allocates for one full HD frame. */
class ToSkiaBitmapAllocationTest {

    @Test
    fun aFullHdFrameAllocatesNoArrayOfTheFrameSize() {
        val width = 1920
        val height = 1080
        val frameBytes = width.toLong() * height * 4
        val mx = ManagementFactory.getThreadMXBean()
        // The build compiles against the JDK 11 API, which lacks this method, so call it by reflection.
        val allocatedBytes = com.sun.management.ThreadMXBean::class.java.getMethod("getCurrentThreadAllocatedBytes")
        val master = PixelBuffer.ofInts(IntArray(width * height) { 0x80FF8040.toInt() + it }, width, height, AlphaKind.Straight)
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val buffer = master.converted(layout, alphaKind)
            // Warm up, so class loading and the JIT do not count.
            repeat(3) { buffer.toSkiaBitmap().close() }
            val before = allocatedBytes.invoke(mx) as Long
            val bitmap = buffer.toSkiaBitmap()
            val allocated = allocatedBytes.invoke(mx) as Long - before
            bitmap.close()
            println("toSkiaBitmap 1920x1080 $layout $alphaKind: $allocated bytes on the JVM heap")
            assertTrue(allocated < frameBytes / 4, "$layout $alphaKind allocated $allocated bytes for a frame of $frameBytes bytes")
        }
    }
}
