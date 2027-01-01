package com.example.sportapp

import java.util.Calendar
import java.util.Locale

object TextsMobileFR : MobileTexts {
    // Navigation
    override val NAV_HOME = "Accueil"
    override val NAV_STATS = "Statistiques"
    override val NAV_ACTIVITIES = "Activités"
    override val NAV_SETTINGS = "Paramètres"

    // Home Screen
    override val HOME_TITLE = "SportApp"
    override val HOME_NO_WIDGETS = "Aucun widget sélectionné"
    override val HOME_ADD_WIDGETS = "Ajouter des widgets"
    override val HOME_LAST_ACTIVITY = "Dernière activité"
    override val HOME_ACTIVITY_COUNT = "Nombre d'activités"
    override val HOME_SYNC = "Synchroniser"
    override val HOME_OPTIONS = "Options"
    override val HOME_GENERAL_STATS = "Statistiques générales"
    override val HOME_WORKOUT_DETAILS = "Détails de l'entraînement"
    override val HOME_LOGO_DESC = "Logo de l'application"
    override val HOME_SECRET_TITLE = "C'est sympa de cliquer, mais il n'y a rien ici"
    override val HOME_CLOSE = "Fermer"
    override val HOME_START_LIVE = "Démarrer le Live Tracking"
    override val HOME_ACTIVE_WORKOUT = "Activité en cours"
    override val HOME_RESUME_TRACKING = "Suivre l'activité"

    override fun homeResultsToday() = "Résultats d'aujourd'hui :"
    override fun homeResultsWeek() = "Résultats de la semaine :"
    internal fun formatFrenchMonthResults(monthName: String): String {
        val prefix = if (monthName.firstOrNull()?.lowercaseChar() in listOf('a', 'e', 'é', 'è', 'ê', 'i', 'o', 'u', 'y', 'h')) "d'" else "de "
        return "Résultats $prefix$monthName :"
    }

    override fun homeResultsMonth(): String {
        val monthName =
            Calendar.getInstance().getDisplayName(Calendar.MONTH, Calendar.LONG, Locale("fr", "FR")) ?: ""
        return formatFrenchMonthResults(monthName)
    }

    override fun homeResultsYear() = "Résultats de cette année :"
    override fun homeResultsCustom(days: Int) =
        if (days == 1) "Résultats du dernier jour :" else "Résultats des $days derniers jours :"

    // Settings Screen
    override val SETTINGS_TITLE = "Paramètres"
    override val SETTINGS_GENERAL = "Général"
    override val SETTINGS_THEME = "Thème de l'application"
    override val SETTINGS_THEME_SYSTEM = "Système"
    override val SETTINGS_THEME_LIGHT = "Clair"
    override val SETTINGS_THEME_DARK = "Sombre"
    override val SETTINGS_LANGUAGE = "Langue"
    override val SETTINGS_LANGUAGE_TITLE = "Choisir la langue"
    override val SETTINGS_HEALTH_DATA = "Données de santé et FC"
    override val SETTINGS_HEALTH_DATA_DESC = "Âge, poids, FC Max et zones"
    override val SETTINGS_DEFINITIONS = "Définitions d'activité"
    override val SETTINGS_DEFINITIONS_DESC = "Gérer la liste des sports et capteurs"
    override val SETTINGS_WIDGETS_HOME = "Widgets de l'écran d'accueil"
    override val SETTINGS_WIDGETS_HOME_TITLE = "Vue de démarrage"
    override val SETTINGS_WIDGETS_HOME_DESC = "Choisir et organiser l'ordre"
    override val SETTINGS_WIDGETS_WATCH = "Stats sur la montre"
    override val SETTINGS_WIDGETS_WATCH_TITLE = "Champs de statistiques"
    override val SETTINGS_WIDGETS_WATCH_DESC = "Choisir et organiser l'ordre sur la montre"
    override val SETTINGS_SAVE = "Enregistrer"
    override val SETTINGS_CANCEL = "Annuler"
    override val SETTINGS_CLOSE = "Fermer"
    override val SETTINGS_PERIOD = "Période par défaut"
    override val SETTINGS_PERIOD_HOME_DESC = "Pour quelle période afficher les widgets ?"
    override val SETTINGS_PERIOD_WATCH_DESC = "Statistiques de quelle période ?"
    override val SETTINGS_CUSTOM_DAYS_LABEL = "Nombre de jours"
    override val SETTINGS_WATCH_STATS_DAYS_LABEL = "Afficher les stats sur combien de jours ?"
    override val SETTINGS_CUSTOM_DAYS_DESC = "Nombre de jours pour la période 'Autre'"
    override val SETTINGS_WATCH_STATS_DAYS_DESC = "Nombre de jours de stats sur la montre"
    override val SETTINGS_INTEGRATION = "Intégration"
    override val SETTINGS_SYNC = "Synchronisation"
    override val SETTINGS_STRAVA = "Strava"
    override val SETTINGS_STRAVA_DESC = "Synchronisez vos entraînements avec Strava"
    override val SETTINGS_GOOGLE_DRIVE = "Google Drive"
    override val SETTINGS_GOOGLE_DRIVE_DESC = "Sauvegarder l'historique et résumés (Bientôt)"
    override val SETTINGS_APPEARANCE = "Apparence"
    override val SETTINGS_MY_PROFILE = "Mon profil"
    override val LANG_PL = "Polonais"
    override val LANG_EN = "Anglais"

