/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.ImageBitmap
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.convertInto
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * One Compose image that takes new pixels many times per second, for example a video frame.
 *
 * [write] copies a frame into the image and allocates nothing.
 * One thread at a time calls [write]. It can be any thread.
 * Read [bitmap] on the thread that draws. The read installs the newest frame.
 * A draw shows the frame before a write or the frame after it, never parts of both.
 *
 * Before the first write the image is transparent. With [AlphaKind.Opaque] it is black.
 * Throws [IllegalArgumentException] for a width or a height of 0,
 * or when one frame does not fit in one `ByteArray`.
 */
@OptIn(ExperimentalAtomicApi::class)
public class LiveImage(
    /** The width in pixels. */
    public val width: Int,
    /** The height in pixels. */
    public val height: Int,
    alpha: AlphaKind,
) {
    private val platform: LiveImagePlatform

    // The writer fills `scratch`. `pending` holds the newest frame that is not installed yet.
    private var scratch: StagingBuffer
    private var pending: StagingBuffer
    private var dirty = false
    private val locked = AtomicBoolean(false)
    private val versionState = mutableIntStateOf(0)

    init {
        require(width > 0 && height > 0) { "A LiveImage cannot be ${width}x$height" }
        require(width.toLong() * height * 4 <= Int.MAX_VALUE) { "A ${width}x$height frame does not fit in one ByteArray" }
        platform = LiveImagePlatform(width, height, opaque = alpha == AlphaKind.Opaque)
        scratch = platform.newStagingBuffer()
        pending = platform.newStagingBuffer()
    }

    /**
     * The image. Always the same instance.
     *
     * Read it on the thread that draws. The read installs the newest frame from [write],
     * and it reads [version], so a draw scope that reads it draws again after each write.
     * An [AlphaKind.Opaque] image has `hasAlpha` false.
     */
    public val bitmap: ImageBitmap
        get() {
            versionState.intValue
            lock()
            try {
                if (dirty) {
                    platform.install(pending.installSource)
                    dirty = false
                }
            } finally {
                unlock()
            }
            return platform.image
        }

    /** Compose state that starts at 0 and grows by one after each [write]. */
    public val version: Int
        get() = versionState.intValue

    /**
     * Copies [pixels] into the image. Allocates nothing.
     *
     * A later change to [pixels] does not show in the image.
     * One thread at a time calls it, on any thread. It can wait for the time of one install in [bitmap].
     * Throws [IllegalArgumentException] when the size of [pixels] differs from the size of the image.
     */
    public fun write(pixels: PixelBuffer) {
        require(pixels.width == width && pixels.height == height) {
            "The frame is ${pixels.width}x${pixels.height}, but the image is ${width}x$height"
        }
        pixels.convertInto(scratch.convertTarget)
        lock()
        try {
            val filled = scratch
            scratch = pending
            pending = filled
            dirty = true
        } finally {
            unlock()
        }
        versionState.intValue += 1
    }

    // A spin lock. Each holder keeps it for one swap or one install.
    private fun lock() {
        while (!locked.compareAndSet(expectedValue = false, newValue = true)) {
            // Spin.
        }
    }

    private fun unlock() {
        locked.store(false)
    }
}

/**
 * One frame buffer that [LiveImagePlatform] installs with no conversion.
 *
 * [convertTarget] and [installSource] wrap the same array. They can differ in their alpha kind.
 */
internal class StagingBuffer(val convertTarget: PixelBuffer, val installSource: PixelBuffer)

/** The platform image of a [LiveImage]. Only the thread that draws calls [install]. */
internal expect class LiveImagePlatform(width: Int, height: Int, opaque: Boolean) {
    /** The Compose image. Always the same instance. */
    val image: ImageBitmap

    /** Returns a new frame buffer of the size of the image. */
    fun newStagingBuffer(): StagingBuffer

    /** Copies [source], the [StagingBuffer.installSource] of a buffer from [newStagingBuffer], into the image. */
    fun install(source: PixelBuffer)
}
