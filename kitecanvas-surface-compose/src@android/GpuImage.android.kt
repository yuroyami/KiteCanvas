/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.DialogWindowProvider
import io.github.yuroyami.kitecanvas.surface.EglGlClient
import io.github.yuroyami.kitecanvas.surface.ExperimentalSurfaceApi
import io.github.yuroyami.kitecanvas.surface.GlOptions
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Frames that a [GlSurfaceClient] draws on the GPU, for Compose. It is the GPU twin of
 * `LiveImage`. [rememberGpuImage] makes one, and `Image(rememberGpuImagePainter(image), null)` draws it.
 *
 * The image owns an OpenGL ES context and buffers of [widthPx] by [heightPx] pixels. Each frame
 * that the client shows fills one buffer, and Compose draws the newest frame.
 *
 * From API 31 the frames stay on the GPU: Compose draws each buffer through a hardware bitmap. A
 * buffer is written again only after the UI renderer has finished every frame that drew it. The
 * frame metrics of the window prove that, and they need API 31.
 * Below API 31 the image copies each frame into one bitmap in CPU memory. [staysOnGpu] says which
 * path runs. The client code is the same for both.
 *
 * Below API 31 the client also draws no faster than Compose shows the frames. While a copied frame
 * waits for a draw, a client that asks for more frames waits for a free buffer.
 *
 * Outside of [rememberGpuImage], call [close] after the last composable that shows the image has left
 * the composition.
 *
 * @throws IllegalArgumentException when a side of the size is below 1.
 */