    // Health Connect Strings
    override val SETTINGS_HC_TITLE = "Health Connect"
    override val SETTINGS_HC_MANAGE_PERMISSIONS = "Gérer les permissions Health Connect"
    override val SETTINGS_HC_STATUS = "Statut Health Connect"
    override val HC_STATUS_AVAILABLE = "Disponible"
    override val HC_STATUS_UNAVAILABLE = "Indisponible"
    override val HC_STATUS_NOT_INSTALLED = "Non installé"
    override val HC_INSTALL = "Installer"
    override val HC_SYNC_HEALTH_DATA = "Synchroniser avec Health Connect"
    override val HC_SYNC_WORKOUTS = "Importer les entraînements de Health Connect"
    override val HC_SYNC_CONFIRM_TITLE = "Synchronisation des données"
    override val HC_SYNC_CONFIRM_DESC =
        "Voulez-vous mettre à jour votre profil avec les données de Health Connect ?"
    override val HC_SYNC_SUCCESS = "Synchronisation réussie"
    override val HC_SYNC_ERROR = "Erreur de synchronisation"
    override val HC_SYNC_NO_DATA = "Aucune nouvelle donnée trouvée"
    override val HC_IMPORT_SELECT_FIELDS_TITLE = "Choisir les données à importer"
    override fun hcSyncPreview(weight: String?, height: String?, vo2max: String?): String {
        val parts = mutableListOf<String>()
        weight?.let { parts.add("poids $it kg") }
        height?.let { parts.add("taille $it cm") }
        vo2max?.let { parts.add("VO2Max $it ml/kg/min") }
        return "Trouvé dans Health Connect : ${parts.joinToString(", ")} – mettre à jour ?"
    }

    // Stage 3 - Import Workouts
    override val HC_IMPORT_TITLE = "Importer des entraînements"
    override val HC_IMPORT_ALREADY_IMPORTED = "Déjà importé"
    override val HC_IMPORT_EMPTY =
        "Aucun entraînement trouvé dans Health Connect cette dernière semaine."
    override val HC_IMPORT_CONFIRM_DESC_PLURAL =
        "Voulez-vous vraiment importer les entraînements sélectionnés ?"
    override val HC_IMPORT_SELECT_ALL = "Tout sélectionner"
    override fun hcImportSelected(count: Int) = "Importer la sélection ($count)"
    override fun hcImportConfirmDesc(count: Int) = if (count == 1) "Voulez-vous importer 1 entraînement ?" else "Voulez-vous importer $count entraînements ?"
    override fun hcImportProgress(current: Int, total: Int) =
        "Importation de $current/$total entraînements..."

    // Stage 5 - Export
    override val HC_EXPORT_TO = "Exporter vers Health Connect"
    override val HC_EXPORTED_ON = "Synchronisé avec Health Connect"
    override val HC_EXPORT_SUCCESS = "Exportation réussie"
    override val HC_EXPORT_ERROR = "Erreur d'exportation : "
    override val HC_EXPORT_PERMISSION_DENIED = "Permission d'écriture refusée dans Health Connect"
    override val SETTINGS_HC_AUTO_EXPORT = "Exportation automatique"
    override val SETTINGS_HC_AUTO_EXPORT_DESC =
        "Exporter automatiquement les nouveaux entraînements vers Health Connect"

    // Stage 6 - Sync Status
    override val SYNC_STATUS_TITLE = "Statut de synchronisation HC"
    override val SYNC_LAST_HEALTH = "Dernière synchro santé"
    override val SYNC_LAST_WORKOUT = "Dernière synchro entraînement"
    override val SYNC_UNSYNCED_COUNT = "Enregistrements non synchronisés"
    override val SYNC_NOW = "Synchroniser maintenant"
    override val SYNC_HISTORY_TITLE = "Historique de synchronisation"
    override val SYNC_TYPE_IMPORT = "Import"
    override val SYNC_TYPE_EXPORT = "Export"
    override val SYNC_NEVER = "Jamais"
    override val SYNC_CONFLICT_POLICY = "Politique de conflit"
    override val SYNC_CONFLICT_NEWER = "Le plus récent l'emporte"
    override val SYNC_CONFLICT_LOCAL = "Local l'emporte"
    override val SYNC_CONFLICT_HC = "Health Connect l'emporte"

    // Health Connect Permissions Dialog
    override val HC_PERMISSIONS_DIALOG_TITLE = "Permissions requises"
    override val HC_PERMISSIONS_DIALOG_DESC =
        "Les permissions d'écriture sont nécessaires pour exporter les entraînements vers Health Connect. Vous pouvez les accorder dans les paramètres système."
    override val HC_OPEN_SETTINGS = "Ouvrir les paramètres"

