/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.browser.toImageData
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import kotlinx.browser.document
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement

/**
 * Shows pixel frames on an `HTMLCanvasElement`, for example the canvas of a `KiteSurfaceElement`.
 *
 * Set it as the client of a host. [write] copies a frame and shows it when the host has a surface.
 * A frame written with no surface stays, and it shows when the next surface is ready.
 * The client draws with the 2D context of the canvas, so the canvas must not have another context.
 * Call [close] to free the frames. After [close], [write] throws [IllegalStateException].
 */
public class PixelSurfaceClient(
    /** How the frame scales to the surface. */
    public val scale: FrameScale = FrameScale.Fit,
) : SurfaceClient<HTMLCanvasElement> {

    // Each frame lives in a canvas of its own, because putImageData does not scale.
    private val store = FrameStore<HTMLCanvasElement, HTMLCanvasElement>(
        convert = ::stage,
        draw = ::drawFrame,
        free = { it.width = 0; it.height = 0 },
    )

    internal val draws: Int get() = store.draws

    /** Copies [pixels] and shows them. A later change to [pixels] does not show. */
    public fun write(pixels: PixelBuffer) {
        store.write(pixels)
    }

    /** Frees the frames. A second call does nothing. */
    public fun close() {
        store.close()
    }

    override fun onSurfaceReady(surface: HTMLCanvasElement, widthPx: Int, heightPx: Int): Unit = store.ready(surface)

    override fun onSurfaceResized(surface: HTMLCanvasElement, widthPx: Int, heightPx: Int): Unit = store.ready(surface)

    override fun onSurfaceGone(surface: HTMLCanvasElement): Unit = store.gone(surface)

    // The ImageData hand-off is experimental while kotlinx-browser is Alpha.
    @OptIn(ExperimentalKiteCanvasApi::class)
    private fun stage(pixels: PixelBuffer, reuse: HTMLCanvasElement?): HTMLCanvasElement {
        val canvas = reuse ?: document.createElement("canvas") as HTMLCanvasElement
        if (canvas.width != pixels.width) canvas.width = pixels.width
        if (canvas.height != pixels.height) canvas.height = pixels.height
        context(canvas).putImageData(pixels.toImageData(), 0.0, 0.0)
        return canvas
    }

    private fun drawFrame(surface: HTMLCanvasElement, frame: HTMLCanvasElement) {
        val g = context(surface)
        val w = surface.width.toDouble()
        val h = surface.height.toDouble()
        val place = placeFrame(frame.width, frame.height, w, h, scale)
        g.setBlackFill()
        g.fillRect(0.0, 0.0, w, h)
        g.drawImage(frame, place.left, place.top, place.width, place.height)
    }

    private fun context(canvas: HTMLCanvasElement): CanvasRenderingContext2D =
        checkNotNull(canvas.getContext("2d") as CanvasRenderingContext2D?) { "The canvas has no 2D context" }
}

// fillStyle has another type on JS than on wasmJs.
internal expect fun CanvasRenderingContext2D.setBlackFill()
