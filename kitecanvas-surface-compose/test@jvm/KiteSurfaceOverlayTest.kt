/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import java.awt.Canvas
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JFrame
import javax.swing.WindowConstants
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.extension.ExtendWith

/** The overlay of KiteSurface in a real window. The test skips on a headless JVM. */
@ExtendWith(ScreenLock::class)
class KiteSurfaceOverlayTest {

    /** Fills the canvas with red from a thread of its own and counts the frames. */
    private class RedClient : SurfaceClient {
        val frames = AtomicInteger()
        @Volatile var canvas: Canvas? = null
        private var drawer: Thread? = null
        override fun onSurfaceReady(surface: Canvas, size: SurfaceSize) {
            canvas = surface
            drawer = Thread {
                while (canvas === surface) {
                    val g = surface.graphics ?: break
                    g.color = java.awt.Color.RED
                    g.fillRect(0, 0, surface.width, surface.height)
                    g.dispose()
                    surface.toolkit.sync()
                    frames.incrementAndGet()
                    Thread.sleep(4)
                }
            }.also { it.start() }
        }
        override fun onSurfaceResized(surface: Canvas, size: SurfaceSize) = Unit
        override fun onSurfaceGone(surface: Canvas) {
            canvas = null
            drawer?.join()
        }
    }

    private fun settle() {
        repeat(10) {
            Thread.sleep(100)
            EventQueue.invokeAndWait {}
        }
    }

    private fun overlayWindow(owner: Window): Window? = owner.ownedWindows.filterIsInstance<ComposeDialog>().firstOrNull { it.isVisible }

    private fun showSurface(client: RedClient, withOverlay: Boolean, clicks: AtomicInteger): JFrame {
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame("KiteSurfaceOverlayTest").apply {
                defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
                isUndecorated = true
                val panel = ComposePanel()
                panel.setContent {
                    if (withOverlay) {
                        KiteSurface(client, Modifier.fillMaxSize()) {
                            Box(Modifier.size(60.dp).background(Color.Green).clickable { clicks.incrementAndGet() })
                        }
                    } else {
                        KiteSurface(client, Modifier.fillMaxSize())
                    }
                }
                contentPane.add(panel)
                setBounds(150, 150, 320, 200)
                isVisible = true
            }
        }
        settle()
        return frame
    }

    @Test
    fun aButtonInTheOverlayShowsOverTheCanvasAndGetsTheClick() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val client = RedClient()
        val clicks = AtomicInteger()
        val frame = showSurface(client, withOverlay = true, clicks)
        try {
            val canvas = assertNotNull(client.canvas)
            var origin = Point()
            EventQueue.invokeAndWait { origin = canvas.locationOnScreen }
            val robot = Robot()
            val button = robot.getPixelColor(origin.x + 30, origin.y + 30)
            val outside = robot.getPixelColor(origin.x + 200, origin.y + 120)
            assertTrue(button.green > 180 && button.red < 90, "the button shows as $button")
            assertTrue(outside.red > 180 && outside.green < 90, "the canvas shows through the overlay as $outside")

            robot.mouseMove(origin.x + 30, origin.y + 30)
            Thread.sleep(200)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            settle()
            assertEquals(1, clicks.get())
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
    }

    @Test
    fun theOverlayWindowFollowsTheCanvasWhenTheWindowMovesAndResizes() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val client = RedClient()
        val frame = showSurface(client, withOverlay = true, AtomicInteger())
        try {
            val canvas = assertNotNull(client.canvas)
            EventQueue.invokeAndWait { frame.setBounds(260, 210, 400, 260) }
            settle()
            var expected = Rectangle()
            var actual: Rectangle? = null
            EventQueue.invokeAndWait {
                expected = Rectangle(canvas.locationOnScreen, canvas.size)
                actual = overlayWindow(frame)?.bounds
            }
            assertEquals(expected, actual)
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
        settle()
        assertEquals(0, Window.getWindows().count { it is ComposeDialog && it.isDisplayable }, "the overlay window is gone")
    }

    private fun show(content: @Composable () -> Unit): JFrame {
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame("KiteSurfaceOverlayTest").apply {
                defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
                isUndecorated = true
                contentPane.add(ComposePanel().also { it.setContent { content() } })
                setBounds(150, 150, 320, 200)
                isVisible = true
            }
        }
        settle()
        return frame
    }

    @Test
    fun theOverlaySeesTheCompositionLocalsOfTheCaller() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val local = compositionLocalOf { "default" }
        var value by mutableStateOf("first")
        var seen = ""
        val frame = show {
            CompositionLocalProvider(local provides value) {
                KiteSurface(remember { RedClient() }, Modifier.fillMaxSize()) { seen = local.current }
            }
        }
        try {
            assertEquals("first", seen)
            EventQueue.invokeAndWait { value = "second" }
            settle()
            assertEquals("second", seen)
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
    }

    // The events go to the focus owner of the overlay window only, never to the screen.
    @Test
    fun aTextFieldInTheOverlayGetsTypedTextAndGivesTheFocusBack() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        val text = mutableStateOf("")
        val focus = FocusRequester()
        lateinit var manager: FocusManager
        val frame = show {
            KiteSurface(remember { RedClient() }, Modifier.fillMaxSize()) {
                manager = LocalFocusManager.current
                BasicTextField(text.value, { text.value = it }, Modifier.size(200.dp, 40.dp).focusRequester(focus))
            }
        }
        try {
            EventQueue.invokeAndWait { frame.toFront(); frame.requestFocus() }
            settle()
            assumeTrue(frame.isFocused, "the system gives no focus to this test")
            val overlay = assertNotNull(overlayWindow(frame))
            assertFalse(overlay.isFocusableWindow)
            EventQueue.invokeAndWait { focus.requestFocus() }
            settle()
            assertTrue(overlay.isFocused, "the overlay window has no focus while a text field has it")
            EventQueue.invokeAndWait {
                val target = overlay.focusOwner
                for (letter in "ok") {
                    target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, KeyEvent.VK_UNDEFINED, letter))
                }
            }
            settle()
            assertEquals("ok", text.value)
            EventQueue.invokeAndWait { manager.clearFocus() }
            settle()
            assertFalse(overlay.isFocusableWindow)
            assertTrue(frame.isFocused, "the window of the canvas did not get the focus back")
        } finally {
            EventQueue.invokeAndWait { frame.dispose() }
        }
    }

    @Test
    fun theOverlayKeepsTheFrameRateOfTheCanvas() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "no display")
        fun rate(withOverlay: Boolean): Double {
            val client = RedClient()
            val frame = showSurface(client, withOverlay, AtomicInteger())
            try {
                val start = client.frames.get()
                Thread.sleep(2000)
                return (client.frames.get() - start) / 2.0
            } finally {
                EventQueue.invokeAndWait { frame.dispose() }
                settle()
            }
        }
        val without = rate(false)
        val with = rate(true)
        println("KiteSurface overlay: the canvas draws $without frames per second without the overlay and $with with it")
        assertTrue(with >= without * 0.8, "the overlay cut the frame rate from $without to $with")
    }
}
