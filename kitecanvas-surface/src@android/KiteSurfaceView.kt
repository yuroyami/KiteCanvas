/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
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
 * Sizes are in pixels. The scale is the number of surface pixels in one dp.
 * When the platform destroys the surface, the view calls [SurfaceClient.onSurfaceGone], then
 * releases the `Surface`, and returns to the platform only after that.
 * Use the view on the main thread only.
 */
public class KiteSurfaceView(
    context: Context,
    /** The kind of surface that this view makes. */
    public val kind: SurfaceKind = SurfaceKind.Overlay,
) : FrameLayout(context) {

    private val lifecycle = SurfaceLifecycle()
    private var surface: Surface? = null
    private var widthPx = 0
    private var heightPx = 0

    // A canvas drew into the surface. Android then never gives it to OpenGL or to a decoder.
    private var drawnWithCanvas = false

    private var bufferWidthPx = 0
    private var bufferHeightPx = 0

    // The view that owns the surface: a SurfaceView or a TextureView. Null while the FrameLayout constructor runs.
    private var child: View? = null

    /**
     * The client that draws into the surface.
     *
     * A new client while a surface is ready gives [SurfaceClient.onSurfaceGone] to the old client, then
     * [SurfaceClient.onSurfaceReady] to the new one. When the old client drew with a canvas and the new
     * one does not, the view makes a new surface, and the new client gets it a little later.
     */
    public var client: SurfaceClient?
        get() = lifecycle.client
        set(value) {
            val old = lifecycle.client
            if (old === value) return
            if (surface != null && old != null && old.drawsWithCanvas) drawnWithCanvas = true
            if (drawnWithCanvas && value != null && !value.drawsWithCanvas) {
                lifecycle.client = null
                remakeSurface()
            }
            lifecycle.client = value
        }

    /**
     * Where the surface sits, compared with the window. A change while a surface exists makes a new surface.
     *
     * @throws IllegalArgumentException for another value than [SurfaceZOrder.Behind] on a [SurfaceKind.Texture] view.
     */
    public var zOrder: SurfaceZOrder = SurfaceZOrder.Behind
        set(value) {
            if (value != SurfaceZOrder.Behind) requireOverlay("zOrder")
            if (field == value) return
            field = value
            remakeSurface()
        }

    /**
     * `false` lets the surface hold see-through pixels, so the views behind it show through.
     * `true` by default, which costs the compositor no blend.
     */
    public var isSurfaceOpaque: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            applyOpacity(child ?: return)
        }

    /**
     * Keeps the surface out of screenshots, screen recordings and displays that are not secure.
     * `false` by default. A change while a surface exists makes a new surface, because Android reads the
     * flag only then.
     *
     * @throws IllegalArgumentException for `true` on a [SurfaceKind.Texture] view. Set `FLAG_SECURE` on its window instead.
     */
    public var secure: Boolean = false
        set(value) {
            if (value) requireOverlay("secure")
            if (field == value) return
            field = value
            remakeSurface()
        }

    init {
        addChild()
    }

    /**
     * Gives the surface buffers of [widthPx] by [heightPx] pixels, whatever the size of the view.
     * The compositor scales the buffers to the view. [clearBufferSize] goes back to buffers of the view size.
     *
     * @throws IllegalArgumentException for a side below 1, and on a [SurfaceKind.Texture] view.
     */
    public fun setBufferSize(widthPx: Int, heightPx: Int) {
        requireOverlay("setBufferSize")
        require(widthPx > 0 && heightPx > 0) { "The buffer size must be positive, not ${widthPx}x$heightPx" }
        bufferWidthPx = widthPx
        bufferHeightPx = heightPx
        (child as SurfaceView).holder.setFixedSize(widthPx, heightPx)
    }

    /** Gives the surface buffers of the view size again, after [setBufferSize]. */
    public fun clearBufferSize() {
        bufferWidthPx = 0
        bufferHeightPx = 0
        (child as? SurfaceView)?.holder?.setSizeFromLayout()
    }

    private fun requireOverlay(option: String) {
        require(kind == SurfaceKind.Overlay) { "$option works on a SurfaceKind.Overlay view only. A TextureView has no such option." }
    }

    /**
     * Clips the view and its surface to [clipBounds]. A `SurfaceView` ignores the clip of its
     * parent, so the view passes the clip on to it.
     */
    override fun setClipBounds(clipBounds: Rect?) {
        super.setClipBounds(clipBounds)
        child?.clipBounds = clipBounds
    }

    /** Reports a resized surface when the density of the display changes. */
    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        surface?.let { lifecycle.show(it, currentSize()) }
    }

    private fun addChild() {
        val next = when (kind) {
            SurfaceKind.Overlay -> SurfaceView(context).also { view ->
                view.setZOrderOnTop(zOrder == SurfaceZOrder.OnTop)
                if (zOrder == SurfaceZOrder.MediaOverlay) view.setZOrderMediaOverlay(true)
                view.setSecure(secure)
                if (bufferWidthPx > 0) view.holder.setFixedSize(bufferWidthPx, bufferHeightPx)
                view.holder.addCallback(HolderCallback())
            }
            SurfaceKind.Texture -> TextureView(context).also { it.surfaceTextureListener = TextureListener() }
        }
        applyOpacity(next)
        next.clipBounds = clipBounds
        child = next
        addView(next, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    // A SurfaceView asks for RGB 565 by default, which shows banding in video. RGBX 8888 has 8 bits a channel
    // and stays opaque, so the compositor does not blend it.
    private fun applyOpacity(view: View) {
        when (view) {
            is SurfaceView -> view.holder.setFormat(if (isSurfaceOpaque) PixelFormat.RGBX_8888 else PixelFormat.TRANSLUCENT)
            is TextureView -> view.isOpaque = isSurfaceOpaque
        }
    }

    // Android makes a new surface only for a new view. Removing the old one destroys its surface first.
    private fun remakeSurface() {
        val old = child ?: return
        removeView(old)
        gone()
        addChild()
    }

    private fun currentSize(): SurfaceSize? {
        val density = resources.displayMetrics.density
        val viewWidth = child?.width ?: 0
        val scale = if (viewWidth > 0 && viewWidth != widthPx) density * widthPx / viewWidth else density
        return SurfaceSize.orNull(widthPx, heightPx, scale)
    }

    private fun show(next: Surface, width: Int, height: Int) {
        if (surface == null) drawnWithCanvas = false
        surface = next
        widthPx = width
        heightPx = height
        lifecycle.show(next, currentSize())
    }

    // The release frees the renderer of a hardware canvas before the SurfaceView disconnects the surface.
    // A render thread that still holds a buffer at the disconnect crashes. The SurfaceView gives the same
    // Surface object a new native surface when it makes one again.
    private fun gone() {
        val current = surface ?: return
        surface = null
        lifecycle.drop { current.release() }
    }

    private inner class HolderCallback : SurfaceHolder.Callback2 {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val frame = holder.surfaceFrame
            show(holder.surface, frame.width(), frame.height())
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int): Unit =
            show(holder.surface, width, height)

        override fun surfaceRedrawNeeded(holder: SurfaceHolder): Unit = lifecycle.redraw()

        override fun surfaceDestroyed(holder: SurfaceHolder): Unit = gone()
    }

    private inner class TextureListener : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int): Unit =
            show(Surface(texture), width, height)

        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
            surface?.let { show(it, width, height) }
        }

        // The Surface of a TextureView belongs to this view, so the view releases it.
        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            gone()
            return true
        }

        override fun onSurfaceTextureUpdated(texture: SurfaceTexture): Unit = Unit
    }
}
