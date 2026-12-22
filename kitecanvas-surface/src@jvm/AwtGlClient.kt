/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.Canvas
import java.awt.Toolkit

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
 * - Windows has no context here, so the client gets [GlSurfaceClient.onContextFailed]. A renderer draws
 *   into the window by itself through [nativeWindowHandle]. Check [isSupported] first and use pixel frames
 *   where it is `false`.
 *
 * It needs the JNI library of KiteCanvas: add `kitecanvas-surface-natives-<platform>`. Without it, the
 * client gets [GlSurfaceClient.onContextFailed] on the event thread.
 * Use one `AwtGlClient` for one canvas. When a second canvas gets it, the first canvas loses the context.
 */
public class AwtGlClient(
    private val client: GlSurfaceClient,
    private val options: GlOptions = GlOptions(),
) : SurfaceClient {

    private val loops = GlLoopOwner()
    private var canvas: Canvas? = null
    private var layer: FrameLayer? = null

    /** Stops the context of an earlier canvas, then starts one for [surface]. */
    override fun onSurfaceReady(surface: Canvas, size: SurfaceSize) {
        canvas?.let { onSurfaceGone(it) }
        canvas = surface
        val backend = try {
            newBackend(surface)
        } catch (cause: IllegalStateException) {
            return client.onContextFailed(cause)
        }
        loops.ready(surface, size) { GlRenderLoop(client, JavaRenderThread("KiteCanvas GL"), backend) }
    }

    private fun newBackend(surface: Canvas): GlBackend = when (val handle = surface.nativeWindowHandle()) {
        is NativeWindowHandle.X11 -> JawtGlBackend(handle.window, handle.display, options)
        is NativeWindowHandle.MacLayerHost -> JawtGlBackend(FrameLayer(handle).also { layer = it }.frame, 0, options)
        is NativeWindowHandle.Win32 -> error("AwtGlClient has no OpenGL context on Windows. Use pixel frames there.")
    }

    override fun onSurfaceResized(surface: Canvas, size: SurfaceSize): Unit = loops.resized(surface, size)

    /** Asks the client for one frame. */
    override fun onSurfaceRedrawNeeded(surface: Canvas) {
        // On X11 the context has an X connection of its own. AWT sends its clear first, then the frame draws.
        Toolkit.getDefaultToolkit().sync()
        loops.redrawNeeded(surface)
    }

    /** Waits until the client has freed its GL objects, then frees the context. */
    override fun onSurfaceGone(surface: Canvas) {
        if (surface !== canvas) return
        canvas = null
        try {
            loops.gone(surface)
        } finally {
            layer?.close()
            layer = null
        }
    }

    /** The layer that shows the frames on macOS: a container that AWT places over the canvas, with the frame layer in it. */
    private class FrameLayer(private val host: NativeWindowHandle.MacLayerHost) : AutoCloseable {
        private val container = NativeBridge.check(NativeBridge.layerCreate(), "Creating the layer")
        val frame: Long = NativeBridge.layerFrame(container)

        init {
            host.setLayer(container)
        }

        override fun close() {
            host.removeLayer()
            NativeBridge.layerRelease(container)
        }
    }

    public companion object {
        /**
         * `true` when this JVM can give a GL context to a canvas: on Linux with X11 and on macOS,
         * with the JNI library of KiteCanvas on the class path. The context can still fail later:
         * on Linux when libGL has no GLX config for the window of the canvas, and on a macOS
         * virtual machine with no OpenGL. The client then gets [GlSurfaceClient.onContextFailed].
         */
        @JvmStatic
        public fun isSupported(): Boolean {
            val platform = NativeBridge.platform ?: return false
            if (platform.startsWith("windows")) return false
            if (java.awt.GraphicsEnvironment.isHeadless()) return false
            if (Toolkit.getDefaultToolkit().javaClass.name.contains("WLToolkit")) return false
            return runCatching { NativeBridge.load() }.isSuccess
        }
    }
}

/** The [GlBackend] of [AwtGlClient], in the JNI library. */
internal class JawtGlBackend(
    private val handle: Long,
    private val display: Long,
    private val options: GlOptions,
) : GlBackend {

    private var gl = 0L

    override val api: GlApi = GlApi.OpenGl
    override var majorVersion: Int = 0
        private set
    override var minorVersion: Int = 0
        private set
    override var framebuffer: Int = 0
        private set

    override var depthBits: Int = 0
        private set
    override var stencilBits: Int = 0
        private set

    override fun create(widthPx: Int, heightPx: Int) {
        val created = NativeBridge.glCreate(handle, display, widthPx, heightPx, options.depthBits, options.stencilBits)
        gl = NativeBridge.check(created, "Creating the OpenGL context")
        framebuffer = NativeBridge.glInfo(gl, 0)
        majorVersion = NativeBridge.glInfo(gl, 1)
        minorVersion = NativeBridge.glInfo(gl, 2)
        depthBits = NativeBridge.glInfo(gl, 3)
        stencilBits = NativeBridge.glInfo(gl, 4)
    }

    override fun resize(widthPx: Int, heightPx: Int) {
        NativeBridge.check(NativeBridge.glResize(gl, widthPx, heightPx).toLong(), "Resizing the framebuffer")
    }

    override fun makeCurrent() {
        NativeBridge.check(NativeBridge.glMakeCurrent(gl).toLong(), "Making the OpenGL context current")
    }

    override fun canDraw(): Boolean = NativeBridge.glCanDraw(gl) != 0

    override fun present(): Boolean {
        NativeBridge.check(NativeBridge.glPresent(gl).toLong(), "Showing the frame")
        return true
    }

    override val rests: Boolean = display == 0L

    override fun rest() {
        if (gl != 0L) NativeBridge.glRest(gl)
    }

    override fun destroy() {
        if (gl != 0L) NativeBridge.glDestroy(gl)
        gl = 0L
    }
}
