package com.zerobugs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeDetectorTest {
    @Test
    fun requiresTwoSeparatedPeaksBetweenSettledSamples() {
        val detector = ShakeDetector()
        assertFalse(detector.sample(900f, 0))
        assertFalse(detector.sample(900f, 120_000_000))
        assertFalse(detector.sample(96f, 150_000_000))
        assertTrue(detector.sample(900f, 240_000_000))
        assertFalse(detector.sample(900f, 360_000_000))
    }

    @Test
    fun ignoresWidelySeparatedImpulses() {
        val detector = ShakeDetector()
        assertFalse(detector.sample(900f, 0))
        assertFalse(detector.sample(96f, 200_000_000))
        assertFalse(detector.sample(900f, 900_000_000))
    }
}
