package com.example.sportapp.data.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.sportapp.MobileTexts
import com.example.sportapp.TextsMobilePL
import com.google.gson.annotations.SerializedName

enum class WorkoutSensor(val id: String, val getLabel: (MobileTexts) -> String) {
    HEART_RATE("bpm", { it.SENSOR_HEART_RATE }),
    CALORIES_SUM("calorieSum", { it.SENSOR_CALORIES_SUM }),
    CALORIES_PER_MINUTE("calorieMin", { it.SENSOR_CALORIES_MIN }),
    STEPS("steps", { it.SENSOR_STEPS }),
    STEPS_PER_MINUTE("stepsMin", { it.SENSOR_STEPS_MIN }),
    DISTANCE_STEPS("distanceSteps", { it.SENSOR_DISTANCE_STEPS }),
    SPEED_GPS("speedGps", { it.SENSOR_SPEED_GPS }),
    SPEED_STEPS("speedSteps", { it.SENSOR_SPEED_STEPS }),
    DISTANCE_GPS("distanceGps", { it.SENSOR_DISTANCE_GPS }),
    ALTITUDE("altitude", { it.SENSOR_ALTITUDE }),
    TOTAL_ASCENT("totalAscent", { it.SENSOR_TOTAL_ASCENT }),
    TOTAL_DESCENT("totalDescent", { it.SENSOR_TOTAL_DESCENT }),
    PRESSURE("pressure", { it.SENSOR_PRESSURE }),
    MAP("map", { it.SENSOR_MAP });

    fun label(texts: MobileTexts): String = getLabel(texts)

    @Deprecated("Use label(texts)", ReplaceWith("label(texts)"))
    val label: String
        get() = getLabel(TextsMobilePL)
}

fun isDefaultActivityName(name: String?): Boolean {
    if (name == null) return false
    return name in setOf(
        "Standardowa aktywność",
        "Standard activity",
        "Activité standard",
        "Atividade padrão",
        "Standardaktivität",
        "Actividad estándar",
        "Attività standard"
    )
}

fun getLocalizedActivityName(name: String?, texts: MobileTexts): String {
    if (name == null) return ""
    return if (isDefaultActivityName(name)) texts.DEF_STANDARD_ACTIVITY else name
}

@Keep
data class SensorConfig(
    val sensorId: String,
    val isVisible: Boolean,
    val isRecording: Boolean
)

@Keep
@Entity(tableName = "workout_definitions")
data class WorkoutDefinition(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val iconName: String,
    val sensors: List<SensorConfig>,
    val baseType: String,
    val isDefault: Boolean = false,
    val sortOrder: Int = 0,
    val displayOrder: Int = 0,
    val autoLapDistance: Double? = null,
    @ColumnInfo(defaultValue = "0")
    @SerializedName("isIndoor")
    val isIndoor: Boolean = false
)
