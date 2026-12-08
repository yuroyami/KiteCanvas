/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.Surface
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.toAndroidBitmap
import io.github.yuroyami.kitecanvas.surface.SurfaceClient

/**
 * Shows pixel frames on an Android `Surface`, for example the surface of a `KiteSurfaceView`.
 *
 * Set it as the client of a host. [write] copies a frame and shows it when the host has a surface.
 * A frame written with no surface stays, and it shows when the next surface is ready.
 * One thread at a time calls [write]. It can be any thread.
 * The client draws with a hardware canvas from API 26 and with a software canvas below.
 * Call [close] to free the frames. After [close], [write] throws [IllegalStateException].
 */
public class PixelSurfaceClient @JvmOverloads constructor(
    /** How the frame scales to the surface. */
    public val scale: FrameScale = FrameScale.Fit,
) : SurfaceClient<Surface> {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = RectF()

    private val store = FrameStore<Surface, Bitmap>(
        convert = { pixels, reuse -> pixels.toAndroidBitmap(reuse) },
        draw = ::drawFrame,
        free = Bitmap::recycle,
    )

    internal val draws: Int get() = store.draws

    /** Copies [pixels] and shows them. A later change to [pixels] does not show. */
    public fun write(pixels: PixelBuffer) {
        store.write(pixels)
    }

    /** Frees the frames. A second call does nothing. */
    public fun close() {
        store.close()
    }

    override fun onSurfaceReady(surface: Surface, widthPx: Int, heightPx: Int): Unit = store.ready(surface)

    override fun onSurfaceResized(surface: Surface, widthPx: Int, heightPx: Int): Unit = store.ready(surface)

    override fun onSurfaceGone(surface: Surface): Unit = store.gone(surface)

    private fun drawFrame(surface: Surface, frame: Bitmap) {
        // A surface that the platform released throws here. The next surface shows the frame.
        val canvas: Canvas = try {
            if (Build.VERSION.SDK_INT >= 26) surface.lockHardwareCanvas() else surface.lockCanvas(null)
        } catch (_: IllegalArgumentException) {
            return
        } catch (_: IllegalStateException) {
            return
        } ?: return
        try {
            val place = placeFrame(frame.width, frame.height, canvas.width.toDouble(), canvas.height.toDouble(), scale)
            target.set(place.left.toFloat(), place.top.toFloat(), (place.left + place.width).toFloat(), (place.top + place.height).toFloat())
            canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(frame, null, target, paint)
        } finally {
            // The platform can also release the surface between the lock and the post.
            try {
                surface.unlockCanvasAndPost(canvas)
            } catch (_: IllegalArgumentException) {
            } catch (_: IllegalStateException) {
            }
        }
    }
}
