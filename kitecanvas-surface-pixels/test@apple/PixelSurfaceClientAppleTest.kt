/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.QuartzCore.CALayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The client on a bare layer, on the main thread, so each write shows at once. */
@OptIn(ExperimentalForeignApi::class)
class PixelSurfaceClientAppleTest {

    @Test
    fun aWrittenFrameShowsInTheLayer() {
        val layer = CALayer()
        layer.frame = CGRectMake(0.0, 0.0, FramePattern.WIDTH.toDouble(), FramePattern.HEIGHT.toDouble())
        val client = PixelSurfaceClient()
        client.write(FramePattern.create())
        client.onSurfaceReady(layer, FramePattern.WIDTH, FramePattern.HEIGHT)
        val pixels = readLayer(layer, FramePattern.WIDTH, FramePattern.HEIGHT)
        val bad = FramePattern.mismatches(FramePattern.WIDTH, FramePattern.HEIGHT, tolerance = 3) { x, y -> pixels[y * FramePattern.WIDTH + x] }
        assertEquals(emptyList(), bad)
        client.onSurfaceGone(layer)
        assertNull(layer.contents)
        client.close()
    }

    @Test
    fun fitDrawsBlackBarsBesideATallerSurface() {
        val layer = CALayer()
        layer.frame = CGRectMake(0.0, 0.0, FramePattern.WIDTH.toDouble(), FramePattern.HEIGHT * 3.0)
        val client = PixelSurfaceClient(FrameScale.Fit)
        client.onSurfaceReady(layer, FramePattern.WIDTH, FramePattern.HEIGHT * 3)
        client.write(FramePattern.create())
        val h = FramePattern.HEIGHT * 3
        val pixels = readLayer(layer, FramePattern.WIDTH, h)
        assertEquals(0xFF000000.toInt(), pixels[2 * FramePattern.WIDTH + 2], "top bar")
        assertEquals(0xFF000000.toInt(), pixels[(h - 2) * FramePattern.WIDTH + 2], "bottom bar")
        client.close()
    }
}
