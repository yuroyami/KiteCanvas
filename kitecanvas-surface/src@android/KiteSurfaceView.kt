/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout

/**
 * An Android view that hosts one native [Surface] and reports its life cycle to a [client].
 *
 * The view fills itself with a `SurfaceView` or a `TextureView`, as [kind] selects.
 * Sizes are in pixels.
 * When the platform destroys the surface, the view calls [SurfaceClient.onSurfaceGone], then
 * releases the `Surface`, and returns to the platform only after that.
 * Use the view on the main thread only.
 */
public class KiteSurfaceView(
    context: Context,
    /** The kind of surface that this view makes. */
    public val kind: SurfaceKind = SurfaceKind.Overlay,
) : FrameLayout(context) {

    private var surface: Surface? = null
    private var widthPx = 0
    private var heightPx = 0

    /** The child view that owns the surface: a `SurfaceView` or a `TextureView`. */
    private val child: View = when (kind) {
        // A SurfaceView asks for RGB 565 by default, which shows banding in video. RGBX 8888 has 8 bits a channel
        // and stays opaque, so the compositor does not blend it.
        SurfaceKind.Overlay -> SurfaceView(context).also {
            it.holder.setFormat(PixelFormat.RGBX_8888)
            it.holder.addCallback(HolderCallback())
        }
        SurfaceKind.Texture -> TextureView(context).also { it.surfaceTextureListener = TextureListener() }
    }

    /**
     * The client that draws into the surface.
     * A new client while a surface is ready gives [SurfaceClient.onSurfaceGone] to the old
     * client, then [SurfaceClient.onSurfaceReady] to the new one.
     */
    public var client: SurfaceClient<Surface>? = null
        set(value) {
            val old = field
            if (old === value) return
            val current = surface
            field = value
            if (current != null) {
                old?.onSurfaceGone(current)
                value?.onSurfaceReady(current, widthPx, heightPx)
            }
        }

    init {
        addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun ready(next: Surface, width: Int, height: Int) {
        surface = next
        widthPx = width
        heightPx = height
        client?.onSurfaceReady(next, width, height)
    }

    private fun resized(width: Int, height: Int) {
        val current = surface ?: return
        if (width == widthPx && height == heightPx) return
        widthPx = width
        heightPx = height
        client?.onSurfaceResized(current, width, height)
    }

    private fun gone(): Surface? {
        val current = surface ?: return null
        surface = null
        client?.onSurfaceGone(current)
        return current
    }

    private inner class HolderCallback : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val frame = holder.surfaceFrame
            ready(holder.surface, frame.width(), frame.height())
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            resized(width, height)
        }

        // The release frees the renderer of a hardware canvas before the SurfaceView disconnects the surface.
        // A render thread that still holds a buffer at the disconnect crashes. The SurfaceView gives the same
        // Surface object a new native surface when it makes one again.
        override fun surfaceDestroyed(holder: SurfaceHolder) {
            gone()?.release()
        }
    }

    private inner class TextureListener : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
            ready(Surface(texture), width, height)
        }

        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
            resized(width, height)
        }

        // The Surface of a TextureView belongs to this view, so the view releases it.
        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            gone()?.release()
            return true
        }

        override fun onSurfaceTextureUpdated(texture: SurfaceTexture): Unit = Unit
    }
}
