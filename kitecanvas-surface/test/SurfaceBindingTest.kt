/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SurfaceBindingTest {

    private val log = mutableListOf<String>()
    private var nextSession = 0

    private fun binding(sessionNeedsSurface: Boolean = true) = SurfaceBinding<String, Int>(
        createSession = { (nextSession++).also { log += "create $it" } },
        attach = { owner, session -> log += "attach $owner $session" },
        detach = { owner, session -> log += "detach $owner $session" },
        close = { session -> log += "close $session" },
        sessionNeedsSurface = sessionNeedsSurface,
    )

    @Test
    fun anOwnerAloneBuildsNothing() {
        val b = binding()
        b.setOwner("a")
        assertEquals(emptyList(), log)
        assertNull(b.activeSession)
    }

    @Test
    fun aSurfaceAloneBuildsNothing() {
        val b = binding()
        b.surfaceReady()
        assertEquals(emptyList(), log)
        assertNull(b.activeSession)
    }

    @Test
    fun bothPreconditionsBuildAndAttachInOrder() {
        val b = binding()
        b.setOwner("a")
        b.surfaceReady()
        assertEquals(listOf("create 0", "attach a 0"), log)
        assertEquals(0, b.activeSession)
    }

    @Test
    fun theOrderOfPreconditionsDoesNotMatter() {
        val b = binding()
        b.surfaceReady()
        b.setOwner("a")
        assertEquals(listOf("create 0", "attach a 0"), log)
    }

    @Test
    fun surfaceGoneClosesBeforeDetaching() {
        val b = binding()
        b.setOwner("a")
        b.surfaceReady()
        log.clear()
        b.surfaceGone()
        assertEquals(listOf("close 0", "detach a 0"), log)
        assertNull(b.activeSession)
    }

    @Test
    fun surfaceGoneIsIdempotent() {
        val b = binding()
        b.setOwner("a")
        b.surfaceReady()
        b.surfaceGone()
        log.clear()
        b.surfaceGone()
        assertEquals(emptyList(), log)
    }

    @Test
    fun surfaceReadyIsIdempotent() {
        val b = binding()
        b.setOwner("a")
        b.surfaceReady()
        log.clear()
        b.surfaceReady()
        assertEquals(emptyList(), log)
    }

    @Test
    fun reassigningTheSameOwnerDoesNothing() {
        val b = binding()
        b.setOwner("a")
        b.surfaceReady()
        log.clear()
        b.setOwner("a")
        assertEquals(emptyList(), log)
    }

    @Test
    fun anOwnerSwapTearsDownTheOldPairFirst() {
        val b = binding()
        b.setOwner("a")
        b.surfaceReady()
        log.clear()
        b.setOwner("b")
        assertEquals(listOf("close 0", "detach a 0", "create 1", "attach b 1"), log)
        assertEquals(1, b.activeSession)
    }

    @Test
    fun clearingTheOwnerClosesAndDetaches() {
        val b = binding()
        b.setOwner("a")
        b.surfaceReady()
        log.clear()
        b.setOwner(null)
        assertEquals(listOf("close 0", "detach a 0"), log)
        assertNull(b.activeSession)
    }

    @Test
    fun aSurfaceReturningRebuildsForTheOwner() {
        val b = binding()
        b.setOwner("a")
        b.surfaceReady()
        b.surfaceGone()
        log.clear()
        b.surfaceReady()
        assertEquals(listOf("create 1", "attach a 1"), log)
    }

    @Test
    fun settingAnOwnerAfterSurfaceLossBuildsNothing() {
        val b = binding()
        b.surfaceReady()
        b.surfaceGone()
        log.clear()
        b.setOwner("a")
        assertEquals(emptyList(), log)
    }

    @Test
    fun aSessionWithoutSurfaceNeedAttachesBeforeTheSurfaceExists() {
        val b = binding(sessionNeedsSurface = false)
        b.setOwner("a")
        assertEquals(listOf("create 0", "attach a 0"), log)
        assertEquals(0, b.activeSession)
    }

    @Test
    fun surfaceLossKeepsASessionThatNeedsNoSurface() {
        val b = binding(sessionNeedsSurface = false)
        b.setOwner("a")
        b.surfaceReady()
        log.clear()
        b.surfaceGone()
        b.surfaceReady()
        assertEquals(emptyList(), log)
        assertEquals(0, b.activeSession)
    }

    @Test
    fun clearingTheOwnerAfterSurfaceLossClosesASessionThatNeedsNoSurface() {
        val b = binding(sessionNeedsSurface = false)
        b.setOwner("a")
        b.surfaceReady()
        b.surfaceGone()
        log.clear()

        b.setOwner(null)

        assertEquals(listOf("close 0", "detach a 0"), log)
        assertNull(b.activeSession)
    }

    @Test
    fun swappingOwnersWithoutASurfaceReplacesASessionThatNeedsNoSurface() {
        val b = binding(sessionNeedsSurface = false)
        b.setOwner("a")
        log.clear()

        b.setOwner("b")

        assertEquals(listOf("close 0", "detach a 0", "create 1", "attach b 1"), log)
        assertEquals(1, b.activeSession)
    }

    @Test
    fun aMissingSessionCanBeBuiltAfterTheConfigurationChanges() {
        var sessionAvailable = false
        val b = SurfaceBinding<String, Int>(
            createSession = {
                if (sessionAvailable) 7.also { log += "create $it" } else null
            },
            attach = { owner, session -> log += "attach $owner $session" },
            detach = { owner, session -> log += "detach $owner $session" },
            close = { session -> log += "close $session" },
        )

        b.setOwner("a")
        b.surfaceReady()
        assertNull(b.activeSession)
        assertEquals(emptyList(), log)

        sessionAvailable = true
        b.configurationChanged()

        assertEquals(7, b.activeSession)
        assertEquals(listOf("create 7", "attach a 7"), log)
    }

    @Test
    fun anAttachFailureClosesOnlyTheUnattachedSession() {
        val attachFailure = IllegalStateException("attach failed")
        val b = SurfaceBinding<String, Int>(
            createSession = { 7.also { log += "create $it" } },
            attach = { owner, session ->
                log += "attach $owner $session"
                throw attachFailure
            },
            detach = { owner, session -> log += "detach $owner $session" },
            close = { session -> log += "close $session" },
        )

        b.setOwner("a")
        val thrown = assertFailsWith<IllegalStateException> { b.surfaceReady() }

        assertSame(attachFailure, thrown)
        assertNull(b.activeSession)
        assertEquals(listOf("create 7", "attach a 7", "close 7"), log)
    }

    // An owner that is closed refuses the session: the binding stays empty and throws nothing.
    @Test
    fun anOwnerThatRefusesTheSessionLeavesTheBindingEmptyAndThrowsNothing() {
        val b = SurfaceBinding<String, Int>(
            createSession = { 7.also { log += "create $it" } },
            attach = { owner, session ->
                log += "attach $owner $session"
                throw IllegalStateException("the owner is closed")
            },
            detach = { owner, session -> log += "detach $owner $session" },
            close = { session -> log += "close $session" },
            refusesAttach = { it is IllegalStateException },
        )

        b.setOwner("closed")
        b.surfaceReady()

        assertNull(b.activeSession)
        assertEquals(listOf("create 7", "attach closed 7", "close 7"), log)
        // Clearing the owner afterwards has nothing left to undo.
        b.setOwner(null)
        assertEquals(listOf("create 7", "attach closed 7", "close 7"), log)
    }

    @Test
    fun aCloseFailureStillDetachesAndSuppressesADetachFailure() {
        val closeFailure = IllegalStateException("close failed")
        val detachFailure = IllegalArgumentException("detach failed")
        val b = SurfaceBinding<String, Int>(
            createSession = { 7 },
            attach = { _, _ -> },
            detach = { owner, session ->
                log += "detach $owner $session"
                throw detachFailure
            },
            close = { session ->
                log += "close $session"
                throw closeFailure
            },
        )
        b.setOwner("a")
        b.surfaceReady()

        val thrown = assertFailsWith<IllegalStateException> { b.surfaceGone() }

        assertSame(closeFailure, thrown)
        assertNull(b.activeSession)
        assertEquals(listOf("close 7", "detach a 7"), log)
        assertEquals(listOf(detachFailure), thrown.suppressedExceptions)
    }

    @Test
    fun aStaleSurfaceGoneLeavesTheNewSessionActive() {
        val b = binding()
        val old = Any()
        val new = Any()
        b.setOwner("a")
        b.surfaceReady(old)
        b.surfaceReady(new)
        log.clear()

        b.surfaceGone(old)

        assertEquals(emptyList(), log)
        assertEquals(1, b.activeSession)
    }

    @Test
    fun aNewSurfaceReplacesTheSessionOfTheOldSurface() {
        val b = binding()
        val old = Any()
        b.setOwner("a")
        b.surfaceReady(old)
        log.clear()

        b.surfaceReady(Any())

        assertEquals(listOf("close 0", "detach a 0", "create 1", "attach a 1"), log)
        assertEquals(1, b.activeSession)
    }

    @Test
    fun aNewSurfaceKeepsASessionThatNeedsNoSurface() {
        val b = binding(sessionNeedsSurface = false)
        b.setOwner("a")
        b.surfaceReady(Any())
        log.clear()

        b.surfaceReady(Any())

        assertEquals(emptyList(), log)
        assertEquals(0, b.activeSession)
    }

    @Test
    fun aSurfaceGoneWithNoSurfaceReadyDoesNothing() {
        val b = binding()
        b.setOwner("a")
        b.surfaceGone(Any())
        b.surfaceGone()
        assertEquals(emptyList(), log)
    }

    @Test
    fun surfaceGoneReturnsOnlyAfterTheCloseHasFinished() {
        var closeFinished = false
        val b = SurfaceBinding<String, Int>(
            createSession = { 7 },
            attach = { _, _ -> },
            detach = { _, _ -> },
            close = { closeFinished = true },
        )
        b.setOwner("a")
        b.surfaceReady()

        b.surfaceGone()

        assertTrue(closeFinished)
    }

    @Test
    fun aRecordingClientSeesOneGoneAndAnOrderedOwnerSwap() {
        val client = RecordingClient()
        val surface = "surface 1"
        val b = SurfaceBinding<String, String>(
            createSession = { "session ${client.events.size}" },
            attach = { owner, _ -> client.events += "attach $owner" },
            detach = { owner, _ -> client.events += "detach $owner" },
            close = { client.onSurfaceGone(surface) },
        )
        b.setOwner("a")
        client.onSurfaceReady(surface, 8, 4)
        b.surfaceReady(surface)
        b.setOwner("b")
        b.surfaceGone(surface)
        b.surfaceGone(surface)

        assertEquals(
            listOf("ready surface 1 8x4", "attach a", "gone surface 1", "detach a", "attach b", "gone surface 1", "detach b"),
            client.events,
        )
    }

    private class RecordingClient : SurfaceClient<String> {
        val events = mutableListOf<String>()
        override fun onSurfaceReady(surface: String, widthPx: Int, heightPx: Int) {
            events += "ready $surface ${widthPx}x$heightPx"
        }
        override fun onSurfaceResized(surface: String, widthPx: Int, heightPx: Int) {
            events += "resized $surface ${widthPx}x$heightPx"
        }
        override fun onSurfaceGone(surface: String) {
            events += "gone $surface"
        }
    }
}
