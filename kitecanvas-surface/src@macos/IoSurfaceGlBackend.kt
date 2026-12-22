/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.cinterop.cValuesOf
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFNumberSInt32Type
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreFoundation.CFAbsoluteTimeGetCurrent
import platform.IOSurface.IOSurfaceCreate
import platform.IOSurface.IOSurfaceIsInUse
import platform.IOSurface.IOSurfaceRef
import platform.IOSurface.kIOSurfaceBytesPerElement
import platform.IOSurface.kIOSurfaceHeight
import platform.IOSurface.kIOSurfacePixelFormat
import platform.IOSurface.kIOSurfaceWidth
import platform.OpenGL3.GL_BGRA
import platform.OpenGL3.GL_COLOR_ATTACHMENT0
import platform.OpenGL3.GL_DEPTH24_STENCIL8
import platform.OpenGL3.GL_DEPTH_ATTACHMENT
import platform.OpenGL3.GL_DEPTH_COMPONENT16
import platform.OpenGL3.GL_DEPTH_COMPONENT24
import platform.OpenGL3.GL_DEPTH_STENCIL_ATTACHMENT
import platform.OpenGL3.GL_FRAMEBUFFER
import platform.OpenGL3.GL_FRAMEBUFFER_COMPLETE
import platform.OpenGL3.GL_RENDERBUFFER
import platform.OpenGL3.GL_RGBA
import platform.OpenGL3.GL_TEXTURE_RECTANGLE
import platform.OpenGL3.GL_UNSIGNED_INT_8_8_8_8_REV
import platform.OpenGL3.glBindFramebuffer
import platform.OpenGL3.glBindRenderbuffer
import platform.OpenGL3.glBindTexture
import platform.OpenGL3.glCheckFramebufferStatus
import platform.OpenGL3.glDeleteFramebuffers
import platform.OpenGL3.glDeleteRenderbuffers
import platform.OpenGL3.glDeleteTextures
import platform.OpenGL3.glFlush
import platform.OpenGL3.glFramebufferRenderbuffer
import platform.OpenGL3.glFramebufferTexture2D
import platform.OpenGL3.glGenFramebuffers
import platform.OpenGL3.glGenRenderbuffers
import platform.OpenGL3.glGenTextures
import platform.OpenGL3.glRenderbufferStorage
import platform.OpenGLCommon.CGLChoosePixelFormat
import platform.OpenGLCommon.CGLContextObj
import platform.OpenGLCommon.CGLContextObjVar
import platform.OpenGLCommon.CGLCreateContext
import platform.OpenGLCommon.CGLDestroyContext
import platform.OpenGLCommon.CGLPixelFormatObjVar
import platform.OpenGLCommon.CGLReleasePixelFormat
import platform.OpenGLCommon.CGLSetCurrentContext
import platform.OpenGLCommon.CGLTexImageIOSurface2D
import platform.OpenGLCommon.kCGLOGLPVersion_3_2_Core
import platform.OpenGLCommon.kCGLOGLPVersion_GL4_Core
import platform.OpenGLCommon.kCGLPFAAccelerated
import platform.OpenGLCommon.kCGLPFAAllowOfflineRenderers
import platform.OpenGLCommon.kCGLPFAOpenGLProfile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A desktop OpenGL context with no window. The client draws into a framebuffer whose colour
 * texture is an IOSurface, one of three.
 *
 * [present] hands the drawn IOSurface to [show], which shows it on the main thread and then calls the
 * function that it got. [canDraw] waits for a refresh of the display, then picks an IOSurface that the display does not hold.
 */
