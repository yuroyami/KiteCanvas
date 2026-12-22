/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surfacecompose

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import io.github.yuroyami.kitecanvas.surface.compose.KiteGlSurface
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/** KiteGlSurface in a Compose activity on a real device. */
@RunWith(AndroidJUnit4::class)
class KiteGlSurfaceDeviceTest {
    // A stuck test fails with the stack of the stuck thread, not by running into the CI job's time limit.
    @get:Rule
    val timeout: Timeout = Timeout.builder().withTimeout(120, TimeUnit.SECONDS).withLookingForStuckThread(true).build()

    private class Recording(private val events: MutableList<String>) : GlSurfaceClient {
        override fun onContextReady(surface: GlSurface) {
            events += "ready"
        }
        override fun onSurfaceResized(surface: GlSurface) = Unit
        override fun onDrawFrame(surface: GlSurface): Boolean = false
        override fun onContextGone(surface: GlSurface, isCurrent: Boolean) {
            events += "gone"
        }
    }

    private fun awaitEvents(events: List<String>, count: Int) {
        val end = System.nanoTime() + 5_000_000_000L
        while (events.size < count && System.nanoTime() < end) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            Thread.sleep(20)
        }
    }

    @Test
    fun addingAndRemovingGiveOneReadyAndOneGone() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val client = Recording(events)
        var shown by mutableStateOf(true)
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            scenario.onActivity { activity ->
                activity.setContent { if (shown) KiteGlSurface(client, Modifier.size(120.dp, 80.dp)) }
            }
            awaitEvents(events, 1)
            assertEquals(listOf("ready"), events.toList())

            scenario.onActivity { shown = false }
            awaitEvents(events, 2)
            assertEquals(listOf("ready", "gone"), events.toList())
        } finally {
            scenario.close()
        }
    }
}