    // Health Data Screen
    override val HEALTH_TITLE = "Données de santé"
    override val HEALTH_GENDER = "Genre"
    override val HEALTH_GENDER_MALE = "Homme"
    override val HEALTH_GENDER_FEMALE = "Femme"
    override val HEALTH_AGE = "Âge"
    override val HEALTH_WEIGHT = "Poids"
    override val HEALTH_WEIGHT_KG = "Poids (kg)"
    override val HEALTH_HEIGHT = "Taille"
    override val HEALTH_HEIGHT_CM = "Taille (cm)"
    override val HEALTH_RESTING_HR = "Fréquence cardiaque au repos"
    override val HEALTH_MAX_HR = "Fréquence cardiaque maximale"
    override val HEALTH_MAX_HR_DESC = "Ex. : 220 − âge (pour les zones de FC)"
    override val HEALTH_STEP_LENGTH = "Longueur de foulée"
    override val HEALTH_STEP_LENGTH_CM = "Longueur de foulée (cm)"
    override val HEALTH_VO2_MAX = "VO2 Max"

    // Activity List
    override val ACTIVITY_LIST_TITLE = "Liste des activités"
    override val ACTIVITY_EMPTY = "Aucune activité"
    override val ACTIVITY_DELETE_CONFIRM =
        "Voulez-vous vraiment supprimer définitivement les activités sélectionnées de la base de données ?"
    override val ACTIVITY_COMPARE = "Comparer"
    override val ACTIVITY_TRIM = "Rogner"
    override val ACTIVITY_DETAIL = "Détails"
    override val ACTIVITY_EDIT = "Modifier"
    override val ACTIVITY_IMPORT_GPX = "Importer une activité (GPX/SAE)"
    override val ACTIVITY_EXPORT_GPX = "Exporter GPX"
    override val ACTIVITY_CHART_SETTINGS = "Paramètres des graphiques"
    override val ACTIVITY_FILTERS = "Filtres"
    override val ACTIVITY_ALL_TYPES = "Tous les types"
    override val ACTIVITY_FROM = "De"
    override val ACTIVITY_TO = "À"
    override val ACTIVITY_TYPE = "Type"
    override val ACTIVITY_DATE = "Date"
    override val ACTIVITY_DURATION = "Durée"
    override val ACTIVITY_CALORIES = "Calories"
    override val ACTIVITY_DISTANCE_GPS = "Distance (GPS)"
    override val ACTIVITY_DISTANCE_STEPS = "Distance (pas)"
    override val ACTIVITY_DELETE = "Supprimer"
    override val ACTIVITY_IMPORT_SELECT_TYPE = "Choisir le type d'activité"
    override val ACTIVITY_IMPORT_SELECT_DESC =
        "Choisissez le type d'entraînement pour le fichier GPX importé :"
    override val ACTIVITY_IMPORT_WARNING = "Avertissement"
    override val ACTIVITY_IMPORT_CONTINUE = "Continuer"
    override val ACTIVITY_IMPORT_PROGRESS = "Importation des données..."
    override val ACTIVITY_EXPORT_ERROR = "Erreur d'exportation"
    override val ACTIVITY_EXPORT_DIALOG_TITLE = "Exporter l'activité"
    override val STR_STRAVA = "Strava"
    override val STR_HEALTH_CONNECT = "Health Connect"
    override val ACTIVITY_ALREADY_SYNCED = "Synchronisé"
    override val ACTIVITY_EXPORT = "Exporter"
    override val ACTIVITY_SHARE_TITLE = "Partager l'entraînement"
    override val ACTIVITY_OK = "OK"
    override val ACTIVITY_CONFIRM_DELETE_TITLE = "Supprimer les activités"
    override val ACTIVITY_ALL = "Tous"
    override val ACTIVITY_NONE = "Aucun"

    // New Export/Import SAE
    override val ACTIVITY_EXPORT_SAE = "Exporter SAE"
    override val ACTIVITY_IMPORT_SAE = "Importer SAE"
    override val ACTIVITY_EXPORT_FORMAT_SELECT = "Choisir le format d'exportation"
    override val ACTIVITY_EXPORT_SAE_DESC =
        "Le format SAE (.sae) permet une sauvegarde complète de toutes les données d'entraînement, y compris l'intérieur (sans GPS)."
    override val ACTIVITY_EXPORT_INCOMPATIBLE_GPX =
        "Certaines activités sélectionnées n'ont pas de données GPS et ne peuvent pas être exportées au format GPX."

