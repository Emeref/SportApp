package com.example.sportapp

import java.util.Locale

object TextsWearPT : WearTexts {
    // Main Menu
    override val MENU_SPORT = "Desporto"
    override val MENU_STATISTICS = "Estatísticas"
    override val MENU_SETTINGS = "Definições"
    override val APP_LOGO_DESC = "Logótipo SportApp"

    // Choose Sport
    override val CHOOSE_SPORT_TITLE = "Escolher desporto"
    override val CHOOSE_SPORT_NO_DEFINITIONS = "Nenhuma definição de atividade. Defina-as na aplicação do telemóvel."
    override val CHOOSE_SPORT_DEFAULT_NAME = "Atividade padrão"

    // Statistics
    override val STATS_NO_WIDGETS = "Nenhum campo selecionado"
    override val STATS_PERIOD_TODAY = "Hoje"
    override val STATS_PERIOD_7_DAYS = "Últimos 7 dias"
    override val STATS_PERIOD_30_DAYS = "Últimos 30 dias"
    override val STATS_PERIOD_YEAR = "Último ano"
    override fun statsPeriodCustom(days: Int) = if (days == 1) "Último dia" else "Últimos $days dias"

    override val STATS_WIDGET_COUNT = "Número de atividades"
    override val STATS_WIDGET_DISTANCE_GPS = "Distância (GPS)"
    override val STATS_WIDGET_STEPS_ALL = "Passos totais"
    override val STATS_WIDGET_CALORIES = "Calorias queimadas"
    override val STATS_WIDGET_DISTANCE_STEPS = "Distância (passos)"
    override val STATS_WIDGET_ASCENT = "Ganho de elevação"
    override val STATS_WIDGET_DESCENT = "Perda de elevação"

    // Workout Ready
    override val WORKOUT_READY_START = "Iniciar"
    override val WORKOUT_READY_BACK = "Voltar"

    // Settings
    override val SETTINGS_TITLE = "Definições"
    override val SETTINGS_HEALTH_DATA = "Dados de saúde"
    override val SETTINGS_SCREEN = "Ecrã"
    override val SETTINGS_SCREEN_ALWAYS_ON = "Sempre ligado"
    override val SETTINGS_SCREEN_AMBIENT = "Modo ambiente"
    override val SETTINGS_SCREEN_AUTO = "Modo automático"
    override val SETTINGS_CLOCK_COLOR = "Cor do relógio"
    override val SETTINGS_SCREEN_BEHAVIOR_TITLE = "Comportamento do ecrã"
    override val SETTINGS_LANGUAGE = "Idioma"
    override val SETTINGS_LANGUAGE_SELECTION_TITLE = "Escolher idioma"

    // Colors
    override val COLOR_RED = "Vermelho"
    override val COLOR_WHITE = "Branco"
    override val COLOR_GREEN = "Verde"
    override val COLOR_YELLOW = "Amarelo"
    override val COLOR_BLUE = "Azul"
    override val COLOR_BLACK = "Preto"
    override val COLOR_NONE = "Nenhuma"
    override val COLOR_CUSTOM = "Personalizada"

    // Health Data
    override val HEALTH_GENDER = "Género"
    override val HEALTH_AGE = "Idade"
    override val HEALTH_WEIGHT = "Peso"
    override val HEALTH_HEIGHT = "Altura"
    override val HEALTH_STEP_LENGTH = "Comp. do passo"
    override val HEALTH_RESTING_HR = "FC em repouso"
    override val HEALTH_MAX_HR = "FC máxima"
    override val HEALTH_VO2_MAX = "VO2 Max"
    override val HEALTH_SAVE = "Guardar"
    override val HEALTH_CHOOSE_GENDER = "Escolher género"
    override val GENDER_MALE = "Masculino"
    override val GENDER_FEMALE = "Feminino"

    override fun healthAgeValue(age: Int) = if (age == 1) "1 ano" else "$age anos"
    override fun healthWeightValue(weight: Double) = if (weight == weight.toInt().toDouble()) "${weight.toInt()} kg" else String.format(Locale.US, "%.1f kg", weight)
    override fun healthHeightValue(height: Double) = if (height == height.toInt().toDouble()) "${height.toInt()} cm" else String.format(Locale.US, "%.1f cm", height)
    override fun healthStepLengthValue(length: Int) = "$length cm"
    override fun healthHRValue(hr: Int) = "$hr BPM"
    override fun healthVO2MaxValue(vo2: Double?) = vo2?.let { String.format(Locale.US, "%.1f", it) } ?: "--"

    // Units
    override val UNIT_YEARS = "anos"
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
    override val WORKOUT_ERROR_CONFIG = "Erro de config."
    override val WORKOUT_LABEL_TIMER = "TEMPO DE TREINO"
    override val WORKOUT_LABEL_STEPS = "Passos"
    override val WORKOUT_LABEL_DISTANCE = "Distância"
    override val WORKOUT_LABEL_SPEED = "Velocidade"
    override val WORKOUT_LABEL_HR = "Freq. cardíaca"
    override val WORKOUT_LABEL_PRESSURE = "Pressão"
    override val WORKOUT_LABEL_ALTITUDE = "Altitude"

