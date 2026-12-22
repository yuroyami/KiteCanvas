/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalWasmJsInterop::class)

package io.github.yuroyami.kitecanvas.surface

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.Promise
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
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

    private class Recording : SurfaceClient {
        val events = mutableListOf<String>()
        var canvas: HTMLCanvasElement? = null
        override fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize) {
            canvas = surface.canvas
            events += "ready ${size.widthPx}x${size.heightPx} ${surface.canvas.width}x${surface.canvas.height}"
        }
        override fun onSurfaceResized(surface: PlatformSurface, size: SurfaceSize) {
            events += "resized ${size.widthPx}x${size.heightPx} ${surface.canvas.width}x${surface.canvas.height}"
        }
        override fun onSurfaceGone(surface: PlatformSurface) {
            events += "gone"
        }
    }

    /** Waits until [done] is true, or two seconds, then runs [check]. The test returns the promise. */
    private fun later(done: () -> Boolean, check: () -> Unit): Promise<JsAny?> = Promise<JsAny?> { resolve, _ ->
        var tries = 0
        lateinit var step: () -> Unit
        step = {
            if (done() || tries++ == 100) {
                resolve(null)
            } else {
                window.setTimeout({ step(); null }, 20)
            }
        }
        step()
    }.then {
        check()
        null
    }

    @Test
    fun aParentOf200By100AtRatio2GivesReadyResizedAndGone(): Promise<JsAny?> {
        setPixelRatio(2.0)
        val element = KiteSurfaceElement(parent)
        val client = Recording()
        element.client = client
        val canvas = client.canvas!!
        assertSame(parent, canvas.parentElement)
        assertEquals("ready 400x200 400x200", client.events.first())

        parent.style.width = "300px"
        return later({ client.events.last().startsWith("resized") }) {
            element.dispose()
            element.dispose()
            // The browser reports the size in its own device pixels, so only the ratio of the sides is known here.
            val resized = client.events[1].substringAfter("resized ").substringBefore(' ').split('x').map { it.toInt() }
            assertEquals(resized[0], resized[1] * 3)
            assertEquals("gone", client.events.last())
            assertEquals(1, client.events.count { it == "gone" })
            assertNull(canvas.parentElement)
        }
    }

    // A canvas keeps the kind of its first context for life.
    @Test
    fun eachClientGetsACanvasOfItsOwn() {
        val element = KiteSurfaceElement(parent)
        val first = Recording()
        val second = Recording()
        element.client = first
        assertNotNull(first.canvas!!.getContext("2d"))
        element.client = second
        assertNotSame(first.canvas, second.canvas)
        assertNotNull(second.canvas!!.getContext("webgl") ?: second.canvas!!.getContext("2d"))
        assertNull(first.canvas!!.parentElement)
        assertEquals(1, parent.childElementCount)
        element.dispose()
    }

    @Test
    fun aTransformOfAParentDoesNotChangeTheSize() {
        setPixelRatio(1.0)
        parent.style.transform = "scale(0.5)"
        val element = KiteSurfaceElement(parent)
        val client = Recording()
        element.client = client
        element.dispose()
        assertEquals("ready 200x100 200x100", client.events.first())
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
            element.client = object : SurfaceClient {
                override fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize) { events += "ready" }
                override fun onSurfaceResized(surface: PlatformSurface, size: SurfaceSize) { events += "resized" }
                override fun onSurfaceGone(surface: PlatformSurface) { events += "gone" }
            }
            element.dispose()
            assertEquals(emptyList(), events)
        } finally {
            setPixelRatio(browserRatio)
            parent.remove()
        }
    }
}