    // Activity Detail
    override val DETAIL_TITLE = "Détails de l'activité"
    override val DETAIL_MAP = "Carte"
    override val DETAIL_CHARTS = "Graphiques"
    override val DETAIL_LAPS = "Tours"
    override val DETAIL_STATISTICS = "Statistiques"
    override val DETAIL_DATA_ERROR_TITLE = "Erreur de données"
    override val DETAIL_ERROR_OK = "OK"
    override val DETAIL_INTERVALS = "Intervalles"
    override fun detailLapsWithDistance(distance: String) = "Intervalles ($distance)"
    override fun detailLapsCount(count: Int) = "Nombre de tours : $count"
    override val DETAIL_HEART_RATE = "Fréquence cardiaque (bpm)"
    override val DETAIL_HR_ZONES = "Zones de FC"
    override val DETAIL_TRAINING_EFFECT = "Effet d'entraînement"
    override val DETAIL_TRAINING_EFFECT_DESC = "Effet d'entraînement dominant"
    override val DETAIL_LAP_NR = "N°"
    override val DETAIL_LAP_TIME = "Temps"
    override val DETAIL_LAP_AVG_PACE = "Allure moy."
    override val DETAIL_LAP_AVG_SPEED = "Vitesse moy."
    override val DETAIL_LAP_MAX_SPEED = "Vitesse max."
    override val DETAIL_LAP_AVG_HR = "FC moy."
    override val DETAIL_LAP_MAX_HR = "FC max."
    override val DETAIL_LAP_ASCENT_DESCENT = "Haut/Bas"
    override val DETAIL_MAP_START = "Départ"
    override val DETAIL_MAP_FINISH = "Arrivée"
    override val DETAIL_MAP_EXPAND = "Agrandir la carte"
    override val DETAIL_MAP_COLLAPSE = "Réduire la carte"
    override val DETAIL_EXPAND = "Développer"
    override val DETAIL_COLLAPSE = "Réduire"
    override val DETAIL_PREDOMINANT_EFFECT = "Effet d'entraînement dominant"

    // Stats
    override val STATS_TITLE = "Statistiques générales"
    override val STATS_CHARTS = "Graphiques"
    override val STATS_WIDGETS = "Widgets"
    override val STATS_NO_DATA = "Aucune donnée pour afficher les graphiques."
    override val STATS_TREND_CHARTS = "Graphiques de tendance"
    override val STATS_FILTERS = "Filtres"
    override val STATS_ALL_TYPES = "Tous les types"
    override val STATS_FROM = "De"
    override val STATS_TO = "À"
    override val STATS_NO_WIDGETS = "Aucun widget actif. Activez-les dans les options."
    override val STATS_SETTINGS_TITLE = "Paramètres des statistiques générales"
    override val STATS_SECTION_WIDGETS = "Section : Widgets"
    override val STATS_SECTION_CHARTS = "Section : Graphiques de tendance"
    override val STATS_MOVE_UP = "Monter"
    override val STATS_MOVE_DOWN = "Descendre"
    override fun chartDistanceGps(km: Boolean) =
        if (km) "Distance (GPS) en km" else "Distance (GPS) en m"

    override fun chartDistanceSteps(km: Boolean) =
        if (km) "Distance (pas) en km" else "Distance (pas) en m"

    override val CHART_STEPS = "Pas"

    // Definitions
    override val DEF_TITLE = "Définitions d'entraînement"
    override val DEF_ADD = "Ajouter une définition"
    override val DEF_EDIT = "Modifier la définition"
    override val DEF_DELETE = "Supprimer la définition"
    override val DEF_NAME = "Nom"
    override val DEF_ICON = "Icône"
    override val DEF_SENSORS = "Capteurs"
    override val DEF_LIST_TITLE = "Définitions d'activité"
    override val DEF_SENSORS_DESC = "Gérer la liste des sports et capteurs"
    override val DEF_RECORDING = "Enregistrement"
    override val DEF_SELECT_ICON = "Choisir l'icône"
    override val DEF_SAVE = "Enregistrer"
    override val DEF_MOVE_UP = "Monter"
    override val DEF_MOVE_DOWN = "Descendre"
    override val DEF_DELETE_TITLE = "Supprimer l'activité"
    override fun defDeleteConfirm(name: String) =
        "Voulez-vous vraiment supprimer l'activité '$name' ?"

    override val DEF_NEW_ACTIVITY = "Nouvelle activité"
    override val DEF_EDIT_ACTIVITY = "Modifier l'activité"
    override val DEF_NAME_LABEL = "Nom de l'activité"
    override val DEF_NAME_HINT = "Ex. Tapis de course"
    override val DEF_AUTO_LAP_LABEL = "Tour automatique (mètres, optionnel)"
    override val DEF_WIDGET_IN_ACTIVITY = "Widget dans l'activité"
    override val DEF_VISIBILITY = "Visibilité"
    override val DEF_RECORD = "Enregistrer"
    override val DEF_BASE_TYPE = "Type de base"
    override val DEF_INDOOR_SPORT = "Sport en salle"
    override val DEF_INDOOR_SPORT_DESC = "Sans vent : dénivelé plus sensible (dès 1,5 m) et baromètre sans GPS"
    override val DEF_FINISH = "Terminer"
    override val DEF_SELECT_ICON_TITLE = "Choisir l'icône"

