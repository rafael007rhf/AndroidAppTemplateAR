package com.ifpr.androidapptemplatear

import com.ifpr.androidapptemplatear.ui.AccelerationStepDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccelerationStepDetectorTest {
    @Test fun stationaryPhoneDoesNotCount() {
        val d = AccelerationStepDetector()
        repeat(100) { assertFalse(d.onSample(0f, 0f, 9.81f, it * 20_000_000L)) }
    }

    @Test fun separatedPeaksCountButSustainedPeakDoesNot() {
        val d = AccelerationStepDetector()
        repeat(30) { assertFalse(d.onSample(0f, 0f, 9.81f, it * 20_000_000L)) }
        assertTrue(d.onSample(0f, 0f, 13f, 600_000_000L))
        assertFalse(d.onSample(0f, 0f, 13f, 620_000_000L))
        assertFalse(d.onSample(0f, 0f, 9.81f, 800_000_000L))
        assertTrue(d.onSample(0f, 0f, 13f, 1_100_000_000L))
    }
}
