/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FrameStoreTest {

    private class Frame(val id: Int)

    private val drawn = mutableListOf<String>()
    private val freed = mutableListOf<Int>()
    private var next = 0
    private val reuses = mutableListOf<Int?>()
    private val store = FrameStore<String, Frame>(
        convert = { _, reuse -> reuses += reuse?.id; Frame(next++) },
        draw = { surface, frame -> drawn += "$surface:${frame.id}" },
        free = { freed += it.id },
    )
    private val pixels = PixelBuffer.ofInts(IntArray(4), 2, 2, AlphaKind.Opaque)

    @Test
    fun aFrameWrittenWithNoSurfaceShowsWhenASurfaceIsReady() {
        store.write(pixels)
        assertEquals(emptyList(), drawn)
        store.ready("a")
        assertEquals(listOf("a:0"), drawn)
    }

    @Test
    fun aWriteDrawsOnTheReadySurfaceAndAGoneSurfaceGetsNoDraw() {
        store.ready("a")
        store.write(pixels)
        store.gone("a")
        store.write(pixels)
        store.ready("b")
        assertEquals(listOf("a:0", "b:1"), drawn)
    }

    @Test
    fun aGoneCallForAnOldSurfaceKeepsTheNewOne() {
        store.ready("a")
        store.ready("b")
        store.gone("a")
        store.write(pixels)
        assertEquals(listOf("b:0"), drawn)
    }

    @Test
    fun theThirdWriteGetsTheFirstFrameToReuse() {
        store.write(pixels)
        store.write(pixels)
        store.write(pixels)
        store.ready("a")
        assertEquals(listOf("a:2"), drawn)
        assertEquals(listOf(null, null, 0), reuses)
        // The fake makes a new frame each time, so the store frees the spare one.
        assertEquals(listOf(0), freed)
    }

    @Test
    fun closeFreesBothFramesAndAWriteAfterCloseThrows() {
        store.write(pixels)
        store.write(pixels)
        store.close()
        store.close()
        assertEquals(setOf(0, 1), freed.toSet())
        assertEquals(2, freed.size)
        assertFailsWith<IllegalStateException> { store.write(pixels) }
    }

    @Test
    fun fitKeepsTheWholeFrameAndFillCoversTheSurface() {
        val fit = placeFrame(160, 90, 400.0, 400.0, FrameScale.Fit)
        assertEquals(listOf(0.0, 87.5, 400.0, 225.0), listOf(fit.left, fit.top, fit.width, fit.height))
        val fill = placeFrame(160, 90, 400.0, 400.0, FrameScale.Fill)
        assertEquals(400.0, fill.height)
        assertEquals(-(fill.width - 400.0) / 2, fill.left)
        val same = placeFrame(7, 5, 7.0, 5.0, FrameScale.Fit)
        assertEquals(listOf(0.0, 0.0, 7.0, 5.0), listOf(same.left, same.top, same.width, same.height))
    }
}