    // Base Types
    override val DEF_WALKING = "Marche"
    override val DEF_SPEED_WALKING = "Marche rapide"
    override val DEF_RUNNING = "Course à pied"
    override val DEF_TREADMILL_RUNNING = "Course sur tapis"
    override val DEF_STAIR_CLIMBING = "Montée d'escaliers"
    override val DEF_STAIR_CLIMBING_MACHINE = "Stepper"
    override val DEF_CYCLING = "Cyclisme"
    override val DEF_CYCLING_STATIONARY = "Vélo d'appartement"
    override val DEF_MOUNTAIN_BIKING = "VTT"
    override val DEF_ROAD_BIKING = "Cyclisme sur route"
    override val DEF_HIKING = "Randonnée"
    override val DEF_ROCK_CLIMBING = "Escalade"
    override val DEF_BOULDERING = "Bloc"
    override val DEF_HIIT = "HIIT"
    override val DEF_ELLIPTICAL = "Vélo elliptique"
    override val DEF_ROWING_MACHINE = "Rameur"
    override val DEF_STRENGTH_TRAINING = "Musculation"
    override val DEF_CALISTHENICS = "Callisthénie"
    override val DEF_YOGA = "Yoga"
    override val DEF_PILATES = "Pilates"
    override val DEF_AEROBICS = "Aérobic"
    override val DEF_DANCING = "Danse"
    override val DEF_SWIMMING = "Natation"
    override val DEF_SWIMMING_POOL = "Natation (piscine)"
    override val DEF_SWIMMING_OPEN_WATER = "Natation (eau libre)"
    override val DEF_KAYAKING = "Kayak"
    override val DEF_PADDLE_BOARDING = "Paddle (SUP)"
    override val DEF_SURFING = "Surf"
    override val DEF_SAILING = "Voile"
    override val DEF_FOOTBALL = "Football"
    override val DEF_BASKETBALL = "Basketball"
    override val DEF_TENNIS = "Tennis"
    override val DEF_SQUASH = "Squash"
    override val DEF_VOLLEYBALL = "Volleyball"
    override val DEF_GOLF = "Golf"
    override val DEF_MARTIAL_ARTS = "Arts martiaux"
    override val DEF_SKIING = "Ski"
    override val DEF_SNOWBOARDING = "Snowboard"
    override val DEF_SKATING = "Patinage"
    override val DEF_ICE_SKATING = "Patinage artistique"

    override val DEF_GYM = "Salle de sport"
    override val DEF_BASEBALL = "Baseball"
    override val DEF_SKATEBOARDING = "Skateboard"
    override val DEF_COMPETITION = "Compétition"
    override val DEF_STOPWATCH = "Chronomètre"
    override val DEF_OTHER = "Autre"
    override val DEF_STANDARD_ACTIVITY = "Activité standard"

    // Activity Detail Settings
    override val AD_SETTINGS_LIST_TITLE = "Choisir l'activité à modifier"
    override val AD_SETTINGS_EDIT_TITLE = "Paramètres"
    override val AD_SETTINGS_SECTION_WIDGETS = "Section : Widgets"
    override val AD_SETTINGS_SECTION_CHARTS = "Section : Graphiques"

    // Heart Rate Math
    override val HR_NO_DATA = "Pas de données de FC"
    override val HR_TOO_LITTLE_DATA = "Trop peu de données"
    override val HR_BELOW_ZONES = "FC sous les zones"
    override val HR_EFFECT_Z0 = "Intensité faible / Échauffement"
    override val HR_EFFECT_Z1 = "Base aérobie et récupération"
    override val HR_EFFECT_Z2 = "Brûle-graisses efficace"
    override val HR_EFFECT_Z3 = "Amélioration de l'endurance aérobie"
    override val HR_EFFECT_Z4 = "Augmentation du seuil lactique"
    override val HR_EFFECT_Z5 = "Entraînement anaérobie et VO2 Max"
    override val HR_EFFECT_NONE = "Pas de zone dominante"

    // HR Zones Names
    override val ZONE_Z0 = "Échauffement"
    override val ZONE_Z1 = "Très léger"
    override val ZONE_Z2 = "Léger"
    override val ZONE_Z3 = "Modéré"
    override val ZONE_Z4 = "Difficile"
    override val ZONE_Z5 = "Maximum"

    // ViewModels Messages
    override val VM_EXPORT_INITIALIZING = "Initialisation de l'exportation..."
    override fun vmExportGenerating(name: String, current: Int, total: Int) =
        "Génération : $name ($current/$total)"

    override val VM_EXPORT_NO_FILES = "Aucun fichier généré."
    override val VM_EXPORT_ZIPPING = "Compression ZIP..."
    override fun vmExportError(msg: String) = "Erreur lors de l'exportation : $msg"
    override val VM_IMPORT_OPEN_ERROR = "Impossible d'ouvrir le fichier"
    override val VM_IMPORT_DUPLICATE_WARNING =
        "Doublon potentiel détecté (même date de début et durée)."
    override val VM_IMPORT_DUPLICATE_WARNING_DESC = "Voulez-vous quand même continuer ?"
    override val VM_IMPORT_SUCCESS = "Entraînement importé avec succès."
    override fun vmImportError(msg: String) = "Erreur d'importation : $msg"

    // Gpx Importer
    override val GPX_NO_POINTS = "Le fichier GPX ne contient pas de points de trajet."
    override val GPX_WARN_HR =
        "Le fichier contient des données de FC, mais l'activité choisie ne les supporte pas."
    override val GPX_WARN_ELE =
        "Le fichier contient des données d'altitude, mais l'activité choisie ne les supporte pas."
    override val GPX_WARN_CADENCE =
        "Le fichier contient des données de cadence, mais l'activité choisie ne les supporte pas."

