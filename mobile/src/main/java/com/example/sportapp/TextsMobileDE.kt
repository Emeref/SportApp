package com.example.sportapp

import java.util.Calendar
import java.util.Locale

object TextsMobileDE : MobileTexts {
    // Navigation
    override val NAV_HOME = "Start"
    override val NAV_STATS = "Statistiken"
    override val NAV_ACTIVITIES = "Aktivitäten"
    override val NAV_SETTINGS = "Einstellungen"

    // Home Screen
    override val HOME_TITLE = "SportApp"
    override val HOME_NO_WIDGETS = "Keine Widgets ausgewählt"
    override val HOME_ADD_WIDGETS = "Widgets hinzufügen"
    override val HOME_LAST_ACTIVITY = "Letzte Aktivität"
    override val HOME_ACTIVITY_COUNT = "Anzahl der Aktivitäten"
    override val HOME_SYNC = "Synchronisieren"
    override val HOME_OPTIONS = "Optionen"
    override val HOME_GENERAL_STATS = "Allgemeine Statistiken"
    override val HOME_WORKOUT_DETAILS = "Trainingsdetails"
    override val HOME_LOGO_DESC = "App-Logo"
    override val HOME_SECRET_TITLE = "Schön, dass du klickst, aber hier gibt es nichts"
    override val HOME_CLOSE = "Schließen"
    override val HOME_START_LIVE = "Live-Tracking starten"
    override val HOME_ACTIVE_WORKOUT = "Aktivität läuft"
    override val HOME_RESUME_TRACKING = "Aktivität verfolgen"

    override fun homeResultsToday() = "Heutige Ergebnisse:"
    override fun homeResultsWeek() = "Ergebnisse der Woche:"
    override fun homeResultsMonth(): String {
        val monthName = Calendar.getInstance().getDisplayName(Calendar.MONTH, Calendar.LONG, Locale("de", "DE"))
        return "Ergebnisse im $monthName:"
    }
    override fun homeResultsYear() = "Ergebnisse aus diesem Jahr:"
    override fun homeResultsCustom(days: Int) = if (days == 1) "Ergebnisse vom letzten Tag:" else "Ergebnisse der letzten $days Tage:"

    // Settings Screen
    override val SETTINGS_TITLE = "Einstellungen"
    override val SETTINGS_GENERAL = "Allgemein"
    override val SETTINGS_THEME = "App-Design"
    override val SETTINGS_THEME_SYSTEM = "System"
    override val SETTINGS_THEME_LIGHT = "Hell"
    override val SETTINGS_THEME_DARK = "Dunkel"
    override val SETTINGS_LANGUAGE = "Sprache"
    override val SETTINGS_LANGUAGE_TITLE = "Sprache wählen"
    override val SETTINGS_HEALTH_DATA = "Gesundheitsdaten & HF"
    override val SETTINGS_HEALTH_DATA_DESC = "Alter, Gewicht, Max. HF und Zonen"
    override val SETTINGS_DEFINITIONS = "Aktivitätsdefinitionen"
    override val SETTINGS_DEFINITIONS_DESC = "Sportliste und Sensoren verwalten"
    override val SETTINGS_WIDGETS_HOME = "Startbildschirm-Widgets"
    override val SETTINGS_WIDGETS_HOME_TITLE = "Startansicht"
    override val SETTINGS_WIDGETS_HOME_DESC = "Wählen und Reihenfolge festlegen"
    override val SETTINGS_WIDGETS_WATCH = "Statistiken auf der Uhr"
    override val SETTINGS_WIDGETS_WATCH_TITLE = "Statistikfelder"
    override val SETTINGS_WIDGETS_WATCH_DESC = "Wählen und Reihenfolge auf der Uhr festlegen"
    override val SETTINGS_SAVE = "Speichern"
    override val SETTINGS_CANCEL = "Abbrechen"
    override val SETTINGS_CLOSE = "Schließen"
    override val SETTINGS_PERIOD = "Standardzeitraum"
    override val SETTINGS_PERIOD_HOME_DESC = "Für welchen Zeitraum Widgets anzeigen?"
    override val SETTINGS_PERIOD_WATCH_DESC = "Statistiken aus welchem Zeitraum?"
    override val SETTINGS_CUSTOM_DAYS_LABEL = "Anzahl der Tage"
    override val SETTINGS_WATCH_STATS_DAYS_LABEL = "Statistiken für wie viele Tage anzeigen?"
    override val SETTINGS_CUSTOM_DAYS_DESC = "Anzahl der Tage für Zeitraum 'Andere'"
    override val SETTINGS_WATCH_STATS_DAYS_DESC = "Anzahl der Statistiktage auf der Uhr"
    override val SETTINGS_INTEGRATION = "Integration"
    override val SETTINGS_SYNC = "Synchronisation"
    override val SETTINGS_STRAVA = "Strava"
    override val SETTINGS_STRAVA_DESC = "Synchronisiere deine Trainings mit Strava"
    override val SETTINGS_GOOGLE_DRIVE = "Google Drive"
    override val SETTINGS_GOOGLE_DRIVE_DESC = "Verlauf und Zusammenfassungen speichern (Demnächst)"
    override val SETTINGS_APPEARANCE = "Aussehen"
    override val SETTINGS_MY_PROFILE = "Mein Profil"
    override val LANG_PL = "Polnisch"
    override val LANG_EN = "Englisch"

