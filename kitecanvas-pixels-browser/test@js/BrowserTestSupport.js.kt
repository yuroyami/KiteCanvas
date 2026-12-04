/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.browser

import org.w3c.dom.ImageData

internal actual fun byteAt(image: ImageData, index: Int): Int = image.data.asDynamic()[index] as Int

internal actual fun filledImageData(width: Int, height: Int, value: (Int) -> Int): ImageData {
    val image: ImageData = js("new ImageData(width, height, { colorSpace: 'srgb' })")
    val data = image.data.asDynamic()
    for (i in 0..<width * height * 4) data[i] = value(i)
    return image
}

internal actual fun displayP3ImageData(width: Int, height: Int): ImageData =
    js("new ImageData(width, height, { colorSpace: 'display-p3' })")

internal actual fun drawOver(bottom: ImageData, top: ImageData): ImageData = js(
    """(function () {
        var canvas = new OffscreenCanvas(bottom.width, bottom.height);
        var context = canvas.getContext('2d', { colorSpace: 'srgb' });
        context.putImageData(bottom, 0, 0);
        var layer = new OffscreenCanvas(top.width, top.height);
        layer.getContext('2d', { colorSpace: 'srgb' }).putImageData(top, 0, 0);
        context.globalCompositeOperation = 'source-over';
        context.drawImage(layer, 0, 0);
        return context.getImageData(0, 0, bottom.width, bottom.height, { colorSpace: 'srgb' });
    })()""",
)
