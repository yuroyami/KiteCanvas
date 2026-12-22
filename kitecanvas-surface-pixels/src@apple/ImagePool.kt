/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.convertInto
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.Pinned
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.convert
import kotlinx.cinterop.pin
import kotlinx.cinterop.staticCFunction
import platform.CoreGraphics.CGColorRenderingIntent
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGDataProviderCreateWithData
import platform.CoreGraphics.CGDataProviderRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageCreate
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceSRGB

/**
 * Makes `CGImage` frames in memory that it uses again.
 *
 * An image reads its pixels from an array of the pool. The array is free for the next image when the last
 * owner of the image, for example Core Animation, has released it. Any thread can release it.
 */
internal class ImagePool {

    /** The pixels of one image. */
    private class Slot(val pool: ImagePool, val ints: IntArray) {
        // Pinned only while an image reads it: a pinned array is never collected.
        var pinned: Pinned<IntArray>? = null
    }

    private val lock = reentrantLock()
    private var idle: Slot? = null

    /** The arrays that an image or the pool holds, for tests. */
    internal var arrays: Int = 0
        private set

    /** A new image with a copy of [pixels]. The caller releases it. */
    fun imageOf(pixels: PixelBuffer): CGImageRef {
        val width = pixels.width
        val height = pixels.height
        require(width > 0 && height > 0) { "A frame cannot be ${width}x$height" }
        val slot = take(width * height)
        val kind = if (pixels.alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
        try {
            pixels.convertInto(PixelBuffer.ofInts(slot.ints, width, height, kind))
        } catch (failure: Throwable) {
            give(slot)
            throw failure
        }
        val pinned = slot.ints.pin()
        slot.pinned = pinned
        val provider = CGDataProviderCreateWithData(
            StableRef.create(slot).asCPointer(),
            pinned.addressOf(0),
            (slot.ints.size * 4L).convert(),
            staticCFunction { info, _, _ ->
                val ref = info!!.asStableRef<Slot>()
                val done = ref.get()
                ref.dispose()
                done.pool.give(done)
            },
        )
        val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
        // Every Apple target is little-endian, so 0xAARRGGBB is B, G, R, A in memory.
        val alpha = if (kind == AlphaKind.Opaque) CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst else CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst
        val image = CGImageCreate(
            width.convert(), height.convert(), 8.convert(), 32.convert(), (width * 4L).convert(), space,
            kCGBitmapByteOrder32Little or alpha.value, provider, null, true, CGColorRenderingIntent.kCGRenderingIntentDefault,
        )
        CGColorSpaceRelease(space)
        CGDataProviderRelease(provider)
        return checkNotNull(image) { "Core Graphics made no image for a ${width}x$height frame" }
    }

    private fun take(size: Int): Slot = lock.withLock {
        val slot = idle
        idle = null
        if (slot != null && slot.ints.size == size) return slot
        if (slot == null) arrays++
        Slot(this, IntArray(size))
    }

    // Keeps one array for the next image. A stream of frames has one in the layer, one new and one idle.
    private fun give(slot: Slot) = lock.withLock {
        slot.pinned?.unpin()
        slot.pinned = null
        if (idle == null) idle = slot else arrays--
    }
}