    // Health Connect Strings
    override val SETTINGS_HC_TITLE = "Health Connect"
    override val SETTINGS_HC_MANAGE_PERMISSIONS = "Health Connect-Berechtigungen verwalten"
    override val SETTINGS_HC_STATUS = "Health Connect-Status"
    override val HC_STATUS_AVAILABLE = "Verfügbar"
    override val HC_STATUS_UNAVAILABLE = "Nicht verfügbar"
    override val HC_STATUS_NOT_INSTALLED = "Nicht installiert"
    override val HC_INSTALL = "Installieren"
    override val HC_SYNC_HEALTH_DATA = "Mit Health Connect synchronisieren"
    override val HC_SYNC_WORKOUTS = "Trainings von Health Connect importieren"
    override val HC_SYNC_CONFIRM_TITLE = "Datensynchronisation"
    override val HC_SYNC_CONFIRM_DESC = "Möchtest du dein Profil mit den in Health Connect gefundenen Daten aktualisieren?"
    override val HC_SYNC_SUCCESS = "Synchronisation erfolgreich"
    override val HC_SYNC_ERROR = "Synchronisationsfehler"
    override val HC_SYNC_NO_DATA = "Keine neuen Daten gefunden"
    override val HC_IMPORT_SELECT_FIELDS_TITLE = "Zu importierende Daten wählen"
    override fun hcSyncPreview(weight: String?, height: String?, vo2max: String?): String {
        val parts = mutableListOf<String>()
        weight?.let { parts.add("Gewicht $it kg") }
        height?.let { parts.add("Größe $it cm") }
        vo2max?.let { parts.add("VO2Max $it ml/kg/min") }
        return "In Health Connect gefunden: ${parts.joinToString(", ")} – aktualisieren?"
    }

    // Stage 3 - Import Workouts
    override val HC_IMPORT_TITLE = "Trainings importieren"
    override val HC_IMPORT_ALREADY_IMPORTED = "Bereits importiert"
    override val HC_IMPORT_EMPTY = "Keine Trainings in Health Connect aus der letzten Woche gefunden."
    override val HC_IMPORT_CONFIRM_DESC_PLURAL = "Möchtest du die ausgewählten Trainings wirklich importieren?"
    override val HC_IMPORT_SELECT_ALL = "Alle auswählen"
    override fun hcImportSelected(count: Int) = "Ausgewählte importieren ($count)"
    override fun hcImportConfirmDesc(count: Int) = if (count == 1) "Möchtest du 1 Training importieren?" else "Möchtest du $count Trainings importieren?"
    override fun hcImportProgress(current: Int, total: Int) = "Importiere $current/$total Trainings..."

    // Stage 5 - Export
    override val HC_EXPORT_TO = "Nach Health Connect exportieren"
    override val HC_EXPORTED_ON = "Mit Health Connect synchronisiert"
    override val HC_EXPORT_SUCCESS = "Export erfolgreich abgeschlossen"
    override val HC_EXPORT_ERROR = "Exportfehler: "
    override val HC_EXPORT_PERMISSION_DENIED = "Keine Schreibberechtigung für Health Connect"
    override val SETTINGS_HC_AUTO_EXPORT = "Automatischer Export"
    override val SETTINGS_HC_AUTO_EXPORT_DESC = "Neue Trainings automatisch nach Health Connect exportieren"

    // Stage 6 - Sync Status
    override val SYNC_STATUS_TITLE = "HC-Synchronisationsstatus"
    override val SYNC_LAST_HEALTH = "Letzte Gesundheitssynchronisation"
    override val SYNC_LAST_WORKOUT = "Letzte Trainingssynchronisation"
    override val SYNC_UNSYNCED_COUNT = "Nicht synchronisierte Datensätze"
    override val SYNC_NOW = "Jetzt synchronisieren"
    override val SYNC_HISTORY_TITLE = "Synchronisationsverlauf"
    override val SYNC_TYPE_IMPORT = "Import"
    override val SYNC_TYPE_EXPORT = "Export"
    override val SYNC_NEVER = "Nie"
    override val SYNC_CONFLICT_POLICY = "Konfliktrichtlinie"
    override val SYNC_CONFLICT_NEWER = "Neuerer gewinnt"
    override val SYNC_CONFLICT_LOCAL = "Lokale gewinnen"
    override val SYNC_CONFLICT_HC = "Health Connect gewinnt"

    // Health Connect Permissions Dialog
    override val HC_PERMISSIONS_DIALOG_TITLE = "Erforderliche Berechtigungen"
    override val HC_PERMISSIONS_DIALOG_DESC = "Schreibberechtigungen sind erforderlich, um Trainings nach Health Connect zu exportieren. Du kannst diese in den Systemeinstellungen erteilen."
    override val HC_OPEN_SETTINGS = "Einstellungen öffnen"

    // Health Data Screen
    override val HEALTH_TITLE = "Gesundheitsdaten"
    override val HEALTH_GENDER = "Geschlecht"
    override val HEALTH_GENDER_MALE = "Mann"
    override val HEALTH_GENDER_FEMALE = "Frau"
    override val HEALTH_AGE = "Alter"
    override val HEALTH_WEIGHT = "Gewicht"
    override val HEALTH_WEIGHT_KG = "Gewicht (kg)"
    override val HEALTH_HEIGHT = "Größe"
    override val HEALTH_HEIGHT_CM = "Größe (cm)"
    override val HEALTH_RESTING_HR = "Ruhepuls"
    override val HEALTH_MAX_HR = "Maximalpuls"
    override val HEALTH_MAX_HR_DESC = "Z. B. 220 − Alter (für Herzfrequenzzonen)"
    override val HEALTH_STEP_LENGTH = "Schrittlänge"
    override val HEALTH_STEP_LENGTH_CM = "Schrittlänge (cm)"
    override val HEALTH_VO2_MAX = "VO2 Max"