@ExperimentalSurfaceApi
public class GpuImage(
    widthPx: Int,
    heightPx: Int,
    client: GlSurfaceClient,
    options: GlOptions = GlOptions(),
) : AutoCloseable {

    // The size is checked before the image thread starts, so a wrong size leaves no thread behind.
    private val firstSize = SurfaceSize(widthPx, heightPx)

    /** The width of each frame in pixels. [resize] changes it. */
    @Volatile
    public var widthPx: Int = widthPx
        private set

    /** The height of each frame in pixels. [resize] changes it. */
    @Volatile
    public var heightPx: Int = heightPx
        private set

    /** `true` when the frames stay on the GPU (API 31 and newer), `false` when each frame is copied to CPU memory. */
    public val staysOnGpu: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // A frame of the CPU path: the pixels of one image, row after row with no padding.
    internal class CpuFrame(val pixels: ByteBuffer, val width: Int, val height: Int)

    internal class Frame(val image: Image, val bitmap: Bitmap) {
        fun release() {
            bitmap.recycle()
            image.close()
        }
    }

    private val thread = HandlerThread("KiteCanvas GpuImage").apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val ledger = RetireLedger<Frame>()
    @Volatile private var closed = false
    @Volatile private var reader: ImageReader
    private val host = EglGlClient(FinishingClient(client), options)

    // Covers the whole of resize and close, so that a close never misses the loop of a resize. The image
    // thread and the render thread never take it, because close waits for the render thread.
    private val lifecycle = Any()

    // The CPU path below API 31. The image thread fills a buffer, and the draw copies it into the bitmap.
    // The gate paces the copies by the draws, so the main thread gets no message per frame.
    private val copies = CopyGate<CpuFrame>()
    private var cpuBitmap: Bitmap? = null

    // The context starts in init, so everything that its thread reads is above that.
    @Volatile private var surface: GlSurface? = null
    private val requested = AtomicBoolean(false)

    // Compose reads it in the draw, so each new frame draws again.
    internal val version = mutableIntStateOf(0)

    /** The size of the newest frame, or of the image before the first frame. Compose reads it in the layout. */
    internal var frameSize: IntSize by mutableStateOf(IntSize(widthPx, heightPx))
        private set

    init {
        reader = newReader(widthPx, heightPx)
        host.onSurfaceReady(reader.surface, firstSize)
    }

    private fun newReader(width: Int, height: Int): ImageReader {
        val next = if (staysOnGpu) {
            ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, BUFFERS, USAGE)
        } else {
            ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, CPU_BUFFERS)
        }
        next.setOnImageAvailableListener({ if (staysOnGpu) takeImages(it) else copyImages(it) }, handler)
        return next
    }

    /**
     * Gives the frames a new size, with the same context. The client gets
     * [GlSurfaceClient.onSurfaceResized] and then draws into buffers of the new size. The frame on
     * screen stays until a frame of the new size comes. Does nothing after [close].
     *
     * Call it on any thread except in a call of the client.
     */
    public fun resize(widthPx: Int, heightPx: Int) {
        val size = SurfaceSize(widthPx, heightPx)
        synchronized(lifecycle) {
            if (closed || (widthPx == this.widthPx && heightPx == this.heightPx)) return
            val old = reader
            val next = newReader(widthPx, heightPx)
            synchronized(lock) {
                reader = next
                this.widthPx = widthPx
                this.heightPx = heightPx
            }
            // A bitmap keeps its own reference to its buffer, so the frames of the old size stay valid after
            // the old reader closes. The image thread closes it after the images it has already taken.
            // On the CPU path the image thread drops the images left in the old reader, so the client can finish its frame.
            if (!staysOnGpu) handler.post { copyImages(old) }
            host.onSurfaceReplaced(old.surface, next.surface, size) { handler.post { old.close() } }
        }
    }

    // Runs on the image thread. A buffer that the client queued while every buffer was held waits
    // in the reader, so a release also calls it.
    private fun takeImages(source: ImageReader) {
        while (true) {
            val image = try {
                source.acquireNextImage()
            } catch (full: IllegalStateException) {
                return
            } ?: return
            awaitFence(image)
            val buffer = image.hardwareBuffer
            val bitmap = buffer?.let { Bitmap.wrapHardwareBuffer(it, ColorSpace.get(ColorSpace.Named.SRGB)) }
            buffer?.close()
            if (bitmap == null) {
                image.close()
                continue
            }
            val frame = Frame(image, bitmap)
            val free = synchronized(lock) {
                if (closed) listOf(frame) else ledger.publish(frame)
            }
            free.forEach { it.release() }
            framePublished(bitmap.width, bitmap.height)
        }
    }

    private fun framePublished(width: Int, height: Int) {
        frameSize = IntSize(width, height)
        version.intValue++
    }

    // The UI renderer reads a hardware bitmap with no fence, so the image thread waits for the GPU
    // here. That keeps the render thread free. Below API 33 the client finishes each frame instead.
    private fun awaitFence(image: Image) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        image.fence.use { fence -> if (fence.isValid) fence.await(java.time.Duration.ofMillis(FENCE_TIMEOUT_MS)) }
    }

    // Runs on the image thread below API 31. Locking a CPU image waits for the GPU by itself.
    private fun copyImages(source: ImageReader) {
        val action = synchronized(lock) { copies.onImages(current = source === reader) }
        if (action == CopyGate.Action.Leave) return
        val image = try {
            source.acquireLatestImage()
        } catch (closedReader: IllegalStateException) {
            return
        } ?: return
        if (action == CopyGate.Action.Drop) return image.close()
        val width = image.width
        val height = image.height
        val bytes = width * height * 4
        val target = synchronized(lock) { copies.takeSpare() }?.pixels?.takeIf { it.capacity() >= bytes }
            ?: ByteBuffer.allocateDirect(bytes)
        try {
            val plane = image.planes[0]
            val rows = plane.buffer
            target.clear()
            for (row in 0 until height) {
                rows.limit(row * plane.rowStride + width * 4)
                rows.position(row * plane.rowStride)
                target.put(rows)
            }
            target.flip()
        } finally {
            image.close()
        }
        if (!synchronized(lock) { copies.publish(CpuFrame(target, width, height)) }) return
        framePublished(width, height)
    }

    // Runs in a draw on the main thread below API 31. Takes the copied frame, then lets the image thread copy the next.
    private fun takeCopied(): Bitmap? {
        val frame = synchronized(lock) {
            if (closed) return null
            copies.take() ?: return cpuBitmap
        }
        val bitmap = cpuBitmap?.takeIf { it.width == frame.width && it.height == frame.height }
            ?: Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888).also { cpuBitmap = it }
        frame.pixels.rewind()
        bitmap.copyPixelsFromBuffer(frame.pixels)
        synchronized(lock) { copies.giveBack(frame) }
        // The images that came while the frame waited are still in the reader.
        handler.post { copyImages(reader) }
        return bitmap
    }

    /**
     * Records that a draw at [drawTime] shows the newest frame, and returns its bitmap. The buffer of the frame is
     * written again only after a call of [proven] for that draw.
     */
    internal fun recordNewest(drawTime: Long): Bitmap? {
        if (!staysOnGpu) return takeCopied()
        return synchronized(lock) { if (closed) null else ledger.recordNewest(drawTime)?.bitmap }
    }

    /** The UI renderer finished the draw at [drawTime]. */
    internal fun proven(drawTime: Long) {
        val free = synchronized(lock) { if (closed) emptyList() else ledger.proven(drawTime) }
        if (free.isEmpty()) return
        free.forEach { it.release() }
        handler.post { takeImages(reader) }
    }

    /**
     * The newest frame as a copy in CPU memory, or null before the first frame. For a window that cannot prove when
     * a draw is done: the copy does not need the buffer any more.
     */
    internal fun copyNewest(drawTime: Long): Bitmap? {
        val frame = recordNewest(drawTime) ?: return null
        val copy = frame.copy(Bitmap.Config.ARGB_8888, false)
        proven(drawTime)
        return copy
    }

    /**
     * Asks the client for one frame, as [GlSurface.requestFrame] does. Call it on any thread.
     * A request before the context is ready gives a frame once it is.
     */
    public fun requestFrame() {
        requested.set(true)
        passRequest()
    }

    private fun passRequest() {
        val target = surface ?: return
        if (requested.getAndSet(false)) target.requestFrame()
    }

    /**
     * Frees the buffers, gives the client [GlSurfaceClient.onContextGone] and frees the context. A second call
     * does nothing. Call it on any thread except in a call of the client.
     */
    override fun close() {
        synchronized(lifecycle) {
            val all = synchronized(lock) {
                if (closed) return
                closed = true
                copies.close()
                ledger.releaseAll()
            }
            // Free buffers first: a producer that waits for a free buffer can then finish its frame.
            all.forEach { it.release() }
            val last = reader
            if (!staysOnGpu) handler.post { copyImages(last) }
            try {
                host.onSurfaceGone(last.surface)
            } finally {
                last.close()
                thread.quitSafely()
                main.post { cpuBitmap = null }
            }
        }
    }

    // Below API 33 the UI renderer reads a hardware bitmap with no fence, so each frame finishes first.
    private inner class FinishingClient(private val client: GlSurfaceClient) : GlSurfaceClient {
        private val finish = staysOnGpu && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

        override fun onContextReady(surface: GlSurface) {
            client.onContextReady(surface)
            this@GpuImage.surface = surface
            passRequest()
        }

        override fun onSurfaceResized(surface: GlSurface) = client.onSurfaceResized(surface)

        override fun onDrawFrame(surface: GlSurface): Boolean {
            val show = client.onDrawFrame(surface)
            if (show && finish) GLES20.glFinish()
            return show
        }

        override fun onContextGone(surface: GlSurface, isCurrent: Boolean) {
            this@GpuImage.surface = null
            client.onContextGone(surface, isCurrent)
        }

        override fun onContextFailed(cause: Throwable) = client.onContextFailed(cause)
    }

    private companion object {
        // Three buffers for draws in flight and one for the client to fill.
        const val BUFFERS = 4
        // One buffer for the client and one that the image thread copies.
        const val CPU_BUFFERS = 2
        const val USAGE = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        // java.time needs API 26, so the companion keeps a plain number.
        const val FENCE_TIMEOUT_MS = 1_000L
    }
}

