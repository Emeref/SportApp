package com.example.sportapp

import java.util.Locale

object TextsWearDE : WearTexts {
    // Main Menu
    override val MENU_SPORT = "Sport"
    override val MENU_STATISTICS = "Statistiken"
    override val MENU_SETTINGS = "Einstellungen"
    override val APP_LOGO_DESC = "SportApp-Logo"

    // Choose Sport
    override val CHOOSE_SPORT_TITLE = "Sport wählen"
    override val CHOOSE_SPORT_NO_DEFINITIONS = "Keine Aktivitätsdefinitionen. Definiere sie in der Smartphone-App."
    override val CHOOSE_SPORT_DEFAULT_NAME = "Standardaktivität"

    // Statistics
    override val STATS_NO_WIDGETS = "Keine Felder ausgewählt"
    override val STATS_PERIOD_TODAY = "Heute"
    override val STATS_PERIOD_7_DAYS = "Letzte 7 Tage"
    override val STATS_PERIOD_30_DAYS = "Letzte 30 Tage"
    override val STATS_PERIOD_YEAR = "Letztes Jahr"
    override fun statsPeriodCustom(days: Int) = if (days == 1) "Letzter Tag" else "Letzte $days Tage"

    override val STATS_WIDGET_COUNT = "Anzahl der Aktivitäten"
    override val STATS_WIDGET_DISTANCE_GPS = "Distanz (GPS)"
    override val STATS_WIDGET_STEPS_ALL = "Gesamtschritte"
    override val STATS_WIDGET_CALORIES = "Verbrannte Kalorien"
    override val STATS_WIDGET_DISTANCE_STEPS = "Distanz (Schritte)"
    override val STATS_WIDGET_ASCENT = "Höhenmeter aufwärts"
    override val STATS_WIDGET_DESCENT = "Höhenmeter abwärts"

    // Workout Ready
    override val WORKOUT_READY_START = "Start"
    override val WORKOUT_READY_BACK = "Zurück"

    // Settings
    override val SETTINGS_TITLE = "Einstellungen"
    override val SETTINGS_HEALTH_DATA = "Gesundheitsdaten"
    override val SETTINGS_SCREEN = "Bildschirm"
    override val SETTINGS_SCREEN_ALWAYS_ON = "Immer an"
    override val SETTINGS_SCREEN_AMBIENT = "Ambient-Modus"
    override val SETTINGS_SCREEN_AUTO = "Automatik-Modus"
    override val SETTINGS_CLOCK_COLOR = "Uhrzeitfarbe"
    override val SETTINGS_SCREEN_BEHAVIOR_TITLE = "Bildschirmverhalten"
    override val SETTINGS_LANGUAGE = "Sprache"
    override val SETTINGS_LANGUAGE_SELECTION_TITLE = "Sprache wählen"

    // Colors
    override val COLOR_RED = "Rot"
    override val COLOR_WHITE = "Weiß"
    override val COLOR_GREEN = "Grün"
    override val COLOR_YELLOW = "Gelb"
    override val COLOR_BLUE = "Blau"
    override val COLOR_BLACK = "Schwarz"
    override val COLOR_NONE = "Keine"
    override val COLOR_CUSTOM = "Benutzerdefiniert"

    // Health Data
    override val HEALTH_GENDER = "Geschlecht"
    override val HEALTH_AGE = "Alter"
    override val HEALTH_WEIGHT = "Gewicht"
    override val HEALTH_HEIGHT = "Größe"
    override val HEALTH_STEP_LENGTH = "Schrittlänge"
    override val HEALTH_RESTING_HR = "Ruhepuls"
    override val HEALTH_MAX_HR = "Maximalpuls"
    override val HEALTH_VO2_MAX = "VO2 Max"
    override val HEALTH_SAVE = "Speichern"
    override val HEALTH_CHOOSE_GENDER = "Geschlecht wählen"
    override val GENDER_MALE = "Mann"
    override val GENDER_FEMALE = "Frau"

    override fun healthAgeValue(age: Int) = if (age == 1) "1 Jahr" else "$age Jahre"
    override fun healthWeightValue(weight: Double) = if (weight == weight.toInt().toDouble()) "${weight.toInt()} kg" else String.format(Locale.US, "%.1f kg", weight)
    override fun healthHeightValue(height: Double) = if (height == height.toInt().toDouble()) "${height.toInt()} cm" else String.format(Locale.US, "%.1f cm", height)
    override fun healthStepLengthValue(length: Int) = "$length cm"
    override fun healthHRValue(hr: Int) = "$hr BPM"
    override fun healthVO2MaxValue(vo2: Double?) = vo2?.let { String.format(Locale.US, "%.1f", it) } ?: "--"

    // Units
    override val UNIT_YEARS = "Jahre"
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
    override val WORKOUT_ERROR_CONFIG = "Konfigurationsfehler"
    override val WORKOUT_LABEL_TIMER = "TRAININGSZEIT"
    override val WORKOUT_LABEL_STEPS = "Schritte"
    override val WORKOUT_LABEL_DISTANCE = "Distanz"
    override val WORKOUT_LABEL_SPEED = "Geschwindigkeit"
    override val WORKOUT_LABEL_HR = "Puls"
    override val WORKOUT_LABEL_PRESSURE = "Druck"
    override val WORKOUT_LABEL_ALTITUDE = "Höhe"

