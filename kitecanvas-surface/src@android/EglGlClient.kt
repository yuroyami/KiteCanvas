/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.view.Surface

/**
 * Hosts a [GlSurfaceClient] on a [KiteSurfaceView]: set it as the client of the view. It owns an
 * OpenGL ES context and the render thread.
 *
 * The context is OpenGL ES 3, or ES 2 where the device has no ES 3. The client draws into
 * framebuffer 0, which is the `Surface` of the view. Native code of a client finds the GL functions
 * with `eglGetProcAddress` or in `libGLESv2.so`.
 *
 * [onSurfaceGone] frees the EGL surface before it returns, so the view can destroy its `Surface`.
 * Use one `EglGlClient` for one view. When a second view gets it, the first view loses the context.
 */
public class EglGlClient(
    private val client: GlSurfaceClient,
    private val options: GlOptions = GlOptions(),
) : SurfaceClient {

    private val loops = GlLoopOwner()

    /** Stops the context of an earlier surface, then starts one for [surface]. */
    override fun onSurfaceReady(surface: Surface, size: SurfaceSize): Unit = loops.ready(surface, size) {
        GlRenderLoop(client, JavaRenderThread("KiteCanvas GL"), EglGlBackend(surface, options))
    }

    override fun onSurfaceResized(surface: Surface, size: SurfaceSize): Unit = loops.resized(surface, size)

    /** Asks the client for one frame. */
    override fun onSurfaceRedrawNeeded(surface: Surface): Unit = loops.redrawNeeded(surface)

    /** Waits until the client has freed its GL objects, then frees the EGL surface and the context. */
    override fun onSurfaceGone(surface: Surface): Unit = loops.gone(surface)

    /**
     * Moves the context of [old] to [next] of [size], with no new context.
     * The client keeps its GL objects and gets [GlSurfaceClient.onSurfaceResized].
     *
     * The call does not wait. [oldIsFree] runs on the render thread once the EGL surface of [old] is
     * gone, and [old] can be released from then on. It runs at once when [old] has no context.
     */
    public fun onSurfaceReplaced(old: Surface, next: Surface, size: SurfaceSize, oldIsFree: () -> Unit) {
        if (old === next) {
            onSurfaceResized(next, size)
            oldIsFree()
            return
        }
        if (!loops.move(old, next)) return oldIsFree()
        loops.loop?.replaceWindow(next, size, oldIsFree)
    }
}

/**
 * Drives a [GlSurfaceClient] with an OpenGL ES context and no window. The client draws into
 * framebuffer 0, which is an EGL pbuffer.
 *
 * Use it to render frames that are read back or shared, not shown. No display paces the draws, so a
 * client that asks for a frame in each draw runs without a limit.
 *
 * @throws IllegalArgumentException when a side of the size is below 1.
 */
public class EglOffscreenGl(
    client: GlSurfaceClient,
    widthPx: Int,
    heightPx: Int,
    options: GlOptions = GlOptions(),
) : AutoCloseable {

    // The size is checked before the thread exists, so a wrong size leaves no thread behind.
    private val firstSize = SurfaceSize(widthPx, heightPx)
    private val loop = GlRenderLoop(client, JavaRenderThread("KiteCanvas GL"), EglGlBackend(null, options))
        .also { it.start(firstSize) }

    /** The surface that the client gets. [GlSurface.requestFrame] works on any thread. */
    public val surface: GlSurface get() = loop

    /** Gives the pbuffer a new size. The client gets [GlSurfaceClient.onSurfaceResized]. Does nothing after [close]. */
    public fun resize(widthPx: Int, heightPx: Int) {
        loop.resize(SurfaceSize(widthPx, heightPx))
    }

    /** Waits until the client has freed its GL objects, then frees the context. A second call returns at once. */
    override fun close() {
        loop.stop()
    }
}

/** A [GlBackend] with EGL14. It draws into [window], or into a pbuffer when [window] is null. */
internal class EglGlBackend(private var window: Surface?, private val options: GlOptions) : GlBackend {

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var config: EGLConfig? = null

    override val api: GlApi = GlApi.OpenGlEs
    override var majorVersion: Int = 0
        private set
    override var minorVersion: Int = 0
        private set
    override val framebuffer: Int = 0
    override var depthBits: Int = 0
        private set
    override var stencilBits: Int = 0
        private set

