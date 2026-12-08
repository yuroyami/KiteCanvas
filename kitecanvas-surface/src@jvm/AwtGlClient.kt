/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.Canvas
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent

/**
 * Hosts a [GlSurfaceClient] on a [KiteSurfaceCanvas] of the desktop JVM: set it as the client of the
 * canvas. It owns the OpenGL context and the render thread.
 *
 * - On Linux the context is a GLX context on the X11 window of the canvas, on a connection to the
 *   X server of its own. The client draws into framebuffer 0. Native code of a client finds the GL
 *   functions with `glXGetProcAddressARB` from `libGL.so.1`.
 * - On macOS the context is an OpenGL 4.1 core context, or 3.2 core, with no window. The client
 *   draws into a framebuffer whose colour image is an IOSurface, and AWT shows each frame in a
 *   layer over the canvas. Native code of a client finds the GL functions with `dlsym` in
 *   `/System/Library/Frameworks/OpenGL.framework/OpenGL`.
 * - Windows has no context here. A renderer draws into the window by itself through
 *   [nativeWindowHandle]. Check [isSupported] first and use pixel frames where it is `false`.
 *
 * It needs the JNI library of KiteCanvas: add `kitecanvas-surface-natives-<platform>`.
 */
public class AwtGlClient(private val client: GlSurfaceClient) : SurfaceClient<Canvas> {

    private var loop: GlRenderLoop? = null
    private var layerHost: NativeWindowHandle.MacLayerHost? = null
    private var container = 0L

    // AWT does not move or resize the layer of a canvas, so the client gives it the bounds again.
    private val followBounds = object : ComponentAdapter() {
        override fun componentMoved(e: ComponentEvent) = placeLayer()
        override fun componentResized(e: ComponentEvent) = placeLayer()
    }

    private fun placeLayer() {
        if (container != 0L) layerHost?.setLayer(container)
    }

    override fun onSurfaceReady(surface: Canvas, widthPx: Int, heightPx: Int) {
        val backend = when (val handle = surface.nativeWindowHandle()) {
            is NativeWindowHandle.X11 -> JawtGlBackend(handle.window, handle.display)
            is NativeWindowHandle.MacLayerHost -> {
                container = NativeBridge.check(NativeBridge.layerCreate(), "Creating the layer")
                layerHost = handle
                handle.setLayer(container)
                surface.addComponentListener(followBounds)
                JawtGlBackend(NativeBridge.layerFrame(container), 0)
            }
            is NativeWindowHandle.Win32 -> {
                System.err.println("KiteCanvas: AwtGlClient has no OpenGL context on Windows. Use pixel frames there.")
                return
            }
        }
        val started = GlRenderLoop(client, JavaRenderThread("KiteCanvas GL"), backend).also { it.start(widthPx, heightPx) }
        loop = started
        // On X11 the first frame can come before the window shows, and an expose clears the window.
        // The context has its own X connection, so AWT sends its clear first, then the frame draws.
        (surface as? KiteSurfaceCanvas)?.onPaint = {
            java.awt.Toolkit.getDefaultToolkit().sync()
            started.requestFrame()
        }
    }

    override fun onSurfaceResized(surface: Canvas, widthPx: Int, heightPx: Int) {
        loop?.resize(widthPx, heightPx)
    }

    /** Waits until the client has freed its GL objects, then frees the context. */
    override fun onSurfaceGone(surface: Canvas) {
        surface.removeComponentListener(followBounds)
        (surface as? KiteSurfaceCanvas)?.onPaint = null
        loop?.stop()
        loop = null
        layerHost?.removeLayer()
        layerHost = null
        if (container != 0L) NativeBridge.layerRelease(container)
        container = 0L
    }

    public companion object {
        /**
         * `true` when this JVM can give a GL context to a canvas: on Linux with X11 and on macOS,
         * with the JNI library of KiteCanvas on the class path. The context can still fail later:
         * on Linux when libGL has no GLX config for the window of the canvas, and on a macOS
         * virtual machine with no OpenGL. The render thread then prints the error and draws nothing.
         */
        @JvmStatic
        public fun isSupported(): Boolean {
            val platform = NativeBridge.platform ?: return false
            if (platform.startsWith("windows")) return false
            if (java.awt.GraphicsEnvironment.isHeadless()) return false
            if (java.awt.Toolkit.getDefaultToolkit().javaClass.name.contains("WLToolkit")) return false
            return runCatching { NativeBridge.load() }.isSuccess
        }
    }
}

/** The [GlBackend] of [AwtGlClient], in the JNI library. */
internal class JawtGlBackend(private val handle: Long, private val display: Long) : GlBackend {

    private var gl = 0L

    override val api: GlApi = GlApi.OpenGl
    override var majorVersion: Int = 0
        private set
    override var minorVersion: Int = 0
        private set
    override var framebuffer: Int = 0
        private set

    override fun create(widthPx: Int, heightPx: Int) {
        gl = NativeBridge.check(NativeBridge.glCreate(handle, display, widthPx, heightPx), "Creating the OpenGL context")
        framebuffer = NativeBridge.glInfo(gl, 0)
        majorVersion = NativeBridge.glInfo(gl, 1)
        minorVersion = NativeBridge.glInfo(gl, 2)
    }

    override fun resize(widthPx: Int, heightPx: Int) {
        NativeBridge.check(NativeBridge.glResize(gl, widthPx, heightPx).toLong(), "Resizing the framebuffer")
    }

    override fun makeCurrent() {
        NativeBridge.check(NativeBridge.glMakeCurrent(gl).toLong(), "Making the OpenGL context current")
    }

    override fun present() {
        NativeBridge.glPresent(gl)
    }

    override fun destroy() {
        if (gl != 0L) NativeBridge.glDestroy(gl)
        gl = 0L
    }
}
