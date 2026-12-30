package com.example.sportapp.presentation.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandIn
import androidx.compose.animation.shrinkOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.MobileTexts
import com.example.sportapp.R
import com.example.sportapp.config.LocalFeatureFlags
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.data.model.getLocalizedActivityName
import com.example.sportapp.presentation.definitions.getIconForName
import com.example.sportapp.presentation.getAppLogoRes
import com.example.sportapp.presentation.phoneworkout.PhoneSensorCapabilityResolver
import com.example.sportapp.presentation.phoneworkout.PhoneWorkoutStatus
import com.example.sportapp.presentation.settings.ReportingPeriod
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToStats: () -> Unit,
    onNavigateToActivityList: () -> Unit,
    onNavigateToLiveTracking: () -> Unit,
    onSettingsClick: () -> Unit
) {
    val texts = LocalMobileTexts.current
    val featureFlags = LocalFeatureFlags.current
    val context = LocalContext.current
    val stats by viewModel.stats.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val isElevationMigrating by viewModel.isElevationMigrating.collectAsStateWithLifecycle()
    val elevationMigrationSuccessCount by viewModel.elevationMigrationSuccessCount.collectAsStateWithLifecycle()
    val elevationMigrationFailedItems by viewModel.elevationMigrationFailedItems.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsState()
    val locationDefinitions by viewModel.locationDefinitions.collectAsState()
    val activeWorkoutData by viewModel.activeWorkoutData.collectAsState()
    val activeDefinition by viewModel.activeDefinition.collectAsState()
    val formattedDuration by viewModel.formattedDuration.collectAsState()
    val isPaused by viewModel.isPaused.collectAsState()
    val phoneWorkoutState by viewModel.phoneWorkoutState.collectAsStateWithLifecycle()
    val isWatchConnected by viewModel.isWatchConnected.collectAsStateWithLifecycle()
    val phoneSensorCapabilities by viewModel.phoneSensorCapabilities.collectAsStateWithLifecycle()

    val isPhoneWorkoutActive = featureFlags.isEffectivePhoneWorkoutEnabled && phoneWorkoutState.isActiveOrPaused
    val hasActiveWorkout = isPhoneWorkoutActive || activeWorkoutData != null

    val snackbarHostState = remember { SnackbarHostState() }
    var showSecretPopup by remember { mutableStateOf(false) }
    var showActivitySelection by remember { mutableStateOf(false) }
    var startOnPhoneSelected by remember { mutableStateOf(false) }
    var userToggledStartTarget by remember { mutableStateOf(false) }
    var pendingPhoneDefinition by remember { mutableStateOf<WorkoutDefinition?>(null) }
    val sheetState = rememberModalBottomSheetState()

    val phoneWorkoutPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshStartSheetEnvironment()
        val def = pendingPhoneDefinition
        pendingPhoneDefinition = null
        if (def != null) {
            viewModel.startActivityOnPhone(def)
        }
    }

    LaunchedEffect(showActivitySelection) {
        if (showActivitySelection) {
            userToggledStartTarget = false
            startOnPhoneSelected = featureFlags.isEffectivePhoneWorkoutEnabled && isWatchConnected == false
            viewModel.refreshStartSheetEnvironment()
        }
    }

    LaunchedEffect(isWatchConnected, showActivitySelection) {
        if (showActivitySelection && featureFlags.isEffectivePhoneWorkoutEnabled && !userToggledStartTarget && isWatchConnected != null) {
            startOnPhoneSelected = isWatchConnected == false
        }
    }

    val activeWidgets = settings.widgets.filter { it.isEnabled }

    val title = if (activeWidgets.isEmpty()) {
        texts.HOME_NO_WIDGETS
    } else {
        when (settings.period) {
            ReportingPeriod.TODAY -> texts.homeResultsToday()
            ReportingPeriod.WEEK -> texts.homeResultsWeek()
            ReportingPeriod.MONTH -> texts.homeResultsMonth()
            ReportingPeriod.YEAR -> texts.homeResultsYear()
            ReportingPeriod.CUSTOM -> texts.homeResultsCustom(settings.customDays)
        }
    }

    if (featureFlags.isLiveTrackingEnabled) {
        LaunchedEffect(Unit) {
            viewModel.navigationEvent.collect { event ->
                if (event == "live_tracking") {
                    onNavigateToLiveTracking()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.errorEvent.collect { errorCode ->
            val message = when (errorCode) {
                "ERROR_WEARABLE_NOT_AVAILABLE" -> texts.ERROR_WEARABLE_NOT_AVAILABLE
                "ERROR_NO_WATCH_CONNECTED" -> texts.ERROR_NO_WATCH_CONNECTED
                HomeViewModel.ERROR_WORKOUT_ALREADY_ACTIVE -> texts.ERROR_WORKOUT_ALREADY_ACTIVE
                else -> errorCode
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(elevationMigrationSuccessCount) {
        val count = elevationMigrationSuccessCount
        if (count != null && count > 0) {
            try {
                snackbarHostState.showSnackbar(texts.elevationMigrationSuccess(count))
            } finally {
                viewModel.consumeElevationMigrationSuccess()
            }
        }
    }

    if (elevationMigrationFailedItems.isNotEmpty()) {
        val dateFormatter = remember { DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm") }
        AlertDialog(
            onDismissRequest = { viewModel.dismissElevationMigrationFailedReport() },
            title = { Text(texts.ELEVATION_MIGRATION_PARTIAL_TITLE) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = texts.ELEVATION_MIGRATION_PARTIAL_DESC,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    elevationMigrationFailedItems.forEach { item ->
                        val localizedName = getLocalizedActivityName(item.activityName, texts)
                        val formattedDate = Instant.ofEpochMilli(item.startTime)
                            .atZone(ZoneId.systemDefault())
                            .format(dateFormatter)
                        Text(
                            text = "• $localizedName — $formattedDate",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.dismissElevationMigrationFailedReport() }) {
                    Text(texts.ACTIVITY_OK)
                }
            }
        )
    }

    if (showSecretPopup) {
        Dialog(onDismissRequest = { showSecretPopup = false }) {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(onClick = { showSecretPopup = false }) {
                            Icon(Icons.Default.Close, contentDescription = texts.HOME_CLOSE)
                        }
                    }
                    Text(texts.HOME_SECRET_TITLE, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }

    if (showActivitySelection) {
        ModalBottomSheet(
            onDismissRequest = { showActivitySelection = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = texts.LIVE_TRACKING_SELECT_ACTIVITY,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                if (featureFlags.isEffectivePhoneWorkoutEnabled) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        SegmentedButton(
                            selected = !startOnPhoneSelected,
                            onClick = {
                                userToggledStartTarget = true
                                startOnPhoneSelected = false
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.Watch,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        ) {
                            Text(texts.START_TARGET_WATCH)
                        }
                        SegmentedButton(
                            selected = startOnPhoneSelected,
                            onClick = {
                                userToggledStartTarget = true
                                startOnPhoneSelected = true
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.Smartphone,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        ) {
                            Text(texts.START_TARGET_PHONE)
                        }
                    }

                    if (startOnPhoneSelected) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isWatchConnected == false) {
                                    Text(
                                        text = texts.PHONE_WORKOUT_WATCH_OFFLINE_HINT,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                val availableSensors = buildList {
                                    if (phoneSensorCapabilities.hasGpsHardware) add("GPS")
                                    if (phoneSensorCapabilities.hasBarometer) add(texts.PHONE_WORKOUT_SENSOR_BAROMETER)
                                    if (phoneSensorCapabilities.hasStepCounter) add(texts.PHONE_WORKOUT_SENSOR_STEPS)
                                }
                                if (availableSensors.isNotEmpty()) {
                                    Text(
                                        text = "${texts.PHONE_WORKOUT_SENSORS_PREFIX} ${availableSensors.joinToString(", ")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = texts.PHONE_WORKOUT_NO_HR_NOTE,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                LazyColumn {
                    items(locationDefinitions, key = { it.id }) { definition ->
                        ListItem(
                            headlineContent = { Text(getLocalizedActivityName(definition.name, texts)) },
                            leadingContent = {
                                Icon(
                                    imageVector = getIconForName(definition.iconName),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp)
                                )
                            },
                            modifier = Modifier.clickable {
                                showActivitySelection = false
                                if (featureFlags.isEffectivePhoneWorkoutEnabled && startOnPhoneSelected) {
                                    val caps = PhoneSensorCapabilityResolver.detect(context)
                                    val plan = PhoneSensorCapabilityResolver.resolveHardwarePlan(definition, caps)
                                    val missingPermissions = buildList {
                                        if (plan.needsLocationPermissionWarning) {
                                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                        }
                                        if (plan.needsActivityPermissionWarning) {
                                            add(Manifest.permission.ACTIVITY_RECOGNITION)
                                        }
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                        ) {
                                            add(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                    if (missingPermissions.isNotEmpty()) {
                                        pendingPhoneDefinition = definition
                                        phoneWorkoutPermissionLauncher.launch(missingPermissions.toTypedArray())
                                    } else {
                                        viewModel.startActivityOnPhone(definition)
                                    }
                                } else {
                                    viewModel.startActivityOnWatch(definition)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { 
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = getAppLogoRes(settings.activeIconTier)),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp).padding(end = 8.dp)
                        )
                        Text(texts.HOME_TITLE)
                    }
                },
                navigationIcon = {
                    if (isSyncing) {
                        Box(modifier = Modifier.padding(12.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    } else {
                        IconButton(onClick = { viewModel.triggerSync() }) {
                            Icon(Icons.Default.Sync, contentDescription = texts.HOME_SYNC)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onSettingsClick) {
                        Icon(Icons.Default.Settings, contentDescription = texts.HOME_OPTIONS)
                    }
                }
            )
        },
        floatingActionButton = {
            if (featureFlags.isLiveTrackingEnabled) {
                if (!hasActiveWorkout) {
                    FloatingActionButton(onClick = { showActivitySelection = true }) {
                        Icon(Icons.Default.Add, contentDescription = texts.HOME_START_LIVE)
                    }
                } else {
                    ExtendedFloatingActionButton(
                        onClick = onNavigateToLiveTracking,
                        icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                        text = { Text(texts.HOME_RESUME_TRACKING) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isElevationMigrating) {
                item(key = "elevation_migration_progress") {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = texts.ELEVATION_MIGRATION_IN_PROGRESS,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            item(key = "active_workout") {
                AnimatedVisibility(
                    visible = featureFlags.isLiveTrackingEnabled && hasActiveWorkout,
                    enter = expandIn(),
                    exit = shrinkOut()
                ) {
                    if (isPhoneWorkoutActive) {
                        ActiveWorkoutCard(
                            definitionName = getLocalizedActivityName(
                                phoneWorkoutState.definition?.name ?: texts.HOME_ACTIVE_WORKOUT,
                                texts
                            ),
                            iconName = phoneWorkoutState.definition?.iconName ?: "DirectionsRun",
                            duration = formatDuration(phoneWorkoutState.durationSeconds),
                            isPaused = phoneWorkoutState.status == PhoneWorkoutStatus.PAUSED,
                            data = phoneWorkoutState.liveMetrics,
                            sourceBadge = texts.START_TARGET_PHONE,
                            texts = texts,
                            onClick = onNavigateToLiveTracking
                        )
                    } else {
                        ActiveWorkoutCard(
                            definitionName = getLocalizedActivityName(activeDefinition?.name ?: texts.HOME_ACTIVE_WORKOUT, texts),
                            iconName = activeDefinition?.iconName ?: "DirectionsRun",
                            duration = formattedDuration,
                            isPaused = isPaused,
                            data = activeWorkoutData ?: emptyMap(),
                            sourceBadge = null,
                            texts = texts,
                            onClick = onNavigateToLiveTracking
                        )
                    }
                }
            }

            item(key = "period_title") {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                )
            }

            // Dynamiczne Widgety
            items(
                items = activeWidgets.chunked(2),
                key = { row -> "home_widget_row_${row.joinToString("_") { it.id }}" }
            ) { rowItems ->
                if (rowItems.size == 2) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WidgetFactory(rowItems[0].id, stats, Modifier.weight(1f))
                        WidgetFactory(rowItems[1].id, stats, Modifier.weight(1f))
                    }
                } else {
                    WidgetFactory(rowItems[0].id, stats, Modifier.fillMaxWidth())
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            item(key = "navigation_actions") {
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = onNavigateToStats, modifier = Modifier.fillMaxWidth()) {
                    Text(texts.HOME_GENERAL_STATS)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onNavigateToActivityList, modifier = Modifier.fillMaxWidth()) {
                    Text(texts.HOME_WORKOUT_DETAILS)
                }
            }

            item(key = "footer_logo") {
                Spacer(modifier = Modifier.height(24.dp))
                Image(
                    painter = painterResource(id = getAppLogoRes(settings.activeIconTier)),
                    contentDescription = texts.HOME_LOGO_DESC,
                    modifier = Modifier
                        .height(40.dp)
                        .padding(vertical = 8.dp)
                        .clickable { showSecretPopup = true }
                )
            }
        }
    }
}

@Composable
fun ActiveWorkoutCard(
    definitionName: String,
    iconName: String,
    duration: String,
    isPaused: Boolean = false,
    data: Map<String, String>,
    sourceBadge: String? = null,
    texts: MobileTexts,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp)
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = getIconForName(iconName),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = definitionName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (!sourceBadge.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = sourceBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        if (isPaused) {
                            Text(
                                text = texts.LIVE_TRACKING_PAUSED,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                Text(
                    text = duration,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            
            Spacer(modifier = Modifier.height(12.dp))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                data["bpm"]?.let {
                    LiveMiniStat(label = texts.SENSOR_HEART_RATE, value = it)
                }
                data["distanceGps"]?.let {
                    LiveMiniStat(label = texts.SENSOR_DISTANCE_GPS, value = it)
                }
                data["speedGps"]?.let {
                    LiveMiniStat(label = texts.SENSOR_SPEED_GPS, value = it)
                }
            }
        }
    }
}

@Composable
fun LiveMiniStat(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
        Text(text = value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun WidgetFactory(id: String, stats: Map<String, Any>, modifier: Modifier) {
    val texts = LocalMobileTexts.current
    val label = texts.getWidgetLabel(id)
    
    val value = when (id) {
        "count" -> formatLargeNumber(stats["count"])
        "calories" -> "${formatLargeNumber(stats["calories"])} ${texts.UNIT_KCAL}"
        "distanceGps" -> formatDistanceUI(stats["distanceGpsM"] as? Double ?: 0.0, texts.UNIT_M, texts.UNIT_KM)
        "distanceSteps" -> formatDistanceUI(stats["distanceStepsM"] as? Double ?: 0.0, texts.UNIT_M, texts.UNIT_KM)
        "ascent" -> "${formatLargeNumber(stats["ascent"])} ${texts.UNIT_M}"
        "descent" -> "${formatLargeNumber(stats["descent"])} ${texts.UNIT_M}"
        "steps" -> formatLargeNumber(stats["steps"])
        "avg_cadence" -> String.format(Locale.US, "%.0f %s", stats["avg_cadence"] as? Double ?: 0.0, texts.UNIT_STEP_MIN)
        "max_speed" -> String.format(Locale.US, "%.1f %s", stats["max_speed"] as? Double ?: 0.0, texts.UNIT_KM_H)
        "max_altitude" -> String.format(Locale.US, "%.0f %s", stats["max_altitude"] as? Double ?: 0.0, texts.UNIT_M)
        "max_elevation_gain" -> String.format(Locale.US, "+%.0f %s", stats["max_elevation_gain"] as? Double ?: 0.0, texts.UNIT_M)
        "max_distance" -> formatDistanceUI(stats["max_distance"] as? Double ?: 0.0, texts.UNIT_M, texts.UNIT_KM)
        "max_duration" -> formatDuration(stats["max_duration"] as? Long ?: 0L)
        "max_calories" -> "${formatLargeNumber(stats["max_calories"])} ${texts.UNIT_KCAL}"
        "max_avg_cadence" -> String.format(Locale.US, "%.0f %s", stats["max_avg_cadence"] as? Double ?: 0.0, texts.UNIT_STEP_MIN)
        "max_avg_speed" -> String.format(Locale.US, "%.1f %s", stats["max_avg_speed"] as? Double ?: 0.0, texts.UNIT_KM_H)
        else -> ""
    }
    
    StatCard(modifier, label, value)
}

private fun formatLargeNumber(value: Any?): String {
    val num = when (value) {
        is Number -> value.toLong()
        is String -> value.toDoubleOrNull()?.toLong() ?: 0L
        else -> 0L
    }
    
    val symbols = DecimalFormatSymbols(Locale.US).apply {
        groupingSeparator = ' '
    }
    val formatter = DecimalFormat("#,###", symbols)
    return formatter.format(num)
}

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun formatDistanceUI(meters: Double, unitM: String, unitKm: String): String {
    return when {
        meters < 1000 -> "${formatLargeNumber(meters)} $unitM"
        meters < 10000 -> String.format(Locale.US, "%.2f $unitKm", Math.floor(meters / 10.0) / 100.0)
        meters < 100000 -> String.format(Locale.US, "%.1f $unitKm", Math.floor(meters / 100.0) / 10.0)
        else -> "${formatLargeNumber(Math.floor(meters / 1000.0))} $unitKm"
    }
}

@Composable
fun StatCard(modifier: Modifier = Modifier, label: String, value: String) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelMedium)
            Text(text = value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}
