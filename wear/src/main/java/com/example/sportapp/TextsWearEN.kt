package com.example.sportapp

import java.util.Locale

object TextsWearEN : WearTexts {
    // Main Menu
    override val MENU_SPORT = "Sport"
    override val MENU_STATISTICS = "Statistics"
    override val MENU_SETTINGS = "Settings"
    override val APP_LOGO_DESC = "SportApp Logo"

    // Choose Sport
    override val CHOOSE_SPORT_TITLE = "Choose sport"
    override val CHOOSE_SPORT_NO_DEFINITIONS = "No activity definitions. Define them in the phone app."
    override val CHOOSE_SPORT_DEFAULT_NAME = "Standard activity"

    // Statistics
    override val STATS_NO_WIDGETS = "No fields selected"
    override val STATS_PERIOD_TODAY = "Today"
    override val STATS_PERIOD_7_DAYS = "Last 7 days"
    override val STATS_PERIOD_30_DAYS = "Last 30 days"
    override val STATS_PERIOD_YEAR = "Last year"
    override fun statsPeriodCustom(days: Int) = if (days == 1) "Last 1 day" else "Last $days days"

    override val STATS_WIDGET_COUNT = "Activity count"
    override val STATS_WIDGET_DISTANCE_GPS = "Distance (GPS)"
    override val STATS_WIDGET_STEPS_ALL = "Total steps"
    override val STATS_WIDGET_CALORIES = "Calories burned"
    override val STATS_WIDGET_DISTANCE_STEPS = "Distance (steps)"
    override val STATS_WIDGET_ASCENT = "Total ascent"
    override val STATS_WIDGET_DESCENT = "Total descent"

    // Workout Ready
    override val WORKOUT_READY_START = "Start"
    override val WORKOUT_READY_BACK = "Back"

    // Settings
    override val SETTINGS_TITLE = "Settings"
    override val SETTINGS_HEALTH_DATA = "Health data"
    override val SETTINGS_SCREEN = "Screen"
    override val SETTINGS_SCREEN_ALWAYS_ON = "Always on"
    override val SETTINGS_SCREEN_AMBIENT = "Ambient mode"
    override val SETTINGS_SCREEN_AUTO = "Auto mode"
    override val SETTINGS_CLOCK_COLOR = "Clock color"
    override val SETTINGS_SCREEN_BEHAVIOR_TITLE = "Screen behavior"
    override val SETTINGS_LANGUAGE = "Language"
    override val SETTINGS_LANGUAGE_SELECTION_TITLE = "Select language"

    // Colors
    override val COLOR_RED = "Red"
    override val COLOR_WHITE = "White"
    override val COLOR_GREEN = "Green"
    override val COLOR_YELLOW = "Yellow"
    override val COLOR_BLUE = "Blue"
    override val COLOR_BLACK = "Black"
    override val COLOR_NONE = "None"
    override val COLOR_CUSTOM = "Custom"

    // Health Data
    override val HEALTH_GENDER = "Gender"
    override val HEALTH_AGE = "Age"
    override val HEALTH_WEIGHT = "Weight"
    override val HEALTH_HEIGHT = "Height"
    override val HEALTH_STEP_LENGTH = "Step length"
    override val HEALTH_RESTING_HR = "Resting HR"
    override val HEALTH_MAX_HR = "Max HR"
    override val HEALTH_VO2_MAX = "VO2 Max"
    override val HEALTH_SAVE = "Save"
    override val HEALTH_CHOOSE_GENDER = "Select gender"
    override val GENDER_MALE = "Male"
    override val GENDER_FEMALE = "Female"

    override fun healthAgeValue(age: Int) = if (age == 1) "1 year" else "$age years"
    override fun healthWeightValue(weight: Double) = if (weight == weight.toInt().toDouble()) "${weight.toInt()} kg" else String.format(Locale.US, "%.1f kg", weight)
    override fun healthHeightValue(height: Double) = if (height == height.toInt().toDouble()) "${height.toInt()} cm" else String.format(Locale.US, "%.1f cm", height)
    override fun healthStepLengthValue(length: Int) = "$length cm"
    override fun healthHRValue(hr: Int) = "$hr BPM"
    override fun healthVO2MaxValue(vo2: Double?) = vo2?.let { String.format(Locale.US, "%.1f", it) } ?: "--"

    // Units
    override val UNIT_YEARS = "years"
    override val UNIT_KG = "kg"
    override val UNIT_CM = "cm"
    override val UNIT_BPM = "BPM"
    override val UNIT_M = "m"
    override val UNIT_KM = "km"
    override val UNIT_KMH = "km/h"
    override val UNIT_KCAL = "kcal"
    override val UNIT_HPA = "hPa"
    override val UNIT_VO2_MAX = "ml/kg/min"

