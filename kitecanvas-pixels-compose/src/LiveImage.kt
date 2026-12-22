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
 * [write] gives it a frame of any size, on any thread. Draw it with [painter], for example
 * `Image(painter = live.painter, contentDescription = null)`, or with [draw] inside a draw scope.
 * Both draw the newest frame and draw again after each write. Before the first write they draw nothing.
 *
 * A draw and a [close] never run at the same time, so [close] can come from any thread, also during a [write].
 * On the JVM, a test shows that a draw never shows parts of two frames.
 * A thread that waits for the frame lock blocks. It does not spin.
 *
 * In a browser, Skiko copies each frame one byte at a time while it draws, so keep frames at 640 x 360 or less there.
 * For larger frames, use `PixelSurfaceClient` of `kitecanvas-surface-pixels`.
 */
@ExperimentalKiteCanvasApi
public class LiveImage(
    /** True when the image ignores the alpha of each frame and draws every pixel with alpha 255. */
    public val opaque: Boolean = false,
) : AutoCloseable {

    /** A frame and the number that came with it. */
    private class Frame(val staging: StagingBuffer) {
        var tag = 0L
    }

    // Guards every field below and the platform image. A writer fills its frame outside the lock.
    internal val frameLock = reentrantLock()
    private var spare: Frame? = null
    private var pending: Frame? = null
    private var platform: LiveImagePlatform? = null
    private var shownTag = 0L
    private var closed = false

    // Compose state, so a draw scope that drew the image draws again after a write and after close.
    private val versionState = mutableIntStateOf(0)
    private val closedState = mutableStateOf(false)
    private val sizeState = mutableStateOf<IntSize?>(null)

    /**
     * A painter that draws the newest frame into its whole size.
     *
     * Its intrinsic size is the size of the newest frame in pixels, and unspecified before the first write.
     * It takes the alpha and the colour filter of `Image`. After [close] it draws nothing.
     */
    public val painter: Painter = LivePainter()

    /** Compose state that starts at 0 and grows by one after each [write] that returns true. */
    public val version: Int
        get() = versionState.intValue

    /**
     * Copies [pixels] into the image, as its next frame. A later change to [pixels] does not show in the image.
     *
     * [tag] is any number that belongs to the frame, for example its time. [draw] gives it back with the frame.
     * When two threads write at the same time, the image shows the frame that finished last.
     * Returns false, and does nothing, after [close].
     * Throws [IllegalArgumentException] for a width or a height of 0, or when the frame does not fit in one `ByteArray`.
     */
    public fun write(pixels: PixelBuffer, tag: Long = 0): Boolean =
        write(pixels.width, pixels.height, tag) { target -> pixels.convertInto(target) }

    /**
     * Lets [fill] write the next frame, [width] by [height] pixels, straight into a frame buffer of the image.
     *
     * It saves the copy that `write(pixels)` makes, for a producer that can render into any buffer.
     * `target` has no row padding and offset 0. Read `target.layout` before you render.
     * On Android it is [io.github.yuroyami.kitecanvas.pixels.PixelLayout.RgbaBytes].
     * On the other platforms it is the byte order of Skia's N32 colour type:
     * [io.github.yuroyami.kitecanvas.pixels.PixelLayout.BgraBytes] on the JVM, iOS and macOS,
     * and [io.github.yuroyami.kitecanvas.pixels.PixelLayout.RgbaBytes] on JS and wasmJs.
     * The alpha kind is [io.github.yuroyami.kitecanvas.pixels.AlphaKind.Premultiplied],
     * or [io.github.yuroyami.kitecanvas.pixels.AlphaKind.Opaque] when [opaque] is true.
     * An opaque image draws every pixel with alpha 255, whatever alpha [fill] writes.
     *
     * `target` can hold an older frame, so [fill] writes every pixel. Do not keep `target` after [fill] returns.
     * The frame shows when [fill] returns. When [fill] throws, the image keeps the frame that it shows,
     * and the exception reaches the caller.
     *
     * [tag], the result and the size rules are those of `write(pixels)`. After [close], [fill] does not run.
     * When [close] runs during [fill], the frame is dropped and the result is false.
     */
    public fun write(width: Int, height: Int, tag: Long = 0, fill: (target: PixelBuffer) -> Unit): Boolean {
        require(width > 0 && height > 0) { "A frame of a LiveImage cannot be ${width}x$height" }
        require(width.toLong() * height * 4 <= Int.MAX_VALUE) { "A ${width}x$height frame does not fit in one ByteArray" }
        val old = frameLock.withLock {
            if (closed) return false
            spare.also { spare = null }
        }
        val next = old?.takeIf { it.staging.width == width && it.staging.height == height }
            ?: Frame(newStagingBuffer(width, height, opaque))
        try {
            fill(next.staging.convertTarget)
        } catch (e: Throwable) {
            frameLock.withLock { keepSpare(next) }
            throw e
        }
        next.staging.prepareFilled()
        next.tag = tag
        frameLock.withLock {
            if (closed) return false
            pending?.let { keepSpare(it) }
            pending = next
            sizeState.value = IntSize(width, height)
            versionState.intValue += 1
        }
        return true
    }

    /**
     * Runs [block] with the newest frame and its tag, and returns true. Returns false when there is no frame:
     * before the first [write] and after [close].
     *
     * Call it inside a draw scope, on the thread that draws. The scope draws again after each write.
     * `image` has the size of the frame, and `hasAlpha` false for an opaque image. No write changes it while [block] runs.
     * Use `image` in [block] only, and do not call [close] there.
     */
    public fun draw(scope: DrawScope, block: DrawScope.(image: ImageBitmap, tag: Long) -> Unit): Boolean =
        withFrame { image, tag -> scope.block(image, tag) } != null

    /**
     * Frees the platform image. A second call does nothing.
     *
     * It waits for a draw that runs. After it, [write] returns false, and [painter] and [draw] draw nothing.
     * Call it when the image leaves the screen, for example in `onDispose` of a `DisposableEffect`.
     * On Android it recycles the bitmap. On the other platforms it closes the Skia bitmap.
     */
    override fun close() {
        frameLock.withLock {
            if (closed) return
            closed = true
            spare = null
            pending = null
            platform?.close()
            platform = null
            closedState.value = true
        }
    }

    /**
     * Runs [block] with the newest frame and its tag, and returns its result. Returns null when there is no frame.
     *
     * It is [draw] for code that has no draw scope at hand, for example code that sets the frame as the input of a
     * shader. The rules of [draw] apply: call it while you draw, on the thread that draws.
     */
    public fun <T : Any> withFrame(block: (image: ImageBitmap, tag: Long) -> T): T? {
        // Reading the state makes the draw scope of the caller draw again.
        versionState.intValue
        closedState.value
        return frameLock.withLock {
            if (closed) null else installed()?.let { block(it.image, shownTag) }
        }
    }

    // Copies the newest frame into the platform image, which has the size of the frame.
    private fun installed(): LiveImagePlatform? {
        val next = pending ?: return platform
        val source = next.staging.installSource
        val old = platform
        val target = old?.takeIf { it.width == source.width && it.height == source.height }
            ?: LiveImagePlatform(source.width, source.height, opaque)
        target.install(source)
        platform = target
        if (target !== old) old?.close()
        shownTag = next.tag
        pending = null
        keepSpare(next)
        return target
    }

    // One spare is enough: one frame waits for a draw while the next one is written.
    private fun keepSpare(frame: Frame) {
        if (!closed) spare = frame
    }

    private inner class LivePainter : Painter() {
        private var alpha = 1f
        private var colorFilter: ColorFilter? = null

        override val intrinsicSize: Size
            get() = sizeState.value?.let { Size(it.width.toFloat(), it.height.toFloat()) } ?: Size.Unspecified

        override fun applyAlpha(alpha: Float): Boolean {
            this.alpha = alpha
            return true
        }

        override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
            this.colorFilter = colorFilter
            return true
        }

        override fun DrawScope.onDraw() {
            draw(this) { image, _ ->
                drawImage(
                    image = image,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    alpha = alpha,
                    colorFilter = colorFilter,
                )
            }
        }
    }
}

