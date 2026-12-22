/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.browser.toImageData
import io.github.yuroyami.kitecanvas.surface.PlatformSurface
import kotlinx.browser.document
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement

// Each frame lives in a canvas of its own, because putImageData does not scale.
internal actual fun newFrameStore(scale: FrameScale): FrameStore<PlatformSurface, *> =
    FrameStore<PlatformSurface, HTMLCanvasElement>(
        convert = ::stage,
        draw = { surface, frame -> draw(surface.canvas, frame, scale) },
        free = { it.width = 0; it.height = 0 },
    )

// The ImageData hand-off is experimental while kotlinx-browser is Alpha.
@OptIn(ExperimentalKiteCanvasApi::class)
private fun stage(pixels: PixelBuffer, reuse: HTMLCanvasElement?): HTMLCanvasElement {
    val canvas = reuse ?: document.createElement("canvas") as HTMLCanvasElement
    if (canvas.width != pixels.width) canvas.width = pixels.width
    if (canvas.height != pixels.height) canvas.height = pixels.height
    canvas.context2d().putImageData(pixels.toImageData(), 0.0, 0.0)
    return canvas
}

private fun draw(surface: HTMLCanvasElement, frame: HTMLCanvasElement, scale: FrameScale) {
    val g = surface.context2d()
    val w = surface.width.toDouble()
    val h = surface.height.toDouble()
    val place = placeFrame(frame.width, frame.height, w, h, scale)
    g.setBlackFill()
    g.fillRect(0.0, 0.0, w, h)
    g.drawImage(frame, place.left, place.top, place.width, place.height)
}

private fun HTMLCanvasElement.context2d(): CanvasRenderingContext2D =
    checkNotNull(getContext("2d") as CanvasRenderingContext2D?) { "The canvas has no 2D context" }

// fillStyle has another type on JS than on wasmJs.
internal expect fun CanvasRenderingContext2D.setBlackFill()
