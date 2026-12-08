/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:JvmName("NativeWindowHandles")

package io.github.yuroyami.kitecanvas.surface

import java.awt.Canvas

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
     * The layer follows the bounds of the canvas.
     */
    public class MacLayerHost internal constructor(private val canvas: Canvas) : NativeWindowHandle() {

        /**
         * Shows the `CALayer` at the address [layer] over the canvas. AWT retains the layer.
         * The change runs on the main thread a little later. Call it on the AWT event thread.
         */
        public fun setLayer(layer: Long) {
            require(layer != 0L) { "The layer address is 0. Use removeLayer to remove the layer." }
            canvas.requireNativeWindow()
            NativeBridge.check(NativeBridge.setLayer(canvas, layer).toLong(), "Setting the layer")
        }

        /** Removes the layer of [setLayer] from the canvas. Call it on the AWT event thread. */
        public fun removeLayer() {
            canvas.requireNativeWindow()
            NativeBridge.check(NativeBridge.setLayer(canvas, 0).toLong(), "Removing the layer")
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