    // Activity List
    override val ACTIVITY_LIST_TITLE = "Aktivitätsliste"
    override val ACTIVITY_EMPTY = "Keine Aktivitäten"
    override val ACTIVITY_DELETE_CONFIRM = "Möchtest du die ausgewählten Aktivitäten wirklich dauerhaft aus der Datenbank löschen?"
    override val ACTIVITY_COMPARE = "Vergleichen"
    override val ACTIVITY_TRIM = "Zuschneiden"
    override val ACTIVITY_DETAIL = "Details"
    override val ACTIVITY_EDIT = "Bearbeiten"
    override val ACTIVITY_IMPORT_GPX = "Aktivität importieren (GPX/SAE)"
    override val ACTIVITY_EXPORT_GPX = "GPX exportieren"
    override val ACTIVITY_CHART_SETTINGS = "Diagramm-Einstellungen"
    override val ACTIVITY_FILTERS = "Filter"
    override val ACTIVITY_ALL_TYPES = "Alle Typen"
    override val ACTIVITY_FROM = "Von"
    override val ACTIVITY_TO = "Bis"
    override val ACTIVITY_TYPE = "Typ"
    override val ACTIVITY_DATE = "Datum"
    override val ACTIVITY_DURATION = "Dauer"
    override val ACTIVITY_CALORIES = "Kalorien"
    override val ACTIVITY_DISTANCE_GPS = "Distanz (GPS)"
    override val ACTIVITY_DISTANCE_STEPS = "Distanz (Schritte)"
    override val ACTIVITY_DELETE = "Löschen"
    override val ACTIVITY_IMPORT_SELECT_TYPE = "Aktivitätstyp wählen"
    override val ACTIVITY_IMPORT_SELECT_DESC = "Wähle den Trainingstyp für die importierte GPX-Datei:"
    override val ACTIVITY_IMPORT_WARNING = "Warnung"
    override val ACTIVITY_IMPORT_CONTINUE = "Fortfahren"
    override val ACTIVITY_IMPORT_PROGRESS = "Daten werden importiert..."
    override val ACTIVITY_EXPORT_ERROR = "Exportfehler"
    override val ACTIVITY_EXPORT_DIALOG_TITLE = "Aktivität exportieren"
    override val STR_STRAVA = "Strava"
    override val STR_HEALTH_CONNECT = "Health Connect"
    override val ACTIVITY_ALREADY_SYNCED = "Synchronisiert"
    override val ACTIVITY_EXPORT = "Exportieren"
    override val ACTIVITY_SHARE_TITLE = "Training(s) teilen"
    override val ACTIVITY_OK = "OK"
    override val ACTIVITY_CONFIRM_DELETE_TITLE = "Aktivitäten löschen"
    override val ACTIVITY_ALL = "Alle"
    override val ACTIVITY_NONE = "Keine"

    // New Export/Import SAE
    override val ACTIVITY_EXPORT_SAE = "SAE exportieren"
    override val ACTIVITY_IMPORT_SAE = "SAE importieren"
    override val ACTIVITY_EXPORT_FORMAT_SELECT = "Exportformat wählen"
    override val ACTIVITY_EXPORT_SAE_DESC = "Das SAE-Format (.sae) ermöglicht ein vollständiges Backup aller Trainingsdaten, einschließlich Indoor-Trainings (ohne GPS)."
    override val ACTIVITY_EXPORT_INCOMPATIBLE_GPX = "Einige ausgewählte Aktivitäten enthalten keine GPS-Daten und können nicht in das GPX-Format exportiert werden."

    // Activity Detail
    override val DETAIL_TITLE = "Aktivitätsdetails"
    override val DETAIL_MAP = "Karte"
    override val DETAIL_CHARTS = "Diagramme"
    override val DETAIL_LAPS = "Runden"
    override val DETAIL_STATISTICS = "Statistiken"
    override val DETAIL_DATA_ERROR_TITLE = "Datenfehler"
    override val DETAIL_ERROR_OK = "OK"
    override val DETAIL_INTERVALS = "Intervalle"
    override fun detailLapsWithDistance(distance: String) = "Intervalle ($distance)"
    override fun detailLapsCount(count: Int) = "Anzahl der Runden: $count"
    override val DETAIL_HEART_RATE = "Puls (bpm)"
    override val DETAIL_HR_ZONES = "Herzfrequenzzonen"
    override val DETAIL_TRAINING_EFFECT = "Trainingseffekt"
    override val DETAIL_TRAINING_EFFECT_DESC = "Dominanter Trainingseffekt"
    override val DETAIL_LAP_NR = "Nr."
    override val DETAIL_LAP_TIME = "Zeit"
    override val DETAIL_LAP_AVG_PACE = "Durchschn. Pace"
    override val DETAIL_LAP_AVG_SPEED = "Durchschn. Geschw."
    override val DETAIL_LAP_MAX_SPEED = "Max. Geschw."
    override val DETAIL_LAP_AVG_HR = "Durchschn. Puls"
    override val DETAIL_LAP_MAX_HR = "Max. Puls"
    override val DETAIL_LAP_ASCENT_DESCENT = "Auf/Ab"
    override val DETAIL_MAP_START = "Start"
    override val DETAIL_MAP_FINISH = "Ziel"
    override val DETAIL_MAP_EXPAND = "Karte vergrößern"
    override val DETAIL_MAP_COLLAPSE = "Karte verkleinern"
    override val DETAIL_EXPAND = "Ausklappen"
    override val DETAIL_COLLAPSE = "Einklappen"
    override val DETAIL_PREDOMINANT_EFFECT = "Dominanter Trainingseffekt"

    // Stats
    override val STATS_TITLE = "Allgemeine Statistiken"
    override val STATS_CHARTS = "Diagramme"
    override val STATS_WIDGETS = "Widgets"
    override val STATS_NO_DATA = "Keine Daten zum Anzeigen von Diagrammen vorhanden."
    override val STATS_TREND_CHARTS = "Trend-Diagramme"
    override val STATS_FILTERS = "Filter"
    override val STATS_ALL_TYPES = "Alle Typen"
    override val STATS_FROM = "Von"
    override val STATS_TO = "Bis"
    override val STATS_NO_WIDGETS = "Keine aktiven Widgets. Aktiviere sie in den Optionen."
    override val STATS_SETTINGS_TITLE = "Einstellungen für allgemeine Statistiken"
    override val STATS_SECTION_WIDGETS = "Bereich: Widgets"
    override val STATS_SECTION_CHARTS = "Bereich: Trend-Diagramme"
    override val STATS_MOVE_UP = "Nach oben verschieben"
    override val STATS_MOVE_DOWN = "Nach unten verschieben"
    override fun chartDistanceGps(km: Boolean) = if (km) "Distanz (GPS) in km" else "Distanz (GPS) in m"
    override fun chartDistanceSteps(km: Boolean) = if (km) "Distanz (Schritte) in km" else "Distanz (Schritte) in m"
    override val CHART_STEPS = "Schritte"

