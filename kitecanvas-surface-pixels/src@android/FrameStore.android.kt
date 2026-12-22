/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.Surface
import io.github.yuroyami.kitecanvas.pixels.toAndroidBitmap
import io.github.yuroyami.kitecanvas.surface.PlatformSurface

internal actual fun newFrameStore(scale: FrameScale): FrameStore<PlatformSurface, *> {
    val screen = SurfaceScreen(scale)
    return FrameStore<PlatformSurface, Bitmap>(
        convert = { pixels, reuse -> pixels.toAndroidBitmap(reuse) },
        draw = screen::draw,
        free = Bitmap::recycle,
    )
}

/** Draws bitmaps on a `Surface` through its canvas. */
private class SurfaceScreen(private val scale: FrameScale) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = RectF()

    fun draw(surface: Surface, frame: Bitmap) {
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
