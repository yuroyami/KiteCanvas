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
import android.graphics.PixelFormat
import android.os.Looper
import android.view.TextureView
import android.view.View
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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

    @Test
    fun aSecureChangeWithASurfaceMakesANewSurface() {
        val client = Recording("a")
        view.client = client
        create(40, 20)
        val child = view.getChildAt(0)

        view.secure = true
        assertEquals(View.INVISIBLE, child.visibility)
        destroy()
        create(40, 20)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, child.visibility)
        assertEquals(listOf("a ready 40x20", "a gone", "a ready 40x20"), client.events)
    }

    @Test
    fun aSecureChangeWithNoSurfaceKeepsTheChildShown() {
        view.secure = true
        assertEquals(View.VISIBLE, view.getChildAt(0).visibility)
    }

    @Test
    fun theClipReachesTheSurfaceView() {
        view.clipBounds = Rect(2, 3, 30, 15)
        assertEquals(Rect(2, 3, 30, 15), view.getChildAt(0).clipBounds)
        view.clipBounds = null
        assertEquals(null, view.getChildAt(0).clipBounds)
    }

    @Test
    fun anEmptyBufferSizeIsRefused() {
        // Robolectric's holder keeps no fixed size, so only the check of the arguments shows here.
        assertFailsWith<IllegalArgumentException> { view.setBufferSize(0, 36) }
        assertFailsWith<IllegalArgumentException> { view.setBufferSize(64, -1) }
    }

    @Test
    fun aSeeThroughOverlayAsksForATranslucentFormat() {
        assertEquals(PixelFormat.RGBX_8888, fake.requestedFormat)
        view.isSurfaceOpaque = false
        assertEquals(PixelFormat.TRANSLUCENT, fake.requestedFormat)
    }

    @Test
    fun aSeeThroughTextureViewIsNotOpaque() {
        val texture = KiteSurfaceView(RuntimeEnvironment.getApplication(), SurfaceKind.Texture)
        texture.isSurfaceOpaque = false
        assertFalse(assertIs<TextureView>(texture.getChildAt(0)).isOpaque)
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