    // Definitions
    override val DEF_TITLE = "Trainingsdefinitionen"
    override val DEF_ADD = "Definition hinzufügen"
    override val DEF_EDIT = "Definition bearbeiten"
    override val DEF_DELETE = "Definition löschen"
    override val DEF_NAME = "Name"
    override val DEF_ICON = "Symbol"
    override val DEF_SENSORS = "Sensoren"
    override val DEF_LIST_TITLE = "Aktivitätsdefinitionen"
    override val DEF_SENSORS_DESC = "Sportliste und Sensoren verwalten"
    override val DEF_RECORDING = "Aufnahme"
    override val DEF_SELECT_ICON = "Symbol wählen"
    override val DEF_SAVE = "Speichern"
    override val DEF_MOVE_UP = "Nach oben verschieben"
    override val DEF_MOVE_DOWN = "Nach unten verschieben"
    override val DEF_DELETE_TITLE = "Aktivität löschen"
    override fun defDeleteConfirm(name: String) = "Möchtest du die Aktivität '$name' wirklich löschen?"
    override val DEF_NEW_ACTIVITY = "Neue Aktivität"
    override val DEF_EDIT_ACTIVITY = "Aktivität bearbeiten"
    override val DEF_NAME_LABEL = "Aktivitätsname"
    override val DEF_NAME_HINT = "Z. B. Laufband"
    override val DEF_AUTO_LAP_LABEL = "Automatische Runde (Meter, optional)"
    override val DEF_WIDGET_IN_ACTIVITY = "Widget in Aktivität"
    override val DEF_VISIBILITY = "Sichtbarkeit"
    override val DEF_RECORD = "Aufnehmen"
    override val DEF_BASE_TYPE = "Basistyp"
    override val DEF_INDOOR_SPORT = "Hallensport"
    override val DEF_INDOOR_SPORT_DESC = "Windstill: feinere Höhenmeter (ab 1,5 m) und Barometer ohne GPS"
    override val DEF_FINISH = "Beenden"
    override val DEF_SELECT_ICON_TITLE = "Symbol wählen"

    // Base Types
    override val DEF_WALKING = "Gehen"
    override val DEF_SPEED_WALKING = "Schnelles Gehen"
    override val DEF_RUNNING = "Laufen"
    override val DEF_TREADMILL_RUNNING = "Laufen auf dem Laufband"
    override val DEF_STAIR_CLIMBING = "Treppensteigen"
    override val DEF_STAIR_CLIMBING_MACHINE = "Stepper"
    override val DEF_CYCLING = "Radfahren"
    override val DEF_CYCLING_STATIONARY = "Heimtrainer"
    override val DEF_MOUNTAIN_BIKING = "Mountainbiken"
    override val DEF_ROAD_BIKING = "Rennradfahren"
    override val DEF_HIKING = "Wandern"
    override val DEF_ROCK_CLIMBING = "Felsklettern"
    override val DEF_BOULDERING = "Bouldern"
    override val DEF_HIIT = "HIIT"
    override val DEF_ELLIPTICAL = "Crosstrainer"
    override val DEF_ROWING_MACHINE = "Rudergerät"
    override val DEF_STRENGTH_TRAINING = "Krafttraining"
    override val DEF_CALISTHENICS = "Calisthenics"
    override val DEF_YOGA = "Yoga"
    override val DEF_PILATES = "Pilates"
    override val DEF_AEROBICS = "Aerobic"
    override val DEF_DANCING = "Tanzen"
    override val DEF_SWIMMING = "Schwimmen"
    override val DEF_SWIMMING_POOL = "Schwimmen (Becken)"
    override val DEF_SWIMMING_OPEN_WATER = "Schwimmen (Freiwasser)"
    override val DEF_KAYAKING = "Kajakfahren"
    override val DEF_PADDLE_BOARDING = "Stand Up Paddling (SUP)"
    override val DEF_SURFING = "Surfen"
    override val DEF_SAILING = "Segeln"
    override val DEF_FOOTBALL = "Fußball"
    override val DEF_BASKETBALL = "Basketball"
    override val DEF_TENNIS = "Tennis"
    override val DEF_SQUASH = "Squash"
    override val DEF_VOLLEYBALL = "Volleyball"
    override val DEF_GOLF = "Golf"
    override val DEF_MARTIAL_ARTS = "Kampfsport"
    override val DEF_SKIING = "Skifahren"
    override val DEF_SNOWBOARDING = "Snowboarden"
    override val DEF_SKATING = "Eislaufen"
    override val DEF_ICE_SKATING = "Eiskunstlauf"

    override val DEF_GYM = "Fitnessstudio"
    override val DEF_BASEBALL = "Baseball"
    override val DEF_SKATEBOARDING = "Skateboarden"
    override val DEF_COMPETITION = "Wettkampf"
    override val DEF_STOPWATCH = "Stoppuhr"
    override val DEF_OTHER = "Andere"
    override val DEF_STANDARD_ACTIVITY = "Standardaktivität"

    // Activity Detail Settings
    override val AD_SETTINGS_LIST_TITLE = "Aktivität zum Ändern wählen"
    override val AD_SETTINGS_EDIT_TITLE = "Einstellungen"
    override val AD_SETTINGS_SECTION_WIDGETS = "Bereich: Widgets"
    override val AD_SETTINGS_SECTION_CHARTS = "Bereich: Diagramme"

