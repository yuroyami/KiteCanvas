/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import kotlinx.cinterop.ExperimentalForeignApi
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.QuartzCore.CALayer
import platform.QuartzCore.CAMetalLayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The client on a bare layer, on the main thread, so each write shows at once. */
@OptIn(ExperimentalForeignApi::class)
class PixelSurfaceClientAppleTest {

    @Test
    fun aWrittenFrameShowsInTheLayer() {
        val layer = CALayer()
        layer.frame = CGRectMake(0.0, 0.0, FramePattern.WIDTH.toDouble(), FramePattern.HEIGHT.toDouble())
        val client = PixelSurfaceClient()
        client.write(FramePattern.create())
        client.onSurfaceReady(layer, SurfaceSize(FramePattern.WIDTH, FramePattern.HEIGHT))
        val pixels = readLayer(layer, FramePattern.WIDTH, FramePattern.HEIGHT)
        val bad = FramePattern.mismatches(FramePattern.WIDTH, FramePattern.HEIGHT, tolerance = 3) { x, y -> pixels[y * FramePattern.WIDTH + x] }
        assertEquals(emptyList(), bad)
        client.onSurfaceGone(layer)
        assertTrue(layer.sublayers.orEmpty().isEmpty(), "the client left its layer behind")
        client.close()
    }

    // A Metal layer does not show its own contents.
    @Test
    fun aWrittenFrameShowsOnAMetalLayer() {
        val layer = CAMetalLayer()
        layer.frame = CGRectMake(0.0, 0.0, FramePattern.WIDTH.toDouble(), FramePattern.HEIGHT.toDouble())
        val client = PixelSurfaceClient()
        client.onSurfaceReady(layer, SurfaceSize(FramePattern.WIDTH, FramePattern.HEIGHT))
        client.write(FramePattern.create())
        val shown = layer.sublayers.orEmpty().single() as CALayer
        val pixels = readLayer(shown, FramePattern.WIDTH, FramePattern.HEIGHT)
        val bad = FramePattern.mismatches(FramePattern.WIDTH, FramePattern.HEIGHT, tolerance = 3) { x, y -> pixels[y * FramePattern.WIDTH + x] }
        assertEquals(emptyList(), bad)
        client.close()
    }

    @Test
    fun theImagesOfAStreamShareFewArrays() {
        val pool = ImagePool()
        val pixels = FramePattern.create()
        repeat(50) { CGImageRelease(pool.imageOf(pixels)) }
        assertEquals(1, pool.arrays)
        val held = List(3) { pool.imageOf(pixels) }
        assertEquals(3, pool.arrays)
        held.forEach { CGImageRelease(it) }
        assertEquals(1, pool.arrays)
    }

    @Test
    fun fitDrawsBlackBarsBesideATallerSurface() {
        val layer = CALayer()
        layer.frame = CGRectMake(0.0, 0.0, FramePattern.WIDTH.toDouble(), FramePattern.HEIGHT * 3.0)
        val client = PixelSurfaceClient(FrameScale.Fit)
        client.onSurfaceReady(layer, SurfaceSize(FramePattern.WIDTH, FramePattern.HEIGHT * 3))
        client.write(FramePattern.create())
        val h = FramePattern.HEIGHT * 3
        val pixels = readLayer(layer, FramePattern.WIDTH, h)
        assertEquals(0xFF000000.toInt(), pixels[2 * FramePattern.WIDTH + 2], "top bar")
        assertEquals(0xFF000000.toInt(), pixels[(h - 2) * FramePattern.WIDTH + 2], "bottom bar")
        client.close()
    }
}
