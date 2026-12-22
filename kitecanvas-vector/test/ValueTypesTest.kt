/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The values that a drawing is made of can be map keys, and no later change of a list or an array reaches them. */
class ValueTypesTest {

    private val red = KiteColor(1.0, 0.0, 0.0)
    private val blue = KiteColor(0.0, 0.0, 1.0, 0.5)

    private fun assertAllDiffer(make: () -> List<Any>) {
        val a = make()
        val b = make()
        for (i in a.indices) for (j in a.indices) {
            if (i == j) {
                assertEquals(a[i], b[j])
                assertEquals(a[i].hashCode(), b[j].hashCode(), "${a[i]}")
            } else assertNotEquals(a[i], b[j])
        }
    }

    @Test
    fun equalValuesAreEqualAndEveryPropertyCounts() {
        assertAllDiffer { listOf(KiteColor(0.1, 0.2, 0.3), KiteColor(0.2, 0.2, 0.3), KiteColor(0.1, 0.3, 0.3), KiteColor(0.1, 0.2, 0.4), KiteColor(0.1, 0.2, 0.3, 0.5), KiteColor(Double.NaN, 0.2, 0.3)) }
        assertAllDiffer { listOf(PixelRect(0, 0, 4, 5), PixelRect(1, 0, 4, 5), PixelRect(0, 1, 4, 5), PixelRect(0, 0, 5, 5), PixelRect(0, 0, 4, 6)) }
        assertAllDiffer {
            listOf(
                StrokeStyle(1.0), StrokeStyle(2.0), StrokeStyle(1.0, Cap.Round), StrokeStyle(1.0, join = Join.Round), StrokeStyle(1.0, miterLimit = 4.0),
                StrokeStyle(1.0, dashes = doubleArrayOf(1.0)), StrokeStyle(1.0, dashes = doubleArrayOf(2.0)), StrokeStyle(1.0, dashPhase = 1.0),
            )
        }
        assertAllDiffer { listOf(StrokeFloor.NONE, StrokeFloor(1.0), StrokeFloor(1.0, 0.2)) }
        assertAllDiffer {
            val stops = GradientColors.Stops(GradientStop(0.0, red), GradientStop(1.0, blue))
            val table = GradientColors.Table(listOf(red, blue))
            listOf(
                Paint.Solid(red), Paint.Solid(blue), Paint.LinearGradient(0.0, 0.0, 1.0, 0.0, stops), Paint.LinearGradient(0.0, 0.0, 1.0, 1.0, stops),
                Paint.LinearGradient(0.0, 0.0, 1.0, 0.0, table), Paint.LinearGradient(0.0, 0.0, 1.0, 0.0, stops, Spread.None),
                Paint.LinearGradient(0.0, 0.0, 1.0, 0.0, stops, spreadEnd = Spread.None), Paint.LinearGradient(0.0, 0.0, 1.0, 0.0, stops, transform = KiteMatrix.scaling(2.0, 2.0)),
                Paint.RadialGradient(0.0, 0.0, 0.0, 0.0, 0.0, 1.0, stops), Paint.RadialGradient(0.0, 0.0, 0.5, 0.0, 0.0, 1.0, stops),
            )
        }
        assertAllDiffer {
            listOf(KitePath.EMPTY, KitePath.Builder().apply { lineTo(1.0, 1.0) }.build(), KitePath.Builder().apply { lineTo(1.0, 2.0) }.build())
        }
    }

    @Test
    fun aLaterChangeOfAListOrAnArrayDoesNotReachTheValue() {
        val segments = mutableListOf<KitePath.Segment>(KitePath.Segment.MoveTo(1.0, 1.0))
        val path = KitePath(segments)
        val stops = mutableListOf(GradientStop(0.0, red))
        val gradient = GradientColors.Stops(stops)
        val colors = mutableListOf(red)
        val table = GradientColors.Table(colors)
        val dashes = doubleArrayOf(3.0, 1.0)
        val style = StrokeStyle(1.0, dashes = dashes)
        segments.clear(); stops.clear(); colors.clear(); dashes.fill(9.0)
        style.dashes!!.fill(9.0)
        assertEquals(1, path.segments.size)
        assertEquals(1, gradient.stops.size)
        assertEquals(listOf(red), table.colors)
        assertEquals(listOf(3.0, 1.0), style.dashes!!.toList())
    }

    @Test
    fun aCopyOfAStyleKeepsTheRest() {
        val style = StrokeStyle(2.0, Cap.Round, Join.Bevel, 4.0, doubleArrayOf(3.0, 1.0), 0.5)
        assertEquals(StrokeStyle(5.0, Cap.Round, Join.Bevel, 4.0, doubleArrayOf(3.0, 1.0), 0.5), style.copy(width = 5.0))
        assertEquals(StrokeStyle(2.0, Cap.Round, Join.Bevel, 4.0, null, 0.5), style.copy(dashes = null))
    }

    @Test
    fun aPixelRectHasAnInsideAndNoNegativeSize() {
        val box = PixelRect.ofSize(2, 3, 4, 5)
        assertEquals(PixelRect(2, 3, 6, 8), box)
        assertEquals(listOf(4, 5), listOf(box.width, box.height))
        assertEquals(PixelRect(4, 3, 6, 4), box.intersect(PixelRect(4, 0, 9, 4)))
        assertEquals(PixelRect.EMPTY, box.intersect(PixelRect(6, 0, 9, 9)))
        assertTrue(PixelRect(3, 3, 3, 9).isEmpty())
        assertEquals(Bounds(2.0, 3.0, 6.0, 8.0), box.toBounds())
        assertFailsWith<IllegalArgumentException> { PixelRect(3, 0, 2, 1) }
        assertFailsWith<IllegalArgumentException> { PixelRect(Int.MIN_VALUE, 0, Int.MAX_VALUE, 1) }
        assertFailsWith<IllegalArgumentException> { PixelRect.ofSize(Int.MAX_VALUE, 0, 2, 1) }
    }

    @Test
    fun aMaskAndATableRefuseTooFewValues() {
        assertFailsWith<IllegalArgumentException> { AlphaMask(PixelRect(0, 0, 3, 2), FloatArray(5)) }
        assertFailsWith<IllegalArgumentException> { GradientColors.Table(emptyList()) }
    }
}
