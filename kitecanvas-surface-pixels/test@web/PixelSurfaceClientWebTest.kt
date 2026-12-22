/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi::class)

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.browser.toPixelBuffer
import io.github.yuroyami.kitecanvas.surface.PlatformSurface
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import kotlinx.browser.document
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import kotlin.test.Test
import kotlin.test.assertEquals

/** The client on a canvas in the page. */
class PixelSurfaceClientWebTest {

    private fun canvas(width: Int, height: Int): HTMLCanvasElement =
        (document.createElement("canvas") as HTMLCanvasElement).also {
            it.width = width
            it.height = height
            document.body!!.appendChild(it)
        }

    private fun read(canvas: HTMLCanvasElement) =
        (canvas.getContext("2d") as CanvasRenderingContext2D).getImageData(0.0, 0.0, canvas.width.toDouble(), canvas.height.toDouble()).toPixelBuffer()

    @Test
    fun aWrittenFrameShowsOnTheCanvas() {
        val surface = canvas(FramePattern.WIDTH, FramePattern.HEIGHT)
        val client = PixelSurfaceClient()
        client.write(FramePattern.create())
        client.onSurfaceReady(PlatformSurface(surface), SurfaceSize(surface.width, surface.height))
        val pixels = read(surface)
        val bad = FramePattern.mismatches(surface.width, surface.height, tolerance = 0) { x, y -> pixels.argbAt(x, y) }
        client.close()
        surface.remove()
        assertEquals(emptyList(), bad)
    }

    @Test
    fun fillCutsTheSidesOfAWideFrame() {
        val surface = canvas(FramePattern.HEIGHT, FramePattern.HEIGHT)
        val client = PixelSurfaceClient(FrameScale.Fill)
        client.onSurfaceReady(PlatformSurface(surface), SurfaceSize(surface.width, surface.height))
        client.write(FramePattern.create())
        val pixels = read(surface)
        // The middle column of the surface shows the middle of the frame.
        val want = FramePattern.create().argbAt(FramePattern.WIDTH / 2, FramePattern.HEIGHT / 2)
        assertEquals(want, pixels.argbAt(surface.width / 2, surface.height / 2))
        client.close()
        surface.remove()
    }

    @Test
    fun aSurfaceThatComesAndGoesTwentyTimesGetsOnlyTheDrawsOfItsReadyTimes() {
        val element = canvas(40, 30)
        val surface = PlatformSurface(element)
        val client = PixelSurfaceClient()
        val pixels = FramePattern.create()
        repeat(20) {
            client.write(pixels)
            client.onSurfaceReady(surface, SurfaceSize(40, 30))
            client.write(pixels)
            client.onSurfaceGone(surface)
            client.write(pixels)
        }
        // Two draws in each round: one at ready and one for the write while ready.
        assertEquals(40, client.draws)
        client.close()
        element.remove()
    }
}
