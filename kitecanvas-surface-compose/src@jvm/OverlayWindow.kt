/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.Dialog
import java.awt.GraphicsDevice
import java.awt.Rectangle
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyBoundsListener
import java.awt.event.HierarchyEvent
import java.awt.event.HierarchyListener
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.SwingUtilities

/**
 * A borderless, transparent window over [canvas] that shows Compose content.
 *
 * The window of the canvas owns it, so it stays above that window and hides with it.
 * Every call happens on the AWT event thread.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal class OverlayWindow(private val canvas: Canvas) {

    private var content by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var ownerInfo by mutableStateOf<WindowInfo?>(null)
    private var locals: CompositionLocalContext? = null
    private var window: ComposeDialog? = null
    private var owner: Window? = null

    /** The window that shows the overlay, or null while the canvas is not on the screen. For tests. */
    internal val shownWindow: Window? get() = window?.takeIf { it.isVisible }

    private val onComponent = object : ComponentAdapter() {
        override fun componentResized(e: ComponentEvent) = follow()
        override fun componentMoved(e: ComponentEvent) = follow()
        override fun componentShown(e: ComponentEvent) = follow()
        override fun componentHidden(e: ComponentEvent) = follow()
    }
    private val onHierarchy = HierarchyListener { follow() }
    private val onAncestor = object : HierarchyBoundsListener {
        override fun ancestorMoved(e: HierarchyEvent) = follow()
        override fun ancestorResized(e: HierarchyEvent) = follow()
    }
    // A window that moves to another screen or leaves full screen can skip the events above.
    private val onOwnerState = object : WindowAdapter() {
        override fun windowStateChanged(e: WindowEvent) = follow()
        override fun windowDeiconified(e: WindowEvent) = follow()
    }

    /** Shows the window whenever the canvas is on the screen, until [dispose]. */
    fun show() {
        canvas.addComponentListener(onComponent)
        canvas.addHierarchyListener(onHierarchy)
        canvas.addHierarchyBoundsListener(onAncestor)
        follow()
    }

    /** Sets the content, the composition locals that it sees, and the state of the window of the canvas. */
    fun update(content: @Composable () -> Unit, locals: CompositionLocalContext, ownerInfo: WindowInfo) {
        this.content = content
        this.ownerInfo = ownerInfo
        this.locals = locals
        window?.compositionLocalContext = locals
    }

    /** Puts the overlay window on the bounds of the canvas, or hides it when the canvas is not on the screen. */
    private fun follow() {
        val nextOwner = SwingUtilities.getWindowAncestor(canvas)
        if (!canvas.isShowing || canvas.width <= 0 || canvas.height <= 0 || nextOwner == null) {
            window?.isVisible = false
            return
        }
        if (nextOwner !== owner) {
            dropWindow()
            owner = nextOwner
            nextOwner.addWindowStateListener(onOwnerState)
            nextOwner.addWindowListener(onOwnerState)
            // A transparent dialog keeps the Skia surface. A transparent panel in a JWindow draws black on macOS.
            window = ComposeDialog(nextOwner, Dialog.ModalityType.MODELESS).apply {
                isUndecorated = true
                // Linux without a compositor has no transparent windows. The overlay then covers the canvas.
                isTransparent = nextOwner.graphicsConfiguration.device
                    .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)
                focusableWindowState = false
                compositionLocalContext = locals
                setContent { FocusForText { content?.invoke() } }
            }
        }
        val at = canvas.locationOnScreen
        val target = Rectangle(at.x, at.y, canvas.width, canvas.height)
        val shown = window!!
        if (shown.bounds != target) shown.bounds = target
        if (!shown.isVisible) shown.isVisible = true
    }

    // A window that takes the focus on each click would take the keyboard from the app. So the window takes it
    // only while a text field runs an input session, and the window of the canvas gets it back after that.
    @Composable
    private fun FocusForText(content: @Composable () -> Unit) {
        val own = LocalWindowInfo.current
        val parent = ownerInfo
        // A text field starts a session only in a focused window.
        val info = remember(own, parent) {
            object : WindowInfo by own {
                override val isWindowFocused: Boolean get() = own.isWindowFocused || parent?.isWindowFocused == true
            }
        }
        CompositionLocalProvider(LocalWindowInfo provides info) {
            InterceptPlatformTextInput(
                interceptor = { request, next ->
                    window?.let {
                        it.focusableWindowState = true
                        (keyTarget(it) ?: it).requestFocus()
                    }
                    try {
                        next.startInputMethod(request)
                    } finally {
                        window?.focusableWindowState = false
                        owner?.requestFocus()
                    }
                },
                content = content,
            )
        }
    }

    // A window that asks for the focus keeps the keys itself. Compose reads them in a component deep inside.
    private fun keyTarget(from: Component): Component? =
        if (from.keyListeners.isNotEmpty()) from
        else (from as? Container)?.components?.firstNotNullOfOrNull { keyTarget(it) }

    private fun dropWindow() {
        owner?.removeWindowStateListener(onOwnerState)
        owner?.removeWindowListener(onOwnerState)
        window?.dispose()
        window = null
        owner = null
    }

    fun dispose() {
        canvas.removeComponentListener(onComponent)
        canvas.removeHierarchyListener(onHierarchy)
        canvas.removeHierarchyBoundsListener(onAncestor)
        dropWindow()
    }
}
