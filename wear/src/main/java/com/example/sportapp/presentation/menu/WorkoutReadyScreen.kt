package com.example.sportapp.presentation.menu

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import com.example.sportapp.LocalWearTexts
import com.example.sportapp.data.model.getLocalizedActivityName
import com.example.sportapp.presentation.components.LocalIsAmbient
import com.example.sportapp.presentation.components.wearRotaryScroll
import com.example.sportapp.presentation.permissions.PermissionDeniedScreen
import com.example.sportapp.presentation.permissions.WorkoutPermissionManager

@Composable
fun WorkoutReadyScreen(
    navController: NavHostController,
    initialDefinitionId: Long,
    viewModel: ChooseSportViewModel = hiltViewModel()
) {
    val texts = LocalWearTexts.current
    val isAmbient = LocalIsAmbient.current
    val context = LocalContext.current
    val definitions by viewModel.definitions.collectAsState()
    var pendingStartDefId by remember { mutableStateOf<Long?>(null) }
    var missingPermissions by remember { mutableStateOf<List<String>>(emptyList()) }

    val navigateToWorkout: (Long) -> Unit = { defId ->
        navController.navigate("dynamic_workout/$defId") {
            popUpTo("main_menu") { inclusive = false }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val defId = pendingStartDefId
        val stillMissing = result.filterValues { granted -> !granted }.keys.toList()
        if (stillMissing.isEmpty() && defId != null) {
            missingPermissions = emptyList()
            pendingStartDefId = null
            navigateToWorkout(defId)
        } else {
            missingPermissions = stillMissing
        }
    }

    if (missingPermissions.isNotEmpty() && pendingStartDefId != null) {
        val defId = pendingStartDefId!!
        PermissionDeniedScreen(
            missingPermissions = missingPermissions,
            onRequestPermissions = {
                permissionLauncher.launch(missingPermissions.toTypedArray())
            },
            onOpenSettings = {
                WorkoutPermissionManager.openAppSettings(context)
            },
            onContinueWithoutSensor = {
                missingPermissions = emptyList()
                pendingStartDefId = null
                navigateToWorkout(defId)
            }
        )
        return
    }

    if (definitions == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        val list = definitions!!
        val initialPage = remember(list) {
            val index = list.indexOfFirst { it.id == initialDefinitionId }
            if (index != -1) index else 0
        }
        
        val pagerState = rememberPagerState(initialPage = initialPage) { list.size }
        
        val pageIndicatorState = remember {
            object : PageIndicatorState {
                override val pageOffset: Float
                    get() = pagerState.currentPageOffsetFraction
                override val selectedPage: Int
                    get() = pagerState.currentPage
                override val pageCount: Int
                    get() = list.size
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { pageIndex ->
                val definition = list[pageIndex]
                val listState = rememberScalingLazyListState()

                ScalingLazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .wearRotaryScroll(listState),
                    state = listState,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Ikona i Nazwa
                    item {
                        Icon(
                            imageVector = getIconForName(definition.iconName),
                            contentDescription = null,
                            tint = if (isAmbient) Color.White else MaterialTheme.colors.primary,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    item {
                        Text(
                            text = getLocalizedActivityName(definition.name, texts),
                            style = MaterialTheme.typography.title2,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }

                    // Przycisk Start z kontrolą uprawnień dla sensorów aktywnej definicji sportu
                    item {
                        Button(
                            onClick = {
                                val missing = WorkoutPermissionManager.missingPermissions(context, definition)
                                if (missing.isEmpty()) {
                                    navigateToWorkout(definition.id)
                                } else {
                                    pendingStartDefId = definition.id
                                    missingPermissions = missing
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = texts.WORKOUT_READY_START)
                                Spacer(Modifier.width(8.dp))
                                Text(texts.WORKOUT_READY_START)
                            }
                        }
                    }

                    // Przycisk Powrót z opisem
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CompactButton(
                                onClick = { navController.popBackStack() },
                                colors = ButtonDefaults.secondaryButtonColors(),
                                modifier = Modifier.size(ButtonDefaults.SmallButtonSize)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = texts.WORKOUT_READY_BACK)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = texts.WORKOUT_READY_BACK,
                                style = MaterialTheme.typography.caption2
                            )
                        }
                    }
                }
            }

            // Dodatkowe strzałki boczne dla czytelności (tylko gdy jest więcej niż 1 strona)
            if (list.size > 1 && !isAmbient) {
                if (pagerState.currentPage > 0) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 2.dp)
                            .size(16.dp),
                        tint = Color.White.copy(alpha = 0.3f)
                    )
                }
                if (pagerState.currentPage < list.size - 1) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 2.dp)
                            .size(16.dp),
                        tint = Color.White.copy(alpha = 0.3f)
                    )
                }
            }

            // Indykator kropkowy na dole
            if (list.size > 1) {
                HorizontalPageIndicator(
                    pageIndicatorState = pageIndicatorState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 6.dp)
                )
            }
        }
    }
}
