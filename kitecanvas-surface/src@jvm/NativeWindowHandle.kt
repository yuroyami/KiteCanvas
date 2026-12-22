/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:JvmName("NativeWindowHandles")

package io.github.yuroyami.kitecanvas.surface

import java.awt.Canvas
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyBoundsListener
import java.awt.event.HierarchyEvent
import javax.swing.SwingUtilities

/**
 * The native window of a heavyweight AWT [Canvas], for a renderer that draws into the window by itself.
 *
 * Get it with [nativeWindowHandle] in [SurfaceClient.onSurfaceReady] of a [KiteSurfaceCanvas].
 * It stays valid until [SurfaceClient.onSurfaceGone]. A canvas that gets a new native window reports
 * gone, then ready, so get the handle again in each `onSurfaceReady`.
 *
 * The handle needs the JNI library of KiteCanvas: add `kitecanvas-surface-natives-<platform>` for
 * each system and CPU that the app ships on, for example `kitecanvas-surface-natives-windows-x64`.
 */
public sealed class NativeWindowHandle {

    /** The `HWND` of the canvas on Windows. mpv takes this number in its `wid` option. */
    public class Win32 internal constructor(public val hwnd: Long) : NativeWindowHandle() {
        override fun toString(): String = "Win32(hwnd=0x${hwnd.toString(16)})"
    }

    /** The X11 window of the canvas on Linux, and the address of its `Display`. */
    public class X11 internal constructor(public val window: Long, public val display: Long) : NativeWindowHandle() {
        override fun toString(): String = "X11(window=0x${window.toString(16)}, display=0x${display.toString(16)})"
    }

    /**
     * macOS gives no view for a canvas. AWT shows one `CALayer` of the client over the canvas instead.
     * From [setLayer] to [removeLayer], this object keeps the layer over the canvas when the canvas moves
     * or changes its size.
     */
    public class MacLayerHost internal constructor(private val canvas: Canvas) : NativeWindowHandle() {

        private var follows = false

        // AWT counts the place of a layer from the bottom of the window and changes it only with the bounds of
        // the canvas. So a new window height or a parent that moves needs a new place.
        private val follower = object : ComponentAdapter(), HierarchyBoundsListener {
            override fun componentMoved(e: ComponentEvent) = place()
            override fun componentResized(e: ComponentEvent) = place()
            override fun ancestorMoved(e: HierarchyEvent) = place()
            override fun ancestorResized(e: HierarchyEvent) = place()
        }

        /**
         * Shows the `CALayer` at the address [layer] over the canvas. AWT retains the layer.
         * The change runs on the main thread a little later. Call it on the AWT event thread.
         */
        public fun setLayer(layer: Long) {
            require(layer != 0L) { "The layer address is 0. Use removeLayer to remove the layer." }
            canvas.requireNativeWindow()
            change(setsLayer = true, layer)
            if (follows) return
            follows = true
            canvas.addComponentListener(follower)
            canvas.addHierarchyBoundsListener(follower)
        }

        /**
         * Removes the layer of [setLayer] from the canvas. It does nothing when the canvas has no native
         * window any more. Call it on the AWT event thread.
         */
        public fun removeLayer() {
            canvas.removeComponentListener(follower)
            canvas.removeHierarchyBoundsListener(follower)
            follows = false
            if (canvas.isDisplayable) change(setsLayer = true, 0)
        }

        private fun place() {
            if (canvas.isDisplayable) change(setsLayer = false, 0)
        }

        // AWT wants the place of the canvas in the content of its window, without the title bar.
        private fun change(setsLayer: Boolean, layer: Long) {
            val window = SwingUtilities.getWindowAncestor(canvas) ?: return
            val at = SwingUtilities.convertPoint(canvas, 0, 0, window)
            val insets = window.insets
            val result = NativeBridge.setLayer(
                canvas, setsLayer, layer, at.x - insets.left, at.y - insets.top, canvas.width, canvas.height,
            )
            NativeBridge.check(result.toLong(), "Changing the layer")
        }

        override fun toString(): String = "MacLayerHost"
    }
}

/**
 * The native window of this canvas. Call it on the AWT event thread while the canvas is displayable,
 * for example in [SurfaceClient.onSurfaceReady].
 *
 * @throws IllegalStateException when the JNI library of KiteCanvas for this system is not on the
 * class path, when the JVM is headless, or when the canvas has no native window yet. The message
 * names the artifact to add.
 */
public fun Canvas.nativeWindowHandle(): NativeWindowHandle {
    NativeBridge.load()
    requireNativeWindow()
    val platform = NativeBridge.platform.orEmpty()
    return when {
        platform.startsWith("macos") -> NativeWindowHandle.MacLayerHost(this)
        platform.startsWith("windows") -> NativeWindowHandle.Win32(NativeBridge.check(NativeBridge.windowHandle(this, 0), "Reading the HWND"))
        else -> {
            val window = NativeBridge.check(NativeBridge.windowHandle(this, 0), "Reading the X11 window")
            val display = NativeBridge.check(NativeBridge.windowHandle(this, 1), "Reading the X11 display")
            NativeWindowHandle.X11(window, display)
        }
    }
}

// JAWT crashes the JVM for a component with no native peer, so every native call checks first.
internal fun Canvas.requireNativeWindow() {
    check(isDisplayable) { "The canvas has no drawing surface yet. It must be displayable: add it to a window that is shown." }
}