    override fun create(widthPx: Int, heightPx: Int) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed: ${error()}" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed: ${error()}" }
        try {
            // ES 3 first. The ES 2 config is the fallback.
            val es3 = chooseConfig(EGL_OPENGL_ES3_BIT)
            config = es3 ?: chooseConfig(EGL14.EGL_OPENGL_ES2_BIT)
                ?: error("No EGL config with RGBA 8888 and $options for ${if (window != null) "a window" else "a pbuffer"}")
            depthBits = attribute(EGL14.EGL_DEPTH_SIZE)
            stencilBits = attribute(EGL14.EGL_STENCIL_SIZE)
            val clientVersion = if (es3 != null) 3 else 2
            context = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, clientVersion, EGL14.EGL_NONE), 0,
            )
            check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed: ${error()}" }
            createSurface(widthPx, heightPx)
            makeCurrent()
            if (clientVersion == 3) {
                val value = IntArray(1)
                GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, value, 0)
                majorVersion = value[0]
                GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, value, 0)
                minorVersion = value[0]
            } else {
                majorVersion = 2
                minorVersion = 0
            }
        } catch (failure: Throwable) {
            destroy()
            throw failure
        }
    }

    private fun chooseConfig(renderable: Int): EGLConfig? {
        val surfaceType = if (window != null) EGL14.EGL_WINDOW_BIT else EGL14.EGL_PBUFFER_BIT
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, options.depthBits,
            EGL14.EGL_STENCIL_SIZE, options.stencilBits,
            EGL14.EGL_RENDERABLE_TYPE, renderable,
            EGL14.EGL_SURFACE_TYPE, surfaceType,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)) return null
        return if (count[0] > 0) configs[0] else null
    }

    private fun attribute(name: Int): Int {
        val value = IntArray(1)
        return if (EGL14.eglGetConfigAttrib(display, config, name, value, 0)) value[0] else 0
    }

    private fun createSurface(widthPx: Int, heightPx: Int) {
        surface = if (window != null) {
            EGL14.eglCreateWindowSurface(display, config, window, intArrayOf(EGL14.EGL_NONE), 0)
        } else {
            EGL14.eglCreatePbufferSurface(
                display, config,
                intArrayOf(EGL14.EGL_WIDTH, widthPx, EGL14.EGL_HEIGHT, heightPx, EGL14.EGL_NONE), 0,
            )
        }
        check(surface != EGL14.EGL_NO_SURFACE) { "Creating the EGL surface failed: ${error()}" }
    }

    // EGL gives a window surface its new size only by the next swap, so the next frame could have the old
    // size. A new EGL surface has the new size from its first frame.
    override fun resize(widthPx: Int, heightPx: Int) {
        freeSurface()
        createSurface(widthPx, heightPx)
        makeCurrent()
    }

    override fun replaceWindow(window: Any) {
        check(this.window != null) { "A pbuffer has no window to replace" }
        this.window = window as Surface
        if (context == EGL14.EGL_NO_CONTEXT) return
        freeSurface()
        createSurface(0, 0)
        makeCurrent()
    }

    private fun freeSurface() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        surface = EGL14.EGL_NO_SURFACE
    }

    override fun makeCurrent() {
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed: ${error()}" }
    }

    override fun present(): Boolean {
        if (window == null || EGL14.eglSwapBuffers(display, surface)) return true
        val code = EGL14.eglGetError()
        check(code != EGL14.EGL_CONTEXT_LOST) { "The OpenGL ES context is lost" }
        // The window went before the view heard of it. The view stops this context soon.
        System.err.println("KiteCanvas: eglSwapBuffers failed: 0x${Integer.toHexString(code)}")
        return false
    }

    override fun destroy() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        freeSurface()
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        // No eglTerminate: the display is shared with the rest of the process.
        EGL14.eglReleaseThread()
        context = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
    }

    private fun error(): String = "0x" + Integer.toHexString(EGL14.eglGetError())

    private companion object {
        // EGL_OPENGL_ES3_BIT_KHR. EGL14 has no name for it.
        const val EGL_OPENGL_ES3_BIT = 0x40
    }
}
