/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A dash pattern whose entries are each finite but add up to infinity draws a solid line.
 * With a negative phase, the walk through the pattern could subtract finite entries from
 * infinity forever. The stroke runs on its own thread, so a hang fails the test instead of the run.
 */
class DashPatternHangTest {

    @Test
    fun aPatternWhoseTotalIsInfiniteReturnsAndDrawsSolid() {
        val line = KitePath.Builder().apply { moveTo(0.0, 0.0); lineTo(10.0, 0.0) }.build()
        var outline: KitePath? = null
        val worker = Thread {
            outline = line.strokeOutline(StrokeStyle(2.0, dashes = doubleArrayOf(1e308, 1e308), dashPhase = -1.0))
        }
        worker.isDaemon = true
        worker.start()
        worker.join(10_000)
        assertFalse(worker.isAlive, "the stroke did not return within 10 seconds")
        val o = assertNotNull(outline)
        val solid = line.strokeOutline(StrokeStyle(2.0))
        assertTrue(o.segments == solid.segments, "the pattern draws the same outline as a solid stroke")
    }
}
