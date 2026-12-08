package com.ifpr.androidapptemplatear

import com.ifpr.androidapptemplatear.ui.PlacementMovementGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacementMovementGateTest {
    @Test
    fun firstPlacementIsFreeAndNextRequiresOneMeter() {
        val gate = PlacementMovementGate()
        assertFalse(gate.canPlace)
        gate.updatePosition(0f, 0f)
        assertTrue(gate.canPlace)
        gate.recordPlacement()
        assertFalse(gate.canPlace)
        gate.updatePosition(0.99f, 0f)
        assertFalse(gate.canPlace)
        assertEquals(0.01f, gate.remainingMeters, 0.0001f)
        gate.updatePosition(1f, 0f)
        assertTrue(gate.canPlace)
        gate.recordPlacement()
        assertFalse(gate.canPlace)
        gate.updatePosition(1f, 1f)
        assertTrue(gate.canPlace)
    }

    @Test
    fun diagonalMovementCountsButReturningDoesNot() {
        val gate = PlacementMovementGate()
        gate.updatePosition(0f, 0f)
        gate.recordPlacement()
        gate.updatePosition(0.6f, 0.8f)
        assertTrue(gate.canPlace)
        gate.updatePosition(0f, 0f)
        assertFalse(gate.canPlace)
    }

    @Test
    fun trackingLossAndNewSessionCannotBypassRequirement() {
        val gate = PlacementMovementGate()
        gate.updatePosition(0f, 0f)
        gate.recordPlacement()
        gate.clearTracking()
        assertFalse(gate.canPlace)
        gate.updatePosition(0.5f, 0f)
        assertFalse(gate.canPlace)
        gate.newCoordinateSpace()
        gate.updatePosition(100f, 100f)
        assertFalse(gate.canPlace)
        gate.updatePosition(101f, 100f)
        assertTrue(gate.canPlace)
    }

    @Test
    fun restoredRoundRequiresMovementAndRestartClearsIt() {
        val gate = PlacementMovementGate(initiallyRequired = true)
        gate.updatePosition(0f, 0f)
        assertFalse(gate.canPlace)
        gate.reset()
        assertTrue(gate.canPlace)
    }

    @Test
    fun invalidPositionCannotUnlockPlacement() {
        val gate = PlacementMovementGate()
        gate.updatePosition(0f, 0f)
        gate.recordPlacement()
        gate.updatePosition(Float.NaN, 10f)
        assertFalse(gate.canPlace)
    }
}
