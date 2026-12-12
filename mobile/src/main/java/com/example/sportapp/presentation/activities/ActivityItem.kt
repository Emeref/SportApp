package com.example.sportapp.presentation.activities

data class ActivityItem(
    val id: String,
    val type: String,
    val date: String,
    val duration: String,
    val calories: String,
    val distanceGps: String,
    val distanceSteps: String,
    // Raw values for sorting and filtering
    val rawTimestamp: Long = 0L,
    val rawDurationSeconds: Long = 0L,
    val rawCalories: Double = 0.0,
    val rawDistanceGps: Double? = null,
    val rawDistanceSteps: Double? = null,
    val rawAvgSpeedGps: Double? = null,
    val rawAvgSpeedSteps: Double? = null
)