    // Sensors Names (for WorkoutDefinition)
    override val SENSOR_HEART_RATE = "Frequência cardíaca"
    override val SENSOR_CALORIES_SUM = "Calorias queimadas"
    override val SENSOR_CALORIES_MIN = "Calorias por minuto"
    override val SENSOR_STEPS = "Passos"
    override val SENSOR_STEPS_MIN = "Cadência (passos/min)"
    override val SENSOR_DISTANCE_STEPS = "Distância (passos)"
    override val SENSOR_SPEED_GPS = "Velocidade"
    override val SENSOR_SPEED_STEPS = "Velocidade (passos)"
    override val SENSOR_DISTANCE_GPS = "Distância"
    override val SENSOR_ALTITUDE = "Altitude"
    override val SENSOR_TOTAL_ASCENT = "Subida total"
    override val SENSOR_TOTAL_DESCENT = "Descida total"
    override val SENSOR_PRESSURE = "Pressão atm."
    override val SENSOR_MAP = "Dados de localização"

    // Workout Controls
    override val WORKOUT_RESUME = "Retomar"
    override val WORKOUT_PAUSE = "Pausa"
    override val WORKOUT_FINISH = "Terminar"
    override val WORKOUT_START = "Iniciar"
    override val WORKOUT_STOP = "Parar"
    override val WORKOUT_READY_MSG = "Usar DynamicWorkoutScreen"

    // Summary
    override val SUMMARY_TITLE = "RESUMO"
    override val SUMMARY_CONFIRM_DESC = "Confirmar"
    override val SUMMARY_DURATION = "Duração"
    override val SUMMARY_AVG_HR = "FC média"
    override val SUMMARY_MAX_HR = "FC máxima"
    override val SUMMARY_AVG_SPEED = "Velocidade média"
    override val SUMMARY_MAX_SPEED = "Velocidade máxima"
    override val SUMMARY_AVG_SPEED_STEPS = "Velocidade média (passos)"
    override val SUMMARY_MAX_SPEED_STEPS = "Velocidade máxima (passos)"
    override val SUMMARY_DISTANCE = "Distância"
    override val SUMMARY_DISTANCE_STEPS = "Distância (passos)"
    override val SUMMARY_STEPS = "Passos"
    override val SUMMARY_TOTAL_ASCENT = "Subida total"
    override val SUMMARY_TOTAL_DESCENT = "Descida total"
    override val SUMMARY_CALORIES = "Calorias"

    // General
    override val GEN_ACTIVITY = "Atividade"
    override val VAL_EMPTY = "--"

    // Complication / Tile
    override val COMP_MON = "Seg"
    override val COMP_TUE = "Ter"
    override val COMP_WED = "Qua"
    override val COMP_THU = "Qui"
    override val COMP_FRI = "Sex"
    override val COMP_SAT = "Sáb"
    override val COMP_SUN = "Dom"

    override val COMP_MONDAY = "Segunda-feira"
    override val COMP_TUESDAY = "Terça-feira"
    override val COMP_WEDNESDAY = "Quarta-feira"
    override val COMP_THURSDAY = "Quinta-feira"
    override val COMP_FRIDAY = "Sexta-feira"
    override val COMP_SATURDAY = "Sábado"
    override val COMP_SUNDAY = "Domingo"

    override val TILE_HELLO = "Olá!"

    //Stats page
    override val STATS_WIDGET_MAX_SPEED = "Velocidade máx."
    override val STATS_WIDGET_MAX_ALTITUDE = "Altitude máx."
    override val STATS_WIDGET_MAX_ELEVATION_GAIN = "Maior ganho de elevação"
    override val STATS_WIDGET_MAX_DISTANCE = "Maior distância"
    override val STATS_WIDGET_MAX_DURATION = "Maior duração"
    override val STATS_WIDGET_MAX_CALORIES = "Máximo de calorias"
    override val STATS_WIDGET_MAX_AVG_CADENCE = "Maior cadência média"
    override val STATS_WIDGET_MAX_AVG_SPEED = "Maior velocidade média"
    override val RECOVERY_PAUSED_TITLE = "Treino em pausa"
    override val RECOVERY_PAUSED_SUBTITLE = "Retomar ou terminar e guardar?"

    // Permissions
    override val PERM_DENIED_TITLE = "Sem permissões"
    override val PERM_DENIED_DESC = "Necessário para sensores"
    override val PERM_REQUEST_BTN = "Conceder"
    override val PERM_OPEN_SETTINGS = "Definições"
    override val PERM_CONTINUE_WITHOUT = "Continuar mesmo assim"
    override val PERM_LABEL_LOCATION = "GPS"
    override val PERM_LABEL_BODY_SENSORS = "Freq. cardíaca"
    override val PERM_LABEL_ACTIVITY_RECOGNITION = "Passos"
    override val SETTINGS_VERSION = "Versão"
}