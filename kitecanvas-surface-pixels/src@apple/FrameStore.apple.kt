/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class, UnsafeNumber::class)

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.surface.PlatformSurface
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.reinterpret
import platform.CoreGraphics.CGColorCreateSRGB
import platform.CoreGraphics.CGColorRelease
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.Foundation.NSThread
import platform.QuartzCore.CALayer
import platform.QuartzCore.CATransaction
import platform.QuartzCore.kCAGravityResizeAspect
import platform.QuartzCore.kCAGravityResizeAspectFill
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.objc.sel_registerName
import platform.posix.RTLD_DEFAULT
import platform.posix.dlsym
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

internal actual fun newFrameStore(scale: FrameScale): FrameStore<PlatformSurface, *> = LayerScreen(scale).store

/** Shows `CGImage` frames in a layer of its own inside the layer of the host. */
internal class LayerScreen(scale: FrameScale) {

    // A sublayer, because a Metal layer does not show its contents.
    private val layer = CALayer().apply {
        contentsGravity = if (scale == FrameScale.Fit) kCAGravityResizeAspect else kCAGravityResizeAspectFill
        masksToBounds = true
        // Black bars, as on the other platforms.
        val black = CGColorCreateSRGB(0.0, 0.0, 0.0, 1.0)
        backgroundColor = black
        CGColorRelease(black)
    }
    val images = ImagePool()

    // True while a block on the main queue waits to show the newest frame.
    private val waiting = AtomicBoolean(false)

    val store: FrameStore<PlatformSurface, CGImageRef> = FrameStore(
        convert = { pixels, _ -> images.imageOf(pixels) },
        draw = { _, frame -> draw(frame) },
        free = ::CGImageRelease,
        attach = ::attach,
        detach = { withoutAnimation { layer.removeFromSuperlayer(); layer.contents = null } },
        // Core Animation can still read an old image, so the pool decides when its memory is free.
        keepsSpare = false,
    )

    private fun attach(host: CALayer) = withoutAnimation {
        if (layer.superlayer !== host) host.addSublayer(layer)
        layer.frame = host.bounds
        layer.contentsScale = host.contentsScale
    }

    private fun draw(frame: CGImageRef) {
        if (NSThread.isMainThread) return withoutAnimation { layer.setImage(frame) }
        // One block is enough for any number of writes: it shows the frame that is the newest by then.
        if (waiting.exchange(true)) return
        dispatch_async(dispatch_get_main_queue()) {
            waiting.store(false)
            store.redraw()
        }
    }
}

private inline fun withoutAnimation(change: () -> Unit) {
    CATransaction.begin()
    CATransaction.setDisableActions(true)
    change()
    CATransaction.commit()
}

// `contents = image` makes a Kotlin object that holds the image until the garbage collector runs.
// The direct call holds nothing, so the memory of a frame is free as soon as Core Animation is done.
private fun CALayer.setImage(image: CGImageRef) {
    sendMessage(interpretCPointer(objcPtr()), setContents, image)
}

private val setContents: COpaquePointer? = sel_registerName("setContents:")

private val sendMessage: CPointer<CFunction<(CPointer<COpaque>?, COpaquePointer?, CGImageRef?) -> Unit>> =
    dlsym(RTLD_DEFAULT, "objc_msgSend")!!.reinterpret()
