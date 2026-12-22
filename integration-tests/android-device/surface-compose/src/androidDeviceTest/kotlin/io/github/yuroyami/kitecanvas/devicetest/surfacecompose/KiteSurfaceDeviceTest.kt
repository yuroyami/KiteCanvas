/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surfacecompose

import android.view.Surface
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import io.github.yuroyami.kitecanvas.surface.compose.KiteSurface
import io.github.yuroyami.kitecanvas.surface.compose.SurfaceOptions
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/** KiteSurface in a Compose activity on a real device, for both kinds of surface. */
@RunWith(AndroidJUnit4::class)
class KiteSurfaceDeviceTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    private class Recording(private val name: String, private val events: MutableList<String>) : SurfaceClient {
        @Volatile var lastSize: SurfaceSize? = null
        override fun onSurfaceReady(surface: Surface, size: SurfaceSize) {
            lastSize = size
            events += "$name ready"
        }
        override fun onSurfaceResized(surface: Surface, size: SurfaceSize) {
            lastSize = size
        }
        override fun onSurfaceGone(surface: Surface) {
            events += "$name gone"
        }
    }

    // Waits until [events] has [count] entries, for up to five seconds.
    private fun awaitEvents(events: List<String>, count: Int) {
        val end = System.nanoTime() + 5_000_000_000L
        while (events.size < count && System.nanoTime() < end) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            Thread.sleep(20)
        }
    }

    private fun addSwapAndRemove(kind: SurfaceKind) {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val first = Recording("a", events)
        val second = Recording("b", events)
        var shown by mutableStateOf(true)
        var client: SurfaceClient by mutableStateOf(first)
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            scenario.onActivity { activity ->
                activity.setContent { if (shown) KiteSurface(client, Modifier.size(120.dp, 80.dp), SurfaceOptions(kind)) }
            }
            awaitEvents(events, 1)
            assertEquals(listOf("a ready"), events.toList())

            scenario.onActivity { client = second }
            awaitEvents(events, 3)
            assertEquals(listOf("a ready", "a gone", "b ready"), events.toList())

            scenario.onActivity { shown = false }
            awaitEvents(events, 4)
            assertEquals(listOf("a ready", "a gone", "b ready", "b gone"), events.toList())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun addSwapAndRemoveOverlay() = addSwapAndRemove(SurfaceKind.Overlay)

    @Test
    fun addSwapAndRemoveTexture() = addSwapAndRemove(SurfaceKind.Texture)

    @Test
    fun theOptionsReachTheView() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val client = Recording("a", events)
        var options by mutableStateOf(SurfaceOptions(bufferSize = IntSize(64, 36)))
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            scenario.onActivity { it.setContent { KiteSurface(client, Modifier.size(120.dp, 80.dp), options) } }
            awaitEvents(events, 1)
            assertEquals(64 to 36, client.lastSize?.let { it.widthPx to it.heightPx })
            scenario.onActivity { options = SurfaceOptions(secure = true) }
            awaitEvents(events, 3)
            assertEquals(listOf("a ready", "a gone", "a ready"), events.toList())
            scenario.onActivity { assertTrue(find(it.window.decorView)!!.secure) }
        } finally {
            scenario.close()
        }
    }

    private fun find(view: View): KiteSurfaceView? = when (view) {
        is KiteSurfaceView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }
}