    // Workout Data / Labels
    override val WORKOUT_ERROR_CONFIG = "Config error"
    override val WORKOUT_LABEL_TIMER = "WORKOUT TIME"
    override val WORKOUT_LABEL_STEPS = "Steps"
    override val WORKOUT_LABEL_DISTANCE = "Distance"
    override val WORKOUT_LABEL_SPEED = "Speed"
    override val WORKOUT_LABEL_HR = "Heart rate"
    override val WORKOUT_LABEL_PRESSURE = "Pressure"
    override val WORKOUT_LABEL_ALTITUDE = "Altitude"

    // Sensors Names (for WorkoutDefinition)
    override val SENSOR_HEART_RATE = "Heart rate"
    override val SENSOR_CALORIES_SUM = "Calories burned"
    override val SENSOR_CALORIES_MIN = "Calories per minute"
    override val SENSOR_STEPS = "Steps"
    override val SENSOR_STEPS_MIN = "Cadence (steps/min)"
    override val SENSOR_DISTANCE_STEPS = "Distance (steps)"
    override val SENSOR_SPEED_GPS = "Speed"
    override val SENSOR_SPEED_STEPS = "Speed (steps)"
    override val SENSOR_DISTANCE_GPS = "Distance"
    override val SENSOR_ALTITUDE = "Altitude"
    override val SENSOR_TOTAL_ASCENT = "Total ascent"
    override val SENSOR_TOTAL_DESCENT = "Total descent"
    override val SENSOR_PRESSURE = "Atm. pressure"
    override val SENSOR_MAP = "Location data"

    // Workout Controls
    override val WORKOUT_RESUME = "Resume"
    override val WORKOUT_PAUSE = "Pause"
    override val WORKOUT_FINISH = "Finish"
    override val WORKOUT_START = "Start"
    override val WORKOUT_STOP = "Stop"
    override val WORKOUT_READY_MSG = "Use DynamicWorkoutScreen"

    // Summary
    override val SUMMARY_TITLE = "SUMMARY"
    override val SUMMARY_CONFIRM_DESC = "Confirm"
    override val SUMMARY_DURATION = "Duration"
    override val SUMMARY_AVG_HR = "Avg heart rate"
    override val SUMMARY_MAX_HR = "Max heart rate"
    override val SUMMARY_AVG_SPEED = "Avg speed"
    override val SUMMARY_MAX_SPEED = "Max speed"
    override val SUMMARY_AVG_SPEED_STEPS = "Avg speed (steps)"
    override val SUMMARY_MAX_SPEED_STEPS = "Max speed (steps)"
    override val SUMMARY_DISTANCE = "Distance"
    override val SUMMARY_DISTANCE_STEPS = "Distance (steps)"
    override val SUMMARY_STEPS = "Steps"
    override val SUMMARY_TOTAL_ASCENT = "Total ascent"
    override val SUMMARY_TOTAL_DESCENT = "Total descent"
    override val SUMMARY_CALORIES = "Calories"

    // General
    override val GEN_ACTIVITY = "Activity"
    override val VAL_EMPTY = "--"

    // Complication / Tile
    override val COMP_MON = "Mon"
    override val COMP_TUE = "Tue"
    override val COMP_WED = "Wed"
    override val COMP_THU = "Thu"
    override val COMP_FRI = "Fri"
    override val COMP_SAT = "Sat"
    override val COMP_SUN = "Sun"

    override val COMP_MONDAY = "Monday"
    override val COMP_TUESDAY = "Tuesday"
    override val COMP_WEDNESDAY = "Wednesday"
    override val COMP_THURSDAY = "Thursday"
    override val COMP_FRIDAY = "Friday"
    override val COMP_SATURDAY = "Saturday"
    override val COMP_SUNDAY = "Sunday"

    override val TILE_HELLO = "Hello!"

    //Stats page
    override val STATS_WIDGET_MAX_SPEED = "Max speed"
    override val STATS_WIDGET_MAX_ALTITUDE = "Max altitude"
    override val STATS_WIDGET_MAX_ELEVATION_GAIN = "Max elevation gain"
    override val STATS_WIDGET_MAX_DISTANCE = "Max distance"
    override val STATS_WIDGET_MAX_DURATION = "Max duration"
    override val STATS_WIDGET_MAX_CALORIES = "Max calories burned"
    override val STATS_WIDGET_MAX_AVG_CADENCE = "Max avg cadence"
    override val STATS_WIDGET_MAX_AVG_SPEED = "Max avg speed"
    override val RECOVERY_PAUSED_TITLE = "Paused workout"
    override val RECOVERY_PAUSED_SUBTITLE = "Resume or finish and save?"

    // Permissions
    override val PERM_DENIED_TITLE = "Missing permissions"
    override val PERM_DENIED_DESC = "Required for sensors"
    override val PERM_REQUEST_BTN = "Grant permissions"
    override val PERM_OPEN_SETTINGS = "Settings"
    override val PERM_CONTINUE_WITHOUT = "Continue anyway"
    override val PERM_LABEL_LOCATION = "GPS"
    override val PERM_LABEL_BODY_SENSORS = "Heart rate"
    override val PERM_LABEL_ACTIVITY_RECOGNITION = "Steps"
    override val SETTINGS_VERSION = "Version"
}