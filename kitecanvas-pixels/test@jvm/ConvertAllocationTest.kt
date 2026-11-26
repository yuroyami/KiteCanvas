/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertTrue

class ConvertAllocationTest {

    @Test
    fun convertIntoAllocatesAlmostNothing() {
        val mx = ManagementFactory.getThreadMXBean()
        // The build compiles against the JDK 11 API, which lacks this method, so call it by reflection.
        val allocatedBytes = com.sun.management.ThreadMXBean::class.java.getMethod("getCurrentThreadAllocatedBytes")
        val size = 256
        val source = PixelBuffer.ofBytes(ByteArray(size * size * 4) { it.toByte() }, size, size, PixelLayout.RgbaBytes, AlphaKind.Straight)
        val target = PixelBuffer.ofInts(IntArray(size * size), size, size, AlphaKind.Premultiplied)

        // Warm up, so the JIT and class loading do not count.
        repeat(50) {
            source.convertInto(target)
            allocatedBytes.invoke(mx)
        }

        val before = allocatedBytes.invoke(mx) as Long
        source.convertInto(target)
        val allocated = allocatedBytes.invoke(mx) as Long - before
        assertTrue(allocated < 16 * 1024, "convertInto allocated $allocated bytes")
    }
}
