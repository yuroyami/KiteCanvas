/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalForeignApi::class)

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
import platform.IOSurface.IOSurfaceCreate
import platform.IOSurface.IOSurfaceRef
import platform.IOSurface.kIOSurfaceBytesPerElement
import platform.IOSurface.kIOSurfaceHeight
import platform.IOSurface.kIOSurfacePixelFormat
import platform.IOSurface.kIOSurfaceWidth
import platform.OpenGL3.GL_BGRA
import platform.OpenGL3.GL_COLOR_ATTACHMENT0
import platform.OpenGL3.GL_DEPTH24_STENCIL8
import platform.OpenGL3.GL_DEPTH_STENCIL_ATTACHMENT
import platform.OpenGL3.GL_FRAMEBUFFER
import platform.OpenGL3.GL_RENDERBUFFER
import platform.OpenGL3.GL_RGBA
import platform.OpenGL3.GL_TEXTURE_RECTANGLE
import platform.OpenGL3.GL_UNSIGNED_INT_8_8_8_8_REV
import platform.OpenGL3.glBindFramebuffer
import platform.OpenGL3.glBindRenderbuffer
import platform.OpenGL3.glBindTexture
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

/**
 * A desktop OpenGL context with no window. The client draws into a framebuffer whose colour
 * texture is an IOSurface. [present] hands the drawn IOSurface to [show] and moves on to the next
 * one of three, so Core Animation can show one while the client draws another.
 */
internal class IoSurfaceGlBackend(private val show: (IOSurfaceRef) -> Unit) : GlBackend {

    override val api: GlApi = GlApi.OpenGl
    override var majorVersion: Int = 4
        private set
    override var minorVersion: Int = 1
        private set
    override val framebuffer: Int get() = fbo.toInt()

    private var context: CGLContextObj? = null
    private var fbo = 0u
    private var depth = 0u
    private val surfaces = arrayOfNulls<IOSurfaceRef>(BUFFERS)
    private val textures = UIntArray(BUFFERS)
    private var next = 0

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
            glGenRenderbuffers(1, name.ptr)
            depth = name.value
        }
        allocate(widthPx, heightPx)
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

    private fun allocate(widthPx: Int, heightPx: Int) {
        freeSurfaces()
        memScoped {
            val names = allocArray<UIntVar>(BUFFERS)
            glGenTextures(BUFFERS, names)
            for (i in 0 until BUFFERS) {
                val surface = newSurface(widthPx, heightPx)
                surfaces[i] = surface
                textures[i] = names[i]
                glBindTexture(GL_TEXTURE_RECTANGLE.toUInt(), textures[i])
                CGLTexImageIOSurface2D(
                    context, GL_TEXTURE_RECTANGLE.toUInt(), GL_RGBA.toUInt(), widthPx, heightPx,
                    GL_BGRA.toUInt(), GL_UNSIGNED_INT_8_8_8_8_REV.toUInt(), surface, 0u,
                )
            }
        }
        glBindTexture(GL_TEXTURE_RECTANGLE.toUInt(), 0u)
        glBindRenderbuffer(GL_RENDERBUFFER.toUInt(), depth)
        glRenderbufferStorage(GL_RENDERBUFFER.toUInt(), GL_DEPTH24_STENCIL8.toUInt(), widthPx, heightPx)
        glBindFramebuffer(GL_FRAMEBUFFER.toUInt(), fbo)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER.toUInt(), GL_DEPTH_STENCIL_ATTACHMENT.toUInt(), GL_RENDERBUFFER.toUInt(), depth)
        next = 0
        attachNext()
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

    override fun present() {
        // Core Animation reads the IOSurface after the GL commands reach the GPU.
        glFlush()
        show(surfaces[next]!!)
        next = (next + 1) % BUFFERS
        attachNext()
    }

    override fun destroy() {
        freeSurfaces()
        memScoped {
            glDeleteFramebuffers(1, cValuesOf(fbo))
            glDeleteRenderbuffers(1, cValuesOf(depth))
        }
        CGLSetCurrentContext(null)
        context?.let { CGLDestroyContext(it) }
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
