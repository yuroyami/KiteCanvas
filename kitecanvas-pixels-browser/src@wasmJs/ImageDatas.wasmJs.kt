/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

// Kotlin 2.5 marks every js() call on wasmJs as experimental interop. No other way reaches ImageData's bytes.
@file:OptIn(ExperimentalWasmJsInterop::class)

package io.github.yuroyami.kitecanvas.pixels.browser

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import org.w3c.dom.ImageData

// A Kotlin ByteArray on wasmJs lives in the garbage-collected heap, which JavaScript cannot read, and
// Kotlin/Wasm has no bulk copy into a typed array. So the bytes cross as one string. The loop over the
// characters runs inside JavaScript, not as one call across the boundary for each byte.
// Into an ImageData, each character holds two bytes, which halves the characters. Out of an ImageData,
// each character holds one byte (Latin-1), because String.fromCharCode takes a typed array as it is.
// Both forms are safe because nothing encodes the string on the way.

internal actual fun imageDataOf(source: PixelBuffer): ImageData {
    val width = source.width
    val height = source.height
    val rowBytes = width * 4
    val bytes = source.bytes
    // Two bytes in each character, the first byte low, as a Uint16Array reads them on a little-endian host.
    val chars = CharArray(rowBytes * height / 2)
    var at = 0
    for (y in 0..<height) {
        var i = source.offset + y * source.rowStride
        val end = i + rowBytes
        while (i < end) {
            chars[at++] = ((bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)).toChar()
            i += 2
        }
    }
    return imageDataOfPairs(chars.concatToString(), width, height)
}

internal actual fun bytesOf(image: ImageData): ByteArray {
    val packed = latin1Of(image)
    return ByteArray(packed.length) { packed[it].code.toByte() }
}

internal actual fun colorSpaceOf(image: ImageData): String? = colorSpaceOfImage(image)

private fun imageDataOfPairs(packed: String, width: Int, height: Int): ImageData = js(
    """(() => {
        const pairs = new Uint16Array(packed.length);
        for (let i = 0; i < packed.length; i++) pairs[i] = packed.charCodeAt(i);
        return new ImageData(new Uint8ClampedArray(pairs.buffer), width, height, { colorSpace: 'srgb' });
    })()""",
)

private fun latin1Of(image: ImageData): String = js(
    """(() => {
        const data = image.data;
        const parts = [];
        for (let i = 0; i < data.length; i += 8192) parts.push(String.fromCharCode.apply(null, data.subarray(i, i + 8192)));
        return parts.join('');
    })()""",
)

private fun colorSpaceOfImage(image: ImageData): String? = js("image.colorSpace ?? null")
