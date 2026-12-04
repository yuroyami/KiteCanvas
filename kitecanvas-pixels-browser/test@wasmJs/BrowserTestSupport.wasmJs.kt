/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalWasmJsInterop::class)

package io.github.yuroyami.kitecanvas.pixels.browser

import org.w3c.dom.ImageData

internal actual fun byteAt(image: ImageData, index: Int): Int = dataByte(image, index)

internal actual fun filledImageData(width: Int, height: Int, value: (Int) -> Int): ImageData {
    val image = newImageData(width, height, "srgb")
    for (i in 0..<width * height * 4) setDataByte(image, i, value(i))
    return image
}

internal actual fun displayP3ImageData(width: Int, height: Int): ImageData = newImageData(width, height, "display-p3")

internal actual fun drawOver(bottom: ImageData, top: ImageData): ImageData = js(
    """(() => {
        const canvas = new OffscreenCanvas(bottom.width, bottom.height);
        const context = canvas.getContext('2d', { colorSpace: 'srgb' });
        context.putImageData(bottom, 0, 0);
        const layer = new OffscreenCanvas(top.width, top.height);
        layer.getContext('2d', { colorSpace: 'srgb' }).putImageData(top, 0, 0);
        context.globalCompositeOperation = 'source-over';
        context.drawImage(layer, 0, 0);
        return context.getImageData(0, 0, bottom.width, bottom.height, { colorSpace: 'srgb' });
    })()""",
)

private fun dataByte(image: ImageData, index: Int): Int = js("image.data[index]")

private fun setDataByte(image: ImageData, index: Int, value: Int): Unit = js("image.data[index] = value")

private fun newImageData(width: Int, height: Int, space: String): ImageData =
    js("new ImageData(width, height, { colorSpace: space })")
