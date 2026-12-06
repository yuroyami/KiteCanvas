/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

// Kotlin 2.5 marks every js() call on wasmJs as experimental interop. No other way reaches ImageData's bytes.
@file:OptIn(ExperimentalWasmJsInterop::class, UnsafeWasmMemoryApi::class)

package io.github.yuroyami.kitecanvas.pixels.browser

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.WebAssembly
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator
import org.w3c.dom.ImageData

// A Kotlin ByteArray on wasmJs lives in the garbage-collected heap, which JavaScript cannot read.
// So the bytes cross through the linear memory of the Wasm module, which JavaScript reads as an ArrayBuffer.
// Kotlin moves four bytes with each load or store, and JavaScript copies the whole frame in one call.

internal actual fun imageDataOf(source: PixelBuffer): ImageData {
    val width = source.width
    val height = source.height
    val bytes = source.bytes
    return withScopedMemoryAllocator { allocator ->
        val start = allocator.allocate(width * height * 4)
        var at = start
        for (y in 0..<height) {
            var i = source.offset + y * source.rowStride
            repeat(width) {
                at.storeInt(packLittleEndian(bytes, i))
                at += 4
                i += 4
            }
        }
        imageDataOfMemory(wasmMemory, start.address.toInt(), width, height)
    }
}

internal actual fun bytesOf(image: ImageData): ByteArray {
    val length = image.width * image.height * 4
    val bytes = ByteArray(length)
    withScopedMemoryAllocator { allocator ->
        val start = allocator.allocate(length)
        copyImageDataIntoMemory(image, wasmMemory, start.address.toInt())
        var at = start
        var i = 0
        while (i < length) {
            unpackLittleEndian(at.loadInt(), bytes, i)
            at += 4
            i += 4
        }
    }
    return bytes
}

internal actual fun colorSpaceOf(image: ImageData): String? = colorSpaceOfImage(image)

/** The four bytes at [i] as one Int, the first byte lowest, as the linear memory stores an Int. */
@Suppress("NOTHING_TO_INLINE")
private inline fun packLittleEndian(bytes: ByteArray, i: Int): Int =
    (bytes[i].toInt() and 0xFF) or
        ((bytes[i + 1].toInt() and 0xFF) shl 8) or
        ((bytes[i + 2].toInt() and 0xFF) shl 16) or
        (bytes[i + 3].toInt() shl 24)

@Suppress("NOTHING_TO_INLINE")
private inline fun unpackLittleEndian(v: Int, bytes: ByteArray, i: Int) {
    bytes[i] = v.toByte()
    bytes[i + 1] = (v shr 8).toByte()
    bytes[i + 2] = (v shr 16).toByte()
    bytes[i + 3] = (v ushr 24).toByte()
}

// slice() copies the bytes out of the linear memory, so the ImageData keeps them after the allocator frees them.
private fun imageDataOfMemory(memory: WebAssembly.Memory, address: Int, width: Int, height: Int): ImageData = js(
    "new ImageData(new Uint8ClampedArray(memory.buffer, address, width * height * 4).slice(), width, height, { colorSpace: 'srgb' })",
)

private fun copyImageDataIntoMemory(image: ImageData, memory: WebAssembly.Memory, address: Int): Unit = js(
    "new Uint8Array(memory.buffer, address, image.data.length).set(image.data)",
)

private fun colorSpaceOfImage(image: ImageData): String? = js("image.colorSpace ?? null")
