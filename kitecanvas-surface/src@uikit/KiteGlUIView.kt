/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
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
import platform.QuartzCore.CAEAGLLayer
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIView
import platform.darwin.NSObjectProtocol
import kotlin.math.roundToInt

/**
 * A UIKit view that owns an OpenGL ES context and a render thread, and drives a [GlSurfaceClient].
 *
 * The context is OpenGL ES 3.0. The client draws into
 * [GlSurface.framebuffer], whose colour image is a `CAEAGLLayer` that fills the view. Sizes are in
 * pixels: the bounds times the content scale factor. The surface is ready while the view is in a
 * window and its bounds are not empty, as in [KiteSurfaceUIView].
 *
 * iOS ends an app that makes GL calls in the background. The view stops every GL call when the
 * app enters the background, and draws again when it comes back to the foreground.
 *
 * Native code of a client finds the GL functions with `dlsym` in
 * `/System/Library/Frameworks/OpenGLES.framework/OpenGLES`.
 * Use the view on the main thread only.
 */
@OptIn(ExperimentalForeignApi::class)
public class KiteGlUIView : UIView(frame = CGRectZero.readValue()) {

    private val glLayer = CAEAGLLayer().apply {
        opaque = true
        // A drawable that is not kept after a present is the fast path.
        drawableProperties = mapOf<Any?, Any?>(
            kEAGLDrawablePropertyRetainedBacking to false,
            kEAGLDrawablePropertyColorFormat to kEAGLColorFormatRGBA8,
        )
    }
    private var loop: GlRenderLoop? = null
    private var ready = false
    private var widthPx = 0
    private var heightPx = 0
    private var observers: List<NSObjectProtocol> = emptyList()

    /**
     * The client that draws with OpenGL ES. A new client while the surface is ready gives
     * [GlSurfaceClient.onContextLost] to the old client, and a new context to the new one.
     */
    public var client: GlSurfaceClient? = null
        set(value) {
            if (field === value) return
            stopLoop()
            field = value
            if (ready) startLoop()
        }

    init {
        layer.addSublayer(glLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        update()
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        if (window == null) gone() else update()
    }

    private fun update() {
        val scale = contentScaleFactor
        val (w, h) = bounds.useContents { (size.width * scale).roundToInt() to (size.height * scale).roundToInt() }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        glLayer.frame = bounds
        glLayer.contentsScale = scale
        CATransaction.commit()
        if (window == null || w <= 0 || h <= 0) return
        if (!ready) {
            ready = true
            widthPx = w
            heightPx = h
            watchTheApp()
            startLoop()
        } else if (w != widthPx || h != heightPx) {
            widthPx = w
            heightPx = h
            loop?.resize(w, h)
        }
    }

    private fun gone() {
        if (!ready) return
        ready = false
        stopLoop()
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers = emptyList()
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

    private fun startLoop() {
        val client = client ?: return
        loop = GlRenderLoop(client, WorkerRenderThread("KiteGlUIView"), EaglGlBackend(glLayer))
            .also { it.start(widthPx, heightPx) }
    }

    private fun stopLoop() {
        loop?.stop()
        loop = null
    }

    /** The loop of the view. For tests. */
    internal val loopForTest: GlRenderLoop? get() = loop
}

/** A [GlBackend] with an `EAGLContext` that draws into a `CAEAGLLayer`. */
@OptIn(ExperimentalForeignApi::class)
internal class EaglGlBackend(private val layer: CAEAGLLayer) : GlBackend {

    private var context: EAGLContext? = null
    private var colour = 0u
    override var framebuffer: Int = 0
        private set
    override val api: GlApi = GlApi.OpenGlEs
    override val majorVersion: Int = 3
    override val minorVersion: Int = 0

    override fun create(widthPx: Int, heightPx: Int) {
        // Every device of the iOS and tvOS versions that Kotlin/Native supports has OpenGL ES 3.
        context = EAGLContext(kEAGLRenderingAPIOpenGLES3)
        makeCurrent()
        memScoped {
            val name = alloc<UIntVar>()
            glGenFramebuffers(1, name.ptr)
            framebuffer = name.value.toInt()
            glGenRenderbuffers(1, name.ptr)
            colour = name.value
        }
        glBindFramebuffer(GL_FRAMEBUFFER.toUInt(), framebuffer.toUInt())
        storage()
        glFramebufferRenderbuffer(GL_FRAMEBUFFER.toUInt(), GL_COLOR_ATTACHMENT0.toUInt(), GL_RENDERBUFFER.toUInt(), colour)
        val status = glCheckFramebufferStatus(GL_FRAMEBUFFER.toUInt())
        if (status != GL_FRAMEBUFFER_COMPLETE.toUInt()) {
            destroy()
            error("The framebuffer of the CAEAGLLayer is not complete: 0x${status.toString(16)}")
        }
    }

    // The layer gives the renderbuffer its size: its bounds times its contents scale.
    private fun storage() {
        glBindRenderbuffer(GL_RENDERBUFFER.toUInt(), colour)
        check(context!!.renderbufferStorage(GL_RENDERBUFFER.toULong(), layer)) { "renderbufferStorage failed" }
    }

    override fun resize(widthPx: Int, heightPx: Int) {
        storage()
    }

    override fun makeCurrent() {
        check(EAGLContext.setCurrentContext(context)) { "EAGLContext.setCurrentContext failed" }
    }

    override fun present() {
        glBindRenderbuffer(GL_RENDERBUFFER.toUInt(), colour)
        context?.presentRenderbuffer(GL_RENDERBUFFER.toULong())
    }

    override fun finish() {
        glFinish()
    }

    override fun destroy() {
        val context = context ?: return
        EAGLContext.setCurrentContext(context)
        memScoped {
            val name = alloc<UIntVar>()
            if (framebuffer != 0) {
                name.value = framebuffer.toUInt()
                glDeleteFramebuffers(1, name.ptr)
            }
            if (colour != 0u) {
                name.value = colour
                glDeleteRenderbuffers(1, name.ptr)
            }
        }
        framebuffer = 0
        colour = 0u
        EAGLContext.setCurrentContext(null)
        this.context = null
    }
}
