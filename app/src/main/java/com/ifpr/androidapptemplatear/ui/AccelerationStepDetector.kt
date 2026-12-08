package com.ifpr.androidapptemplatear.ui

import kotlin.math.sqrt

/** Conservative peak detector for phones without a hardware step sensor.
 * It estimates steps, not physical position; shaking can cause false positives.
 */
internal class AccelerationStepDetector {
    private var gravity: Float? = null
    private var startedAt = -1L
    private var lastStep = -1L
    private var armed = true

    fun reset() {
        gravity = null
        startedAt = -1L
        lastStep = -1L
        armed = true
    }

    fun onSample(x: Float, y: Float, z: Float, timestamp: Long): Boolean {
        val magnitude = sqrt(x * x + y * y + z * z)
        if (!magnitude.isFinite() || timestamp < 0L) return false
        if (startedAt < 0L) startedAt = timestamp
        val baseline = gravity ?: magnitude
        gravity = baseline * 0.94f + magnitude * 0.06f
        val signal = magnitude - baseline
        if (signal < 0.35f) armed = true
        if (timestamp - startedAt < 500_000_000L) return false
        if (armed && signal > 1.8f &&
            (lastStep < 0L || timestamp - lastStep >= 350_000_000L)) {
            armed = false
            lastStep = timestamp
            return true
        }
        return false
    }
}