    // Heart Rate Math
    override val HR_NO_DATA = "Keine Pulsdaten"
    override val HR_TOO_LITTLE_DATA = "Zu wenig Daten"
    override val HR_BELOW_ZONES = "Puls unter den Zonen"
    override val HR_EFFECT_Z0 = "Niedrige Intensität / Aufwärmen"
    override val HR_EFFECT_Z1 = "Aerobe Basis und Regeneration"
    override val HR_EFFECT_Z2 = "Effektive Fettverbrennung"
    override val HR_EFFECT_Z3 = "Verbesserung der aeroben Kapazität"
    override val HR_EFFECT_Z4 = "Erhöhung der Laktatschwelle"
    override val HR_EFFECT_Z5 = "Anaerobes Training und VO2 Max"
    override val HR_EFFECT_NONE = "Keine dominante Zone"

    // HR Zones Names
    override val ZONE_Z0 = "Aufwärmen"
    override val ZONE_Z1 = "Sehr leicht"
    override val ZONE_Z2 = "Leicht"
    override val ZONE_Z3 = "Moderat"
    override val ZONE_Z4 = "Schwer"
    override val ZONE_Z5 = "Maximal"

    // ViewModels Messages
    override val VM_EXPORT_INITIALIZING = "Export wird initialisiert..."
    override fun vmExportGenerating(name: String, current: Int, total: Int) = "Generiere: $name ($current/$total)"
    override val VM_EXPORT_NO_FILES = "Keine Dateien generiert."
    override val VM_EXPORT_ZIPPING = "In ZIP-Archiv packen..."
    override fun vmExportError(msg: String) = "Fehler beim Export: $msg"
    override val VM_IMPORT_OPEN_ERROR = "Datei konnte nicht geöffnet werden"
    override val VM_IMPORT_DUPLICATE_WARNING = "Mögliches Duplikat erkannt (gleiches Startdatum und Dauer)."
    override val VM_IMPORT_DUPLICATE_WARNING_DESC = "Möchtest du trotzdem fortfahren?"
    override val VM_IMPORT_SUCCESS = "Training erfolgreich importiert."
    override fun vmImportError(msg: String) = "Importfehler: $msg"

    // Gpx Importer
    override val GPX_NO_POINTS = "GPX-Datei enthält keine Wegpunkte."
    override val GPX_WARN_HR = "Datei enthält Pulsdaten, aber die gewählte Aktivität unterstützt diese nicht."
    override val GPX_WARN_ELE = "Datei enthält Höhendaten, aber die gewählte Aktivität unterstützt diese nicht."
    override val GPX_WARN_CADENCE = "Datei enthält Schrittfrequenzdaten, aber die gewählte Aktivität unterstützt diese nicht."

    // Periods
    override val PERIOD_TODAY = "Heute"
    override val PERIOD_WEEK = "Woche"
    override val PERIOD_MONTH = "Monat"
    override val PERIOD_YEAR = "Jahr"
    override val PERIOD_CUSTOM = "Andere"
    override fun periodCustomDays(days: Int) = if (days == 1) "$days Tag" else "$days Tage"

    // Widgets
    override val WIDGET_COUNT = "Anzahl der Aktivitäten"
    override val WIDGET_CALORIES = "Verbrannte Kalorien"
    override val WIDGET_DISTANCE_GPS = "Distanz (GPS)"
    override val WIDGET_DISTANCE_STEPS = "Distanz (Schritte)"
    override val WIDGET_ASCENT = "Gesamtaufstieg"
    override val WIDGET_DESCENT = "Gesamtabstieg"
    override val WIDGET_STEPS = "Schritte"
    override val WIDGET_AVG_BPM = "Durchschn. Puls"
    override val WIDGET_AVG_CADENCE = "Durchschn. Schrittfrequenz"
    override val WIDGET_MAX_SPEED = "Max. Geschw."
    override val WIDGET_MAX_ALTITUDE = "Max. Höhe"
    override val WIDGET_MAX_ELEVATION_GAIN = "Höchster Höhengewinn"
    override val WIDGET_MAX_DISTANCE = "Größte Distanz"
    override val WIDGET_MAX_DURATION = "Längste Zeit"
    override val WIDGET_MAX_CALORIES = "Meiste Kalorien"
    override val WIDGET_MAX_AVG_CADENCE = "Höchste durchschn. Schrittfrequenz"
    override val WIDGET_MAX_AVG_SPEED = "Höchste durchschn. Geschw."
    override val WIDGET_DURATION = "Dauer"
    override val WIDGET_MAX_BPM = "Maximalpuls"
    override val WIDGET_TOTAL_CALORIES = "Verbrannte Kalorien"
    override val WIDGET_MAX_CALORIES_MIN = "Max. Kalorien/Min"
    override val WIDGET_AVG_PACE = "Durchschn. Pace"
    override val WIDGET_AVG_SPEED_GPS = "Durchschn. Geschw. (GPS)"
    override val WIDGET_AVG_SPEED_STEPS = "Durchschn. Geschw. (Schritte)"
    override val WIDGET_MAX_ALTITUDE_DESC = "Max. Höhe"
    override val WIDGET_TOTAL_ASCENT = "Summe der Aufstiege"
    override val WIDGET_TOTAL_DESCENT = "Summe der Abstiege"
    override val WIDGET_AVG_STEP_LENGTH = "Berechnete Schrittlänge"
    override val WIDGET_AVG_CADENCE_DESC = "Durchschn. Schrittfrequenz"
    override val WIDGET_MAX_CADENCE = "Max. Schrittfrequenz"
    override val WIDGET_TOTAL_STEPS = "Anzahl der Schritte"
    override val WIDGET_PRESSURE_START = "Luftdruck (Start)"
    override val WIDGET_PRESSURE_END = "Luftdruck (Ende)"
    override val WIDGET_MAX_PRESSURE = "Max. Luftdruck"
    override val WIDGET_MIN_PRESSURE = "Min. Luftdruck"
    override val WIDGET_BEST_PACE_1KM = "Beste Pace (1km)"
    override val WIDGET_WATCH_ASCENT = "Höhenmeter aufwärts"
    override val WIDGET_WATCH_DESCENT = "Höhenmeter abwärts"