    // Periods
    override val PERIOD_TODAY = "Aujourd'hui"
    override val PERIOD_WEEK = "Semaine"
    override val PERIOD_MONTH = "Mois"
    override val PERIOD_YEAR = "Année"
    override val PERIOD_CUSTOM = "Autre"
    override fun periodCustomDays(days: Int) = if (days == 1) "$days jour" else "$days jours"

    // Widgets
    override val WIDGET_COUNT = "Nombre d'activités"
    override val WIDGET_CALORIES = "Calories brûlées"
    override val WIDGET_DISTANCE_GPS = "Distance (GPS)"
    override val WIDGET_DISTANCE_STEPS = "Distance (pas)"
    override val WIDGET_ASCENT = "Dénivelé positif total"
    override val WIDGET_DESCENT = "Dénivelé négatif total"
    override val WIDGET_STEPS = "Pas"
    override val WIDGET_AVG_BPM = "FC moyenne"
    override val WIDGET_AVG_CADENCE = "Cadence moyenne"
    override val WIDGET_MAX_SPEED = "Vitesse max"
    override val WIDGET_MAX_ALTITUDE = "Altitude max"
    override val WIDGET_MAX_ELEVATION_GAIN = "Gain d'élévation max"
    override val WIDGET_MAX_DISTANCE = "Plus grande distance"
    override val WIDGET_MAX_DURATION = "Plus longue durée"
    override val WIDGET_MAX_CALORIES = "Max calories"
    override val WIDGET_MAX_AVG_CADENCE = "Cadence moy. la plus haute"
    override val WIDGET_MAX_AVG_SPEED = "Vitesse moy. la plus haute"
    override val WIDGET_DURATION = "Durée"
    override val WIDGET_MAX_BPM = "FC maximale"
    override val WIDGET_TOTAL_CALORIES = "Calories brûlées"
    override val WIDGET_MAX_CALORIES_MIN = "Max calories/min"
    override val WIDGET_AVG_PACE = "Allure moyenne"
    override val WIDGET_AVG_SPEED_GPS = "Vitesse moyenne (GPS)"
    override val WIDGET_AVG_SPEED_STEPS = "Vitesse moyenne (pas)"
    override val WIDGET_MAX_ALTITUDE_DESC = "Altitude max"
    override val WIDGET_TOTAL_ASCENT = "Somme des montées"
    override val WIDGET_TOTAL_DESCENT = "Somme des descentes"
    override val WIDGET_AVG_STEP_LENGTH = "Longueur de foulée calculée"
    override val WIDGET_AVG_CADENCE_DESC = "Cadence moy."
    override val WIDGET_MAX_CADENCE = "Cadence max."
    override val WIDGET_TOTAL_STEPS = "Nombre de pas"
    override val WIDGET_PRESSURE_START = "Pression atm. (départ)"
    override val WIDGET_PRESSURE_END = "Pression atm. (fin)"
    override val WIDGET_MAX_PRESSURE = "Pression max."
    override val WIDGET_MIN_PRESSURE = "Pression min."
    override val WIDGET_BEST_PACE_1KM = "Meilleure allure (1km)"
    override val WIDGET_WATCH_ASCENT = "Dénivelé positif"
    override val WIDGET_WATCH_DESCENT = "Dénivelé négatif"

    // Sensors
    override val SENSOR_HEART_RATE = "Fréquence cardiaque"
    override val SENSOR_CALORIES_SUM = "Calories brûlées"
    override val SENSOR_CALORIES_MIN = "Calories par minute"
    override val SENSOR_STEPS = "Pas"
    override val SENSOR_STEPS_MIN = "Cadence (pas/min)"
    override val SENSOR_DISTANCE_STEPS = "Distance (pas)"
    override val SENSOR_SPEED_GPS = "Vitesse"
    override val SENSOR_SPEED_STEPS = "Vitesse (pas)"
    override val SENSOR_DISTANCE_GPS = "Distance"
    override val SENSOR_ALTITUDE = "Altitude"
    override val SENSOR_TOTAL_ASCENT = "Somme des montées"
    override val SENSOR_TOTAL_DESCENT = "Somme des descentes"
    override val SENSOR_PRESSURE = "Pression atm."
    override val SENSOR_MAP = "Données de localisation"
    override val SENSOR_AVG_STEP_LENGTH = "Longueur de foulée moyenne"

    // Trim Screen
    override val TRIM_TITLE = "Modifier l'entraînement (Rognage)"
    override val TRIM_CONFIRM_TITLE = "Confirmer le rognage"
    override val TRIM_CONFIRM_DESC =
        "Voulez-vous vraiment supprimer les données en dehors de la plage sélectionnée ? Ces données seront définitivement effacées."
    override val TRIM_SAVE_BTN = "Rogner et enregistrer"
    override val TRIM_CHART_HR = "Graphique FC"
    override val TRIM_RANGE_TITLE = "Choisir la plage d'entraînement"
    override val TRIM_PREVIEW_TITLE = "Aperçu des nouvelles statistiques"
    override val TRIM_NEW_DURATION = "Nouvelle durée :"
    override val TRIM_DISTANCE_GPS = "Distance (GPS) :"
    override val TRIM_DISTANCE_STEPS = "Distance (pas) :"
    override val TRIM_CALORIES = "Calories brûlées :"
    override val TRIM_AVG_BPM = "FC moyenne :"
    override val TRIM_START = "Départ"
    override val TRIM_END = "Fin"

