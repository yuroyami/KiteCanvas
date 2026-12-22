/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalAtomicApi::class)

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.UIKit.UIWindow
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.plusAssign
import kotlin.test.Test
import kotlin.test.assertEquals

/** KiteGlSurface in a UIKit window. These tests need an iOS simulator. */
@OptIn(ExperimentalForeignApi::class)
class KiteGlSurfaceIosTest {

    // The render thread calls the client, so the counts are atomic.
    private class Recording : GlSurfaceClient {
        val ready = AtomicInt(0)
        val gone = AtomicInt(0)
        override fun onContextReady(surface: GlSurface) {
            ready += 1
        }
        override fun onSurfaceResized(surface: GlSurface) = Unit
        override fun onDrawFrame(surface: GlSurface): Boolean = false
        override fun onContextGone(surface: GlSurface, isCurrent: Boolean) {
            gone += 1
        }
    }

    private fun settle() {
        NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.5))
    }

    /** Runs the main run loop until [done] or five seconds pass. The render thread calls the client later. */
    private fun runUntil(done: () -> Boolean) {
        repeat(100) {
            if (done()) return
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
        }
    }

    @Test
    fun addingAndRemovingGiveOneReadyAndOneGone() {
        val client = Recording()
        var shown by mutableStateOf(true)
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 320.0, 480.0))
        // A test binary has no Info.plist, so Compose must skip its check of the frame rate entry.
        window.rootViewController = ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
            if (shown) KiteGlSurface(client, Modifier.size(120.dp, 80.dp))
        }
        window.makeKeyAndVisible()
        runUntil { client.ready.load() >= 1 }
        settle()
        assertEquals(1, client.ready.load())
        assertEquals(0, client.gone.load())

        shown = false
        runUntil { client.gone.load() >= 1 }
        settle()
        assertEquals(1, client.ready.load())
        assertEquals(1, client.gone.load())
        window.hidden = true
    }
}
