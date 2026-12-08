package com.ifpr.androidapptemplatear.ui

import android.os.Bundle
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class GameState(
    val crystal: Crystal?,
    val score: Int,
    val secondsLeft: Int
) {
    val isOver: Boolean get() = secondsLeft == 0
}

internal class GameViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    private var round = restoreRound()
    val movement = PlacementMovementGate(
        round.deadline != null && savedState.get<Boolean>(MOVEMENT_KEY) == true
    )
    private val currentState = MutableStateFlow(snapshot())
    val state = currentState.asStateFlow()
    private var countdown: Job? = null

    init {
        scheduleCountdown()
    }

    fun select(crystal: Crystal): Boolean {
        val now = SystemClock.elapsedRealtime()
        updateRound(round.select(crystal, now))
        return !round.isOverAt(now)
    }

    fun collect(): Int {
        val previousScore = round.score
        updateRound(round.collect(SystemClock.elapsedRealtime()))
        return round.score - previousScore
    }

    fun canPlay(): Boolean = !round.isOverAt(SystemClock.elapsedRealtime())

    fun recordPlacement() {
        movement.recordPlacement()
        savedState[MOVEMENT_KEY] = movement.requiresMovement
    }

    fun restart() {
        movement.reset()
        savedState[MOVEMENT_KEY] = false
        updateRound(GameRound())
    }

    private fun updateRound(next: GameRound) {
        val deadlineChanged = round.deadline != next.deadline
        if (round != next) {
            round = next
            savedState[ROUND_KEY] = Bundle().apply {
                putString("crystal", next.crystal?.name)
                putInt("score", next.score)
                next.deadline?.let { putLong("deadline", it) }
            }
        }
        currentState.value = snapshot()
        if (deadlineChanged) scheduleCountdown()
    }

    private fun snapshot(remaining: Long = round.remainingAt(SystemClock.elapsedRealtime())) =
        GameState(round.crystal, round.score, ((remaining + 999) / 1000).toInt())

    private fun scheduleCountdown() {
        countdown?.cancel()
        if (round.deadline == null) return
        countdown = viewModelScope.launch {
            while (true) {
                val remaining = round.remainingAt(SystemClock.elapsedRealtime())
                currentState.value = snapshot(remaining)
                if (remaining == 0L) break
                delay((remaining - 1) % 1000 + 1)
            }
        }
    }

    private fun restoreRound(): GameRound {
        val bundle = savedState.get<Bundle>(ROUND_KEY) ?: return GameRound()
        val crystal = Crystal.entries.firstOrNull { it.name == bundle.getString("crystal") }
        val deadline = bundle.getLong("deadline")
        // Elapsed realtime starts over when Android reboots.
        if (crystal == null || deadline <= 0 ||
            deadline - SystemClock.elapsedRealtime() > GameRound.DURATION_MILLIS
        ) {
            return GameRound()
        }
        return GameRound(crystal, bundle.getInt("score"), deadline)
    }

    private companion object {
        const val ROUND_KEY = "crystal_round"
        const val MOVEMENT_KEY = "crystal_movement_required"
    }
}
