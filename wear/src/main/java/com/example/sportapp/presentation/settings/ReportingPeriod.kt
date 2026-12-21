package com.example.sportapp.presentation.settings

import androidx.annotation.Keep

@Keep
enum class ReportingPeriod {
    TODAY, WEEK, MONTH, YEAR, CUSTOM
}

@Keep
data class WidgetItem(
    val id: String,
    val label: String,
    val isEnabled: Boolean = true
)
