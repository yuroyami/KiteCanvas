/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskBorderless
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorCreateSRGB
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.QuartzCore.CALayer
import platform.QuartzCore.CAMetalLayer
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The AppKit host in an offscreen window. */
@OptIn(ExperimentalForeignApi::class)
class KiteSurfaceNSViewTest {

    private class Recording : SurfaceClient<CALayer> {
        val events = mutableListOf<String>()
        var layer: CALayer? = null
        override fun onSurfaceReady(surface: CALayer, widthPx: Int, heightPx: Int) {
            layer = surface
            events += "ready ${widthPx}x$heightPx"
        }
        override fun onSurfaceResized(surface: CALayer, widthPx: Int, heightPx: Int) {
            events += "resized ${widthPx}x$heightPx"
        }
        override fun onSurfaceGone(surface: CALayer) {
            events += "gone"
        }
    }

    private fun offscreenWindow(): NSWindow {
        NSApplication.sharedApplication
        return NSWindow(
            contentRect = CGRectMake(-10_000.0, -10_000.0, 100.0, 50.0),
            styleMask = NSWindowStyleMaskBorderless,
            backing = NSBackingStoreBuffered,
            defer = false,
        ).also { it.releasedWhenClosed = false }
    }

    @Test
    fun anOffscreenWindowGivesReadyResizedAndGoneAtThePixelSize() {
        val window = offscreenWindow()
        val view = KiteSurfaceNSView()
        val client = Recording()
        view.client = client
        window.contentView = view
        val scale = window.backingScaleFactor

        window.setContentSize(CGSizeMake(200.0, 80.0))
        window.close()

        assertEquals(
            listOf(
                "ready ${(100 * scale).roundToInt()}x${(50 * scale).roundToInt()}",
                "resized ${(200 * scale).roundToInt()}x${(80 * scale).roundToInt()}",
                "gone",
            ),
            client.events,
        )
        assertIs<CAMetalLayer>(client.layer)
    }

    @Test
    fun aViewThatLeavesItsWindowGivesGoneOnce() {
        val window = offscreenWindow()
        val view = KiteSurfaceNSView(LayerKind.Plain)
        val client = Recording()
        view.client = client
        window.contentView = view
        window.contentView = null
        window.close()
        assertEquals(listOf("ready ${(100 * window.backingScaleFactor).roundToInt()}x${(50 * window.backingScaleFactor).roundToInt()}", "gone"), client.events)
    }

    @Test
    fun aClientColourShowsInALayerSnapshotAtTheReportedSize() {
        val window = offscreenWindow()
        val view = KiteSurfaceNSView(LayerKind.Plain)
        var reported = 0 to 0
        view.client = object : SurfaceClient<CALayer> {
            override fun onSurfaceReady(surface: CALayer, widthPx: Int, heightPx: Int) {
                reported = widthPx to heightPx
                surface.backgroundColor = CGColorCreateSRGB(0.0, 1.0, 0.0, 1.0)
            }
            override fun onSurfaceResized(surface: CALayer, widthPx: Int, heightPx: Int) = Unit
            override fun onSurfaceGone(surface: CALayer) = Unit
        }
        window.contentView = view
        val (w, h) = reported
        assertEquals((100 * window.backingScaleFactor).roundToInt() to (50 * window.backingScaleFactor).roundToInt(), reported)
        memScoped {
            val pixels = allocArray<UByteVar>(w * h * 4)
            val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
            val context = CGBitmapContextCreate(pixels, w.toULong(), h.toULong(), 8u, (w * 4).toULong(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
            CGContextScaleCTM(context, window.backingScaleFactor, window.backingScaleFactor)
            view.layer!!.renderInContext(context)
            for ((x, y) in listOf(0 to 0, w - 1 to h - 1, w / 2 to h / 2)) {
                val i = (y * w + x) * 4
                val rgba = listOf(pixels[i], pixels[i + 1], pixels[i + 2], pixels[i + 3]).map { it.toInt() }
                assertEquals(listOf(0, 255, 0, 255), rgba, "pixel $x,$y")
            }
            CGContextRelease(context)
            CGColorSpaceRelease(space)
        }
        window.close()
    }

    @Test
    fun aClosedWindowDropsTheCloseObserver() {
        val window = offscreenWindow()
        val view = KiteSurfaceNSView()
        window.contentView = view
        assertTrue(view.watchesWindowClose)
        window.close()
        assertFalse(view.watchesWindowClose)
    }
}
