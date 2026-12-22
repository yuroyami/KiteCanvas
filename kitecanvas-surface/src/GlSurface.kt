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
 * What a [GlSurfaceClient] needs besides colour. The default is a surface with colour only.
 *
 * A host gives at least the bits that you ask for. When it cannot, the client gets
 * [GlSurfaceClient.onContextFailed].
 */
public class GlOptions(
    /** The bits of the depth buffer: 0 for none, 16 or 24. A client that uses `GL_DEPTH_TEST` needs it. */
    public val depthBits: Int = 0,
    /** The bits of the stencil buffer: 0 for none, or 8. */
    public val stencilBits: Int = 0,
) {
    init {
        require(depthBits == 0 || depthBits == 16 || depthBits == 24) { "depthBits must be 0, 16 or 24, not $depthBits" }
        require(stencilBits == 0 || stencilBits == 8) { "stencilBits must be 0 or 8, not $stencilBits" }
    }

    override fun equals(other: Any?): Boolean =
        other is GlOptions && depthBits == other.depthBits && stencilBits == other.stencilBits

    override fun hashCode(): Int = depthBits * 31 + stencilBits

    override fun toString(): String = "GlOptions(depthBits=$depthBits, stencilBits=$stencilBits)"
}

/**
 * A surface with an OpenGL context, from a GL host such as `EglGlClient` on Android.
 *
 * Read the properties on the render thread of the host, in a call of [GlSurfaceClient].
 */
public interface GlSurface {

    /** The width of the framebuffer in physical pixels. */
    public val widthPx: Int

    /** The height of the framebuffer in physical pixels. */
    public val heightPx: Int

    /** The number of surface pixels in one layout unit, as in [SurfaceSize.scale]. */
    public val scale: Float

    /**
     * The name of the framebuffer object to draw into. It is not always 0, so bind it before
     * each frame. Its origin is its lower left corner on every host.
     */
    public val framebuffer: Int

    /** The bits of the depth buffer that the framebuffer has. 0 means that it has none. */
    public val depthBits: Int

    /** The bits of the stencil buffer that the framebuffer has. 0 means that it has none. */
    public val stencilBits: Int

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
     *
     * The host paces the draws on a display: a draw comes once the display has taken an earlier frame.
     * So a client that requests a frame in each draw runs at the rate of the display. A surface that
     * no display shows, such as `EglOffscreenGl`, has no such limit.
     */
    public fun requestFrame()
}

/**
 * Code that draws with OpenGL into a [GlSurface], for example a video renderer.
 *
 * The host makes every call on one render thread that it owns. The context of the surface is
 * current on that thread during each call, except where a call says otherwise. Each host says in its
 * KDoc how native code finds the GL functions on its platform.
 *
 * Never wait for the main thread in a call. The main thread waits for the render thread when a surface
 * goes, so both would wait for ever. On the desktop JVM, a call that needs the AWT tree lock is such a
 * wait too, for example `Component.locationOnScreen`.
 *
 * Give one client to one host. The client then has one context at a time.
 */
public interface GlSurfaceClient {

    /** The context is ready and current. Create the GL objects of the client here. */
    public fun onContextReady(surface: GlSurface)

    /** The size or the scale of [surface] changed. Call [GlSurface.requestFrame] to draw at the new size. */
    public fun onSurfaceResized(surface: GlSurface)

    /**
     * Draws one frame into [GlSurface.framebuffer]. The host calls it after [GlSurface.requestFrame],
     * and when the system lost the picture on screen.
     *
     * @return `true` to show the frame, `false` to keep the frame on screen as it is.
     */
    public fun onDrawFrame(surface: GlSurface): Boolean

    /**
     * The context of [surface] goes. It comes once after each [onContextReady].
     *
     * With [isCurrent] `true`, the context is still current: free every GL object of the client before
     * this function returns. With `false`, the context is lost or the app is in the background. Then make no
     * GL call and only forget the names: the GL objects go with the context.
     */
    public fun onContextGone(surface: GlSurface, isCurrent: Boolean)

    /**
     * There is no context, because of [cause]. By default it prints [cause].
     *
     * It comes when a context cannot start, and when a running context is lost. After a loss the host
     * starts a new context, so [onContextReady] or a second [onContextFailed] follows. A failed start is final
     * until the host gets a new surface or a new client. No GL call is allowed here. Where the platform has no GL host, the
     * call comes on the main thread.
     */
    public fun onContextFailed(cause: Throwable) {
        println("KiteCanvas: no OpenGL context")
        cause.printStackTrace()
    }
}
