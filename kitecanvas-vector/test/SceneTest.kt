/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks that this target draws each of [Scenes] as recorded in [SceneGoldens]. To record them
 * again after a change that moves pixels on purpose, run `RecordScenesTest` on the JVM.
 */
class SceneTest {

    @Test
    fun everyExactSceneGivesItsStoredHash() {
        val wrong = Scenes.exact.mapNotNull { scene ->
            val hash = Scenes.hash(Scenes.render(scene))
            val stored = SceneGoldens.hashes[scene.name]
            if (hash == stored) null else "${scene.name}: ${hash.toULong().toString(16)}, stored ${stored?.toULong()?.toString(16)}"
        }
        assertTrue(wrong.isEmpty(), "scenes that differ: $wrong")
    }

    @Test
    fun everyTolerantSceneIsWithinOneStepOfItsStoredPremultipliedPixels() {
        for (scene in Scenes.tolerant) {
            val stored = SceneGoldens.pixels[scene.name]
            assertTrue(stored != null, "no pixels stored for ${scene.name}")
            val pixels = Scenes.renderPremultiplied(scene)
            for (y in 0 until Scenes.SIZE) for (x in 0 until Scenes.SIZE) {
                val i = (y * Scenes.SIZE + x) * 8
                val want = stored.substring(i, i + 8).toLong(16).toInt()
                val got = pixels.ints[y * Scenes.SIZE + x]
                var shift = 24
                while (shift >= 0) {
                    val d = abs((got ushr shift and 255) - (want ushr shift and 255))
                    assertTrue(d <= 1, "${scene.name} pixel ($x, $y): ${got.toUInt().toString(16)}, stored ${want.toUInt().toString(16)}")
                    shift -= 8
                }
            }
        }
    }

    @Test
    fun theHalfPixelStripHasHalfAlpha() {
        val pixels = Scenes.render(Scenes.exact.single { it.name == "halfPixelStrip" })
        assertEquals(128, pixels.argbAt(30, 10) ushr 24)
        assertEquals(0, pixels.argbAt(30, 11) ushr 24)
    }

    @Test
    fun scenesHaveUniqueNames() {
        val names = (Scenes.exact + Scenes.tolerant).map { it.name }
        assertEquals(names.size, names.toSet().size)
    }
}
