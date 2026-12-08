/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import kotlin.test.Test
import kotlin.test.assertEquals

class RetireLedgerTest {

    @Test
    fun aFrameThatNoDrawRecordedIsFreeWhenANewerOneComes() {
        val ledger = RetireLedger<String>()
        assertEquals(emptyList(), ledger.publish("a"))
        assertEquals(listOf("a"), ledger.publish("b"))
    }

    @Test
    fun aDrawnFrameStaysUntilADrawOfANewerFrameIsProven() {
        val ledger = RetireLedger<String>()
        ledger.publish("a")
        assertEquals("a", ledger.recordNewest(10))
        assertEquals(emptyList(), ledger.publish("b"))
        // The proof of the draw that showed "a" frees nothing: "a" is still on screen.
        assertEquals(emptyList(), ledger.proven(10))
        assertEquals("b", ledger.recordNewest(20))
        assertEquals(emptyList(), ledger.proven(19))
        assertEquals(listOf("a"), ledger.proven(20))
    }

    @Test
    fun oneProofCoversEveryOlderDraw() {
        val ledger = RetireLedger<String>()
        ledger.publish("a")
        ledger.recordNewest(10)
        ledger.publish("b")
        ledger.recordNewest(20)
        ledger.publish("c")
        ledger.recordNewest(30)
        assertEquals(listOf("a", "b"), ledger.proven(30))
    }

    @Test
    fun aFrameInAWaitingDrawStays() {
        val ledger = RetireLedger<String>()
        ledger.publish("a")
        ledger.recordNewest(10)
        ledger.publish("b")
        ledger.recordNewest(20)
        ledger.publish("c")
        // The draw at 30 shows "c", but its proof has not come. Only the draw at 20 is proven.
        ledger.recordNewest(30)
        assertEquals(listOf("a"), ledger.proven(20))
        assertEquals(listOf("b"), ledger.proven(30))
    }

    @Test
    fun releaseAllReturnsEveryFrameOnce() {
        val ledger = RetireLedger<String>()
        ledger.publish("a")
        ledger.recordNewest(10)
        ledger.publish("b")
        assertEquals(setOf("a", "b"), ledger.releaseAll().toSet())
        assertEquals(null, ledger.newest)
    }
}
