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
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.yuroyami.kitecanvas.surface.EglGlClient
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient

/**
 * Frames that a [GlSurfaceClient] draws on the GPU, for Compose with no copy to CPU memory.
 * It is the GPU twin of `LiveImage`. Show it with [GpuImageView].
 *
 * The image owns an OpenGL ES context and a ring of hardware buffers of [widthPx] by [heightPx]
 * pixels. Each frame that the client shows fills one buffer. Compose draws the newest buffer
 * through a hardware bitmap, so Compose clip, alpha and rotation apply to it.
 *
 * A buffer is written again only after the UI renderer has finished every frame that drew it. The
 * proof comes from the frame metrics of the window, which need API 31. Check [isSupported] and use
 * pixel frames below it.
 *
 * Call [close] after the last [GpuImageView] that shows the image has left the composition.
 */
@RequiresApi(Build.VERSION_CODES.S)
public class GpuImage(
    /** The width of each frame in pixels. */
    public val widthPx: Int,
    /** The height of each frame in pixels. */
    public val heightPx: Int,
    client: GlSurfaceClient,
) : AutoCloseable {

    internal class Frame(val image: Image, val bitmap: Bitmap) {
        fun release() {
            bitmap.recycle()
            image.close()
        }
    }

    private val thread = HandlerThread("KiteCanvas GpuImage").apply { start() }
    private val handler = Handler(thread.looper)
    private val reader = ImageReader.newInstance(widthPx, heightPx, PixelFormat.RGBA_8888, BUFFERS, USAGE)
    private val host = EglGlClient(FinishingClient(client))
    private val lock = Any()
    private val ledger = RetireLedger<Frame>()
    private var closed = false

    // Compose reads it in the draw, so each new frame draws again.
    internal val version = mutableIntStateOf(0)

    init {
        require(widthPx > 0 && heightPx > 0) { "A GpuImage cannot be ${widthPx}x$heightPx" }
        reader.setOnImageAvailableListener({ takeImages() }, handler)
        host.onSurfaceReady(reader.surface, widthPx, heightPx)
    }

    // Runs on the image thread. A buffer that the client queued while every buffer was held waits
    // in the reader, so a release also calls it.
    private fun takeImages() {
        while (true) {
            val image = try {
                reader.acquireNextImage()
            } catch (full: IllegalStateException) {
                return
            } ?: return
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

    /** Records that a draw at [drawTime] shows the newest frame, and returns its bitmap. */
    internal fun recordNewest(drawTime: Long): Bitmap? = synchronized(lock) {
        if (closed) null else ledger.recordNewest(drawTime)?.bitmap
    }

    /** The UI renderer finished the draw at [drawTime]. */
    internal fun proven(drawTime: Long) {
        val free = synchronized(lock) { if (closed) emptyList() else ledger.proven(drawTime) }
        if (free.isEmpty()) return
        free.forEach { it.release() }
        handler.post(::takeImages)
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
            ledger.releaseAll()
        }
        // Free buffers first: a producer that waits for a free buffer can then finish its frame.
        all.forEach { it.release() }
        host.onSurfaceGone(reader.surface)
        reader.close()
        thread.quitSafely()
    }

    // The UI renderer reads a hardware bitmap with no fence before API 33, so each frame finishes first.
    private inner class FinishingClient(private val client: GlSurfaceClient) : GlSurfaceClient {
        override fun onContextReady(surface: GlSurface) {
            this@GpuImage.surface = surface
            client.onContextReady(surface)
        }

        override fun onSurfaceResized(surface: GlSurface) = client.onSurfaceResized(surface)

        override fun onDrawFrame(surface: GlSurface): Boolean {
            val show = client.onDrawFrame(surface)
            if (show) GLES20.glFinish()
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
        private const val USAGE = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT

        /** `true` from API 31, where the window reports when the GPU finished a frame. */
        @JvmStatic
        public fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
}

/**
 * Draws the newest frame of [image], scaled to the size of [modifier].
 *
 * Use one view for each image. The view must be in a window of an activity, because the frame
 * metrics of that window prove when a buffer is free.
 */
@RequiresApi(Build.VERSION_CODES.S)
@Composable
public fun GpuImageView(image: GpuImage, modifier: Modifier = Modifier) {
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
        if (window == null) println("GpuImageView: the view has no activity window, so no buffer is freed until close")
        onDispose { window?.removeOnFrameMetricsAvailableListener(listener) }
    }
    Canvas(modifier) {
        image.version.intValue
        // View.drawingTime is the vsync time of this frame in milliseconds, as FrameMetrics reports it.
        val bitmap = image.recordNewest(view.drawingTime) ?: return@Canvas
        drawImage(
            bitmap.asImageBitmap(),
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        )
    }
}

private tailrec fun Context.findWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findWindow()
    else -> null
}