    // Compare Screen
    override val COMPARE_TITLE = "Comparaison d'activités"
    override val COMPARE_VS = "Comparaison :"
    override val COMPARE_HIGHER_IS_BETTER = "Un score plus haut est meilleur"
    override val COMPARE_LOWER_IS_BETTER = "Un score plus bas est meilleur"

    // Units
    override val UNIT_KCAL = "kcal"
    override val UNIT_M = "m"
    override val UNIT_KM = "km"
    override val UNIT_STEP_MIN = "pas/min"
    override val UNIT_KM_H = "km/h"
    override val UNIT_STEPS = "pas"
    override val UNIT_HPA = "hPa"
    override val UNIT_MIN_KM = "min/km"
    override val UNIT_M_ASL = "m"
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
    override val STRAVA_TITLE = "Synchronisation avec Strava"
    override val STRAVA_CONNECT = "Connecter le compte Strava"
    override val STRAVA_DISCONNECT = "Déconnecter le compte Strava"
    override val STRAVA_CONNECTED = "Connecté à Strava"
    override val STRAVA_NOT_CONNECTED = "Non connecté"
    override val STRAVA_SYNC_NOW = "Synchroniser maintenant"
    override val STRAVA_SYNC_SUCCESS = "Entraînement envoyé !"
    override val STRAVA_SYNC_FAILED = "Erreur d'envoi"
    override val STRAVA_SYNCING = "Envoi..."
    override val STRAVA_AUTH_ERROR = "Erreur d'autorisation"
    override val SETTINGS_STRAVA_AUTO_EXPORT = "Exportation automatique"
    override val SETTINGS_STRAVA_AUTO_EXPORT_DESC =
        "Envoyer automatiquement les nouveaux entraînements vers Strava"
    override val STRAVA_SYNC_LOG = "Historique de synchronisation"
    override val STRAVA_SYNC_LOG_EMPTY = "Aucun historique de synchronisation"

    // Live Tracking
    override val LIVE_TRACKING_TITLE = "Live Tracking"
    override val LIVE_TRACKING_SELECT_ACTIVITY = "Choisir l'activité"
    override val LIVE_TRACKING_LOCK = "Verrouiller"
    override val LIVE_TRACKING_UNLOCK_SWIPE = "Glisser vers le haut pour déverrouiller"
    override val LIVE_TRACKING_MAP_NORTH = "Nord"
    override val LIVE_TRACKING_MAP_DIRECTION = "Direction"
    override val LIVE_TRACKING_WAITING_FOR_WATCH = "Attente du signal de la montre..."
    override val LIVE_TRACKING_FINISHED_TITLE = "Activité terminée"
    override val LIVE_TRACKING_FINISHED_DESC = "Activité terminée avec succès"
    override val LIVE_TRACKING_BTN_FINISH = "Terminer"
    override val LIVE_TRACKING_BTN_VIEW_MAP = "Voir la carte"
    override val LIVE_TRACKING_PAUSED = "Pause"

    // Errors
    override val ERROR_WEARABLE_NOT_AVAILABLE = "Services Wearable indisponibles sur cet appareil"
    override val ERROR_NO_WATCH_CONNECTED = "Aucune montre connectée trouvée"

    // Map Types
    override val MAP_TYPE_TITLE = "Type de carte"
    override val MAP_TYPE_NORMAL = "Normale"
    override val MAP_TYPE_SATELLITE = "Satellite"
    override val MAP_TYPE_HYBRID = "Hybride"
    override val MAP_TYPE_TERRAIN = "Terrain"

    // Support System
    override val SUPPORT_TITLE = "Soutenir l'auteur"
    override val SUPPORT_DISCLAIMER =
        "Toutes les fonctions de l'application sont gratuites. Le choix du niveau est un soutien volontaire. Le changement d'icône est le seul avantage numérique."
    override val SUPPORT_LIFETIME_BUY = "À vie"
    override val SUPPORT_MONTHLY_SUB = "Mensuel"
    override val SUPPORT_ICON_CHANGE_NOTICE =
        "Le changement d'icône peut prendre quelques secondes ou nécessiter un redémarrage du launcher."

    // FIT / Export
    override val SETTINGS_DEFAULT_EXPORT_FORMAT = "Format d'exportation par défaut"
    override val SETTINGS_DEFAULT_EXPORT_FORMAT_DESC =
        "Choisissez le format de fichier pour la synchronisation automatique avec Strava"
    override val ACTIVITY_EXPORT_FIT = "Exporter vers un fichier .FIT"

