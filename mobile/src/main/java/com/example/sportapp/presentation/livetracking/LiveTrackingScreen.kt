package com.example.sportapp.presentation.livetracking

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.MobileTexts
import com.example.sportapp.config.LocalFeatureFlags
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.data.model.getLocalizedActivityName
import com.example.sportapp.presentation.phoneworkout.LiveSessionSource
import com.example.sportapp.presentation.settings.AppMapType
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveTrackingScreen(
    viewModel: LiveTrackingViewModel,
    onBack: () -> Unit,
    onNavigateToActivityDetail: ((Long) -> Unit)? = null,
    mapContent: (@Composable (Modifier) -> Unit)? = null
) {
    val texts = LocalMobileTexts.current
    val featureFlags = LocalFeatureFlags.current
    val context = LocalContext.current
    val currentLocation by viewModel.currentLocation.collectAsState()
    val routePoints by viewModel.routePoints.collectAsState()
    val sensorData by viewModel.sensorData.collectAsState()
    val mapRotation by viewModel.mapRotation.collectAsState()
    val isLocked by viewModel.isLocked.collectAsState()
    val isPaused by viewModel.isPaused.collectAsState()
    val autoCenter by viewModel.autoCenter.collectAsState()
    val isNorthOriented by viewModel.isNorthOriented.collectAsState()
    val zoomLevel by viewModel.zoomLevel.collectAsState()
    val activeDefinition by viewModel.activeDefinition.collectAsState()
    val isFinished by viewModel.isFinished.collectAsState()
    val formattedDuration by viewModel.formattedDuration.collectAsState()
    val mobileSettings by viewModel.mobileSettings.collectAsState()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val liveChartsUiState by viewModel.liveChartsUiState.collectAsStateWithLifecycle()
    val sessionSource by viewModel.sessionSource.collectAsStateWithLifecycle()
    val phoneHardwarePlan by viewModel.phoneHardwarePlan.collectAsStateWithLifecycle()
    val completedPhoneWorkoutId by viewModel.completedPhoneWorkoutId.collectAsStateWithLifecycle()
    val keepScreenOn by viewModel.keepScreenOn.collectAsStateWithLifecycle()
    val isAmbientMode by viewModel.isAmbientMode.collectAsStateWithLifecycle()
    val isPhoneSession = sessionSource == LiveSessionSource.PHONE
    val isLiveChartsFeatureEnabled = featureFlags.isEffectiveLiveChartsEnabled

    val cameraPositionState = rememberCameraPositionState()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var isFullScreenMap by remember { mutableStateOf(false) }
    var showMapTypeDialog by remember { mutableStateOf(false) }
    var showStopConfirmDialog by remember { mutableStateOf(false) }
    var continueWithoutMap by remember { mutableStateOf(false) }
    var dismissActivityPermBanner by remember { mutableStateOf(false) }

    val effectiveAmbientMode = isAmbientMode && !isFullScreenMap

    LaunchedEffect(isLocked, isFullScreenMap) {
        if ((isLocked || isFullScreenMap) && drawerState.isOpen) {
            drawerState.close()
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        drawerScope.launch { drawerState.close() }
    }

    LaunchedEffect(completedPhoneWorkoutId) {
        val workoutId = completedPhoneWorkoutId
        if (workoutId != null && onNavigateToActivityDetail != null) {
            viewModel.consumeCompletedPhoneWorkout()
            onNavigateToActivityDetail(workoutId)
        }
    }

    val mapRequestedByDefinition = featureFlags.isMapsEnabled &&
        (activeDefinition?.sensors?.find { it.sensorId == WorkoutSensor.MAP.id }?.isRecording == true)

    // Check permissions for MyLocation layer & refresh when returning from system settings
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasActivityRecognitionPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        )
    }

    val showMap = mapRequestedByDefinition && hasLocationPermission && !continueWithoutMap

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setScreenVisible(true)
                Lifecycle.Event.ON_RESUME -> {
                    hasLocationPermission =
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    hasActivityRecognitionPermission =
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
                    viewModel.refreshPhonePermissions()
                }
                Lifecycle.Event.ON_STOP -> viewModel.setScreenVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setScreenVisible(false)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.remoteControlError.collect {
            snackbarHostState.showSnackbar(texts.ERROR_NO_WATCH_CONNECTED)
        }
    }

    // Keep Screen On (sterowane checkboxem w bocznym menu)
    val activity = context as? Activity
    DisposableEffect(activity, keepScreenOn) {
        if (keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Update camera when map is visible, autoCenter is enabled, or when map attributes change
    LaunchedEffect(showMap, effectiveAmbientMode, currentLocation, autoCenter, mapRotation, isNorthOriented, zoomLevel) {
        if (showMap && !effectiveAmbientMode && autoCenter && currentLocation != null) {
            val target = LatLng(currentLocation!!.latitude, currentLocation!!.longitude)
            cameraPositionState.animate(
                com.google.android.gms.maps.CameraUpdateFactory.newCameraPosition(
                    CameraPosition.builder()
                        .target(target)
                        .zoom(zoomLevel)
                        .bearing(if (isNorthOriented) 0f else mapRotation)
                        .build()
                )
            )
        }
    }

    // Detect manual map movement and zoom
    LaunchedEffect(cameraPositionState.isMoving) {
        if (!cameraPositionState.isMoving && cameraPositionState.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE) {
            // Update zoom level in VM if user changed it manually
            viewModel.setZoomLevel(cameraPositionState.position.zoom)
        }
        if (cameraPositionState.isMoving && cameraPositionState.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE) {
            viewModel.setAutoCenter(false)
        }
    }

    if (isFinished && !isFullScreenMap && !(isPhoneSession && onNavigateToActivityDetail != null)) {
        AlertDialog(
            onDismissRequest = { /* Wyłączamy dismiss poza przyciskami */ },
            title = { Text(texts.LIVE_TRACKING_FINISHED_TITLE) },
            text = { Text(texts.LIVE_TRACKING_FINISHED_DESC) },
            confirmButton = {
                Button(onClick = {
                    if (isPhoneSession) {
                        viewModel.consumeCompletedPhoneWorkout()
                    } else {
                        viewModel.clearLiveTrackingData()
                    }
                    onBack()
                }) {
                    Text(texts.LIVE_TRACKING_BTN_FINISH)
                }
            },
            dismissButton = {
                if (showMap) {
                    TextButton(onClick = {
                        viewModel.setSelectedTab(LiveTrackingTab.TRACKING)
                        isFullScreenMap = true
                    }) {
                        Text(texts.LIVE_TRACKING_BTN_VIEW_MAP)
                    }
                }
            }
        )
    }

    if (showMapTypeDialog) {
        MapTypeSelectionDialog(
            currentMapType = mobileSettings.mapType,
            onDismiss = { showMapTypeDialog = false },
            onSelect = { viewModel.setMapType(it) }
        )
    }

    if (showStopConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showStopConfirmDialog = false },
            title = { Text(texts.LIVE_TRACKING_STOP_CONFIRM_TITLE) },
            text = {
                Text(
                    if (isPhoneSession) texts.PHONE_WORKOUT_STOP_CONFIRM_DESC
                    else texts.LIVE_TRACKING_STOP_CONFIRM_DESC
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showStopConfirmDialog = false
                        viewModel.stopOnWatch()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(texts.LIVE_TRACKING_BTN_FINISH)
                }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirmDialog = false }) {
                    Text(texts.SETTINGS_CANCEL)
                }
            }
        )
    }

    val activeDisplayName = activeDefinition?.name?.let { getLocalizedActivityName(it, texts) }
        ?: texts.LIVE_TRACKING_TITLE

    Box(modifier = Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = drawerState.isOpen && !isLocked && !isFullScreenMap,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier
                        .widthIn(max = 300.dp)
                        .testTag("live_drawer_sheet")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = activeDisplayName,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = formattedDuration,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (isPaused) {
                                    Text(
                                        text = texts.LIVE_TRACKING_PAUSED.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        if (!isFinished) {
                            NavigationDrawerItem(
                                label = {
                                    Text(
                                        if (isPaused) texts.LIVE_TRACKING_ACTION_RESUME
                                        else texts.LIVE_TRACKING_ACTION_PAUSE
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                        contentDescription = null
                                    )
                                },
                                selected = false,
                                onClick = {
                                    drawerScope.launch { drawerState.close() }
                                    viewModel.togglePauseOnWatch()
                                },
                                modifier = Modifier
                                    .padding(NavigationDrawerItemDefaults.ItemPadding)
                                    .testTag("live_drawer_pause_item")
                            )

                            NavigationDrawerItem(
                                label = {
                                    Text(
                                        text = texts.LIVE_TRACKING_ACTION_STOP,
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Default.Stop,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                selected = false,
                                onClick = {
                                    drawerScope.launch { drawerState.close() }
                                    showStopConfirmDialog = true
                                },
                                modifier = Modifier
                                    .padding(NavigationDrawerItemDefaults.ItemPadding)
                                    .testTag("live_drawer_stop_item")
                            )

                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = keepScreenOn,
                                    role = Role.Checkbox,
                                    onValueChange = { viewModel.setKeepScreenOn(it) }
                                )
                                .testTag("live_drawer_keep_screen_on")
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BrightnessHigh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = texts.LIVE_DRAWER_KEEP_SCREEN_ON,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            Checkbox(
                                checked = keepScreenOn,
                                onCheckedChange = null
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = isAmbientMode,
                                    role = Role.Checkbox,
                                    onValueChange = { viewModel.setAmbientMode(it) }
                                )
                                .testTag("live_drawer_ambient_mode")
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DarkMode,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = texts.LIVE_DRAWER_AMBIENT_MODE,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = texts.LIVE_DRAWER_AMBIENT_DESC,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Checkbox(
                                checked = isAmbientMode,
                                onCheckedChange = null
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        NavigationDrawerItem(
                            label = { Text(texts.LIVE_DRAWER_EXIT_TO_HOME) },
                            icon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = null
                                )
                            },
                            selected = false,
                            onClick = {
                                drawerScope.launch { drawerState.close() }
                                onBack()
                            },
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .testTag("live_drawer_exit_item")
                        )
                    }
                }
            }
        ) {
        Scaffold(
            containerColor = if (effectiveAmbientMode) Color.Black else MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = if (effectiveAmbientMode) {
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Black,
                            titleContentColor = Color(0xFFBDBDBD),
                            navigationIconContentColor = Color(0xFFBDBDBD),
                            actionIconContentColor = Color(0xFFBDBDBD)
                        )
                    } else {
                        TopAppBarDefaults.topAppBarColors()
                    },
                    title = { 
                        Column {
                            Text(
                                text = activeDisplayName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            
                            if (isFullScreenMap && showMap) {
                                val sdf = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                                Text(
                                    text = sdf.format(Date()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                )
                            } else if (!isFullScreenMap && !effectiveAmbientMode && isLiveChartsFeatureEnabled) {
                                Text(
                                    text = formattedDuration,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        if (isFullScreenMap) {
                            IconButton(onClick = {
                                viewModel.clearLiveTrackingData()
                                onBack()
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                            }
                        } else {
                            IconButton(
                                onClick = { drawerScope.launch { drawerState.open() } },
                                modifier = Modifier.testTag("live_drawer_menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = texts.LIVE_DRAWER_MENU
                                )
                            }
                        }
                    },
                    actions = {
                        if (!isFullScreenMap) {
                            if (!effectiveAmbientMode) {
                                if (isLiveChartsFeatureEnabled) {
                                    IconButton(onClick = { viewModel.toggleLiveChartsTab() }) {
                                        Icon(
                                            imageVector = if (selectedTab == LiveTrackingTab.TRACKING) {
                                                Icons.AutoMirrored.Filled.ShowChart
                                            } else if (showMap) {
                                                Icons.Default.Map
                                            } else {
                                                Icons.Default.Dashboard
                                            },
                                            contentDescription = if (selectedTab == LiveTrackingTab.TRACKING) {
                                                texts.LIVE_TAB_CHARTS
                                            } else {
                                                texts.LIVE_TAB_TRACKING
                                            },
                                            tint = if (selectedTab == LiveTrackingTab.CHARTS) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                LocalContentColor.current
                                            }
                                        )
                                    }
                                } else {
                                    Text(
                                        text = formattedDuration,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.padding(end = 4.dp)
                                    )
                                }
                            }

                            IconButton(onClick = { viewModel.setLocked(true) }) {
                                Icon(Icons.Default.Lock, contentDescription = texts.LIVE_TRACKING_LOCK)
                            }
                        }
                    }
                )
            }
        ) { padding ->
            val trackingPageContent: @Composable (Modifier) -> Unit = { contentModifier ->
                Column(modifier = contentModifier) {
                // Location Permission Denied banner (non-blocking — covers both MAP and GPS-only phone workouts)
                val locationNeededForSession = mapRequestedByDefinition ||
                    (isPhoneSession && phoneHardwarePlan?.needsLocationPermissionWarning == true)
                if (locationNeededForSession && !hasLocationPermission && !continueWithoutMap && !isFullScreenMap) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = texts.PERM_LOCATION_DENIED_TITLE,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = texts.PERM_LOCATION_DENIED_DESC,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    }
                                ) {
                                    Text(texts.PERM_OPEN_SETTINGS)
                                }
                                TextButton(onClick = { continueWithoutMap = true }) {
                                    Text(texts.PERM_CONTINUE_WITHOUT_MAP)
                                }
                            }
                        }
                    }
                }

                // Activity Recognition Permission Denied banner (non-blocking — phone-only step workouts)
                if (isPhoneSession &&
                    phoneHardwarePlan?.needsActivityPermissionWarning == true &&
                    !hasActivityRecognitionPermission &&
                    !dismissActivityPermBanner &&
                    !isFullScreenMap
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = texts.PERM_ACTIVITY_DENIED_TITLE,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = texts.PERM_ACTIVITY_DENIED_DESC,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    }
                                ) {
                                    Text(texts.PERM_OPEN_SETTINGS)
                                }
                                TextButton(onClick = { dismissActivityPermBanner = true }) {
                                    Text(texts.SETTINGS_CLOSE)
                                }
                            }
                        }
                    }
                }

                // Map Section
                if (showMap) {
                    Box(modifier = Modifier.weight(if (isFullScreenMap) 1f else 3f)) {
                        if (mapContent != null) {
                            mapContent(Modifier.fillMaxSize())
                        } else {
                            GoogleMap(
                                modifier = Modifier.fillMaxSize(),
                                cameraPositionState = cameraPositionState,
                                uiSettings = MapUiSettings(
                                    zoomControlsEnabled = false,
                                    myLocationButtonEnabled = false
                                ),
                                properties = MapProperties(
                                    isMyLocationEnabled = hasLocationPermission,
                                    mapType = when(mobileSettings.mapType) {
                                        AppMapType.NORMAL -> MapType.NORMAL
                                        AppMapType.SATELLITE -> MapType.SATELLITE
                                        AppMapType.HYBRID -> MapType.HYBRID
                                        AppMapType.TERRAIN -> MapType.TERRAIN
                                    }
                                )
                            ) {
                                if (routePoints.isNotEmpty()) {
                                    Polyline(
                                        points = routePoints.map { LatLng(it.latitude, it.longitude) },
                                        color = Color.Blue,
                                        width = 10f
                                    )
                                }
                            }
                        }

                        // Map Controls - Top
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Map Type Toggle
                            FloatingActionButton(
                                onClick = { showMapTypeDialog = true },
                                modifier = Modifier.size(48.dp),
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                Icon(Icons.Default.Layers, contentDescription = texts.MAP_TYPE_TITLE)
                            }

                            // Orientation Toggle
                            FloatingActionButton(
                                onClick = { viewModel.toggleOrientation() },
                                modifier = Modifier.size(48.dp),
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                Icon(
                                    imageVector = if (isNorthOriented) Icons.Default.North else Icons.Default.Explore,
                                    contentDescription = if (isNorthOriented) texts.LIVE_TRACKING_MAP_NORTH else texts.LIVE_TRACKING_MAP_DIRECTION
                                )
                            }

                            // Re-center button
                            if (!autoCenter) {
                                FloatingActionButton(
                                    onClick = { viewModel.setAutoCenter(true) },
                                    modifier = Modifier.size(48.dp),
                                    containerColor = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Icon(Icons.Default.MyLocation, contentDescription = null)
                                }
                            }
                        }

                        // Heart Rate Overlay - Bottom Center (ukrywany w trybie telefonu bez czujnika HR)
                        val hrValue = sensorData["bpm"]
                        val isHrAvailable = !hrValue.isNullOrBlank() && hrValue != "--"
                        if (!isPhoneSession || isHrAvailable) {
                            val infiniteTransition = rememberInfiniteTransition(label = "pulse")
                            val alpha by infiniteTransition.animateFloat(
                                initialValue = 1f,
                                targetValue = 0.3f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(1000),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "alpha"
                            )

                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(16.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                shape = RoundedCornerShape(24.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                        .then(if (isHrAvailable) Modifier.alpha(alpha) else Modifier),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isHrAvailable) hrValue!! else "---",
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.Red
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Default.Favorite,
                                        contentDescription = null,
                                        tint = Color.Red,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

                        // Map Controls - Bottom Right (Zoom)
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FloatingActionButton(
                                onClick = { viewModel.zoomIn() },
                                modifier = Modifier.size(40.dp),
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                contentColor = MaterialTheme.colorScheme.primary
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Zoom In")
                            }
                            FloatingActionButton(
                                onClick = { viewModel.zoomOut() },
                                modifier = Modifier.size(40.dp),
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                contentColor = MaterialTheme.colorScheme.primary
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Zoom Out")
                            }
                        }
                    }
                }

                // Stats Section
                if (!isFullScreenMap) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(8.dp)
                    ) {
                        if (sensorData.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (isPhoneSession) texts.PHONE_WORKOUT_STARTING else texts.LIVE_TRACKING_WAITING_FOR_WATCH,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        } else {
                            val widgetPairs = resolveLiveWidgetPairs(
                                activeDefinition = activeDefinition,
                                sensorData = sensorData,
                                hideHrWidget = showMap || (isPhoneSession && sensorData[WorkoutSensor.HEART_RATE.id].isNullOrBlank()),
                                texts = texts
                            )

                            if (showMap) {
                                val pages = widgetPairs.chunked(4)
                                if (pages.isNotEmpty()) {
                                    val pagerState = rememberPagerState(pageCount = { pages.size })
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        HorizontalPager(
                                            state = pagerState,
                                            modifier = Modifier.weight(1f).fillMaxWidth()
                                        ) { pageIdx ->
                                            Column(
                                                modifier = Modifier.fillMaxSize(),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                pages[pageIdx].chunked(2).forEach { rowPairs ->
                                                    Row(
                                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        rowPairs.forEach { (label, value) ->
                                                            StatWidget(
                                                                label = label,
                                                                value = value,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                        }
                                                        if (rowPairs.size == 1) {
                                                            Spacer(modifier = Modifier.weight(1f))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (pages.size > 1) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 4.dp),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                repeat(pages.size) { index ->
                                                    val color = if (pagerState.currentPage == index) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(horizontal = 3.dp)
                                                            .size(6.dp)
                                                            .background(color, CircleShape)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    widgetPairs.chunked(2).forEach { rowPairs ->
                                        Row(
                                            modifier = Modifier.height(110.dp).fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowPairs.forEach { (label, value) ->
                                                StatWidget(
                                                    label = label,
                                                    value = value,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            if (rowPairs.size == 1) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        
                        // Pause Overlay
                        androidx.compose.animation.AnimatedVisibility(
                            visible = isPaused,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.matchParentSize()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.3f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = texts.LIVE_TRACKING_PAUSED,
                                    style = MaterialTheme.typography.displayMedium,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
            }

            if (effectiveAmbientMode) {
                AmbientWorkoutContent(
                    formattedDuration = formattedDuration,
                    isPaused = isPaused,
                    widgetPairs = resolveLiveWidgetPairs(
                        activeDefinition = activeDefinition,
                        sensorData = sensorData,
                        hideHrWidget = isPhoneSession && sensorData[WorkoutSensor.HEART_RATE.id].isNullOrBlank(),
                        texts = texts
                    ).take(LiveTrackingViewModel.MAX_AMBIENT_WIDGETS),
                    waitingText = if (sensorData.isEmpty()) {
                        if (isPhoneSession) texts.PHONE_WORKOUT_STARTING else texts.LIVE_TRACKING_WAITING_FOR_WATCH
                    } else null,
                    pausedLabel = texts.LIVE_TRACKING_PAUSED,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                )
            } else if (isLiveChartsFeatureEnabled && !isFullScreenMap) {
                val outerPagerState = rememberPagerState(
                    initialPage = selectedTab.pageIndex,
                    pageCount = { 2 }
                )
                LaunchedEffect(selectedTab) {
                    if (outerPagerState.currentPage != selectedTab.pageIndex) {
                        outerPagerState.animateScrollToPage(selectedTab.pageIndex)
                    }
                }
                LaunchedEffect(outerPagerState.settledPage) {
                    val settledTab = LiveTrackingTab.fromPageIndex(outerPagerState.settledPage)
                    if (settledTab != selectedTab) {
                        viewModel.setSelectedTab(settledTab)
                    }
                }
                val pagerUserScrollEnabled by remember(showMap, outerPagerState) {
                    derivedStateOf { !showMap || outerPagerState.settledPage == LiveTrackingTab.CHARTS.pageIndex }
                }
                HorizontalPager(
                    state = outerPagerState,
                    userScrollEnabled = pagerUserScrollEnabled,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) { page ->
                    if (page == LiveTrackingTab.TRACKING.pageIndex) {
                        trackingPageContent(Modifier.fillMaxSize())
                    } else {
                        LiveChartsTabContent(
                            uiState = liveChartsUiState,
                            producers = viewModel.liveChartProducers,
                            isPaused = isPaused,
                            onToggleShowAll = { viewModel.setShowAllLiveCharts(it) },
                            modifier = Modifier.fillMaxSize(),
                            waitingDataText = if (isPhoneSession) texts.PHONE_WORKOUT_CHARTS_WAITING else null
                        )
                    }
                }
            } else {
                trackingPageContent(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                )
            }
        }
        }

        // Lock Overlay
        AnimatedVisibility(
            visible = isLocked,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false).consume()
                            var offsetY = 0f
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { change ->
                                    offsetY += change.positionChange().y
                                    change.consume()
                                }
                            } while (event.changes.any { it.pressed })
                            if (offsetY < -200f) {
                                viewModel.setLocked(false)
                            }
                        }
                    },
                contentAlignment = Alignment.CenterEnd
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    repeat(5) {
                        OutlinedIcon(
                            imageVector = Icons.Default.KeyboardDoubleArrowUp,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    OutlinedIcon(
                        Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = texts.LIVE_TRACKING_UNLOCK_SWIPE,
                        style = LocalTextStyle.current.copy(
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            textAlign = TextAlign.Center,
                            shadow = Shadow(
                                color = Color.White,
                                offset = Offset(0f, 0f),
                                blurRadius = 8f
                            )
                        ),
                        modifier = Modifier.width(100.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun MapTypeSelectionDialog(
    currentMapType: AppMapType,
    onDismiss: () -> Unit,
    onSelect: (AppMapType) -> Unit
) {
    val texts = LocalMobileTexts.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(texts.MAP_TYPE_TITLE) },
        text = {
            Column {
                MapTypeOption(texts.MAP_TYPE_NORMAL, AppMapType.NORMAL, currentMapType == AppMapType.NORMAL) { onSelect(it); onDismiss() }
                MapTypeOption(texts.MAP_TYPE_SATELLITE, AppMapType.SATELLITE, currentMapType == AppMapType.SATELLITE) { onSelect(it); onDismiss() }
                MapTypeOption(texts.MAP_TYPE_HYBRID, AppMapType.HYBRID, currentMapType == AppMapType.HYBRID) { onSelect(it); onDismiss() }
                MapTypeOption(texts.MAP_TYPE_TERRAIN, AppMapType.TERRAIN, currentMapType == AppMapType.TERRAIN) { onSelect(it); onDismiss() }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(texts.SETTINGS_CLOSE) }
        }
    )
}

@Composable
fun MapTypeOption(label: String, type: AppMapType, selected: Boolean, onClick: (AppMapType) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick(type) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
fun StatWidget(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxHeight(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun OutlinedIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = Color.Black,
    outlineColor: Color = Color.White
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val outlineOffset = 0.5.dp
        Icon(imageVector, null, tint = outlineColor, modifier = Modifier.fillMaxSize().offset(outlineOffset, outlineOffset))
        Icon(imageVector, null, tint = outlineColor, modifier = Modifier.fillMaxSize().offset(-outlineOffset, outlineOffset))
        Icon(imageVector, null, tint = outlineColor, modifier = Modifier.fillMaxSize().offset(outlineOffset, -outlineOffset))
        Icon(imageVector, null, tint = outlineColor, modifier = Modifier.fillMaxSize().offset(-outlineOffset, -outlineOffset))
        Icon(imageVector, contentDescription, tint = tint, modifier = Modifier.fillMaxSize())
    }
}

internal fun resolveLiveWidgetPairs(
    activeDefinition: WorkoutDefinition?,
    sensorData: Map<String, String>,
    hideHrWidget: Boolean,
    texts: MobileTexts
): List<Pair<String, String>> {
    val activeWidgets = activeDefinition?.sensors?.filter {
        it.isVisible &&
            (it.sensorId != WorkoutSensor.HEART_RATE.id || !hideHrWidget) &&
            it.sensorId != WorkoutSensor.MAP.id
    } ?: emptyList()

    return if (
        activeWidgets.isEmpty() && (activeDefinition?.sensors?.any { it.isVisible } != true)
    ) {
        sensorData.keys
            .filter { it !in LiveSessionProtocol.METADATA_KEYS && (!hideHrWidget || it != WorkoutSensor.HEART_RATE.id) }
            .map { key -> texts.getSensorLabel(key) to (sensorData[key] ?: "--") }
    } else {
        activeWidgets.map { config ->
            texts.getSensorLabel(config.sensorId) to (sensorData[config.sensorId] ?: "--")
        }
    }
}

@Composable
internal fun AmbientWorkoutContent(
    formattedDuration: String,
    isPaused: Boolean,
    widgetPairs: List<Pair<String, String>>,
    waitingText: String?,
    pausedLabel: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Color.Black)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("live_ambient_content"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = formattedDuration,
            fontSize = 44.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFE0E0E0),
            maxLines = 1
        )
        if (isPaused) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = pausedLabel.uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF9E9E9E)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        if (waitingText != null && widgetPairs.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = waitingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF8E8E8E),
                    textAlign = TextAlign.Center
                )
            }
        } else {
            val rows = widgetPairs.take(LiveTrackingViewModel.MAX_AMBIENT_WIDGETS).chunked(2)
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEach { rowPairs ->
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowPairs.forEach { (label, value) ->
                            AmbientStatWidget(
                                label = label,
                                value = value,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowPairs.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AmbientStatWidget(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .testTag("live_ambient_widget"),
        color = Color.Black,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFF2E2E2E))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF9E9E9E),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFE8E8E8),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
