/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The browser host in the test page, at a pixel ratio that the test sets. */
class KiteSurfaceElementTest {

    private val parent = (document.createElement("div") as HTMLElement).also {
        it.style.width = "200px"
        it.style.height = "100px"
        document.body!!.appendChild(it)
    }

    private val browserRatio = window.devicePixelRatio

    @AfterTest
    fun cleanUp() {
        parent.remove()
        setPixelRatio(browserRatio)
    }

    private class Recording : SurfaceClient<HTMLCanvasElement> {
        val events = mutableListOf<String>()
        var canvas: HTMLCanvasElement? = null
        override fun onSurfaceReady(surface: HTMLCanvasElement, widthPx: Int, heightPx: Int) {
            canvas = surface
            events += "ready ${widthPx}x$heightPx ${surface.width}x${surface.height}"
        }
        override fun onSurfaceResized(surface: HTMLCanvasElement, widthPx: Int, heightPx: Int) {
            events += "resized ${widthPx}x$heightPx ${surface.width}x${surface.height}"
        }
        override fun onSurfaceGone(surface: HTMLCanvasElement) {
            events += "gone"
        }
    }

    @Test
    fun aParentOf200By100AtRatio2GivesReadyResizedAndGone() {
        setPixelRatio(2.0)
        val element = KiteSurfaceElement(parent)
        val client = Recording()
        element.client = client
        val canvas = client.canvas!!
        assertSame(parent, canvas.parentElement)

        parent.style.width = "300px"
        element.update()
        element.update()
        setPixelRatio(3.0)
        element.update()
        element.dispose()
        element.dispose()

        assertEquals(
            listOf("ready 400x200 400x200", "resized 600x200 600x200", "resized 900x300 900x300", "gone"),
            client.events,
        )
        assertNull(canvas.parentElement)
    }

    @Test
    fun aClientSwapGivesGoneToTheOldClientThenReadyToTheNewOne() {
        setPixelRatio(1.0)
        val element = KiteSurfaceElement(parent)
        val first = Recording()
        val second = Recording()
        element.client = first
        element.client = second
        element.dispose()
        assertEquals(listOf("ready 200x100 200x100", "gone"), first.events)
        assertEquals(listOf("ready 200x100 200x100", "gone"), second.events)
    }

    @Test
    fun anEmptyParentIsNotReady() {
        setPixelRatio(2.0)
        parent.style.width = "0px"
        val element = KiteSurfaceElement(parent)
        val client = Recording()
        element.client = client
        element.dispose()
        assertEquals(emptyList(), client.events)
    }
}

/** Removing a listener must use the same JS function that adding it used. */
class ListenerRemovalTest {
    @Test
    fun aStoredKotlinListenerCanBeRemoved() {
        val target = document.createElement("div")
        var calls = 0
        val listener: (Event) -> Unit = { calls++ }
        target.addEventListener("probe", listener)
        target.dispatchEvent(Event("probe"))
        target.removeEventListener("probe", listener)
        target.dispatchEvent(Event("probe"))
        assertEquals(1, calls)
    }

    @Test
    fun aDisposedElementGetsNoRatioEvent() {
        val parent = (document.createElement("div") as HTMLElement).also {
            it.style.width = "20px"
            it.style.height = "10px"
            document.body!!.appendChild(it)
        }
        try {
            val element = KiteSurfaceElement(parent)
            val query = element.currentRatioQuery!!
            query.dispatchEvent(Event("change"))
            assertEquals(1, element.ratioEvents)
            val last = element.currentRatioQuery!!
            element.dispose()
            last.dispatchEvent(Event("change"))
            query.dispatchEvent(Event("change"))
            assertEquals(1, element.ratioEvents)
        } finally {
            parent.remove()
        }
    }
}

/** Sets `window.devicePixelRatio` for this page. */
internal expect fun setPixelRatio(ratio: Double)

/** A ratio that is not a number reaches the host as NaN, and the host reports nothing. */
class KiteSurfaceElementNaNTest {
    @Test
    fun aRatioThatIsNotANumberGivesNoReadyAndThrowsNothing() {
        val browserRatio = window.devicePixelRatio
        val parent = (document.createElement("div") as HTMLElement).also {
            it.style.width = "20px"
            it.style.height = "10px"
            document.body!!.appendChild(it)
        }
        setPixelRatio(Double.NaN)
        try {
            val element = KiteSurfaceElement(parent)
            val events = mutableListOf<String>()
            element.client = object : SurfaceClient<HTMLCanvasElement> {
                override fun onSurfaceReady(surface: HTMLCanvasElement, widthPx: Int, heightPx: Int) { events += "ready" }
                override fun onSurfaceResized(surface: HTMLCanvasElement, widthPx: Int, heightPx: Int) { events += "resized" }
                override fun onSurfaceGone(surface: HTMLCanvasElement) { events += "gone" }
            }
            element.dispose()
            assertEquals(emptyList(), events)
        } finally {
            setPixelRatio(browserRatio)
            parent.remove()
        }
    }
}