    // Sensors Names (for WorkoutDefinition)
    override val SENSOR_HEART_RATE = "Herzfrequenz"
    override val SENSOR_CALORIES_SUM = "Verbrannte Kalorien"
    override val SENSOR_CALORIES_MIN = "Kalorien pro Minute"
    override val SENSOR_STEPS = "Schritte"
    override val SENSOR_STEPS_MIN = "Schrittfrequenz (Schr./Min)"
    override val SENSOR_DISTANCE_STEPS = "Distanz (Schritte)"
    override val SENSOR_SPEED_GPS = "Geschwindigkeit"
    override val SENSOR_SPEED_STEPS = "Geschwindigkeit (Schritte)"
    override val SENSOR_DISTANCE_GPS = "Distanz"
    override val SENSOR_ALTITUDE = "Höhe"
    override val SENSOR_TOTAL_ASCENT = "Gesamtaufstieg"
    override val SENSOR_TOTAL_DESCENT = "Gesamtabstieg"
    override val SENSOR_PRESSURE = "Luftdruck"
    override val SENSOR_MAP = "Standortdaten"

    // Workout Controls
    override val WORKOUT_RESUME = "Fortsetzen"
    override val WORKOUT_PAUSE = "Pause"
    override val WORKOUT_FINISH = "Beenden"
    override val WORKOUT_START = "Start"
    override val WORKOUT_STOP = "Stopp"
    override val WORKOUT_READY_MSG = "DynamicWorkoutScreen verwenden"

    // Summary
    override val SUMMARY_TITLE = "ZUSAMMENFASSUNG"
    override val SUMMARY_CONFIRM_DESC = "Bestätigen"
    override val SUMMARY_DURATION = "Dauer"
    override val SUMMARY_AVG_HR = "Durchschn. Puls"
    override val SUMMARY_MAX_HR = "Maximalpuls"
    override val SUMMARY_AVG_SPEED = "Durchschn. Geschw."
    override val SUMMARY_MAX_SPEED = "Maximalgeschw."
    override val SUMMARY_AVG_SPEED_STEPS = "Durchschn. Geschw. (Schritte)"
    override val SUMMARY_MAX_SPEED_STEPS = "Maximalgeschw. (Schritte)"
    override val SUMMARY_DISTANCE = "Distanz"
    override val SUMMARY_DISTANCE_STEPS = "Distanz (Schritte)"
    override val SUMMARY_STEPS = "Schritte"
    override val SUMMARY_TOTAL_ASCENT = "Gesamtaufstieg"
    override val SUMMARY_TOTAL_DESCENT = "Gesamtabstieg"
    override val SUMMARY_CALORIES = "Kalorien"

    // General
    override val GEN_ACTIVITY = "Aktivität"
    override val VAL_EMPTY = "--"

    // Complication / Tile
    override val COMP_MON = "Mo"
    override val COMP_TUE = "Di"
    override val COMP_WED = "Mi"
    override val COMP_THU = "Do"
    override val COMP_FRI = "Fr"
    override val COMP_SAT = "Sa"
    override val COMP_SUN = "So"

    override val COMP_MONDAY = "Montag"
    override val COMP_TUESDAY = "Dienstag"
    override val COMP_WEDNESDAY = "Mittwoch"
    override val COMP_THURSDAY = "Donnerstag"
    override val COMP_FRIDAY = "Freitag"
    override val COMP_SATURDAY = "Samstag"
    override val COMP_SUNDAY = "Sonntag"

    override val TILE_HELLO = "Hallo!"

    //Stats page
    override val STATS_WIDGET_MAX_SPEED = "Höchstgeschwindigkeit"
    override val STATS_WIDGET_MAX_ALTITUDE = "Maximale Höhe"
    override val STATS_WIDGET_MAX_ELEVATION_GAIN = "Höchster Höhengewinn"
    override val STATS_WIDGET_MAX_DISTANCE = "Größte Distanz"
    override val STATS_WIDGET_MAX_DURATION = "Längste Dauer"
    override val STATS_WIDGET_MAX_CALORIES = "Meiste Kalorien"
    override val STATS_WIDGET_MAX_AVG_CADENCE = "Höchste durchschn. Schrittfrequenz"
    override val STATS_WIDGET_MAX_AVG_SPEED = "Höchste durchschn. Geschw."
    override val RECOVERY_PAUSED_TITLE = "Pausiertes Training"
    override val RECOVERY_PAUSED_SUBTITLE = "Fortsetzen oder beenden und speichern?"

    // Permissions
    override val PERM_DENIED_TITLE = "Fehlende Berechtigungen"
    override val PERM_DENIED_DESC = "Erforderlich für Sensoren"
    override val PERM_REQUEST_BTN = "Erteilen"
    override val PERM_OPEN_SETTINGS = "Einstellungen"
    override val PERM_CONTINUE_WITHOUT = "Ohne fortfahren"
    override val PERM_LABEL_LOCATION = "GPS"
    override val PERM_LABEL_BODY_SENSORS = "Puls"
    override val PERM_LABEL_ACTIVITY_RECOGNITION = "Schritte"
    override val SETTINGS_VERSION = "Version"
}