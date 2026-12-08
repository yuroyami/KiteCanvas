/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.awt.ComposeDialog
import java.awt.Canvas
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
 * A borderless, transparent window over [canvas] that shows [content].
 *
 * The window of the canvas owns it, so it stays above that window and hides with it.
 * Every call happens on the AWT event thread.
 */
internal class OverlayWindow(private val canvas: Canvas, content: @Composable () -> Unit) {

    private val content = content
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

    init {
        canvas.addComponentListener(onComponent)
        canvas.addHierarchyListener(onHierarchy)
        canvas.addHierarchyBoundsListener(onAncestor)
        follow()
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
                setContent { content() }
            }
        }
        val at = canvas.locationOnScreen
        val target = Rectangle(at.x, at.y, canvas.width, canvas.height)
        val shown = window!!
        if (shown.bounds != target) shown.bounds = target
        if (!shown.isVisible) shown.isVisible = true
    }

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
