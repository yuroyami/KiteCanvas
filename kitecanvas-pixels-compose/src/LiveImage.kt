/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.IntSize
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.convertInto
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlin.math.roundToInt

/**
 * One Compose image that takes new pixels many times per second, for example a video frame.
 *
 * [write] copies a frame into the image. One thread at a time calls [write]. It can be any thread.
 * Draw the image with [painter], for example `Image(painter = live.painter, contentDescription = null)`.
 * The painter draws the newest frame and draws again after each write.
 * On the JVM, a test shows that a draw never shows parts of two frames.
 * A thread that waits for the frame lock blocks. It does not spin.
 *
 * Before the first write the image is transparent. When [opaque] is true it is black,
 * and every frame is drawn with alpha 255.
 * Call [close] when the image leaves the screen, to free its platform image at once.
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
    private var closed = false

    // Guards scratch, pending, dirty, closed and the platform image. Each holder keeps it for one swap or one install.
    internal val frameLock = reentrantLock()
    private val versionState = mutableIntStateOf(0)

    // Compose state, so a draw scope that drew the image draws again after close.
    private val closedState = mutableStateOf(false)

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
     * Throws [IllegalStateException] after [close].
     */
    public val bitmap: ImageBitmap
        get() = installedImage() ?: throw IllegalStateException("The LiveImage is closed")

    /**
     * A painter that draws [bitmap] into its whole size. It reads [bitmap] in each draw.
     *
     * Its intrinsic size is [width] by [height] pixels. It takes the alpha and the colour filter of `Image`.
     * After [close] it draws nothing.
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
     * Throws [IllegalStateException] after [close].
     */
    public fun write(pixels: PixelBuffer) {
        require(pixels.width == width && pixels.height == height) {
            "The frame is ${pixels.width}x${pixels.height}, but the image is ${width}x$height"
        }
        checkOpen()
        pixels.convertInto(scratch.convertTarget)
        swapIn()
    }

    /**
     * Lets [fill] write the next frame straight into the frame buffer of the image, then shows it.
     *
     * It saves the copy that `write(pixels)` makes, for a producer that can render into any buffer.
     * `target` has the size of the image, no row padding and offset 0. Read `target.layout` before you render.
     * On Android it is [io.github.yuroyami.kitecanvas.pixels.PixelLayout.RgbaBytes].
     * On the other platforms it is the byte order of Skia's N32 colour type:
     * [io.github.yuroyami.kitecanvas.pixels.PixelLayout.BgraBytes] on the JVM, iOS and macOS,
     * and [io.github.yuroyami.kitecanvas.pixels.PixelLayout.RgbaBytes] on JS and wasmJs.
     * The alpha kind is [io.github.yuroyami.kitecanvas.pixels.AlphaKind.Premultiplied],
     * or [io.github.yuroyami.kitecanvas.pixels.AlphaKind.Opaque] when [opaque] is true.
     * An opaque image draws every pixel with alpha 255, whatever alpha [fill] writes.
     *
     * `target` holds an older frame, so [fill] writes every pixel. Do not keep `target` after [fill] returns.
     * The frame shows when [fill] returns. When [fill] throws, the image keeps the frame that it shows,
     * and the exception reaches the caller.
     * One thread at a time calls `write`, on any thread. It can wait for the time of one install in [bitmap].
     * Throws [IllegalStateException] after [close].
     */
    public fun write(fill: (target: PixelBuffer) -> Unit) {
        checkOpen()
        val next = scratch
        fill(next.convertTarget)
        platform.prepareFilled(next)
        swapIn()
    }

    /**
     * Frees the platform image. A second call does nothing.
     *
     * After this call, [write] and [bitmap] throw [IllegalStateException], and [painter] draws nothing.
     * Call it after the last draw, for example in `onDispose` of a `DisposableEffect`.
     * On Android it recycles the bitmap. On the other platforms it closes the Skia bitmap.
     */
    public fun close() {
        frameLock.withLock {
            if (closed) return
            closed = true
            dirty = false
            platform.close()
        }
        closedState.value = true
    }

    private fun checkOpen() {
        frameLock.withLock { check(!closed) { "The LiveImage is closed" } }
    }

    // Shows the frame in `scratch`: it becomes `pending`, and the old `pending` takes the next frame.
    private fun swapIn() {
        frameLock.withLock {
            check(!closed) { "The LiveImage is closed" }
            val filled = scratch
            scratch = pending
            pending = filled
            dirty = true
        }
        versionState.intValue += 1
    }

    // Installs the newest frame and returns the image, or returns null after close.
    private fun installedImage(): ImageBitmap? {
        // Reading the state makes the caller's draw scope draw again after each write and after close.
        versionState.intValue
        closedState.value
        frameLock.withLock {
            if (closed) return null
            if (dirty) {
                platform.install(pending.installSource)
                dirty = false
            }
        }
        return platform.image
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
            val image = installedImage() ?: return
            drawImage(
                image = image,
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

    /** Makes [buffer] ready to install after a producer wrote any bytes into its [StagingBuffer.convertTarget]. */
    fun prepareFilled(buffer: StagingBuffer)

    /** Copies [source], the [StagingBuffer.installSource] of a buffer from [newStagingBuffer], into the image. */
    fun install(source: PixelBuffer)

    /** Frees the platform image. [LiveImage] calls it once, and calls nothing after it. */
    fun close()
}
