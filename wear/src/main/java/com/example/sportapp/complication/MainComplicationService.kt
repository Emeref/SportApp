package com.example.sportapp.complication

import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.presentation.settings.SettingsManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.util.Calendar

/**
 * Komplikacja tarczy prezentująca rzeczywistą liczbę ukończonych treningów w ostatnich 7 dniach z Room.
 */
class MainComplicationService : SuspendingComplicationDataSourceService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ComplicationEntryPoint {
        fun workoutDao(): WorkoutDao
        fun settingsManager(): SettingsManager
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) {
            return null
        }
        return createComplicationData("4", "4 / 7d")
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        if (request.complicationType != ComplicationType.SHORT_TEXT) {
            return createComplicationData("0", "0")
        }
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            ComplicationEntryPoint::class.java
        )
        val weekAgo = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -7)
        }.timeInMillis
        val workoutsCount = runCatching {
            entryPoint.workoutDao().getWorkoutsSince(weekAgo).count { it.isFinished }
        }.getOrDefault(0)
        val texts = runCatching {
            entryPoint.settingsManager().settingsFlow.first().language.texts
        }.getOrNull()
        val description = if (texts != null) {
            "${texts.STATS_WIDGET_COUNT} (${texts.STATS_PERIOD_7_DAYS}): $workoutsCount"
        } else {
            "$workoutsCount"
        }
        return createComplicationData(workoutsCount.toString(), description)
    }

    private fun createComplicationData(text: String, contentDescription: String) =
        ShortTextComplicationData.Builder(
            text = PlainComplicationText.Builder(text).build(),
            contentDescription = PlainComplicationText.Builder(contentDescription).build()
        ).build()
}