    // Sensors
    override val SENSOR_HEART_RATE = "Puls"
    override val SENSOR_CALORIES_SUM = "Verbrannte Kalorien"
    override val SENSOR_CALORIES_MIN = "Kalorien pro Minute"
    override val SENSOR_STEPS = "Schritte"
    override val SENSOR_STEPS_MIN = "Schrittfrequenz (Schr./Min)"
    override val SENSOR_DISTANCE_STEPS = "Distanz (Schritte)"
    override val SENSOR_SPEED_GPS = "Geschwindigkeit"
    override val SENSOR_SPEED_STEPS = "Geschwindigkeit (Schritte)"
    override val SENSOR_DISTANCE_GPS = "Distanz"
    override val SENSOR_ALTITUDE = "Höhe"
    override val SENSOR_TOTAL_ASCENT = "Summe der Aufstiege"
    override val SENSOR_TOTAL_DESCENT = "Summe der Abstiege"
    override val SENSOR_PRESSURE = "Luftdruck"
    override val SENSOR_MAP = "Standortdaten"
    override val SENSOR_AVG_STEP_LENGTH = "Durchschn. Schrittlänge"

    // Trim Screen
    override val TRIM_TITLE = "Training bearbeiten (Zuschneiden)"
    override val TRIM_CONFIRM_TITLE = "Zuschneiden bestätigen"
    override val TRIM_CONFIRM_DESC = "Möchtest du die Daten außerhalb des gewählten Bereichs wirklich löschen? Diese Daten werden dauerhaft entfernt."
    override val TRIM_SAVE_BTN = "Zuschneiden und speichern"
    override val TRIM_CHART_HR = "Puls-Diagramm"
    override val TRIM_RANGE_TITLE = "Trainingsbereich wählen"
    override val TRIM_PREVIEW_TITLE = "Vorschau neuer Statistiken"
    override val TRIM_NEW_DURATION = "Neue Dauer:"
    override val TRIM_DISTANCE_GPS = "Distanz (GPS):"
    override val TRIM_DISTANCE_STEPS = "Distanz (Schritte):"
    override val TRIM_CALORIES = "Verbrannte Kalorien:"
    override val TRIM_AVG_BPM = "Durchschn. Puls:"
    override val TRIM_START = "Start"
    override val TRIM_END = "Ende"

    // Compare Screen
    override val COMPARE_TITLE = "Aktivitätsvergleich"
    override val COMPARE_VS = "Vergleich:"
    override val COMPARE_HIGHER_IS_BETTER = "Höheres Ergebnis ist besser"
    override val COMPARE_LOWER_IS_BETTER = "Niedrigeres Ergebnis ist besser"

    // Units
    override val UNIT_KCAL = "kcal"
    override val UNIT_M = "m"
    override val UNIT_KM = "km"
    override val UNIT_STEP_MIN = "Schr./Min"
    override val UNIT_KM_H = "km/h"
    override val UNIT_STEPS = "Schritte"
    override val UNIT_HPA = "hPa"
    override val UNIT_MIN_KM = "min/km"
    override val UNIT_M_ASL = "m ü.M."
    override val UNIT_MIN_KM_LABEL = "min/km"
    override val UNIT_BPM = "bpm"
    override val UNIT_KCAL_MIN = "kcal/min"
    override val UNIT_VO2_MAX = "ml/kg/min"

    override fun getWidgetLabel(id: String): String {
        return when (id) {
            "count" -> WIDGET_COUNT
            "calories" -> WIDGET_CALORIES
            "distanceGps" -> WIDGET_DISTANCE_GPS
            "distanceSteps" -> WIDGET_DISTANCE_STEPS
            "ascent" -> WIDGET_ASCENT
            "descent" -> WIDGET_DESCENT
            "steps" -> WIDGET_STEPS
            "avg_cadence" -> WIDGET_AVG_CADENCE
            "max_speed" -> WIDGET_MAX_SPEED
            "max_altitude" -> WIDGET_MAX_ALTITUDE
            "max_elevation_gain" -> WIDGET_MAX_ELEVATION_GAIN
            "max_distance" -> WIDGET_MAX_DISTANCE
            "max_duration" -> WIDGET_MAX_DURATION
            "max_calories" -> WIDGET_MAX_CALORIES
            "max_avg_cadence" -> WIDGET_MAX_AVG_CADENCE
            "max_avg_speed" -> WIDGET_MAX_AVG_SPEED
            "duration" -> WIDGET_DURATION
            "max_bpm" -> WIDGET_MAX_BPM
            "avg_bpm" -> WIDGET_AVG_BPM
            "total_calories" -> WIDGET_TOTAL_CALORIES
            "max_calories_min" -> WIDGET_MAX_CALORIES_MIN
            "avg_pace" -> WIDGET_AVG_PACE
            "avg_speed_gps" -> WIDGET_AVG_SPEED_GPS
            "avg_speed_steps" -> WIDGET_AVG_SPEED_STEPS
            "max_altitude_desc" -> WIDGET_MAX_ALTITUDE_DESC
            "total_ascent" -> WIDGET_TOTAL_ASCENT
            "total_descent" -> WIDGET_TOTAL_DESCENT
            "avg_step_length" -> WIDGET_AVG_STEP_LENGTH
            "avg_cadence_desc" -> WIDGET_AVG_CADENCE_DESC
            "max_cadence" -> WIDGET_MAX_CADENCE
            "total_steps" -> WIDGET_TOTAL_STEPS
            "pressure_start" -> WIDGET_PRESSURE_START
            "pressure_end" -> WIDGET_PRESSURE_END
            "max_pressure" -> WIDGET_MAX_PRESSURE
            "min_pressure" -> WIDGET_MIN_PRESSURE
            "best_pace_1km" -> WIDGET_BEST_PACE_1KM
            "total_distance_gps" -> WIDGET_DISTANCE_GPS
            "total_distance_steps" -> WIDGET_DISTANCE_STEPS
            "maxPressure" -> WIDGET_MAX_PRESSURE
            "minPressure" -> WIDGET_MIN_PRESSURE
            "bestPace1km" -> WIDGET_BEST_PACE_1KM
            else -> getSensorLabel(id)
        }
    }
    override fun getSensorLabel(id: String): String {
        return when (id) {
            "bpm" -> SENSOR_HEART_RATE
            "calorieSum" -> SENSOR_CALORIES_SUM
            "calorieMin" -> SENSOR_CALORIES_MIN
            "kalorie_min" -> SENSOR_CALORIES_MIN
            "calories" -> WIDGET_CALORIES
            "steps" -> SENSOR_STEPS
            "stepsMin" -> SENSOR_STEPS_MIN
            "kroki_min" -> SENSOR_STEPS_MIN
            "distanceSteps" -> SENSOR_DISTANCE_STEPS
            "odl_kroki" -> SENSOR_DISTANCE_STEPS
            "speedGps" -> SENSOR_SPEED_GPS
            "predkosc" -> SENSOR_SPEED_GPS
            "speedSteps" -> SENSOR_SPEED_STEPS
            "predkosc_kroki" -> SENSOR_SPEED_STEPS
            "distanceGps" -> SENSOR_DISTANCE_GPS
            "gps_dystans" -> SENSOR_DISTANCE_GPS
            "altitude" -> SENSOR_ALTITUDE
            "wysokosc" -> SENSOR_ALTITUDE
            "totalAscent" -> SENSOR_TOTAL_ASCENT
            "przewyzszenia_gora" -> SENSOR_TOTAL_ASCENT
            "ascent" -> WIDGET_ASCENT
            "totalDescent" -> SENSOR_TOTAL_DESCENT
            "przewyzszenia_dol" -> SENSOR_TOTAL_DESCENT
            "descent" -> WIDGET_DESCENT
            "pressure" -> SENSOR_PRESSURE
            "map" -> SENSOR_MAP
            "maxPressure" -> WIDGET_MAX_PRESSURE
            "minPressure" -> WIDGET_MIN_PRESSURE
            "bestPace1km" -> WIDGET_BEST_PACE_1KM
            "avg_cadence" -> WIDGET_AVG_CADENCE
            "avg_step_length_over_time" -> SENSOR_AVG_STEP_LENGTH
            else -> id
        }
    }