/**
 * Makes a [GpuImage] of [widthPx] by [heightPx] pixels that [client] draws into, and closes it when the composable
 * leaves the composition. A new size keeps the context. A new [client] or new [options] make a new image.
 */
@ExperimentalSurfaceApi
@Composable
public fun rememberGpuImage(
    widthPx: Int,
    heightPx: Int,
    client: GlSurfaceClient,
    options: GlOptions = GlOptions(),
): GpuImage {
    val owner = remember(client, options) { GpuImageOwner(GpuImage(widthPx, heightPx, client, options)) }
    SideEffect { owner.image.resize(widthPx, heightPx) }
    return owner.image
}

/** Closes the image when Compose drops it, also when it drops the composition before it applies it. */
@OptIn(ExperimentalSurfaceApi::class)
private class GpuImageOwner(val image: GpuImage) : RememberObserver {
    override fun onRemembered() = Unit
    override fun onForgotten() = image.close()
    override fun onAbandoned() = image.close()
}

/**
 * A painter that draws the newest frame of [image], for `Image` or for a draw of your own.
 *
 * Its intrinsic size is the size of the newest frame. Use one painter for each image. [filterQuality] is the
 * filter for the scaling.
 *
 * From API 31 the frame metrics of the window prove when a buffer is free, so use the painter in the window
 * where you make it. A window with no `Window` object, such as the window of a `Popup`, has no frame metrics. The
 * painter then copies each frame to CPU memory, which is slower, and prints that once.
 */
