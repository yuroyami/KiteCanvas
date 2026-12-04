/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.IntSize
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.convertInto
import kotlinx.atomicfu.atomic
import kotlin.math.roundToInt

/**
 * One Compose image that takes new pixels many times per second, for example a video frame.
 *
 * [write] copies a frame into the image. One thread at a time calls [write]. It can be any thread.
 * Draw the image with [painter], for example `Image(painter = live.painter, contentDescription = null)`.
 * The painter draws the newest frame and draws again after each write.
 * On the JVM, a test shows that a draw never shows parts of two frames.
 *
 * Before the first write the image is transparent. When [opaque] is true it is black,
 * and every frame is drawn with alpha 255.
 * Throws [IllegalArgumentException] for a width or a height of 0,
 * or when one frame does not fit in one `ByteArray`.
 */
@ExperimentalKiteCanvasApi
public class LiveImage @kotlin.jvm.JvmOverloads constructor(
    /** The width in pixels. */
    public val width: Int,
    /** The height in pixels. */
    public val height: Int,
    /** True when the image ignores the alpha of each frame and draws every pixel with alpha 255. */
    public val opaque: Boolean = false,
) {
    private val platform: LiveImagePlatform

    // The writer fills `scratch`. `pending` holds the newest frame that is not installed yet.
    private var scratch: StagingBuffer
    private var pending: StagingBuffer
    private var dirty = false
    private val locked = atomic(false)
    private val versionState = mutableIntStateOf(0)

    init {
        require(width > 0 && height > 0) { "A LiveImage cannot be ${width}x$height" }
        require(width.toLong() * height * 4 <= Int.MAX_VALUE) { "A ${width}x$height frame does not fit in one ByteArray" }
        platform = LiveImagePlatform(width, height, opaque)
        scratch = platform.newStagingBuffer()
        pending = platform.newStagingBuffer()
    }

    /**
     * The image with the newest frame.
     *
     * Read it inside a draw scope, on the thread that draws. The read installs the newest frame from [write],
     * and it reads [version], so the draw scope draws again after each write.
     * Do not keep the result for a later draw. Read it again in each draw, or draw with [painter].
     * An opaque image has `hasAlpha` false.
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

    /**
     * A painter that draws [bitmap] into its whole size. It reads [bitmap] in each draw.
     *
     * Its intrinsic size is [width] by [height] pixels. It takes the alpha and the colour filter of `Image`.
     */
    public val painter: Painter = LivePainter()

    /** Compose state that starts at 0 and grows by one after each [write]. */
    public val version: Int
        get() = versionState.intValue

    /**
     * Copies [pixels] into the image.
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
        while (!locked.compareAndSet(expect = false, update = true)) {
            // Spin.
        }
    }

    private fun unlock() {
        locked.value = false
    }

    private inner class LivePainter : Painter() {
        private var alpha = 1f
        private var colorFilter: ColorFilter? = null

        override val intrinsicSize: Size
            get() = Size(width.toFloat(), height.toFloat())

        override fun applyAlpha(alpha: Float): Boolean {
            this.alpha = alpha
            return true
        }

        override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
            this.colorFilter = colorFilter
            return true
        }

        override fun DrawScope.onDraw() {
            // Reading `bitmap` here reads the frame state, so a write makes Compose draw again.
            drawImage(
                image = bitmap,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                alpha = alpha,
                colorFilter = colorFilter,
            )
        }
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
