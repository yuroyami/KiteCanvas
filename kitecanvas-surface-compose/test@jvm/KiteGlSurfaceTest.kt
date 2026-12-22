/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.unit.dp
import io.github.yuroyami.kitecanvas.surface.AwtGlClient
import io.github.yuroyami.kitecanvas.surface.GlSurface
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import java.awt.EventQueue
import java.util.Collections
import javax.swing.JFrame
import javax.swing.WindowConstants
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.test.Test
import kotlin.test.assertEquals

/** KiteGlSurface in a real Compose window. The test skips where the JVM has no GL host. */
@ExtendWith(ScreenLock::class)
class KiteGlSurfaceTest {

    private class Recording(private val events: MutableList<String>) : GlSurfaceClient {
        override fun onContextReady(surface: GlSurface) {
            events += "ready"
            surface.requestFrame()
        }
        override fun onSurfaceResized(surface: GlSurface) = Unit
        override fun onDrawFrame(surface: GlSurface): Boolean = false
        override fun onContextGone(surface: GlSurface, isCurrent: Boolean) {
            events += "gone"
        }
    }

    private fun settle() {
        repeat(10) {
            Thread.sleep(100)
            EventQueue.invokeAndWait {}
        }
    }

    @Test
    fun addingAndRemovingGiveOneReadyAndOneGone() {
        assumeTrue(AwtGlClient.isSupported(), "no OpenGL host on this JVM")
        val events = Collections.synchronizedList(mutableListOf<String>())
        val client = Recording(events)
        var shown by mutableStateOf(true)
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame("KiteGlSurfaceTest").apply {
                defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
                val panel = ComposePanel()
                panel.setContent {
                    if (shown) KiteGlSurface(client, Modifier.size(120.dp, 80.dp))
                }
                contentPane.add(panel)
                setSize(300, 200)
                isVisible = true
            }
        }
        try {
            settle()
            assertEquals(listOf("ready"), events.toList())
            EventQueue.invokeAndWait { shown = false }
            settle()
            assertEquals(listOf("ready", "gone"), events.toList())
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
        assertEquals(listOf("ready", "gone"), events.toList())
    }

    @Test
    fun theHostTellsWhetherItHasOpenGl() {
        assertEquals(AwtGlClient.isSupported(), hasGlSurface)
    }
}
