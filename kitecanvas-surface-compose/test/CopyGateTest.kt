/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CopyGateTest {

    // Issue #105: the CPU path copied every image and posted each one to the main thread, so the main looper never went idle.
    @Test
    fun aCopiedFrameWaitsForADrawBeforeTheNextCopy() {
        val gate = CopyGate<String>()
        assertEquals(CopyGate.Action.Copy, gate.onImages(current = true))
        assertTrue(gate.publish("a"))
        repeat(3) { assertEquals(CopyGate.Action.Leave, gate.onImages(current = true)) }
        assertEquals("a", gate.take())
        assertEquals(CopyGate.Action.Copy, gate.onImages(current = true))
    }

    @Test
    fun aDrawTakesEachFrameOnce() {
        val gate = CopyGate<String>()
        assertNull(gate.take())
        gate.publish("a")
        assertEquals("a", gate.take())
        assertNull(gate.take())
    }

    // A producer that waits for a free buffer must always get one back, also while a frame waits.
    @Test
    fun theReaderBeforeAResizeAndAClosedGateDropTheirImages() {
        val gate = CopyGate<String>()
        gate.publish("a")
        assertEquals(CopyGate.Action.Drop, gate.onImages(current = false))
        gate.close()
        assertEquals(CopyGate.Action.Drop, gate.onImages(current = true))
        assertFalse(gate.publish("b"))
        assertNull(gate.take())
    }

    @Test
    fun aGivenBackFrameIsReusedOnce() {
        val gate = CopyGate<String>()
        assertNull(gate.takeSpare())
        gate.giveBack("a")
        gate.giveBack("b")
        assertEquals("a", gate.takeSpare())
        assertNull(gate.takeSpare())
        gate.giveBack("c")
        gate.close()
        assertNull(gate.takeSpare())
    }
}
