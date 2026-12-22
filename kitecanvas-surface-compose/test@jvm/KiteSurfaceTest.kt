/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.unit.dp
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import java.awt.Canvas
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import javax.swing.WindowConstants
import org.junit.jupiter.api.Assumptions.assumeFalse
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.extension.ExtendWith

/** KiteSurface in a real Compose window. The test skips on a headless JVM. */
@ExtendWith(ScreenLock::class)
class KiteSurfaceTest {

    private class Recording(private val name: String, private val events: MutableList<String>) : SurfaceClient {
        override fun onSurfaceReady(surface: Canvas, size: SurfaceSize) {
            events += "$name ready"
        }
        override fun onSurfaceResized(surface: Canvas, size: SurfaceSize) = Unit
        override fun onSurfaceGone(surface: Canvas) {
            events += "$name gone"
        }
    }

    // Lets the event thread and Compose deliver what the last step queued.
    private fun settle() {
        repeat(10) {
            Thread.sleep(100)
            EventQueue.invokeAndWait {}
        }
    }

    @Test
    fun addingRemovingAndSwappingTheClientGiveOneReadyAndOneGoneEach() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val events = mutableListOf<String>()
        val first = Recording("a", events)
        val second = Recording("b", events)
        var shown by mutableStateOf(true)
        var client: SurfaceClient by mutableStateOf(first)
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame("KiteSurfaceTest").apply {
                defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
                val panel = ComposePanel()
                panel.setContent {
                    if (shown) KiteSurface(client, Modifier.size(120.dp, 80.dp))
                }
                contentPane.add(panel)
                setSize(300, 200)
                isVisible = true
            }
        }
        try {
            settle()
            assertEquals(listOf("a ready"), events.toList())

            EventQueue.invokeAndWait { client = second }
            settle()
            assertEquals(listOf("a ready", "a gone", "b ready"), events.toList())

            EventQueue.invokeAndWait { shown = false }
            settle()
            assertEquals(listOf("a ready", "a gone", "b ready", "b gone"), events.toList())
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
        assertEquals(listOf("a ready", "a gone", "b ready", "b gone"), events.toList())
    }
}
