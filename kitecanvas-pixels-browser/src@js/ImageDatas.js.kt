/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.browser

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint8ClampedArray
import org.w3c.dom.ImageData

// A Kotlin ByteArray is an Int8Array on JS. A Uint8ClampedArray view of its buffer reads the same bytes
// as 0 to 255. A set or a copy between two Uint8ClampedArrays converts no value.

internal actual fun imageDataOf(source: PixelBuffer): ImageData {
    val bytes = source.bytes.unsafeCast<Int8Array>()
    val rowBytes = source.width * 4
    val size = rowBytes * source.height
    val start = bytes.byteOffset + source.offset
    val data = if (source.rowStride == rowBytes) {
        // One copy of the whole block.
        Uint8ClampedArray(bytes.buffer, start, size).slice()
    } else {
        // One copy for each row, so the padding at the end of each row stays out.
        val target = Uint8ClampedArray(size)
        for (y in 0..<source.height) {
            target.set(Uint8ClampedArray(bytes.buffer, start + y * source.rowStride, rowBytes), y * rowBytes)
        }
        target
    }
    return newImageData(data, source.width, source.height)
}

internal actual fun bytesOf(image: ImageData): ByteArray {
    val data = image.data
    return Int8Array(data.buffer, data.byteOffset, data.length).slice().unsafeCast<ByteArray>()
}

internal actual fun colorSpaceOf(image: ImageData): String? = image.asDynamic().colorSpace as String?

private fun newImageData(data: Uint8ClampedArray, width: Int, height: Int): ImageData =
    js("new ImageData(data, width, height, { colorSpace: 'srgb' })")

private fun Uint8ClampedArray.slice(): Uint8ClampedArray = asDynamic().slice().unsafeCast<Uint8ClampedArray>()

private fun Int8Array.slice(): Int8Array = asDynamic().slice().unsafeCast<Int8Array>()
