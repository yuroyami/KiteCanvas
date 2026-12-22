/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Makes a surface of this platform that only its identity matters for. */
internal expect fun testSurface(): PlatformSurface

/** The state that every host shares. */
class SurfaceLifecycleTest {

    private val events = mutableListOf<String>()
    private val host = SurfaceLifecycle()
    private val surface = testSurface()

    private open inner class Named(private val name: String) : SurfaceClient {
        override fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize) { events += "$name ready ${size.widthPx}x${size.heightPx}" }
        override fun onSurfaceResized(surface: PlatformSurface, size: SurfaceSize) { events += "$name resized ${size.widthPx}x${size.heightPx}" }
        override fun onSurfaceRedrawNeeded(surface: PlatformSurface) { events += "$name redraw" }
        override fun onSurfaceGone(surface: PlatformSurface) { events += "$name gone" }
    }

    @Test
    fun aClientSeesReadyResizedAndGoneOnce() {
        host.client = Named("a")
        host.show(surface, SurfaceSize(4, 2))
        host.show(surface, SurfaceSize(4, 2))
        host.show(surface, SurfaceSize(8, 2))
        host.drop()
        host.drop()
        assertEquals(listOf("a ready 4x2", "a resized 8x2", "a gone"), events)
    }

    @Test
    fun anEmptySizeIsNotReady() {
        host.client = Named("a")
        host.show(surface, null)
        host.show(surface, SurfaceSize(4, 2))
        host.show(surface, null)
        host.show(surface, SurfaceSize(4, 2))
        assertEquals(listOf("a ready 4x2", "a gone", "a ready 4x2"), events)
    }

    @Test
    fun aChangeOfTheScaleAloneIsAResize() {
        host.client = Named("a")
        host.show(surface, SurfaceSize(4, 2, 1f))
        host.show(surface, SurfaceSize(4, 2, 2f))
        assertEquals(listOf("a ready 4x2", "a resized 4x2"), events)
    }

    @Test
    fun aClientSetInsideGoneIsTheOnlyOneThatGetsTheSurface() {
        val last = Named("c")
        host.client = object : Named("a") {
            override fun onSurfaceGone(surface: PlatformSurface) {
                super.onSurfaceGone(surface)
                host.client = last
            }
        }
        host.show(surface, SurfaceSize(4, 2))
        host.client = Named("b")
        assertEquals(listOf("a ready 4x2", "a gone", "c ready 4x2"), events)
        host.drop()
        assertEquals("c gone", events.last())
    }

    @Test
    fun aClientRemovedInsideReadyGetsGoneAfterReadyReturns() {
        host.client = object : Named("a") {
            override fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize) {
                host.client = null
                super.onSurfaceReady(surface, size)
            }
        }
        host.show(surface, SurfaceSize(4, 2))
        assertEquals(listOf("a ready 4x2", "a gone"), events)
    }

    @Test
    fun aClientThatThrowsInGoneStillFreesTheSurfaceAndGivesWayToTheNextOne() {
        host.client = object : Named("a") {
            override fun onSurfaceGone(surface: PlatformSurface) = error("client failed")
        }
        host.show(surface, SurfaceSize(4, 2))
        assertFailsWith<IllegalStateException> { host.client = Named("b") }
        assertEquals(listOf("a ready 4x2", "b ready 4x2"), events)
        host.drop { events += "free" }
        assertEquals(listOf("b gone", "free"), events.takeLast(2))

        events.clear()
        host.client = object : Named("c") {
            override fun onSurfaceGone(surface: PlatformSurface) = error("client failed")
        }
        host.show(surface, SurfaceSize(4, 2))
        assertFailsWith<IllegalStateException> { host.drop { events += "free" } }
        assertEquals(listOf("c ready 4x2", "free"), events)
    }

    @Test
    fun aRedrawReachesAReadyClientOnly() {
        host.redraw()
        host.client = Named("a")
        host.redraw()
        host.show(surface, SurfaceSize(4, 2))
        assertEquals(listOf("a ready 4x2"), events)
        host.redraw()
        assertEquals("a redraw", events.last())
    }

    @Test
    fun anotherSurfaceTakesThePlaceOfTheFirst() {
        host.client = Named("a")
        host.show(surface, SurfaceSize(4, 2))
        host.show(testSurface(), SurfaceSize(4, 2))
        assertEquals(listOf("a ready 4x2", "a gone", "a ready 4x2"), events)
    }

    @Test
    fun aSizeWithNoPixelsIsRefused() {
        assertFailsWith<IllegalArgumentException> { SurfaceSize(0, 4) }
        assertFailsWith<IllegalArgumentException> { SurfaceSize(4, -1) }
        assertFailsWith<IllegalArgumentException> { SurfaceSize(4, 4, 0f) }
    }
}
