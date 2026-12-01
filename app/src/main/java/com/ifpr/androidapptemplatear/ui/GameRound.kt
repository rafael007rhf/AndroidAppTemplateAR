package com.ifpr.androidapptemplatear.ui

internal enum class Crystal(val asset: String, val points: Int) {
    BLUE("cristal_azul.glb", 10),
    GREEN("cristal_verde.glb", 20),
    PURPLE("cristal_roxo.glb", 30)
}

internal data class GameRound(
    val crystal: Crystal? = null,
    val score: Int = 0,
    val deadline: Long? = null
) {
    fun remainingAt(now: Long): Long =
        deadline?.let { (it - now).coerceIn(0L, DURATION_MILLIS) } ?: DURATION_MILLIS

    fun isOverAt(now: Long): Boolean = remainingAt(now) == 0L

    fun select(crystal: Crystal, now: Long): GameRound {
        if (isOverAt(now)) return this
        return copy(crystal = crystal, deadline = deadline ?: now + DURATION_MILLIS)
    }

    fun collect(now: Long): GameRound {
        val value = crystal?.points ?: return this
        if (isOverAt(now)) return this
        return copy(score = score + value)
    }

    companion object {
        const val DURATION_MILLIS = 30_000L
    }
}