internal class IoSurfaceGlBackend(
    private val options: GlOptions,
    private val show: (frame: IOSurfaceRef, onShown: () -> Unit) -> Unit,
) : GlBackend {

    override val api: GlApi = GlApi.OpenGl
    override var majorVersion: Int = 4
        private set
    override var minorVersion: Int = 1
        private set
    override val framebuffer: Int get() = fbo.toInt()

    // A stencil buffer comes with a depth buffer in one format.
    override val depthBits: Int = if (options.stencilBits != 0) 24 else options.depthBits
    override val stencilBits: Int = options.stencilBits

    private var context: CGLContextObj? = null
    private var fbo = 0u
    private var depth = 0u
    private val surfaces = arrayOfNulls<IOSurfaceRef>(BUFFERS)
    private val textures = UIntArray(BUFFERS)
    private var next = 0

    // Whether this context keeps [DisplayClock] running, and the clock at the newest frame.
    private var hasClock = false
    private var shownTick = 0L
    private var shownAt = 0.0

    // The main thread writes both. The address of the IOSurface in the layer is only compared.
    private val waiting = AtomicBoolean(false)
    private val shown = AtomicLong(0)

    override fun create(widthPx: Int, heightPx: Int) {
        context = newContext(kCGLOGLPVersion_GL4_Core) ?: newContext(kCGLOGLPVersion_3_2_Core)?.also {
            majorVersion = 3
            minorVersion = 2
        } ?: error("macOS gave no OpenGL 3.2 or 4.1 core context")
        CGLSetCurrentContext(context)
        memScoped {
            val name = alloc<UIntVar>()
            glGenFramebuffers(1, name.ptr)
            fbo = name.value
            if (depthBits != 0) {
                glGenRenderbuffers(1, name.ptr)
                depth = name.value
            }
        }
        try {
            allocate(widthPx, heightPx)
        } catch (failure: Throwable) {
            destroy()
            throw failure
        }
    }

    private fun newContext(profile: UInt): CGLContextObj? = memScoped {
        val attributes = cValuesOf(kCGLPFAOpenGLProfile, profile, kCGLPFAAccelerated, kCGLPFAAllowOfflineRenderers, 0u)
        val format = alloc<CGLPixelFormatObjVar>()
        val count = alloc<IntVar>()
        CGLChoosePixelFormat(attributes, format.ptr, count.ptr)
        val pixelFormat = format.value ?: return@memScoped null
        val result = alloc<CGLContextObjVar>()
        CGLCreateContext(pixelFormat, null, result.ptr)
        CGLReleasePixelFormat(pixelFormat)
        result.value
    }

    // Makes the new buffers first, so the old ones stay when the system has no memory for them.
    private fun allocate(widthPx: Int, heightPx: Int) {
        val fresh = ArrayList<IOSurfaceRef>(BUFFERS)
        try {
            repeat(BUFFERS) { fresh += newSurface(widthPx, heightPx) }
        } catch (failure: Throwable) {
            fresh.forEach { CFRelease(it) }
            throw failure
        }
        freeSurfaces()
        memScoped {
            val names = allocArray<UIntVar>(BUFFERS)
            glGenTextures(BUFFERS, names)
            for (i in 0 until BUFFERS) {
                surfaces[i] = fresh[i]
                textures[i] = names[i]
                glBindTexture(GL_TEXTURE_RECTANGLE.toUInt(), textures[i])
                CGLTexImageIOSurface2D(
                    context, GL_TEXTURE_RECTANGLE.toUInt(), GL_RGBA.toUInt(), widthPx, heightPx,
                    GL_BGRA.toUInt(), GL_UNSIGNED_INT_8_8_8_8_REV.toUInt(), fresh[i], 0u,
                )
            }
        }
        glBindTexture(GL_TEXTURE_RECTANGLE.toUInt(), 0u)
        glBindFramebuffer(GL_FRAMEBUFFER.toUInt(), fbo)
        if (depthBits != 0) {
            val format = if (stencilBits != 0) GL_DEPTH24_STENCIL8 else if (depthBits == 16) GL_DEPTH_COMPONENT16 else GL_DEPTH_COMPONENT24
            val attachment = if (stencilBits != 0) GL_DEPTH_STENCIL_ATTACHMENT else GL_DEPTH_ATTACHMENT
            glBindRenderbuffer(GL_RENDERBUFFER.toUInt(), depth)
            glRenderbufferStorage(GL_RENDERBUFFER.toUInt(), format.toUInt(), widthPx, heightPx)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER.toUInt(), attachment.toUInt(), GL_RENDERBUFFER.toUInt(), depth)
        }
        next = 0
        attachNext()
        val status = glCheckFramebufferStatus(GL_FRAMEBUFFER.toUInt())
        check(status == GL_FRAMEBUFFER_COMPLETE.toUInt()) { "The framebuffer is not complete: 0x${status.toString(16)}" }
    }

    private fun attachNext() {
        glBindFramebuffer(GL_FRAMEBUFFER.toUInt(), fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER.toUInt(), GL_COLOR_ATTACHMENT0.toUInt(), GL_TEXTURE_RECTANGLE.toUInt(), textures[next], 0)
    }

    override fun resize(widthPx: Int, heightPx: Int) {
        allocate(widthPx, heightPx)
    }

    override fun makeCurrent() {
        CGLSetCurrentContext(context)
    }

    override fun canDraw(): Boolean {
        if (waiting.load() || !refreshed()) return false
        val onScreen = shown.load()
        for (i in 0 until BUFFERS) {
            val candidate = (next + i) % BUFFERS
            val surface = surfaces[candidate]!!
            // The window server reads a frame for a while after the layer let go of it.
            if (surface.rawValue.toLong() == onScreen || IOSurfaceIsInUse(surface)) continue
            next = candidate
            attachNext()
            return true
        }
        return false
    }

    // True when the display had a refresh since the newest frame.
    private fun refreshed(): Boolean {
        if (!hasClock || DisplayClock.ticks != shownTick) return true
        if (CFAbsoluteTimeGetCurrent() - shownAt in 0.0..CLOCK_LOST_SECONDS) return false
        DisplayClock.restart(shownTick)
        return true
    }

    override fun present(): Boolean {
        // Core Animation reads the IOSurface after the GL commands reach the GPU.
        glFlush()
        val frame = surfaces[next]!!
        waiting.store(true)
        show(frame) {
            shown.store(frame.rawValue.toLong())
            waiting.store(false)
        }
        if (!hasClock) {
            hasClock = true
            DisplayClock.use()
        }
        shownTick = DisplayClock.ticks
        shownAt = CFAbsoluteTimeGetCurrent()
        return true
    }

    override val rests: Boolean get() = true

    override fun rest() {
        if (!hasClock) return
        hasClock = false
        DisplayClock.leave()
    }

    override fun destroy() {
        rest()
        val last = context ?: return
        CGLSetCurrentContext(last)
        freeSurfaces()
        glDeleteFramebuffers(1, cValuesOf(fbo))
        if (depth != 0u) glDeleteRenderbuffers(1, cValuesOf(depth))
        CGLSetCurrentContext(null)
        CGLDestroyContext(last)
        context = null
    }

    private fun freeSurfaces() {
        if (surfaces[0] == null) return
        glDeleteTextures(BUFFERS, cValuesOf(*textures))
        for (i in 0 until BUFFERS) {
            surfaces[i]?.let { CFRelease(it) }
            surfaces[i] = null
        }
    }

    private companion object {
        const val BUFFERS = 3

        /** With no tick for this long, the display sleeps or is gone. Frames go on slowly. */
        const val CLOCK_LOST_SECONDS = 0.1

        // 'BGRA' as a four character code.
        const val PIXEL_FORMAT_BGRA = 0x42475241
    }

    private fun newSurface(widthPx: Int, heightPx: Int): IOSurfaceRef {
        val properties = CFDictionaryCreateMutable(null, 4, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        fun put(key: platform.CoreFoundation.CFStringRef?, value: Int) = memScoped {
            val number = CFNumberCreate(null, kCFNumberSInt32Type, cValuesOf(value))
            CFDictionarySetValue(properties, key, number)
            CFRelease(number)
        }
        put(kIOSurfaceWidth, widthPx)
        put(kIOSurfaceHeight, heightPx)
        put(kIOSurfaceBytesPerElement, 4)
        put(kIOSurfacePixelFormat, PIXEL_FORMAT_BGRA)
        val surface = IOSurfaceCreate(properties)
        CFRelease(properties)
        return surface ?: error("macOS gave no IOSurface of ${widthPx}x$heightPx")
    }
}