    // Filters
    override val FILTER_MIN = "Min"
    override val FILTER_MAX = "Max"
    override val FILTER_APPLY = "Filtrer"
    override val FILTER_AVG_SPEED_GPS = "Vitesse moy. (GPS)"
    override val FILTER_AVG_SPEED_STEPS = "Vitesse moy. (pas)"
    override val FILTER_CALORIES_BURNED = "Calories brûlées"
    override val FILTER_DISTANCE_GPS = "Distance (GPS)"
    override val FILTER_DISTANCE_STEPS = "Distance (pas)"
    override val FILTER_DURATION = "Durée"
    override val FILTER_RESET = "Effacer"

    // Live Tracking - remote controls (B6)
    override val LIVE_TRACKING_ACTION_PAUSE = "Pause"
    override val LIVE_TRACKING_ACTION_RESUME = "Reprendre"
    override val LIVE_TRACKING_ACTION_STOP = "Terminer l'entraînement"
    override val LIVE_TRACKING_STOP_CONFIRM_TITLE = "Terminer l'entraînement ?"
    override val LIVE_TRACKING_STOP_CONFIRM_DESC = "L'entraînement sera terminé et enregistré sur la montre."

    // Permissions & MAP phone-only clarification (Krok 6.1, 6.2)
    override val PERM_LOCATION_DENIED_TITLE = "Localisation non autorisée"
    override val PERM_LOCATION_DENIED_DESC = "Activez la localisation dans les paramètres pour afficher la carte en direct et enregistrer le tracé GPS."
    override val PERM_OPEN_SETTINGS = "Ouvrir les paramètres"
    override val PERM_CONTINUE_WITHOUT_MAP = "Continuer sans carte"
    override val DEF_MAP_PHONE_ONLY_NOTE = "Enregistrement GPS et aperçu carte sur téléphone uniquement (jamais sur la montre)."
    override val SETTINGS_VERSION = "Version"

    // Live Tracking Charts
    override val LIVE_TAB_TRACKING = "Séance"
    override val LIVE_TAB_CHARTS = "Graphiques"
    override val LIVE_CHARTS_FILTER_KEY = "Essentiels"
    override val LIVE_CHARTS_FILTER_ALL = "Tous"
    override val LIVE_CHARTS_WAITING_DATA = "En attente des données de graphiques de la montre..."
    override val LIVE_CHARTS_COLLECTING = "Collecte des données..."
    override val LIVE_CHARTS_STALE_SIGNAL = "Aucune nouvelle donnée de la montre"
    override val LIVE_CHARTS_GAP_HINT = "Le graphique couvre les périodes écran allumé"
    override val LIVE_CHARTS_NO_ENABLED = "Aucun graphique activé pour cette activité"

    // Automatic elevation migration
    override val ELEVATION_MIGRATION_IN_PROGRESS = "Mise à jour des données de dénivelé..."
    override fun elevationMigrationSuccess(count: Int) =
        if (count == 1) "Dénivelé recalculé pour 1 activité" else "Dénivelé recalculé pour $count activités"
    override val ELEVATION_MIGRATION_PARTIAL_TITLE = "Certaines activités n'ont pas été recalculées"
    override val ELEVATION_MIGRATION_PARTIAL_DESC = "Le système n'a pas recalculé les données de dénivelé pour les activités suivantes et a restauré leurs valeurs d'origine :"

    // Phone-only workout mode
    override val START_TARGET_WATCH = "Montre"
    override val START_TARGET_PHONE = "Téléphone"
    override val PHONE_WORKOUT_SENSORS_PREFIX = "Capteurs du téléphone :"
    override val PHONE_WORKOUT_SENSOR_BAROMETER = "Baromètre"
    override val PHONE_WORKOUT_SENSOR_STEPS = "Podomètre"
    override val PHONE_WORKOUT_NO_HR_NOTE = "Sans montre, la fréquence cardiaque (FC) est indisponible ; calories estimées (MET)."
    override val PHONE_WORKOUT_WATCH_OFFLINE_HINT = "Montre hors ligne — démarrage sur téléphone sélectionné."
    override val ERROR_WORKOUT_ALREADY_ACTIVE = "Un autre entraînement est déjà actif"
    override val PHONE_WORKOUT_STOP_CONFIRM_DESC = "L'entraînement sera terminé et enregistré sur le téléphone."
    override val PHONE_WORKOUT_STARTING = "Démarrage des capteurs du téléphone..."
    override val PHONE_WORKOUT_CHARTS_WAITING = "Collecte des données de graphiques du téléphone..."
    override val PERM_ACTIVITY_DENIED_TITLE = "Autorisation d'activité physique refusée"
    override val PERM_ACTIVITY_DENIED_DESC = "Activez l'autorisation d'activité physique dans les paramètres pour compter les pas et la cadence."

    // Live Tracking Side Drawer & Ambient Mode
    override val LIVE_DRAWER_MENU = "Menu d'entraînement"
    override val LIVE_DRAWER_KEEP_SCREEN_ON = "Garder l'écran allumé"
    override val LIVE_DRAWER_AMBIENT_MODE = "Mode ambiant"
    override val LIVE_DRAWER_AMBIENT_DESC = "Écran noir avec 6 widgets principaux"
    override val LIVE_DRAWER_EXIT_TO_HOME = "Retour à l'écran d'accueil"
}
