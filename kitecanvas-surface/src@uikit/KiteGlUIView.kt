/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.value
import platform.CoreGraphics.CGRectZero
import platform.EAGL.EAGLContext
import platform.EAGL.presentRenderbuffer
import platform.EAGL.renderbufferStorage
import platform.EAGL.kEAGLColorFormatRGBA8
import platform.EAGL.kEAGLDrawablePropertyColorFormat
import platform.EAGL.kEAGLDrawablePropertyRetainedBacking
import platform.EAGL.kEAGLRenderingAPIOpenGLES3
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.gles3.GL_COLOR_ATTACHMENT0
import platform.gles3.GL_DEPTH24_STENCIL8
import platform.gles3.GL_DEPTH_ATTACHMENT
import platform.gles3.GL_DEPTH_COMPONENT16
import platform.gles3.GL_DEPTH_COMPONENT24
import platform.gles3.GL_DEPTH_STENCIL_ATTACHMENT
import platform.gles3.GL_FRAMEBUFFER
import platform.gles3.GL_FRAMEBUFFER_COMPLETE
import platform.gles3.GL_RENDERBUFFER
import platform.gles3.glBindFramebuffer
import platform.gles3.glBindRenderbuffer
import platform.gles3.glCheckFramebufferStatus
import platform.gles3.glDeleteFramebuffers
import platform.gles3.glDeleteRenderbuffers
import platform.gles3.glFinish
import platform.gles3.glFramebufferRenderbuffer
import platform.gles3.glGenFramebuffers
import platform.gles3.glGenRenderbuffers
import platform.gles3.glRenderbufferStorage
import platform.QuartzCore.CAEAGLLayer
import platform.QuartzCore.CALayer
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIView
import platform.darwin.NSObjectProtocol

/**
 * A UIKit view that owns an OpenGL ES context and a render thread, and drives a [GlSurfaceClient].
 *
 * The context is OpenGL ES 3.0. The client draws into
 * [GlSurface.framebuffer], whose colour image is a `CAEAGLLayer` that fills the view. Sizes are in
 * pixels: the bounds times the content scale factor. The surface is ready while the view is in a
 * window and its bounds are not empty, as in [KiteSurfaceUIView].
 *
 * iOS ends an app that makes GL calls in the background. The view stops every GL call when the
 * app enters the background, and draws again when it comes back to the foreground. A context that would
 * start in the background starts when the app comes back. A client that loses its context in the
 * background gets [GlSurfaceClient.onContextGone] with `isCurrent = false`.
 *
 * Native code of a client finds the GL functions with `dlsym` in
 * `/System/Library/Frameworks/OpenGLES.framework/OpenGLES`.
 * Use the view on the main thread only.
 */
@OptIn(ExperimentalForeignApi::class)
public class KiteGlUIView(
    /** The buffers that the client needs besides colour. */
    public val options: GlOptions = GlOptions(),
) : UIView(frame = CGRectZero.readValue()) {

    private val host = LayerHost(
        CAEAGLLayer().apply {
            opaque = true
            // A drawable that is not kept after a present is the fast path.
            drawableProperties = mapOf<Any?, Any?>(
                kEAGLDrawablePropertyRetainedBacking to false,
                kEAGLDrawablePropertyColorFormat to kEAGLColorFormatRGBA8,
            )
        },
    )

    /**
     * The client that draws with OpenGL ES. A new client while the surface is ready gives
     * [GlSurfaceClient.onContextGone] to the old client, and a new context to the new one.
     */
    public var client: GlSurfaceClient? = null
        set(value) {
            if (field === value) return
            field = value
            host.lifecycle.client = value?.let { EaglGlClient(it, options) }
        }

    init {
        layer.addSublayer(host.layer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        host.update(this)
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        host.update(this)
    }

    /** The loop of the view. For tests. */
    internal val loopForTest: GlRenderLoop? get() = (host.lifecycle.client as? EaglGlClient)?.loop
}

/** `true` while iOS does not allow GL calls. A test sets its own answer. */
internal var isAppInBackground: () -> Boolean = {
    UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateBackground
}

/** Gives a [GlSurfaceClient] a context on a `CAEAGLLayer` while the app is in the foreground. */
internal class EaglGlClient(private val client: GlSurfaceClient, private val options: GlOptions) : SurfaceClient {

    private val loops = GlLoopOwner()
    private var observers: List<NSObjectProtocol> = emptyList()

    val loop: GlRenderLoop? get() = loops.loop

    override fun onSurfaceReady(surface: CALayer, size: SurfaceSize) {
        watchTheApp()
        loops.ready(surface, size, paused = isAppInBackground()) {
            GlRenderLoop(client, WorkerRenderThread("KiteGlUIView"), EaglGlBackend(surface as CAEAGLLayer, options))
        }
    }

    override fun onSurfaceResized(surface: CALayer, size: SurfaceSize): Unit = loops.resized(surface, size)

    override fun onSurfaceGone(surface: CALayer) {
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers = emptyList()
        loops.gone(surface)
    }

    // The notifications come on the main thread, before the app is in the background.
    private fun watchTheApp() {
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        observers = listOf(
            center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, main) { _ -> loop?.pause() },
            center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, main) { _ -> loop?.resume() },
        )
    }
}

