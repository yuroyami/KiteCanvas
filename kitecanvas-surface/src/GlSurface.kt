/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/** The kind of OpenGL context of a [GlSurface]. */
public enum class GlApi {
    /** Desktop OpenGL, on the JVM and on native macOS. */
    OpenGl,

    /** OpenGL ES, on Android, iOS and tvOS. */
    OpenGlEs,
}

/**
 * A surface with an OpenGL context, from a GL host such as `KiteGlSurfaceView` on Android.
 *
 * Read the properties on the render thread of the host, in a call of [GlSurfaceClient].
 */
public interface GlSurface {

    /** The width of the framebuffer in physical pixels. */
    public val widthPx: Int

    /** The height of the framebuffer in physical pixels. */
    public val heightPx: Int

    /**
     * The name of the framebuffer object to draw into. It is not always 0, so bind it before
     * each frame. Its origin is its lower left corner on every host.
     */
    public val framebuffer: Int

    /** OpenGL or OpenGL ES. */
    public val api: GlApi

    /** The major version of the context, for example 3 for OpenGL ES 3.0. */
    public val majorVersion: Int

    /** The minor version of the context. */
    public val minorVersion: Int

    /**
     * Asks the host for one call of [GlSurfaceClient.onDrawFrame]. Call it on any thread.
     * Requests that arrive before the draw starts give one draw. A request that arrives during a
     * draw gives one more draw after it.
     */
    public fun requestFrame()
}

/**
 * Code that draws with OpenGL into a [GlSurface], for example a video renderer.
 *
 * The host makes every call on one render thread that it owns. The context of the surface is
 * current on that thread during each call. Each host says in its KDoc how native code finds the
 * GL functions on its platform.
 */
public interface GlSurfaceClient {

    /** The context is ready and current. Create the GL objects of the client here. */
    public fun onContextReady(surface: GlSurface)

    /** The size of [surface] changed. Call [GlSurface.requestFrame] to draw at the new size. */
    public fun onSurfaceResized(surface: GlSurface)

    /**
     * Draws one frame into [GlSurface.framebuffer]. The host calls it only after
     * [GlSurface.requestFrame].
     *
     * @return `true` to show the frame, `false` to keep the frame on screen as it is.
     */
    public fun onDrawFrame(surface: GlSurface): Boolean

    /**
     * The context is about to go. Free every GL object of the client before this function
     * returns. The context is still current, where the platform allows it.
     */
    public fun onContextLost()
}
