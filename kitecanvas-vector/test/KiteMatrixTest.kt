/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The points that [KiteMatrix] maps, and the order of its arithmetic. */
class KiteMatrixTest {
    @Test
    fun scalarCoordinatesCoverTranslationRotationReflectionAndShear() {
        checkPoint(KiteMatrix.IDENTITY, 4.0, -8.0, 4.0, -8.0)
        checkPoint(KiteMatrix.translation(13.0, -7.0), 4.0, -8.0, 17.0, -15.0)
        checkPoint(KiteMatrix.scaling(-3.0, 0.25), 4.0, -8.0, -12.0, -2.0)
        checkPoint(KiteMatrix(0.0, 1.0, -1.0, 0.0, 0.0, 0.0), 2.0, 3.0, -3.0, 2.0)
        checkPoint(KiteMatrix(2.0, 3.0, 4.0, 5.0, 6.0, 7.0), 8.0, 9.0, 58.0, 76.0)
    }

    @Test
    fun scalarsFollowCompositionOrderAndInvertBack() {
        val matrix = KiteMatrix.translation(10.0, 20.0).concat(KiteMatrix.scaling(2.0, 3.0))
        checkPoint(matrix, 4.0, 5.0, 18.0, 35.0)
        val inverse = assertNotNull(matrix.invert())
        val x = matrix.transformX(4.0, 5.0)
        val y = matrix.transformY(4.0, 5.0)
        assertEquals(4.0, inverse.transformX(x, y), 1e-12)
        assertEquals(5.0, inverse.transformY(x, y), 1e-12)
    }

    @Test
    fun concatAppliesTheOtherMatrixFirst() {
        val scaleThenMove = KiteMatrix.translation(10.0, 0.0).concat(KiteMatrix.scaling(2.0, 2.0))
        checkPoint(scaleThenMove, 1.0, 1.0, 12.0, 2.0)
        checkPoint(KiteMatrix.scaling(2.0, 2.0).concat(KiteMatrix.translation(10.0, 0.0)), 1.0, 1.0, 22.0, 2.0)
    }

    @Test
    fun forUnitSquarePutsRowZeroAtTheTopEdgeOfTheSquare() {
        val m = KiteMatrix.forUnitSquare(4, 5)
        checkPoint(m, 0.0, 0.0, 0.0, 1.0)
        checkPoint(m, 4.0, 5.0, 1.0, 0.0)
        checkPoint(m, 1.0, 1.0, 0.25, 0.8)
    }

    @Test
    fun aSingularMatrixHasNoInverse() {
        assertEquals(null, KiteMatrix(4.0, 0.0, 0.0, 0.0, 0.0, 0.0).invert())
    }

    @Test
    fun movingTurningMirroringAndEvenScalingKeepCircles() {
        val t = 0.3
        assertTrue(KiteMatrix.IDENTITY.keepsCircles())
        assertTrue(KiteMatrix(2.0, 0.0, 0.0, -2.0, 0.0, 400.0).keepsCircles())
        assertTrue(KiteMatrix(3 * cos(t), 3 * sin(t), -3 * sin(t), 3 * cos(t), 5.0, 7.0).keepsCircles())
        assertFalse(KiteMatrix(8.0, 0.0, 0.0, 1.0, 0.0, 0.0).keepsCircles())
        assertFalse(KiteMatrix(1.0, 0.0, 0.5, 1.0, 0.0, 0.0).keepsCircles(), "a skew")
    }

    @Test
    fun thePairFormGivesTheSameCoordinates() {
        val point: Pair<Double, Double> = KiteMatrix(2.0, 3.0, 4.0, 5.0, 6.0, 7.0).transformPoint(8.0, 9.0)
        assertEquals(58.0, point.first)
        assertEquals(76.0, point.second)
    }

    @Test
    fun arithmeticOrderKeepsCancellationSignedZeroAndNonfiniteResults() {
        // Adding the translation before cancelling the large terms loses this 1.
        val cancellation = KiteMatrix(1.0, 0.0, -1.0, 1.0, 1.0, 0.0)
        assertSameBits(1.0, cancellation.transformX(1e16, 1e16))
        val negativeZero = KiteMatrix(-0.0, -0.0, -0.0, -0.0, -0.0, -0.0)
        assertSameBits(-0.0, negativeZero.transformX(1.0, 1.0))
        assertSameBits(-0.0, negativeZero.transformY(1.0, 1.0))
        val values = doubleArrayOf(0.0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE, 1.0, -1.0, Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN)
        val matrices = listOf(
            KiteMatrix.IDENTITY, negativeZero, cancellation,
            KiteMatrix(Double.MAX_VALUE, -Double.MAX_VALUE, -2.0, 2.0, Double.MIN_VALUE, -Double.MIN_VALUE),
            KiteMatrix(Double.POSITIVE_INFINITY, 1.0, 2.0, Double.NaN, 3.0, Double.NEGATIVE_INFINITY),
        )
        for (matrix in matrices) for (x in values) for (y in values) checkArithmetic(matrix, x, y)
    }

    @Test
    fun finitePointsMatchTheWrittenOutArithmeticBitForBit() {
        val random = Random(185)
        repeat(512) {
            fun coefficient(): Double = random.nextDouble(-1_000_000.0, 1_000_000.0)
            val matrix = KiteMatrix(coefficient(), coefficient(), coefficient(), coefficient(), coefficient(), coefficient())
            checkArithmetic(matrix, coefficient(), coefficient())
        }
    }

    private fun checkPoint(matrix: KiteMatrix, x: Double, y: Double, expectedX: Double, expectedY: Double) {
        assertEquals(expectedX, matrix.transformX(x, y))
        assertEquals(expectedY, matrix.transformY(x, y))
    }

    private fun checkArithmetic(matrix: KiteMatrix, x: Double, y: Double) {
        // The expression written out on its own, apart from transformPoint, which calls the
        // scalar methods. A change of the order of the terms fails here.
        val expectedX = matrix.a * x + matrix.c * y + matrix.e
        val expectedY = matrix.b * x + matrix.d * y + matrix.f
        assertSameBits(expectedX, matrix.transformX(x, y))
        assertSameBits(expectedY, matrix.transformY(x, y))
        val paired = matrix.transformPoint(x, y)
        assertSameBits(expectedX, paired.first)
        assertSameBits(expectedY, paired.second)
    }

    private fun assertSameBits(expected: Double, actual: Double) {
        if (expected.isNaN()) assertTrue(actual.isNaN())
        else assertEquals(expected.toRawBits(), actual.toRawBits(), "expected $expected, actual $actual")
    }
}
