/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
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

    /** True while the view hides the `SurfaceView` to make a new surface, see [secure]. */
    private var recreating = false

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

    /**
     * Where the surface sits, compared with the window. [SurfaceKind.Overlay] only.
     * Set it before the view is attached to a window: Android reads it when the surface is made.
     */
    public var zOrder: SurfaceZOrder = SurfaceZOrder.Behind
        set(value) {
            field = value
            val view = child as? SurfaceView ?: return
            view.setZOrderOnTop(value == SurfaceZOrder.OnTop)
            if (value == SurfaceZOrder.MediaOverlay) view.setZOrderMediaOverlay(true)
        }

    /**
     * `false` lets the surface hold see-through pixels, so the views behind it show through.
     * `true` by default, which costs the compositor no blend.
     */
    public var isSurfaceOpaque: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            when (val view = child) {
                is SurfaceView -> view.holder.setFormat(if (value) PixelFormat.RGBX_8888 else PixelFormat.TRANSLUCENT)
                is TextureView -> view.isOpaque = value
            }
        }

    /**
     * Keeps the surface out of screenshots, screen recordings and displays that are not secure.
     * `false` by default. [SurfaceKind.Overlay] only.
     *
     * Android reads the flag only when it makes a surface. A change while a surface exists gives
     * [SurfaceClient.onSurfaceGone], then [SurfaceClient.onSurfaceReady] with a new surface.
     */
    public var secure: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            val view = child as? SurfaceView ?: return
            view.setSecure(value)
            if (surface != null) {
                // Hiding the SurfaceView destroys the surface. surfaceDestroyed shows it again.
                recreating = true
                view.visibility = INVISIBLE
            }
        }

    /**
     * Gives the surface buffers of [widthPx] by [heightPx] pixels, whatever the size of the view.
     * The compositor scales the buffers to the view. [SurfaceKind.Overlay] only.
     * [clearBufferSize] goes back to buffers of the view size.
     */
    public fun setBufferSize(widthPx: Int, heightPx: Int) {
        require(widthPx > 0 && heightPx > 0) { "The buffer size must be positive, not ${widthPx}x$heightPx" }
        (child as? SurfaceView)?.holder?.setFixedSize(widthPx, heightPx)
    }

    /** Gives the surface buffers of the view size again, after [setBufferSize]. */
    public fun clearBufferSize() {
        (child as? SurfaceView)?.holder?.setSizeFromLayout()
    }

    /**
     * Clips the view and its surface to [clipBounds]. A `SurfaceView` ignores the clip of its
     * parent, so the view passes the clip on to it.
     */
    override fun setClipBounds(clipBounds: Rect?) {
        super.setClipBounds(clipBounds)
        // Null while the FrameLayout constructor runs.
        @Suppress("SENSELESS_COMPARISON", "UNNECESSARY_SAFE_CALL")
        if (child != null) child.clipBounds = clipBounds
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
            if (recreating) {
                recreating = false
                // On the next turn of the main looper, so that this traversal has finished with the old surface.
                // View.post would wait for a window when the view has none.
                Handler(Looper.getMainLooper()).post { child.visibility = VISIBLE }
            }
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