    // Strava Strings
    override val STRAVA_TITLE = "Synchronisation mit Strava"
    override val STRAVA_CONNECT = "Mit Strava-Konto verbinden"
    override val STRAVA_DISCONNECT = "Strava-Konto trennen"
    override val STRAVA_CONNECTED = "Mit Strava verbunden"
    override val STRAVA_NOT_CONNECTED = "Nicht verbunden"
    override val STRAVA_SYNC_NOW = "Jetzt synchronisieren"
    override val STRAVA_SYNC_SUCCESS = "Training wurde gesendet!"
    override val STRAVA_SYNC_FAILED = "Fehler beim Senden"
    override val STRAVA_SYNCING = "Wird gesendet..."
    override val STRAVA_AUTH_ERROR = "Autorisierungsfehler"
    override val SETTINGS_STRAVA_AUTO_EXPORT = "Automatischer Export"
    override val SETTINGS_STRAVA_AUTO_EXPORT_DESC = "Neue Trainings automatisch an Strava senden"
    override val STRAVA_SYNC_LOG = "Synchronisationsverlauf"
    override val STRAVA_SYNC_LOG_EMPTY = "Kein Synchronisationsverlauf vorhanden"

    // Live Tracking
    override val LIVE_TRACKING_TITLE = "Live-Tracking"
    override val LIVE_TRACKING_SELECT_ACTIVITY = "Aktivität wählen"
    override val LIVE_TRACKING_LOCK = "Sperren"
    override val LIVE_TRACKING_UNLOCK_SWIPE = "Zum Entsperren nach oben wischen"
    override val LIVE_TRACKING_MAP_NORTH = "Norden"
    override val LIVE_TRACKING_MAP_DIRECTION = "Richtung"
    override val LIVE_TRACKING_WAITING_FOR_WATCH = "Warte auf Signal von der Uhr..."
    override val LIVE_TRACKING_FINISHED_TITLE = "Aktivität beendet"
    override val LIVE_TRACKING_FINISHED_DESC = "Aktivität erfolgreich beendet"
    override val LIVE_TRACKING_BTN_FINISH = "Beenden"
    override val LIVE_TRACKING_BTN_VIEW_MAP = "Karte ansehen"
    override val LIVE_TRACKING_PAUSED = "Pause"

    // Errors
    override val ERROR_WEARABLE_NOT_AVAILABLE = "Wearable-Dienste sind auf diesem Gerät nicht verfügbar"
    override val ERROR_NO_WATCH_CONNECTED = "Keine verbundene Uhr gefunden"

    // Map Types
    override val MAP_TYPE_TITLE = "Kartentyp"
    override val MAP_TYPE_NORMAL = "Normal"
    override val MAP_TYPE_SATELLITE = "Satellit"
    override val MAP_TYPE_HYBRID = "Hybrid"
    override val MAP_TYPE_TERRAIN = "Gelände"

    // Support System
    override val SUPPORT_TITLE = "Autor unterstützen"
    override val SUPPORT_DISCLAIMER = "Alle App-Funktionen sind kostenlos. Die Wahl der Stufe ist eine freiwillige Unterstützung des Autors. Das Ändern des Symbols ist der einzige digitale Vorteil."
    override val SUPPORT_LIFETIME_BUY = "Lebenslang"
    override val SUPPORT_MONTHLY_SUB = "Monatlich"
    override val SUPPORT_ICON_CHANGE_NOTICE = "Das Ändern des Symbols kann einige Sekunden dauern oder einen Neustart des Launchers erfordern."

