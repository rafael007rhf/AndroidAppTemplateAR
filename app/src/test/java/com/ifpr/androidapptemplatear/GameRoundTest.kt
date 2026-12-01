package com.ifpr.androidapptemplatear

import com.ifpr.androidapptemplatear.ui.Crystal
import com.ifpr.androidapptemplatear.ui.GameRound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRoundTest {
    @Test
    fun scoresDifferentCrystalsWithoutResettingRound() {
        val start = 10_000L
        val blue = GameRound().select(Crystal.BLUE, start).collect(start + 4_000)
        val green = blue.select(Crystal.GREEN, start + 8_000).collect(start + 10_000)
        val purple = green.select(Crystal.PURPLE, start + 15_000).collect(start + 20_000)

        assertEquals(10, blue.score)
        assertEquals(30, green.score)
        assertEquals(60, purple.score)
        assertEquals(10_000L, purple.remainingAt(start + 20_000))
    }

    @Test
    fun locksScoreAndSelectionAtDeadline() {
        val start = 10_000L
        val deadline = start + GameRound.DURATION_MILLIS
        val round = GameRound().select(Crystal.PURPLE, start)
        val lastCollection = round.collect(deadline - 1)

        assertFalse(round.isOverAt(deadline - 1))
        assertTrue(lastCollection.isOverAt(deadline))
        assertEquals(30, lastCollection.score)
        assertEquals(lastCollection, lastCollection.collect(deadline))
        assertEquals(lastCollection, lastCollection.select(Crystal.BLUE, deadline + 1))
    }

    @Test
    fun newRoundWaitsForInitialChoice() {
        val idle = GameRound()

        assertEquals(0, idle.score)
        assertEquals(null, idle.crystal)
        assertEquals(30_000L, idle.remainingAt(60_000L))
        assertEquals(idle, idle.collect(60_000L))
    }
}