@ExperimentalSurfaceApi
@Composable
public fun rememberGpuImagePainter(image: GpuImage, filterQuality: FilterQuality = FilterQuality.Low): Painter {
    val view = LocalView.current
    val painter = remember(image, view) { GpuImagePainter(image, view) }
    painter.filterQuality = filterQuality
    if (image.staysOnGpu) DisposableEffect(painter) {
        val stop = painter.watchWindow()
        onDispose { stop() }
    }
    return painter
}

@OptIn(ExperimentalSurfaceApi::class)
private class GpuImagePainter(private val image: GpuImage, private val view: View) : Painter() {

    var filterQuality by mutableStateOf(FilterQuality.Low)

    // False until the window is known, and in a window with no frame metrics.
    private var hasProof = false
    private var alpha = 1f
    private var colorFilter: ColorFilter? = null

    override val intrinsicSize: Size get() = image.frameSize.toSize()

    override fun applyAlpha(alpha: Float): Boolean {
        this.alpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        this.colorFilter = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        // Each new frame draws again.
        image.version.intValue
        // View.drawingTime is the vsync time of this frame in milliseconds, as FrameMetrics reports it.
        val time = view.drawingTime
        val frame = (if (hasProof || !image.staysOnGpu) image.recordNewest(time) else image.copyNewest(time)) ?: return
        drawImage(
            frame.asImageBitmap(),
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(frame.width, frame.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            alpha = alpha,
            colorFilter = colorFilter,
            filterQuality = filterQuality,
        )
    }

    /** Frees each buffer once the UI renderer has finished the draws that showed it. Returns the function that stops it. */
    fun watchWindow(): () -> Unit {
        val window = view.hostWindow()
        if (window == null) {
            println("GpuImage: the window of this view has no frame metrics, so each frame is copied to CPU memory")
            return {}
        }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            // GPU_DURATION is set only after the GPU work of that frame is done.
            if (metrics.getMetric(FrameMetrics.GPU_DURATION) >= 0) {
                image.proven(metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP) / 1_000_000)
            }
        }
        window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
        hasProof = true
        return {
            hasProof = false
            window.removeOnFrameMetricsAvailableListener(listener)
        }
    }
}

/**
 * The window that shows this view. A Compose `Dialog` has a window of its own, which a parent of the view
 * hands out. The window of the activity counts only when the view is in it, so a `Popup` gives null.
 */
private fun View.hostWindow(): Window? {
    val provider = generateSequence(parent) { it.parent }.firstOrNull { it is DialogWindowProvider }
    if (provider != null) return (provider as DialogWindowProvider).window
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is Activity } as Activity?
    val window = activity?.window ?: return null
    return window.takeIf { rootView === it.decorView }
}