/** A [GlBackend] with an `EAGLContext` that draws into a `CAEAGLLayer`. */
@OptIn(ExperimentalForeignApi::class)
internal class EaglGlBackend(private val layer: CAEAGLLayer, private val options: GlOptions) : GlBackend {

    private var context: EAGLContext? = null
    private var colour = 0u
    private var depth = 0u
    override var framebuffer: Int = 0
        private set
    override val api: GlApi = GlApi.OpenGlEs
    override val majorVersion: Int = 3
    override val minorVersion: Int = 0

    // A stencil buffer comes with a depth buffer in one format.
    override val depthBits: Int = if (options.stencilBits != 0) 24 else options.depthBits
    override val stencilBits: Int = options.stencilBits

    override fun create(widthPx: Int, heightPx: Int) {
        // Every device of the iOS and tvOS versions that Kotlin/Native supports has OpenGL ES 3.
        context = EAGLContext(kEAGLRenderingAPIOpenGLES3)
        try {
            makeCurrent()
            framebuffer = newName { glGenFramebuffers(1, it) }.toInt()
            colour = newName { glGenRenderbuffers(1, it) }
            if (depthBits != 0) depth = newName { glGenRenderbuffers(1, it) }
            glBindFramebuffer(GL_FRAMEBUFFER.toUInt(), framebuffer.toUInt())
            storage(widthPx, heightPx)
            attach(GL_COLOR_ATTACHMENT0, colour)
            if (depthBits != 0) attach(if (stencilBits != 0) GL_DEPTH_STENCIL_ATTACHMENT else GL_DEPTH_ATTACHMENT, depth)
            val status = glCheckFramebufferStatus(GL_FRAMEBUFFER.toUInt())
            check(status == GL_FRAMEBUFFER_COMPLETE.toUInt()) { "The framebuffer of the CAEAGLLayer is not complete: 0x${status.toString(16)}" }
        } catch (failure: Throwable) {
            destroy()
            throw failure
        }
    }

    private inline fun newName(generate: (CPointer<UIntVar>) -> Unit): UInt = memScoped {
        val name = alloc<UIntVar>()
        generate(name.ptr)
        name.value
    }

    private fun attach(attachment: Int, renderbuffer: UInt) {
        glFramebufferRenderbuffer(GL_FRAMEBUFFER.toUInt(), attachment.toUInt(), GL_RENDERBUFFER.toUInt(), renderbuffer)
    }

    // The layer gives the colour buffer its size: its bounds times its contents scale. The depth buffer takes the same size.
    private fun storage(widthPx: Int, heightPx: Int) {
        if (depthBits != 0) {
            val format = if (stencilBits != 0) GL_DEPTH24_STENCIL8 else if (depthBits == 16) GL_DEPTH_COMPONENT16 else GL_DEPTH_COMPONENT24
            glBindRenderbuffer(GL_RENDERBUFFER.toUInt(), depth)
            glRenderbufferStorage(GL_RENDERBUFFER.toUInt(), format.toUInt(), widthPx, heightPx)
        }
        glBindRenderbuffer(GL_RENDERBUFFER.toUInt(), colour)
        check(context!!.renderbufferStorage(GL_RENDERBUFFER.toULong(), layer)) { "renderbufferStorage failed" }
    }

    override fun resize(widthPx: Int, heightPx: Int): Unit = storage(widthPx, heightPx)

    override fun makeCurrent() {
        check(EAGLContext.setCurrentContext(context)) { "EAGLContext.setCurrentContext failed" }
    }

    override fun present(): Boolean {
        glBindRenderbuffer(GL_RENDERBUFFER.toUInt(), colour)
        check(context!!.presentRenderbuffer(GL_RENDERBUFFER.toULong())) { "presentRenderbuffer failed" }
        return true
    }

    override fun finish() {
        glFinish()
    }

    override fun destroy() {
        val context = context ?: return
        EAGLContext.setCurrentContext(context)
        deleteBuffers()
        EAGLContext.setCurrentContext(null)
        this.context = null
    }

    // In the background: the context waits for the foreground, and its buffers go then.
    override fun abandon() {
        val waiting = context ?: return
        context = null
        val center = NSNotificationCenter.defaultCenter
        var observer: NSObjectProtocol? = null
        observer = center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ ->
            observer?.let { center.removeObserver(it) }
            observer = null
            val before = EAGLContext.currentContext()
            EAGLContext.setCurrentContext(waiting)
            deleteBuffers()
            EAGLContext.setCurrentContext(before)
        }
    }

    private fun deleteBuffers() {
        memScoped {
            val name = alloc<UIntVar>()
            if (framebuffer != 0) {
                name.value = framebuffer.toUInt()
                glDeleteFramebuffers(1, name.ptr)
            }
            for (renderbuffer in arrayOf(colour, depth)) {
                if (renderbuffer == 0u) continue
                name.value = renderbuffer
                glDeleteRenderbuffers(1, name.ptr)
            }
        }
        framebuffer = 0
        colour = 0u
        depth = 0u
    }
}
