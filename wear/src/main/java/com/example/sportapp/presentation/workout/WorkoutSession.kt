package com.example.sportapp.presentation.workout

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.example.sportapp.LocalWearTexts
import com.example.sportapp.WearTexts
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.sensors.*
import com.example.sportapp.presentation.settings.HealthData
import com.google.gson.Gson
import kotlinx.coroutines.flow.collectLatest
import java.util.*

@Composable
fun rememberWorkoutSession(
    activityName: String,
    healthData: HealthData,
    definitionId: Long = -1L,
    onEndWorkout: (List<Pair<String, String>>) -> Unit
): WorkoutSessionState {
    val texts = LocalWearTexts.current
    val context = LocalContext.current
    val gson = remember { Gson() }
    val currentOnEndWorkout by rememberUpdatedState(onEndWorkout)
    var service by remember { mutableStateOf<WorkoutService?>(null) }
    var workoutData by remember { mutableStateOf(WorkoutData(status = WorkoutStatus.IDLE)) }
    var handledFinishedSessionId by remember { mutableLongStateOf(-1L) }

    val connection = remember {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val localBinder = binder as WorkoutService.LocalBinder
                service = localBinder.getService()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
    }

    DisposableEffect(Unit) {
        val intent = Intent(context, WorkoutService::class.java).apply {
            action = WorkoutService.ACTION_START
            putExtra(WorkoutService.EXTRA_ACTIVITY_NAME, activityName)
            putExtra(WorkoutService.EXTRA_DEFINITION_ID, definitionId)
            putExtra(WorkoutService.EXTRA_HEALTH_DATA_JSON, gson.toJson(healthData))
        }
        context.startForegroundService(intent)
        context.bindService(intent, connection, Context.BIND_AUTO_CREATE)

        onDispose {
            context.unbindService(connection)
        }
    }

    LaunchedEffect(service) {
        service?.workoutState?.collectLatest { data ->
            workoutData = data
            if (data.isFinished && data.sessionId > 0L && handledFinishedSessionId != data.sessionId) {
                handledFinishedSessionId = data.sessionId
                val summary = buildWorkoutSummary(
                    data = data,
                    definitionSensors = service?.getSportDefinition()?.sensors,
                    avgBpm = data.finishedAvgBpm,
                    texts = texts
                )
                currentOnEndWorkout(summary)
            }
        }
    }

    val togglePause: () -> Unit = {
        val explicitAction = when (workoutData.status) {
            WorkoutStatus.PAUSED -> WorkoutService.ACTION_RESUME
            WorkoutStatus.ACTIVE -> WorkoutService.ACTION_PAUSE
            WorkoutStatus.IDLE -> WorkoutService.ACTION_PAUSE_RESUME
        }
        val intent = Intent(context, WorkoutService::class.java).apply {
            action = explicitAction
        }
        context.startService(intent)
    }

    val endWorkout: () -> Unit = {
        if (service != null || WorkoutService.isSessionInMemoryOrStarting()) {
            val intent = Intent(context, WorkoutService::class.java).apply {
                action = WorkoutService.ACTION_STOP
            }
            context.startService(intent)
        } else if (handledFinishedSessionId != workoutData.sessionId) {
            handledFinishedSessionId = workoutData.sessionId
            val summary = buildWorkoutSummary(
                data = workoutData,
                definitionSensors = service?.getSportDefinition()?.sensors,
                avgBpm = workoutData.finishedAvgBpm,
                texts = texts
            )
            currentOnEndWorkout(summary)
        }
    }

    return WorkoutSessionState(
        status = workoutData.status,
        workoutTimerState = WorkoutTimerState(workoutData.formattedTime, workoutData.totalSeconds),
        lastPoint = workoutData.lastPoint,
        allPoints = workoutData.allPoints,
        togglePause = togglePause,
        endWorkout = endWorkout
    )
}

data class WorkoutSessionState(
    val status: WorkoutStatus,
    val workoutTimerState: WorkoutTimerState,
    val lastPoint: WorkoutPointEntity?,
    val allPoints: List<WorkoutPointEntity>,
    val togglePause: () -> Unit,
    val endWorkout: () -> Unit
)

internal fun buildWorkoutSummary(
    data: WorkoutData,
    definitionSensors: List<SensorConfig>?,
    avgBpm: Int,
    texts: WearTexts
): List<Pair<String, String>> {
    val lastPoint = data.lastPoint
    val summary = mutableListOf<Pair<String, String>>()

    fun isRec(sensor: WorkoutSensor): Boolean {
        val sensors = definitionSensors ?: return true
        return sensors.find { it.sensorId == sensor.id }?.isRecording == true
    }

    summary.add(texts.SUMMARY_DURATION to data.formattedTime)

    if (lastPoint != null) {
        // Tętno -> Średnie i Maksymalne
        if (isRec(WorkoutSensor.HEART_RATE)) {
            if (avgBpm > 0) summary.add(texts.SUMMARY_AVG_HR to "$avgBpm BPM")
            if (data.maxBpm > 0) summary.add(texts.SUMMARY_MAX_HR to "${data.maxBpm} BPM")
        }

        // Prędkość GPS -> Średnia i Maksymalna
        if (isRec(WorkoutSensor.SPEED_GPS)) {
            if (data.avgSpeedGps > 0) summary.add(texts.SUMMARY_AVG_SPEED to String.format(Locale.US, "%.1f km/h", data.avgSpeedGps))
            if (data.maxSpeedGps > 0) summary.add(texts.SUMMARY_MAX_SPEED to String.format(Locale.US, "%.1f km/h", data.maxSpeedGps))
        }

        // Prędkość Kroki -> Średnia i Maksymalna
        if (isRec(WorkoutSensor.SPEED_STEPS)) {
            if (data.avgSpeedSteps > 0) summary.add(texts.SUMMARY_AVG_SPEED_STEPS to String.format(Locale.US, "%.1f km/h", data.avgSpeedSteps))
            if (data.maxSpeedSteps > 0) summary.add(texts.SUMMARY_MAX_SPEED_STEPS to String.format(Locale.US, "%.1f km/h", data.maxSpeedSteps))
        }

        // Dystanse i Kroki
        if (isRec(WorkoutSensor.DISTANCE_GPS)) {
            lastPoint.distanceGps?.let { summary.add(texts.SUMMARY_DISTANCE to String.format(Locale.US, "%.2f km", it / 1000.0)) }
        }
        if (isRec(WorkoutSensor.DISTANCE_STEPS)) {
            lastPoint.distanceSteps?.let { summary.add(texts.SUMMARY_DISTANCE_STEPS to "$it m") }
        }
        if (isRec(WorkoutSensor.STEPS)) {
            lastPoint.steps?.let { summary.add(texts.SUMMARY_STEPS to "$it") }
        }

        // Przewyższenia
        if (isRec(WorkoutSensor.TOTAL_ASCENT)) {
            lastPoint.totalAscent?.let { if (it > 0) summary.add(texts.SUMMARY_TOTAL_ASCENT to String.format(Locale.US, "%.0f m", it)) }
        }
        if (isRec(WorkoutSensor.TOTAL_DESCENT)) {
            lastPoint.totalDescent?.let { if (it > 0) summary.add(texts.SUMMARY_TOTAL_DESCENT to String.format(Locale.US, "%.0f m", it)) }
        }

        // Kalorie
        if (isRec(WorkoutSensor.CALORIES_SUM)) {
            lastPoint.calorieSum?.let { summary.add(texts.SUMMARY_CALORIES to String.format(Locale.US, "%.0f kcal", it)) }
        }
    }

    return summary
}
