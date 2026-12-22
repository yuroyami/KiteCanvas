/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlin.test.Test
import kotlin.test.assertEquals

/** One GL client on the surfaces of two hosts. */
class GlLoopOwnerTest {

    private val log = mutableListOf<String>()
    private val loops = GlLoopOwner()
    private val first = testSurface()
    private val second = testSurface()

    private fun ready(surface: PlatformSurface, width: Int): ManualRenderThread {
        val thread = ManualRenderThread()
        loops.ready(surface, SurfaceSize(width, 10)) { GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log)) }
        thread.runAll()
        return thread
    }

    @Test
    fun aSecondSurfaceStopsTheFirstLoopBeforeItStartsItsOwn() {
        val thread = ready(first, 10)
        ready(second, 20)
        assertEquals(
            listOf(
                "backend create 10x10", "ready 10x10 fb 7 OpenGlEs 3.0", "gone", "backend destroy",
                "backend create 20x10", "ready 20x10 fb 7 OpenGlEs 3.0",
            ),
            log,
        )
        assertEquals(true, thread.quit)
    }

    @Test
    fun aCallAboutAnOldSurfaceDoesNothing() {
        ready(first, 10)
        val thread = ready(second, 20)
        log.clear()
        loops.resized(first, SurfaceSize(99, 99))
        loops.redrawNeeded(first)
        loops.gone(first)
        thread.runAll()
        assertEquals(emptyList(), log)
        loops.gone(second)
        assertEquals(listOf("gone", "backend destroy"), log)
    }

    @Test
    fun aMovedLoopFollowsItsNewSurface() {
        ready(first, 10)
        log.clear()
        assertEquals(true, loops.move(first, second))
        assertEquals(false, loops.move(first, second))
        loops.gone(first)
        assertEquals(emptyList(), log)
        loops.gone(second)
        assertEquals(listOf("gone", "backend destroy"), log)
    }
}