    // FIT / Export
    override val SETTINGS_DEFAULT_EXPORT_FORMAT = "Standard-Exportformat"
    override val SETTINGS_DEFAULT_EXPORT_FORMAT_DESC = "Wähle das Dateiformat für die automatische Synchronisierung mit Strava"
    override val ACTIVITY_EXPORT_FIT = "In .FIT-Datei exportieren"

    // Filters
    override val FILTER_MIN = "Min"
    override val FILTER_MAX = "Max"
    override val FILTER_APPLY = "Filtern"
    override val FILTER_AVG_SPEED_GPS = "Durchschn. Geschw. (GPS)"
    override val FILTER_AVG_SPEED_STEPS = "Durchschn. Geschw. (Schritte)"
    override val FILTER_CALORIES_BURNED = "Verbrannte Kalorien"
    override val FILTER_DISTANCE_GPS = "Distanz (GPS)"
    override val FILTER_DISTANCE_STEPS = "Distanz (Schritte)"
    override val FILTER_DURATION = "Dauer"
    override val FILTER_RESET = "Leeren"

    // Live Tracking - remote controls (B6)
    override val LIVE_TRACKING_ACTION_PAUSE = "Pausieren"
    override val LIVE_TRACKING_ACTION_RESUME = "Fortsetzen"
    override val LIVE_TRACKING_ACTION_STOP = "Training beenden"
    override val LIVE_TRACKING_STOP_CONFIRM_TITLE = "Training beenden?"
    override val LIVE_TRACKING_STOP_CONFIRM_DESC = "Das Training wird auf der Uhr beendet und gespeichert."

    // Permissions & MAP phone-only clarification (Krok 6.1, 6.2)
    override val PERM_LOCATION_DENIED_TITLE = "Standortberechtigung fehlt"
    override val PERM_LOCATION_DENIED_DESC = "Aktiviere die Standortberechtigung in den App-Einstellungen für die Live-Karte und GPS-Aufzeichnung."
    override val PERM_OPEN_SETTINGS = "Einstellungen öffnen"
    override val PERM_CONTINUE_WITHOUT_MAP = "Ohne Karte fortfahren"
    override val DEF_MAP_PHONE_ONLY_NOTE = "Nur GPS-Aufzeichnung und Kartenansicht auf dem Smartphone (nie auf der Uhr)."
    override val SETTINGS_VERSION = "Version"

    // Live Tracking Charts
    override val LIVE_TAB_TRACKING = "Training"
    override val LIVE_TAB_CHARTS = "Diagramme"
    override val LIVE_CHARTS_FILTER_KEY = "Wichtigste"
    override val LIVE_CHARTS_FILTER_ALL = "Alle"
    override val LIVE_CHARTS_WAITING_DATA = "Warte auf Diagrammdaten von der Uhr..."
    override val LIVE_CHARTS_COLLECTING = "Daten werden erfasst..."
    override val LIVE_CHARTS_STALE_SIGNAL = "Keine neuen Daten von der Uhr"
    override val LIVE_CHARTS_GAP_HINT = "Das Diagramm zeigt Zeiträume mit aktivem Bildschirm"
    override val LIVE_CHARTS_NO_ENABLED = "Keine Diagramme für diese Aktivität aktiviert"

    // Automatic elevation migration
    override val ELEVATION_MIGRATION_IN_PROGRESS = "Höhendaten werden aktualisiert..."
    override fun elevationMigrationSuccess(count: Int) =
        if (count == 1) "Höhenmeter für 1 Aktivität neu berechnet" else "Höhenmeter für $count Aktivitäten neu berechnet"
    override val ELEVATION_MIGRATION_PARTIAL_TITLE = "Einige Aktivitäten nicht neu berechnet"
    override val ELEVATION_MIGRATION_PARTIAL_DESC = "Das System hat die Höhendaten für folgende Aktivitäten nicht neu berechnet und die Originalwerte wiederhergestellt:"

    // Phone-only workout mode
    override val START_TARGET_WATCH = "Uhr"
    override val START_TARGET_PHONE = "Telefon"
    override val PHONE_WORKOUT_SENSORS_PREFIX = "Telefonsensoren:"
    override val PHONE_WORKOUT_SENSOR_BAROMETER = "Barometer"
    override val PHONE_WORKOUT_SENSOR_STEPS = "Schrittzähler"
    override val PHONE_WORKOUT_NO_HR_NOTE = "Ohne Uhr ist keine Herzfrequenz (HF) verfügbar; Kalorien werden geschätzt (MET)."
    override val PHONE_WORKOUT_WATCH_OFFLINE_HINT = "Uhr offline — Start auf dem Telefon gewählt."
    override val ERROR_WORKOUT_ALREADY_ACTIVE = "Ein anderes Training ist bereits aktiv"
    override val PHONE_WORKOUT_STOP_CONFIRM_DESC = "Das Training wird auf dem Telefon beendet und gespeichert."
    override val PHONE_WORKOUT_STARTING = "Telefonsensoren werden gestartet..."
    override val PHONE_WORKOUT_CHARTS_WAITING = "Diagrammdaten vom Telefon werden erfasst..."
    override val PERM_ACTIVITY_DENIED_TITLE = "Berechtigung für körperliche Aktivität fehlt"
    override val PERM_ACTIVITY_DENIED_DESC = "Aktiviere die Berechtigung für körperliche Aktivität in den Einstellungen, um Schritte und Kadenz zu erfassen."

    // Live Tracking Side Drawer & Ambient Mode
    override val LIVE_DRAWER_MENU = "Trainingsmenü"
    override val LIVE_DRAWER_KEEP_SCREEN_ON = "Bildschirm aktiv lassen"
    override val LIVE_DRAWER_AMBIENT_MODE = "Ambient-Modus"
    override val LIVE_DRAWER_AMBIENT_DESC = "Schwarzer Bildschirm mit 6 Haupt-Widgets"
    override val LIVE_DRAWER_EXIT_TO_HOME = "Zurück zum Startbildschirm"
}
