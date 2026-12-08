package com.ifpr.androidapptemplatear.ui

import kotlin.math.sqrt

/** Horizontal displacement in ARCore world meters, scoped to one round. */
internal class PlacementMovementGate(initiallyRequired: Boolean = false) {
    private data class Point(val x: Float, val z: Float)

    var requiresMovement = initiallyRequired
        private set
    private var origin: Point? = null
    private var current: Point? = null

    val remainingMeters: Float
        get() {
            if (!requiresMovement) return 0f
            val start = origin ?: return MIN_DISTANCE_METERS
            val now = current ?: return MIN_DISTANCE_METERS
            val dx = now.x - start.x
            val dz = now.z - start.z
            return (MIN_DISTANCE_METERS - sqrt(dx * dx + dz * dz)).coerceAtLeast(0f)
        }

    val canPlace: Boolean
        get() = current != null && remainingMeters == 0f

    fun updatePosition(x: Float, z: Float) {
        if (!x.isFinite() || !z.isFinite()) {
            clearTracking()
            return
        }
        current = Point(x, z)
        if (requiresMovement && origin == null) origin = current
    }

    fun recordPlacement() {
        val position = current ?: return
        requiresMovement = true
        origin = position
    }

    fun clearTracking() {
        current = null
    }

    // AR sessions may use different coordinate systems. Never compare poses
    // across them or turn a pending movement requirement into a free placement.
    fun newCoordinateSpace() {
        current = null
        origin = null
    }

    fun reset() {
        requiresMovement = false
        origin = null
    }

    companion object {
        const val MIN_DISTANCE_METERS = 1f
    }
}
