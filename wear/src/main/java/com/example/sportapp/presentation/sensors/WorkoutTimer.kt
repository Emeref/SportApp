package com.example.sportapp.presentation.sensors

enum class WorkoutStatus {
    ACTIVE, PAUSED, IDLE
}

data class WorkoutTimerState(
    val formattedTime: String,
    val totalSeconds: Long
)