/**
 * One frame buffer that [LiveImagePlatform] installs with no conversion.
 *
 * [convertTarget] and [installSource] wrap the same array. They can differ in their alpha kind.
 */
internal class StagingBuffer(val convertTarget: PixelBuffer, val installSource: PixelBuffer) {
    val width: Int get() = convertTarget.width
    val height: Int get() = convertTarget.height
}

/** Returns a new frame buffer that a [LiveImagePlatform] of the same size and [opaque] installs. */
internal expect fun newStagingBuffer(width: Int, height: Int, opaque: Boolean): StagingBuffer

/** Makes this buffer ready to install after a producer wrote any bytes into its [StagingBuffer.convertTarget]. */
internal expect fun StagingBuffer.prepareFilled()

/** The platform image of a [LiveImage] for one frame size. Only the thread that draws calls [install]. */
internal expect class LiveImagePlatform(width: Int, height: Int, opaque: Boolean) {
    val width: Int
    val height: Int

    /** The Compose image. Always the same instance. */
    val image: ImageBitmap

    /** Copies [source], the [StagingBuffer.installSource] of a buffer of the same size, into the image. */
    fun install(source: PixelBuffer)

    /** Frees the platform image. [LiveImage] calls it once, and calls nothing after it. */
    fun close()
}
