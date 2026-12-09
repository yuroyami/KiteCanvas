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
 */
public class EglGlClient(private val client: GlSurfaceClient) : SurfaceClient<Surface> {

    // One loop per surface: a client that two views share can get a new surface before the old one goes.
    private val loops = HashMap<Surface, GlRenderLoop>()

    override fun onSurfaceReady(surface: Surface, widthPx: Int, heightPx: Int) {
        loops.remove(surface)?.stop()
        loops[surface] = GlRenderLoop(client, JavaRenderThread("KiteCanvas GL"), EglGlBackend(surface))
            .also { it.start(widthPx, heightPx) }
    }

    override fun onSurfaceResized(surface: Surface, widthPx: Int, heightPx: Int) {
        loops[surface]?.resize(widthPx, heightPx)
    }

    /** Waits until the client has freed its GL objects, then frees the EGL surface and the context. */
    override fun onSurfaceGone(surface: Surface) {
        loops.remove(surface)?.stop()
    }

    /**
     * Moves the context of [old] to [next] of [widthPx] by [heightPx] pixels, with no new context.
     * The client keeps its GL objects and gets [GlSurfaceClient.onSurfaceResized].
     *
     * The call does not wait. [oldIsFree] runs on the render thread once the EGL surface of [old] is
     * gone, and [old] can be released from then on. It runs at once when [old] has no context.
     */
    public fun onSurfaceReplaced(old: Surface, next: Surface, widthPx: Int, heightPx: Int, oldIsFree: () -> Unit) {
        if (old === next) {
            onSurfaceResized(next, widthPx, heightPx)
            oldIsFree()
            return
        }
        val loop = loops.remove(old) ?: return oldIsFree()
        loops.remove(next)?.stop()
        loops[next] = loop
        loop.replaceWindow(next, widthPx, heightPx, oldIsFree)
    }
}

/**
 * Drives a [GlSurfaceClient] with an OpenGL ES context and no window. The client draws into
 * framebuffer 0, which is an EGL pbuffer of [widthPx] by [heightPx] pixels.
 *
 * Use it to render frames that are read back or shared, not shown. [close] waits until the client
 * has freed its GL objects.
 */
public class EglOffscreenGl(client: GlSurfaceClient, widthPx: Int, heightPx: Int) : AutoCloseable {

    private val loop = GlRenderLoop(client, JavaRenderThread("KiteCanvas GL"), EglGlBackend(null))

    init {
        require(widthPx > 0 && heightPx > 0) { "The size must be positive, not $widthPx x $heightPx" }
        loop.start(widthPx, heightPx)
    }

    /** The surface that the client gets. [GlSurface.requestFrame] works on any thread. */
    public val surface: GlSurface get() = loop

    /** Gives the pbuffer a new size. The client gets [GlSurfaceClient.onSurfaceResized]. */
    public fun resize(widthPx: Int, heightPx: Int) {
        require(widthPx > 0 && heightPx > 0) { "The size must be positive, not $widthPx x $heightPx" }
        loop.resize(widthPx, heightPx)
    }

    override fun close() {
        loop.stop()
    }
}

/** A [GlBackend] with EGL14. It draws into [window], or into a pbuffer when [window] is null. */
internal class EglGlBackend(private var window: Surface?) : GlBackend {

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

    override fun create(widthPx: Int, heightPx: Int) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed: ${error()}" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed: ${error()}" }
        try {
            // ES 3 first. The ES 2 config is the fallback.
            val es3 = chooseConfig(EGL_OPENGL_ES3_BIT)
            config = es3 ?: chooseConfig(EGL14.EGL_OPENGL_ES2_BIT)
                ?: error("No EGL config with RGBA 8888 for ${if (window != null) "a window" else "a pbuffer"}")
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
            EGL14.EGL_DEPTH_SIZE, 0,
            EGL14.EGL_STENCIL_SIZE, 0,
            EGL14.EGL_RENDERABLE_TYPE, renderable,
            EGL14.EGL_SURFACE_TYPE, surfaceType,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)) return null
        return if (count[0] > 0) configs[0] else null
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

    // A window surface follows the size of its Surface by itself. A pbuffer is made again.
    override fun resize(widthPx: Int, heightPx: Int) {
        if (window != null) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        surface = EGL14.EGL_NO_SURFACE
        createSurface(widthPx, heightPx)
        makeCurrent()
    }

    override fun replaceWindow(window: Any) {
        check(this.window != null) { "A pbuffer has no window to replace" }
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        surface = EGL14.EGL_NO_SURFACE
        this.window = window as Surface
        createSurface(0, 0)
        makeCurrent()
    }

    override fun makeCurrent() {
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed: ${error()}" }
    }

    override fun present() {
        if (window != null) EGL14.eglSwapBuffers(display, surface)
    }

    override fun destroy() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        // No eglTerminate: the display is shared with the rest of the process.
        EGL14.eglReleaseThread()
        surface = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
    }

    private fun error(): String = "0x" + Integer.toHexString(EGL14.eglGetError())

    private companion object {
        // EGL_OPENGL_ES3_BIT_KHR. EGL14 has no name for it.
        const val EGL_OPENGL_ES3_BIT = 0x40
    }
}
