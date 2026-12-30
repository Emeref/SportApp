package com.example.sportapp.presentation

import android.Manifest
import android.app.ActivityManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import androidx.wear.compose.material.dialog.Dialog
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.example.sportapp.LocalWearTexts
import com.example.sportapp.config.LocalWearFeatureFlags
import com.example.sportapp.config.WearFeatureFlagProvider
import com.example.sportapp.presentation.components.LocalIsAmbient
import com.example.sportapp.presentation.components.wearRotaryScroll
import com.example.sportapp.presentation.menu.ChooseSportScreen
import com.example.sportapp.presentation.menu.MainMenuScreen
import com.example.sportapp.presentation.menu.StatisticsScreen
import com.example.sportapp.presentation.menu.WorkoutReadyScreen
import com.example.sportapp.presentation.settings.*
import com.example.sportapp.presentation.theme.SportAppTheme
import com.example.sportapp.presentation.workout.DynamicWorkoutScreen
import com.example.sportapp.presentation.workout.OrphanedWorkoutRecoveryManager
import com.example.sportapp.presentation.workout.RecoveryOutcome
import com.example.sportapp.presentation.workout.WearElevationMigrationManager
import com.example.sportapp.presentation.workout.WorkoutService
import com.example.sportapp.presentation.workout.WorkoutSummaryScreen
import com.google.gson.Gson
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var settingsManager: SettingsManager

    @Inject
    lateinit var iconManager: IconManager

    @Inject
    lateinit var featureFlagProvider: WearFeatureFlagProvider

    @Inject
    lateinit var orphanedWorkoutRecoveryManager: OrphanedWorkoutRecoveryManager

    @Inject
    lateinit var wearElevationMigrationManager: WearElevationMigrationManager

    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
            _isAmbient.value = true
        }

        override fun onExitAmbient() {
            _isAmbient.value = false
        }

        override fun onUpdateAmbient() {
        }
    }

    private val ambientObserver = AmbientLifecycleObserver(this, ambientCallback)
    private val _isAmbient = mutableStateOf(false)
    
    private val navigationIntentId = MutableStateFlow<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        
        lifecycle.addObserver(ambientObserver)
        handleIntent(intent)
        
        setContent {
            val navController = rememberSwipeDismissableNavController()
            val scope = rememberCoroutineScope()
            
            val isAmbient by _isAmbient
            
            val settingsState by settingsManager.settingsFlow.collectAsState(initial = UserSettings(
                clockColor = Color.Red,
                healthData = HealthData(),
                screenBehavior = ScreenBehavior.KEEP_SCREEN_ON,
                language = AppLanguage.POLISH,
                watchStatsWidgets = emptyList(),
                watchStatsPeriod = ReportingPeriod.WEEK,
                watchStatsCustomDays = 7,
                activeIconTier = 0
            ))
            
            var selectedClockColor by remember { mutableStateOf<Color?>(Color.Red) }
            var healthData by remember { mutableStateOf(HealthData()) }
            var screenBehavior by remember { mutableStateOf(ScreenBehavior.KEEP_SCREEN_ON) }
            var currentLanguage by remember { mutableStateOf(AppLanguage.POLISH) }
            var activeIconTier by remember { mutableIntStateOf(-1) } // Start with -1 to trigger initial sync

            LaunchedEffect(settingsState.activeIconTier, featureFlagProvider.isSupportBillingEnabled) {
                val effectiveTier = iconManager.resolveEffectiveTier(settingsState.activeIconTier)
                if (activeIconTier != effectiveTier) {
                    val isInitial = activeIconTier == -1
                    activeIconTier = effectiveTier

                    // Update system-level icon settings
                    updateTaskDescription(activeIconTier)

                    if (!isInitial) {
                        iconManager.setActiveTier(activeIconTier)
                    }
                }
            }

            LaunchedEffect(settingsState) {
                selectedClockColor = settingsState.clockColor
                healthData = settingsState.healthData
                screenBehavior = settingsState.screenBehavior
                currentLanguage = settingsState.language
            }

            // Ensure correct alias on startup (forcing DefaultAlias when support_billing is disabled)
            LaunchedEffect(Unit) {
                val currentSettings = settingsManager.settingsFlow.first()
                val effectiveTier = iconManager.resolveEffectiveTier(currentSettings.activeIconTier)
                iconManager.setActiveTier(effectiveTier)
                updateTaskDescription(effectiveTier)
            }

            val targetWorkoutId by navigationIntentId.collectAsState()
            LaunchedEffect(targetWorkoutId) {
                targetWorkoutId?.let { id ->
                    if (id == -1L) {
                        navController.navigate("choose_sport") {
                            popUpTo("main_menu") { inclusive = false }
                            launchSingleTop = true
                        }
                    } else {
                        navController.navigate("dynamic_workout/$id") {
                            popUpTo("main_menu") { inclusive = false }
                            launchSingleTop = true
                        }
                    }
                    navigationIntentId.value = null
                }
            }
            
            val permissions = mutableListOf(
                Manifest.permission.BODY_SENSORS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACTIVITY_RECOGNITION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }

            val launcher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { }

            LaunchedEffect(Unit) {
                launcher.launch(permissions.toTypedArray())
            }

            var currentSummaryData by remember { mutableStateOf<Pair<String, List<Pair<String, String>>>?>(null) }
            var resumablePausedSession by remember { mutableStateOf<RecoveryOutcome.PausedSessionResumable?>(null) }

            // Check for in-memory running workout or orphaned session after battery death / process restart
            LaunchedEffect(Unit) {
                if (WorkoutService.isSessionInMemory()) {
                    val activeDefId = WorkoutService.currentInMemoryDefinitionId()
                    if (activeDefId >= 0L) {
                        navigationIntentId.value = activeDefId
                    }
                } else {
                    when (val outcome = orphanedWorkoutRecoveryManager.inspectAndRecover()) {
                        is RecoveryOutcome.PausedSessionResumable -> {
                            resumablePausedSession = outcome
                        }
                        else -> Unit
                    }
                    wearElevationMigrationManager.triggerMigrationIfNeeded()
                }
            }

            CompositionLocalProvider(
                LocalWearTexts provides currentLanguage.texts,
                LocalWearFeatureFlags provides featureFlagProvider.flags,
                LocalIsAmbient provides isAmbient
            ) {
                SportAppTheme {
                    val texts = LocalWearTexts.current

                    val recoveryListState = rememberScalingLazyListState()
                    Dialog(
                        showDialog = resumablePausedSession != null,
                        onDismissRequest = { resumablePausedSession = null },
                        scrollState = recoveryListState
                    ) {
                        val paused = resumablePausedSession
                        if (paused != null) {
                            ScalingLazyColumn(
                                state = recoveryListState,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp).wearRotaryScroll(recoveryListState),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                item {
                                    Text(
                                        text = texts.RECOVERY_PAUSED_TITLE,
                                        style = MaterialTheme.typography.title3,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                item {
                                    Text(
                                        text = texts.RECOVERY_PAUSED_SUBTITLE,
                                        style = MaterialTheme.typography.caption2,
                                        color = Color.LightGray,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                item {
                                    Chip(
                                        onClick = {
                                            val resumeIntent = Intent(this@MainActivity, WorkoutService::class.java).apply {
                                                action = WorkoutService.ACTION_RESUME_RECOVERED
                                                putExtra(WorkoutService.EXTRA_RECOVERED_WORKOUT_ID, paused.workoutId)
                                                putExtra(WorkoutService.EXTRA_DEFINITION_ID, paused.definitionId)
                                                putExtra(WorkoutService.EXTRA_HEALTH_DATA_JSON, Gson().toJson(healthData))
                                            }
                                            startForegroundService(resumeIntent)
                                            resumablePausedSession = null
                                            if (paused.definitionId >= 0L) {
                                                navController.navigate("dynamic_workout/${paused.definitionId}") {
                                                    popUpTo("main_menu") { inclusive = false }
                                                    launchSingleTop = true
                                                }
                                            }
                                        },
                                        label = { Text(texts.WORKOUT_RESUME) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                item {
                                    Chip(
                                        onClick = {
                                            val workoutIdToFinalize = paused.workoutId
                                            resumablePausedSession = null
                                            scope.launch {
                                                orphanedWorkoutRecoveryManager.finalizePausedSession(workoutIdToFinalize)
                                            }
                                        },
                                        label = { Text(texts.WORKOUT_FINISH) },
                                        colors = ChipDefaults.secondaryChipColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    Scaffold(
                        timeText = { 
                            if (selectedClockColor != null && !isAmbient) {
                                TimeText(
                                    timeTextStyle = MaterialTheme.typography.caption1.copy(
                                        color = selectedClockColor!!
                                    )
                                )
                            }
                        }
                    ) {
                        SwipeDismissableNavHost(
                            navController = navController,
                            startDestination = "main_menu"
                        ) {
                            composable("main_menu") { MainMenuScreen(navController, activeIconTier) }
                            composable("choose_sport") { ChooseSportScreen(navController) }
                            composable(
                                "workout_ready/{definitionId}",
                                arguments = listOf(navArgument("definitionId") { type = NavType.LongType })
                            ) { backStackEntry ->
                                val definitionId = backStackEntry.arguments?.getLong("definitionId") ?: 0L
                                WorkoutReadyScreen(navController, definitionId)
                            }
                            composable("statistics") { StatisticsScreen() }
                            composable("settings") { 
                                SettingsScreen(
                                    navController = navController, 
                                    currentClockColor = selectedClockColor,
                                    currentScreenBehavior = screenBehavior,
                                    currentLanguage = currentLanguage
                                ) 
                            }
                            // ... reszta composables pozostaje bez zmian ...
                            composable("screen_behavior_selection") {
                                ScreenBehaviorSelectionScreen(screenBehavior) {
                                    screenBehavior = it
                                    scope.launch { settingsManager.saveScreenBehavior(it) }
                                }
                            }
                            composable("clock_color_selection") {
                                ClockColorSelectionScreen(selectedClockColor) { 
                                    selectedClockColor = it
                                    scope.launch { settingsManager.saveClockColor(it) }
                                }
                            }
                            composable("language_selection") {
                                LanguageSelectionScreen(currentLanguage) {
                                    currentLanguage = it
                                    scope.launch { settingsManager.saveLanguage(it) }
                                    navController.popBackStack()
                                }
                            }
                            composable("health_data") { 
                                HealthDataScreen(
                                    data = healthData,
                                    onNavigateToGender = { navController.navigate("health_gender") },
                                    onNavigateToAge = { navController.navigate("health_age") },
                                    onNavigateToWeight = { navController.navigate("health_weight") },
                                    onNavigateToHeight = { navController.navigate("health_height") },
                                    onNavigateToRestingHR = { navController.navigate("health_resting_hr") },
                                    onNavigateToMaxHR = { navController.navigate("health_max_hr") },
                                    onNavigateToStepLength = { navController.navigate("health_step_length") },
                                    onNavigateToVO2Max = { navController.navigate("health_vo2_max") }
                                ) 
                            }
                            composable("health_gender") {
                                GenderSelectionScreen(healthData.gender) { 
                                    healthData = healthData.copy(gender = it)
                                    scope.launch { settingsManager.saveHealthData(healthData) }
                                }
                            }
                            composable("health_age") {
                                NumericInputScreen(
                                    label = texts.HEALTH_AGE,
                                    value = healthData.age,
                                    range = 16..120,
                                    unit = texts.UNIT_YEARS,
                                    onValueChange = { 
                                        healthData = healthData.copy(age = it, maxHR = 220 - it)
                                        scope.launch { settingsManager.saveHealthData(healthData) }
                                    },
                                    onDone = { navController.popBackStack() }
                                )
                            }
                            composable("health_weight") {
                                NumericInputScreen(
                                    label = texts.HEALTH_WEIGHT,
                                    value = healthData.weight.toInt(),
                                    range = 30..250,
                                    unit = texts.UNIT_KG,
                                    onValueChange = { 
                                        healthData = healthData.copy(weight = it.toDouble())
                                        scope.launch { settingsManager.saveHealthData(healthData) }
                                    },
                                    onDone = { navController.popBackStack() }
                                )
                            }
                            composable("health_height") {
                                NumericInputScreen(
                                    label = texts.HEALTH_HEIGHT,
                                    value = healthData.height.toInt(),
                                    range = 100..230,
                                    unit = texts.UNIT_CM,
                                    onValueChange = { 
                                        healthData = healthData.copy(height = it.toDouble())
                                        scope.launch { settingsManager.saveHealthData(healthData) }
                                    },
                                    onDone = { navController.popBackStack() }
                                )
                            }
                            composable("health_resting_hr") {
                                NumericInputScreen(
                                    label = texts.HEALTH_RESTING_HR,
                                    value = healthData.restingHR,
                                    range = 30..120,
                                    unit = texts.UNIT_BPM,
                                    onValueChange = { 
                                        healthData = healthData.copy(restingHR = it)
                                        scope.launch { settingsManager.saveHealthData(healthData) }
                                    },
                                    onDone = { navController.popBackStack() }
                                )
                            }
                            composable("health_max_hr") {
                                NumericInputScreen(
                                    label = texts.HEALTH_MAX_HR,
                                    value = healthData.maxHR,
                                    range = 80..240,
                                    unit = texts.UNIT_BPM,
                                    onValueChange = { 
                                        healthData = healthData.copy(maxHR = it)
                                        scope.launch { settingsManager.saveHealthData(healthData) }
                                    },
                                    onDone = { navController.popBackStack() }
                                )
                            }
                            composable("health_step_length") {
                                NumericInputScreen(
                                    label = texts.HEALTH_STEP_LENGTH,
                                    value = healthData.stepLength,
                                    range = 30..150,
                                    unit = texts.UNIT_CM,
                                    onValueChange = { 
                                        healthData = healthData.copy(stepLength = it)
                                        scope.launch { settingsManager.saveHealthData(healthData) }
                                    },
                                    onDone = { navController.popBackStack() }
                                )
                            }
                            composable("health_vo2_max") {
                                NumericInputScreen(
                                    label = texts.HEALTH_VO2_MAX,
                                    value = healthData.vo2Max?.toInt() ?: 40,
                                    range = 10..90,
                                    unit = texts.UNIT_VO2_MAX,
                                    onValueChange = { 
                                        healthData = healthData.copy(vo2Max = it.toDouble())
                                        scope.launch { settingsManager.saveHealthData(healthData) }
                                    },
                                    onDone = { navController.popBackStack() }
                                )
                            }
                            composable("dynamic_workout/{definitionId}", arguments = listOf(navArgument("definitionId") { type = NavType.LongType })) { backStackEntry ->
                                val definitionId = backStackEntry.arguments?.getLong("definitionId") ?: 0L
                                DynamicWorkoutScreen(definitionId = definitionId, clockColor = selectedClockColor, healthData = healthData, screenBehavior = screenBehavior, isAmbient = isAmbient, onEndWorkout = { name, summary ->
                                    currentSummaryData = name to summary
                                    navController.navigate("workout_summary") { popUpTo("main_menu") { inclusive = false } }
                                })
                            }
                            composable("workout_summary") {
                                val data = currentSummaryData
                                if (data != null) {
                                    WorkoutSummaryScreen(title = data.first, summaryData = data.second, onConfirm = {
                                        currentSummaryData = null
                                        navController.popBackStack("main_menu", inclusive = false)
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun updateTaskDescription(tier: Int) {
        try {
            val iconRes = iconManager.getIconResourceForTier(tier)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setTaskDescription(
                    ActivityManager.TaskDescription.Builder()
                        .setLabel(getString(com.example.sportapp.R.string.app_name))
                        .setIcon(iconRes)
                        .build()
                )
            } else {
                val bitmap = BitmapFactory.decodeResource(resources, iconRes)
                if (bitmap != null) {
                    @Suppress("DEPRECATION")
                    setTaskDescription(
                        ActivityManager.TaskDescription(
                            getString(com.example.sportapp.R.string.app_name),
                            bitmap
                        )
                    )
                }
            }
            Log.d("MainActivity", "TaskDescription updated for tier $tier")
        } catch (e: Exception) {
            Log.e("MainActivity", "Failed to update task description", e)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.let {
            if (it.hasExtra("EXTRA_DEFINITION_ID")) {
                val definitionId = it.getLongExtra("EXTRA_DEFINITION_ID", -1L)
                navigationIntentId.value = definitionId
            } else if (it.action == "com.example.sportapp.ACTION_NAVIGATE_TO_WORKOUT") {
                val definitionId = it.getLongExtra("definitionId", -1L)
                if (definitionId != -1L) {
                    navigationIntentId.value = definitionId
                }
            }
        }
    }
}
