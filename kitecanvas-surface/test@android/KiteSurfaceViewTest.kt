/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import org.robolectric.RuntimeEnvironment
import java.lang.reflect.Proxy
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The life cycle of the overlay host, driven through Robolectric's fake surface holder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KiteSurfaceViewTest {

    private val view = KiteSurfaceView(RuntimeEnvironment.getApplication(), SurfaceKind.Overlay)
    private val fake = shadowOf(assertIs<SurfaceView>(view.getChildAt(0))).fakeSurfaceHolder
    private val surface = Surface(SurfaceTexture(false))
    private var frame = Rect()

    // Robolectric's holder has no Surface and no frame, so the callbacks get this one.
    private val holder = Proxy.newProxyInstance(
        SurfaceHolder::class.java.classLoader,
        arrayOf(SurfaceHolder::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getSurface" -> surface
            "getSurfaceFrame" -> Rect(frame)
            else -> null
        }
    } as SurfaceHolder

    private fun callbacks(): List<SurfaceHolder.Callback> = fake.callbacks.toList()

    private fun create(width: Int, height: Int) {
        frame = Rect(0, 0, width, height)
        callbacks().forEach { it.surfaceCreated(holder) }
        callbacks().forEach { it.surfaceChanged(holder, 1, width, height) }
    }

    private fun destroy() {
        callbacks().forEach { it.surfaceDestroyed(holder) }
    }

    @Test
    fun aClientSeesReadyResizedAndGoneOnce() {
        val client = Recording("a")
        view.client = client
        create(40, 20)
        callbacks().forEach { it.surfaceChanged(holder, 1, 80, 30) }
        destroy()
        destroy()
        assertEquals(listOf("a ready 40x20", "a resized 80x30", "a gone"), client.events)
    }

    @Test
    fun aClientSetAfterTheSurfaceIsReadyGetsReady() {
        create(40, 20)
        val client = Recording("a")
        view.client = client
        assertEquals(listOf("a ready 40x20"), client.events)
    }

    @Test
    fun aClientSwapGivesGoneToTheOldClientThenReadyToTheNewOne() {
        val events = mutableListOf<String>()
        view.client = Recording("a", events)
        create(40, 20)
        events.clear()

        view.client = Recording("b", events)

        assertEquals(listOf("a gone", "b ready 40x20"), events)
    }

    @Test
    fun aClientSwapWithNoSurfaceSendsNothing() {
        val events = mutableListOf<String>()
        view.client = Recording("a", events)
        view.client = Recording("b", events)
        assertEquals(emptyList(), events)
    }

    private class Recording(
        private val name: String,
        val events: MutableList<String> = mutableListOf(),
    ) : SurfaceClient<Surface> {
        override fun onSurfaceReady(surface: Surface, widthPx: Int, heightPx: Int) {
            events += "$name ready ${widthPx}x$heightPx"
        }

        override fun onSurfaceResized(surface: Surface, widthPx: Int, heightPx: Int) {
            events += "$name resized ${widthPx}x$heightPx"
        }

        override fun onSurfaceGone(surface: Surface) {
            events += "$name gone"
        }
    }
}
