/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.QuartzCore.CALayer
import platform.UIKit.UIWindow
import kotlin.test.Test
import kotlin.test.assertEquals

/** KiteSurface in a UIKit window. These tests need an iOS simulator. */
@OptIn(ExperimentalForeignApi::class)
class KiteSurfaceIosTest {

    private class Recording(private val name: String, private val events: MutableList<String>) : SurfaceClient {
        override fun onSurfaceReady(surface: CALayer, size: SurfaceSize) {
            events += "$name ready"
        }
        override fun onSurfaceResized(surface: CALayer, size: SurfaceSize) = Unit
        override fun onSurfaceGone(surface: CALayer) {
            events += "$name gone"
        }
    }

    // Lets UIKit and Compose run the work that the last step queued.
    private fun settle() {
        NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.5))
    }

    @Test
    fun addingRemovingAndSwappingTheClientGiveOneReadyAndOneGoneEach() {
        val events = mutableListOf<String>()
        val first = Recording("a", events)
        val second = Recording("b", events)
        var shown by mutableStateOf(true)
        var client: SurfaceClient by mutableStateOf(first)
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 320.0, 480.0))
        // A test binary has no Info.plist, so Compose must skip its check of the frame rate entry.
        window.rootViewController = ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
            if (shown) KiteSurface(client, Modifier.size(120.dp, 80.dp))
        }
        window.makeKeyAndVisible()
        settle()
        assertEquals(listOf("a ready"), events.toList())

        client = second
        settle()
        assertEquals(listOf("a ready", "a gone", "b ready"), events.toList())

        shown = false
        settle()
        assertEquals(listOf("a ready", "a gone", "b ready", "b gone"), events.toList())
        window.hidden = true
    }
}
