/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.QuartzCore.CALayer
import platform.UIKit.UIColor
import platform.UIKit.UIWindow
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The UIKit host in a window. These tests need an iOS simulator. */
@OptIn(ExperimentalForeignApi::class)
class KiteSurfaceUIViewTest {

    private class Recording : SurfaceClient<CALayer> {
        val events = mutableListOf<String>()
        override fun onSurfaceReady(surface: CALayer, widthPx: Int, heightPx: Int) {
            events += "ready ${widthPx}x$heightPx"
        }
        override fun onSurfaceResized(surface: CALayer, widthPx: Int, heightPx: Int) {
            events += "resized ${widthPx}x$heightPx"
        }
        override fun onSurfaceGone(surface: CALayer) {
            events += "gone"
        }
    }

    @Test
    fun aWindowGivesReadyResizedAndGoneAtThePixelSize() {
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 320.0, 480.0))
        val view = KiteSurfaceUIView()
        val client = Recording()
        view.client = client
        view.setFrame(CGRectMake(0.0, 0.0, 100.0, 50.0))
        window.addSubview(view)
        view.layoutIfNeeded()
        val scale = view.contentScaleFactor
        view.setFrame(CGRectMake(0.0, 0.0, 200.0, 50.0))
        view.layoutIfNeeded()
        view.removeFromSuperview()
        assertEquals(
            listOf(
                "ready ${(100 * scale).roundToInt()}x${(50 * scale).roundToInt()}",
                "resized ${(200 * scale).roundToInt()}x${(50 * scale).roundToInt()}",
                "gone",
            ),
            client.events,
        )
    }

    @Test
    fun aClientColourShowsInASnapshot() {
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 64.0, 64.0))
        val view = KiteSurfaceUIView(LayerKind.Plain)
        view.client = object : SurfaceClient<CALayer> {
            override fun onSurfaceReady(surface: CALayer, widthPx: Int, heightPx: Int) {
                surface.backgroundColor = UIColor(red = 0.0, green = 1.0, blue = 0.0, alpha = 1.0).CGColor
            }
            override fun onSurfaceResized(surface: CALayer, widthPx: Int, heightPx: Int) = Unit
            override fun onSurfaceGone(surface: CALayer) = Unit
        }
        view.setFrame(CGRectMake(0.0, 0.0, 32.0, 32.0))
        window.addSubview(view)
        view.layoutIfNeeded()
        memScoped {
            val size = 32
            val pixels = allocArray<UByteVar>(size * size * 4)
            val space = CGColorSpaceCreateDeviceRGB()
            val context = CGBitmapContextCreate(pixels, size.toULong(), size.toULong(), 8u, (size * 4).toULong(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
            // Core Graphics has its origin at the bottom; UIKit at the top.
            CGContextTranslateCTM(context, 0.0, size.toDouble())
            CGContextScaleCTM(context, 1.0, -1.0)
            view.layer.renderInContext(context)
            val centre = (size / 2 * size + size / 2) * 4
            val rgba = listOf(pixels[centre], pixels[centre + 1], pixels[centre + 2], pixels[centre + 3]).map { it.toInt() }
            CGContextRelease(context)
            CGColorSpaceRelease(space)
            assertTrue(rgba[0] < 8 && rgba[1] > 247 && rgba[2] < 8 && rgba[3] == 255, "the snapshot shows $rgba")
        }
        view.removeFromSuperview()
    }
}
