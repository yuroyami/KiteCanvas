/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import android.app.Activity
import android.content.Context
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
import android.view.Window
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.yuroyami.kitecanvas.surface.EglGlClient
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Frames that a [GlSurfaceClient] draws on the GPU, for Compose. It is the GPU twin of
 * `LiveImage`. Show it with [GpuImageView].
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
 * To draw the frames yourself instead of with [GpuImageView], call [newestFrame] in the draw and
 * [ReleaseGpuImageFrames] in the same composable.
 *
 * Call [close] after the last composable that shows the image has left the composition.
 */
public class GpuImage(
    widthPx: Int,
    heightPx: Int,
    client: GlSurfaceClient,
) : AutoCloseable {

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
    private var closed = false
    @Volatile private var reader: ImageReader
    private val host = EglGlClient(FinishingClient(client))

    // The CPU path below API 31. The image thread fills a buffer, and the draw copies it into the bitmap.
    // The gate paces the copies by the draws, so the main thread gets no message per frame.
    private val copies = CopyGate<CpuFrame>()
    private var cpuBitmap: Bitmap? = null

    // Compose reads it in the draw, so each new frame draws again.
    internal val version = mutableIntStateOf(0)

    init {
        require(widthPx > 0 && heightPx > 0) { "A GpuImage cannot be ${widthPx}x$heightPx" }
        reader = newReader(widthPx, heightPx)
        host.onSurfaceReady(reader.surface, widthPx, heightPx)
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
     * screen stays until a frame of the new size comes. Call it on the main thread.
     */
    public fun resize(widthPx: Int, heightPx: Int) {
        require(widthPx > 0 && heightPx > 0) { "A GpuImage cannot be ${widthPx}x$heightPx" }
        val old = synchronized(lock) {
            if (closed || (widthPx == this.widthPx && heightPx == this.heightPx)) return
            val old = reader
            reader = newReader(widthPx, heightPx)
            this.widthPx = widthPx
            this.heightPx = heightPx
            old
        }
        // A bitmap keeps its own reference to its buffer, so the frames of the old size stay valid after
        // the old reader closes. The image thread closes it after the images it has already taken.
        // On the CPU path the image thread drops the images left in the old reader, so the client can finish its frame.
        if (!staysOnGpu) handler.post { copyImages(old) }
        host.onSurfaceReplaced(old.surface, reader.surface, widthPx, heightPx) { handler.post { old.close() } }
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
            version.intValue++
        }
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
        version.intValue++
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
     * The newest frame, or `null` before the first frame and after [close]. Call it inside a draw on
     * the main thread, with the `View.drawingTime` of that draw. Reading it in a draw makes the draw
     * run again for each new frame.
     *
     * From API 31 the call records that this draw shows the frame. Its buffer is written again only
     * after the UI renderer has finished that draw, which [ReleaseGpuImageFrames] proves. Draw the
     * frame in the same draw only, and do not keep it.
     */
    public fun newestFrame(drawTimeMs: Long): ImageBitmap? {
        version.intValue
        return recordNewest(drawTimeMs)?.asImageBitmap()
    }

    /** Records that a draw at [drawTime] shows the newest frame, and returns its bitmap. */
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

    /** Asks the client for one frame, as [GlSurface.requestFrame] does. */
    public fun requestFrame() {
        surface?.requestFrame()
    }

    @Volatile private var surface: GlSurface? = null

    /** Frees the buffers, gives the client [GlSurfaceClient.onContextLost] and frees the context. */
    override fun close() {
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
        host.onSurfaceGone(last.surface)
        reader.close()
        thread.quitSafely()
        main.post { cpuBitmap = null }
    }

    // Below API 33 the UI renderer reads a hardware bitmap with no fence, so each frame finishes first.
    private inner class FinishingClient(private val client: GlSurfaceClient) : GlSurfaceClient {
        private val finish = staysOnGpu && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

        override fun onContextReady(surface: GlSurface) {
            this@GpuImage.surface = surface
            client.onContextReady(surface)
        }

        override fun onSurfaceResized(surface: GlSurface) = client.onSurfaceResized(surface)

        override fun onDrawFrame(surface: GlSurface): Boolean {
            val show = client.onDrawFrame(surface)
            if (show && finish) GLES20.glFinish()
            return show
        }

        override fun onContextLost() {
            this@GpuImage.surface = null
            client.onContextLost()
        }
    }

    public companion object {
        // Three buffers for draws in flight and one for the client to fill.
        private const val BUFFERS = 4
        // One buffer for the client and one that the image thread copies.
        private const val CPU_BUFFERS = 2
        private const val USAGE = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        // java.time needs API 26, so the companion keeps a plain number.
        private const val FENCE_TIMEOUT_MS = 1_000L

        /**
         * Always `true`: a [GpuImage] works on every API level of this module.
         * Below API 31 it copies each frame to CPU memory. Read [staysOnGpu] for that.
         */
        @JvmStatic
        public fun isSupported(): Boolean = true
    }
}

/**
 * Draws the newest frame of [image], stretched to the size of [modifier].
 *
 * Use one view for each image. From API 31 the view must be in a window of an activity, because
 * the frame metrics of that window prove when a buffer is free.
 */
@Composable
public fun GpuImageView(image: GpuImage, modifier: Modifier = Modifier) {
    GpuImageView(image, modifier, ContentScale.FillBounds, FilterQuality.Low)
}

/**
 * Draws the newest frame of [image] in the size of [modifier], scaled by [contentScale] and centred.
 * [filterQuality] is the filter for the scaling.
 *
 * Use one view for each image. From API 31 the view must be in a window of an activity, because
 * the frame metrics of that window prove when a buffer is free.
 */
@Composable
public fun GpuImageView(
    image: GpuImage,
    modifier: Modifier = Modifier,
    contentScale: ContentScale,
    filterQuality: FilterQuality = FilterQuality.Low,
) {
    val view = LocalView.current
    ReleaseGpuImageFrames(image)
    Canvas(modifier) {
        // View.drawingTime is the vsync time of this frame in milliseconds, as FrameMetrics reports it.
        val frame = image.newestFrame(view.drawingTime) ?: return@Canvas
        val source = Size(frame.width.toFloat(), frame.height.toFloat())
        val scale = contentScale.computeScaleFactor(source, size)
        val drawn = IntSize((source.width * scale.scaleX).roundToInt(), (source.height * scale.scaleY).roundToInt())
        val offset = Alignment.Center.align(drawn, IntSize(size.width.roundToInt(), size.height.roundToInt()), layoutDirection)
        clipRect {
            drawImage(
                frame,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(frame.width, frame.height),
                dstOffset = offset,
                dstSize = drawn,
                filterQuality = filterQuality,
            )
        }
    }
}

/**
 * Frees the buffers of [image] once the UI renderer has finished the draws that showed them. Call it
 * in the composable whose draw calls [GpuImage.newestFrame]. [GpuImageView] calls it by itself.
 *
 * From API 31 the composable must be in a window of an activity, because the frame metrics of that
 * window prove when a draw has finished. Below API 31 it does nothing.
 */
@Composable
public fun ReleaseGpuImageFrames(image: GpuImage) {
    if (!image.staysOnGpu) return
    val view = LocalView.current
    DisposableEffect(view, image) {
        val window = view.context.findWindow()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            // GPU_DURATION is set only after the GPU work of that frame is done.
            if (metrics.getMetric(FrameMetrics.GPU_DURATION) >= 0) {
                image.proven(metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP) / 1_000_000)
            }
        }
        window?.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
        if (window == null) println("ReleaseGpuImageFrames: the view has no activity window, so no buffer is freed until close")
        onDispose { window?.removeOnFrameMetricsAvailableListener(listener) }
    }
}

private tailrec fun Context.findWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findWindow()
    else -> null
}
