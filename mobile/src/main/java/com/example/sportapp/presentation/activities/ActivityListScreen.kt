package com.example.sportapp.presentation.activities

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.R
import com.example.sportapp.config.LocalFeatureFlags
import com.example.sportapp.data.model.getLocalizedActivityName
import com.example.sportapp.presentation.definitions.getIconForName
import com.example.sportapp.presentation.getAppLogoRes
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityListScreen(
    viewModel: ActivityListViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToTrim: (String) -> Unit,
    onNavigateToCompare: (String, String) -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val texts = LocalMobileTexts.current
    val featureFlags = LocalFeatureFlags.current
    val activities by viewModel.activities.collectAsStateWithLifecycle()
    val activityTypes by viewModel.activityTypes.collectAsStateWithLifecycle()
    val definitions by viewModel.definitions.collectAsStateWithLifecycle()
    val selectedTypes by viewModel.selectedTypes.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val sortColumn by viewModel.sortColumn.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedIds.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    
    var showTypeMenu by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    var showImportTypeDialog by remember { mutableStateOf<Uri?>(null) }
    var showExportFormatDialog by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val horizontalScrollState = rememberScrollState()
    val lazyListState = rememberLazyListState()

    val selectedActivities = remember(activities, selectedIds) {
        activities.filter { it.id in selectedIds }
    }
    val canCompare = selectedActivities.size == 2 &&
        selectedActivities[0].type == selectedActivities[1].type

    val visibleSelectedCount = selectedActivities.size
    
    val triState = when {
        activities.isEmpty() -> ToggleableState.Off
        visibleSelectedCount == 0 -> ToggleableState.Off
        visibleSelectedCount == activities.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        uris.forEach { uri ->
            val fileName = getFileName(context, uri).lowercase()
            if (fileName.endsWith(".sae")) {
                if (featureFlags.isExportSaeEnabled) {
                    viewModel.importSae(uri)
                }
            } else if (featureFlags.isExportGpxEnabled) {
                showImportTypeDialog = uri
            }
        }
    }

    if (showFilterDialog) {
        FilterDialog(
            initialFilters = filters,
            onDismiss = { showFilterDialog = false },
            onApply = { newFilters ->
                viewModel.updateFilters(newFilters)
                showFilterDialog = false
            }
        )
    }

    // Export Format Dialog
    if (showExportFormatDialog) {
        val allSupportGpx = selectedActivities.isNotEmpty() &&
            selectedActivities.all { (it.rawDistanceGps ?: 0.0) > 0.0 }

        AlertDialog(
            onDismissRequest = { showExportFormatDialog = false },
            title = { Text(texts.ACTIVITY_EXPORT_FORMAT_SELECT) },
            text = {
                Column {
                    if (featureFlags.isExportSaeEnabled) {
                        Text(texts.ACTIVITY_EXPORT_SAE_DESC)
                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = {
                                viewModel.exportSelected(useSae = true)
                                showExportFormatDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("SAE (.sae)")
                        }
                    }

                    if (featureFlags.isExportSaeEnabled && featureFlags.isExportGpxEnabled) {
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    if (featureFlags.isExportGpxEnabled) {
                        Button(
                            onClick = {
                                viewModel.exportSelected(useSae = false)
                                showExportFormatDialog = false
                            },
                            enabled = allSupportGpx,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("GPX (.gpx)")
                        }

                        if (!allSupportGpx) {
                            Text(
                                texts.ACTIVITY_EXPORT_INCOMPATIBLE_GPX,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportFormatDialog = false }) {
                    Text(texts.SETTINGS_CANCEL)
                }
            }
        )
    }

    // Import Type Selection Dialog
    if (showImportTypeDialog != null) {
        AlertDialog(
            onDismissRequest = { showImportTypeDialog = null },
            title = { Text(texts.ACTIVITY_IMPORT_SELECT_TYPE) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(texts.ACTIVITY_IMPORT_SELECT_DESC)
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(definitions) { definition ->
                            ListItem(
                                headlineContent = { Text(getLocalizedActivityName(definition.name, texts)) },
                                leadingContent = { 
                                    Icon(getIconForName(definition.iconName), contentDescription = null)
                                },
                                modifier = Modifier.clickable {
                                    viewModel.importGpx(showImportTypeDialog!!, definition)
                                    showImportTypeDialog = null
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showImportTypeDialog = null }) {
                    Text(texts.SETTINGS_CANCEL)
                }
            }
        )
    }

    // Import Success/Error/Warning logic
    LaunchedEffect(importState) {
        when (importState) {
            is ImportState.Success -> {
                snackbarHostState.showSnackbar((importState as ImportState.Success).message)
                viewModel.resetImportState()
            }
            is ImportState.Error -> {
                snackbarHostState.showSnackbar((importState as ImportState.Error).message)
                viewModel.resetImportState()
            }
            else -> {}
        }
    }

    if (importState is ImportState.Warning) {
        val state = importState as ImportState.Warning
        AlertDialog(
            onDismissRequest = { viewModel.resetImportState() },
            title = { Text(texts.ACTIVITY_IMPORT_WARNING) },
            text = {
                Column {
                    state.warnings.forEach { Text("• $it") }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(texts.ACTIVITY_IMPORT_CONTINUE)
                }
            },
            confirmButton = {
                TextButton(onClick = { state.onConfirm(); viewModel.resetImportState() }) {
                    Text(texts.ACTIVITY_IMPORT_CONTINUE)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.resetImportState() }) {
                    Text(texts.SETTINGS_CANCEL)
                }
            }
        )
    }

    if (importState is ImportState.Loading) {
        Dialog(onDismissRequest = {}) {
            Card {
                Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(texts.ACTIVITY_IMPORT_PROGRESS)
                }
            }
        }
    }

    // Handle Export Success
    LaunchedEffect(exportState) {
        if (exportState is ExportState.Success) {
            val state = exportState as ExportState.Success
            val intent = if (state.isZip) {
                Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, state.uri)
                    clipData = ClipData.newRawUri(null, state.uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                val mimeType = if (state.uri.toString().endsWith(".sae")) "application/json" else "application/gpx+xml"
                Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, state.uri)
                    clipData = ClipData.newRawUri(null, state.uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            context.startActivity(Intent.createChooser(intent, texts.ACTIVITY_SHARE_TITLE))
            viewModel.resetExportState()
        }
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text(texts.ACTIVITY_CONFIRM_DELETE_TITLE) },
            text = {
                val confirmText = if (texts.ACTIVITY_DELETE_CONFIRM.contains("zaznaczone aktywności")) {
                    texts.ACTIVITY_DELETE_CONFIRM.replace(
                        "zaznaczone aktywności",
                        "zaznaczone aktywności (${selectedActivities.size})"
                    )
                } else {
                    "${texts.ACTIVITY_DELETE_CONFIRM} (${selectedActivities.size})"
                }
                Text(confirmText)
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSelectedActivities()
                    showDeleteConfirmation = false
                }) {
                    Text(texts.ACTIVITY_DELETE, color = Color.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(texts.SETTINGS_CANCEL)
                }
            }
        )
    }

    // Export Progress Dialog
    if (exportState is ExportState.Exporting) {
        val state = exportState as ExportState.Exporting
        Dialog(onDismissRequest = {}) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(progress = { state.progress })
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    // Export Error Snackback/Dialog
    if (exportState is ExportState.Error) {
        AlertDialog(
            onDismissRequest = { viewModel.resetExportState() },
            title = { Text(texts.ACTIVITY_EXPORT_ERROR) },
            text = { Text((exportState as ExportState.Error).message) },
            confirmButton = {
                TextButton(onClick = { viewModel.resetExportState() }) {
                    Text(texts.ACTIVITY_OK)
                }
            }
        )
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
                        Text(texts.ACTIVITY_LIST_TITLE)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = texts.SETTINGS_CLOSE)
                    }
                },
                actions = {
                    val canExchangeFiles = featureFlags.isExportGpxEnabled || featureFlags.isExportSaeEnabled
                    if (canExchangeFiles) {
                        if (selectedActivities.isEmpty()) {
                            IconButton(onClick = { importLauncher.launch("*/*") }) {
                                Icon(Icons.Default.UploadFile, contentDescription = texts.ACTIVITY_IMPORT_GPX)
                            }
                        } else {
                            IconButton(onClick = { showExportFormatDialog = true }) {
                                Icon(Icons.Default.Share, contentDescription = texts.ACTIVITY_EXPORT)
                            }
                        }
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = texts.ACTIVITY_CHART_SETTINGS)
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // 1. Filtry
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(texts.ACTIVITY_FILTERS, style = MaterialTheme.typography.titleSmall)
                        if (filters.isActive || selectedTypes != null) {
                            TextButton(
                                onClick = { viewModel.resetFilters() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(texts.FILTER_RESET, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedButton(
                                onClick = { showTypeMenu = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = when {
                                        selectedTypes == null -> texts.ACTIVITY_ALL_TYPES
                                        selectedTypes!!.isEmpty() -> texts.ACTIVITY_NONE
                                        selectedTypes!!.size == 1 -> getLocalizedActivityName(selectedTypes!!.first(), texts)
                                        else -> "${texts.ACTIVITY_FILTERS}: ${selectedTypes!!.size}"
                                    },
                                    maxLines = 1
                                )
                                Icon(Icons.Default.ArrowDropDown, null)
                            }
                            DropdownMenu(
                                expanded = showTypeMenu,
                                onDismissRequest = { showTypeMenu = false },
                                modifier = Modifier.fillMaxWidth(0.9f)
                            ) {
                                DropdownMenuItem(
                                    text = { 
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = selectedTypes == null, onCheckedChange = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(texts.ACTIVITY_ALL)
                                        }
                                    },
                                    onClick = { viewModel.toggleAllTypes() }
                                )
                                activityTypes.forEach { type ->
                                    DropdownMenuItem(
                                        text = { 
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Checkbox(checked = selectedTypes?.contains(type) ?: true, onCheckedChange = null)
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(getLocalizedActivityName(type, texts))
                                            }
                                        },
                                        onClick = { viewModel.toggleTypeSelection(type) }
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { showFilterDialog = true },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (filters.isActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                }
                            )
                        ) {
                            Icon(Icons.Default.FilterList, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            val filterLabel = if (filters.activeCount > 0) {
                                "${texts.ACTIVITY_FILTERS} (${filters.activeCount})"
                            } else {
                                texts.ACTIVITY_FILTERS
                            }
                            Text(filterLabel, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 2. Tabela aktywności
            Column(modifier = Modifier.weight(1f)) {
                Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    Box(modifier = Modifier.weight(1f).horizontalScroll(horizontalScrollState)) {
                        Column {
                            // Header
                            Row(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TriStateCheckbox(
                                    state = triState,
                                    onClick = { viewModel.toggleAllVisibleSelection() },
                                    modifier = Modifier.width(48.dp)
                                )
                                HeaderCell(texts.ACTIVITY_TYPE, 100.dp, SortColumn.TYPE, sortColumn, sortOrder) { viewModel.onSortChanged(SortColumn.TYPE) }
                                HeaderCell(texts.ACTIVITY_DATE, 150.dp, SortColumn.DATE, sortColumn, sortOrder) { viewModel.onSortChanged(SortColumn.DATE) }
                                HeaderCell(texts.ACTIVITY_DURATION, 130.dp, SortColumn.DURATION, sortColumn, sortOrder) { viewModel.onSortChanged(SortColumn.DURATION) }
                                HeaderCell(texts.ACTIVITY_CALORIES, 96.dp, SortColumn.CALORIES, sortColumn, sortOrder) { viewModel.onSortChanged(SortColumn.CALORIES) }
                                HeaderCell(texts.ACTIVITY_DISTANCE_GPS, 144.dp, SortColumn.DISTANCE_GPS, sortColumn, sortOrder) { viewModel.onSortChanged(SortColumn.DISTANCE_GPS) }
                                HeaderCell(texts.ACTIVITY_DISTANCE_STEPS, 156.dp, SortColumn.DISTANCE_STEPS, sortColumn, sortOrder) { viewModel.onSortChanged(SortColumn.DISTANCE_STEPS) }
                            }
                            
                            if (activities.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .width(824.dp)
                                        .fillMaxHeight()
                                        .padding(vertical = 32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = texts.ACTIVITY_EMPTY,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                LazyColumn(modifier = Modifier.fillMaxWidth(), state = lazyListState) {
                                    items(activities, key = { it.id }) { activity ->
                                        val isSelected = activity.id in selectedIds
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { viewModel.toggleSelection(activity.id) }
                                                .padding(vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = isSelected,
                                                onCheckedChange = { viewModel.toggleSelection(activity.id) },
                                                modifier = Modifier.width(48.dp)
                                            )
                                            DataCell(getLocalizedActivityName(activity.type, texts), 100.dp)
                                            DataCell(activity.date, 150.dp)
                                            DataCell(activity.duration, 130.dp)
                                            DataCell(activity.calories, 96.dp)
                                            DataCell(activity.distanceGps, 144.dp)
                                            DataCell(activity.distanceSteps, 156.dp)
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    }
                                }
                            }
                        }
                    }
                    
                    VerticalScrollbar(
                        lazyListState = lazyListState,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
                
                HorizontalScrollbar(
                    scrollState = horizontalScrollState,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (selectedActivities.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectedActivities.size == 1) {
                        val selectedId = selectedActivities.first().id
                        Button(
                            onClick = { onNavigateToDetail(selectedId) },
                            modifier = Modifier.weight(1.5f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                        ) {
                            Text(texts.ACTIVITY_DETAIL, fontSize = 12.sp)
                        }
                        if (featureFlags.isActivityTrimEnabled) {
                            Button(
                                onClick = { onNavigateToTrim(selectedId) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Text(texts.ACTIVITY_EDIT, fontSize = 12.sp)
                            }
                        }
                    } else if (selectedActivities.size == 2 && featureFlags.isActivityCompareEnabled) {
                        Button(
                            onClick = {
                                onNavigateToCompare(selectedActivities[0].id, selectedActivities[1].id)
                            },
                            enabled = canCompare,
                            modifier = Modifier.weight(2.5f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))
                        ) {
                            Text(texts.ACTIVITY_COMPARE, fontSize = 12.sp)
                        }
                    }

                    Button(
                        onClick = { showDeleteConfirmation = true },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE57373))
                    ) {
                        Text(texts.ACTIVITY_DELETE, fontSize = 12.sp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            Image(
                painter = painterResource(id = getAppLogoRes(settings.activeIconTier)),
                contentDescription = texts.HOME_LOGO_DESC,
                modifier = Modifier
                    .height(40.dp)
                    .padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
fun FilterDialog(
    initialFilters: ActivityFilters,
    onDismiss: () -> Unit,
    onApply: (ActivityFilters) -> Unit
) {
    val texts = LocalMobileTexts.current
    val sdf = remember { SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()) }
    val context = LocalContext.current

    // Local string state for date labels
    var startDate by remember { mutableStateOf(initialFilters.startDate) }
    var endDate by remember { mutableStateOf(initialFilters.endDate) }

    // Helper to format initial numeric values for display
    fun formatInitial(value: Double?): String = value?.let {
        if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString()
    } ?: ""

    // Local string state for numeric inputs to allow seamless editing
    var minDistanceGpsKm by remember { mutableStateOf(formatInitial(initialFilters.minDistanceGpsKm)) }
    var maxDistanceGpsKm by remember { mutableStateOf(formatInitial(initialFilters.maxDistanceGpsKm)) }
    var minDistanceStepsKm by remember { mutableStateOf(formatInitial(initialFilters.minDistanceStepsKm)) }
    var maxDistanceStepsKm by remember { mutableStateOf(formatInitial(initialFilters.maxDistanceStepsKm)) }
    var minDurationMinutes by remember { mutableStateOf(formatInitial(initialFilters.minDurationMinutes)) }
    var maxDurationMinutes by remember { mutableStateOf(formatInitial(initialFilters.maxDurationMinutes)) }
    var minAvgSpeedGpsKmh by remember { mutableStateOf(formatInitial(initialFilters.minAvgSpeedGpsKmh)) }
    var maxAvgSpeedGpsKmh by remember { mutableStateOf(formatInitial(initialFilters.maxAvgSpeedGpsKmh)) }
    var minAvgSpeedStepsKmh by remember { mutableStateOf(formatInitial(initialFilters.minAvgSpeedStepsKmh)) }
    var maxAvgSpeedStepsKmh by remember { mutableStateOf(formatInitial(initialFilters.maxAvgSpeedStepsKmh)) }
    var minCalories by remember { mutableStateOf(formatInitial(initialFilters.minCalories)) }
    var maxCalories by remember { mutableStateOf(formatInitial(initialFilters.maxCalories)) }

    val distGpsValidation = validateFilterRange(minDistanceGpsKm, maxDistanceGpsKm)
    val distStepsValidation = validateFilterRange(minDistanceStepsKm, maxDistanceStepsKm)
    val durationValidation = validateFilterRange(minDurationMinutes, maxDurationMinutes)
    val speedGpsValidation = validateFilterRange(minAvgSpeedGpsKmh, maxAvgSpeedGpsKmh)
    val speedStepsValidation = validateFilterRange(minAvgSpeedStepsKmh, maxAvgSpeedStepsKmh)
    val caloriesValidation = validateFilterRange(minCalories, maxCalories)
    val isDateRangeInvalid = isFilterDateRangeInvalid(startDate, endDate)

    val hasValidationError = isDateRangeInvalid ||
        distGpsValidation.hasError ||
        distStepsValidation.hasError ||
        durationValidation.hasError ||
        speedGpsValidation.hasError ||
        speedStepsValidation.hasError ||
        caloriesValidation.hasError

    fun clearDialogFields() {
        startDate = null
        endDate = null
        minDistanceGpsKm = ""
        maxDistanceGpsKm = ""
        minDistanceStepsKm = ""
        maxDistanceStepsKm = ""
        minDurationMinutes = ""
        maxDurationMinutes = ""
        minAvgSpeedGpsKmh = ""
        maxAvgSpeedGpsKmh = ""
        minAvgSpeedStepsKmh = ""
        maxAvgSpeedStepsKmh = ""
        minCalories = ""
        maxCalories = ""
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            shape = MaterialTheme.shapes.large
        ) {
            Column(
                modifier = Modifier.padding(20.dp)
            ) {
                Text(texts.ACTIVITY_FILTERS, style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(16.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {

                // Date Filters
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterDateButton(
                        label = startDate?.let { sdf.format(it) } ?: texts.ACTIVITY_FROM,
                        onClick = {
                            val cal = Calendar.getInstance()
                            startDate?.let { cal.time = it }
                            DatePickerDialog(context, { _, y, m, d ->
                                val date = Calendar.getInstance().apply { set(y, m, d, 0, 0, 0); set(Calendar.MILLISECOND, 0) }.time
                                startDate = date
                            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                        },
                        isError = isDateRangeInvalid,
                        modifier = Modifier.weight(1f)
                    )
                    FilterDateButton(
                        label = endDate?.let { sdf.format(it) } ?: texts.ACTIVITY_TO,
                        onClick = {
                            val cal = Calendar.getInstance()
                            endDate?.let { cal.time = it }
                            DatePickerDialog(context, { _, y, m, d ->
                                val date = Calendar.getInstance().apply { set(y, m, d, 23, 59, 59); set(Calendar.MILLISECOND, 999) }.time
                                endDate = date
                            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                        },
                        isError = isDateRangeInvalid,
                        modifier = Modifier.weight(1f)
                    )
                }

                FilterRangeInput(
                    label = texts.FILTER_DISTANCE_GPS,
                    min = minDistanceGpsKm,
                    max = maxDistanceGpsKm,
                    onMinChange = { minDistanceGpsKm = it },
                    onMaxChange = { maxDistanceGpsKm = it },
                    isMinError = distGpsValidation.isMinError,
                    isMaxError = distGpsValidation.isMaxError,
                    placeholder = texts.UNIT_KM
                )

                FilterRangeInput(
                    label = texts.FILTER_DISTANCE_STEPS,
                    min = minDistanceStepsKm,
                    max = maxDistanceStepsKm,
                    onMinChange = { minDistanceStepsKm = it },
                    onMaxChange = { maxDistanceStepsKm = it },
                    isMinError = distStepsValidation.isMinError,
                    isMaxError = distStepsValidation.isMaxError,
                    placeholder = texts.UNIT_KM
                )

                FilterRangeInput(
                    label = texts.FILTER_DURATION,
                    min = minDurationMinutes,
                    max = maxDurationMinutes,
                    onMinChange = { minDurationMinutes = it },
                    onMaxChange = { maxDurationMinutes = it },
                    isMinError = durationValidation.isMinError,
                    isMaxError = durationValidation.isMaxError,
                    placeholder = "min"
                )

                FilterRangeInput(
                    label = texts.FILTER_AVG_SPEED_GPS,
                    min = minAvgSpeedGpsKmh,
                    max = maxAvgSpeedGpsKmh,
                    onMinChange = { minAvgSpeedGpsKmh = it },
                    onMaxChange = { maxAvgSpeedGpsKmh = it },
                    isMinError = speedGpsValidation.isMinError,
                    isMaxError = speedGpsValidation.isMaxError,
                    placeholder = texts.UNIT_KM_H
                )

                FilterRangeInput(
                    label = texts.FILTER_AVG_SPEED_STEPS,
                    min = minAvgSpeedStepsKmh,
                    max = maxAvgSpeedStepsKmh,
                    onMinChange = { minAvgSpeedStepsKmh = it },
                    onMaxChange = { maxAvgSpeedStepsKmh = it },
                    isMinError = speedStepsValidation.isMinError,
                    isMaxError = speedStepsValidation.isMaxError,
                    placeholder = texts.UNIT_KM_H
                )

                FilterRangeInput(
                    label = texts.FILTER_CALORIES_BURNED,
                    min = minCalories,
                    max = maxCalories,
                    onMinChange = { minCalories = it },
                    onMaxChange = { maxCalories = it },
                    isMinError = caloriesValidation.isMinError,
                    isMaxError = caloriesValidation.isMaxError,
                    placeholder = texts.UNIT_KCAL
                )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { clearDialogFields() },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text(texts.FILTER_RESET, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = onDismiss,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text(texts.SETTINGS_CANCEL, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            enabled = !hasValidationError,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            onClick = {
                                onApply(
                                    ActivityFilters(
                                        startDate = startDate,
                                        endDate = endDate,
                                        minDistanceGpsKm = parseFilterNumber(minDistanceGpsKm),
                                        maxDistanceGpsKm = parseFilterNumber(maxDistanceGpsKm),
                                        minDistanceStepsKm = parseFilterNumber(minDistanceStepsKm),
                                        maxDistanceStepsKm = parseFilterNumber(maxDistanceStepsKm),
                                        minDurationMinutes = parseFilterNumber(minDurationMinutes),
                                        maxDurationMinutes = parseFilterNumber(maxDurationMinutes),
                                        minAvgSpeedGpsKmh = parseFilterNumber(minAvgSpeedGpsKmh),
                                        maxAvgSpeedGpsKmh = parseFilterNumber(maxAvgSpeedGpsKmh),
                                        minAvgSpeedStepsKmh = parseFilterNumber(minAvgSpeedStepsKmh),
                                        maxAvgSpeedStepsKmh = parseFilterNumber(maxAvgSpeedStepsKmh),
                                        minCalories = parseFilterNumber(minCalories),
                                        maxCalories = parseFilterNumber(maxCalories)
                                    )
                                )
                            }
                        ) {
                            Text(texts.FILTER_APPLY, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FilterDateButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false
) {
    val borderColor = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
    val contentColor = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = contentColor),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, fontSize = 12.sp)
    }
}

@Composable
fun FilterRangeInput(
    label: String,
    min: String,
    max: String,
    onMinChange: (String) -> Unit,
    onMaxChange: (String) -> Unit,
    isMinError: Boolean = false,
    isMaxError: Boolean = false,
    placeholder: String = ""
) {
    val texts = LocalMobileTexts.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = min,
                onValueChange = onMinChange,
                modifier = Modifier.weight(1f),
                label = { Text(texts.FILTER_MIN, fontSize = 10.sp) },
                placeholder = { if (placeholder.isNotEmpty()) Text(placeholder, fontSize = 10.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = isMinError,
                singleLine = true
            )
            OutlinedTextField(
                value = max,
                onValueChange = onMaxChange,
                modifier = Modifier.weight(1f),
                label = { Text(texts.FILTER_MAX, fontSize = 10.sp) },
                placeholder = { if (placeholder.isNotEmpty()) Text(placeholder, fontSize = 10.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = isMaxError,
                singleLine = true
            )
        }
    }
}

private fun getFileName(context: android.content.Context, uri: Uri): String {
    var result: String? = null
    if (uri.scheme == "content") {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        try {
            if (cursor != null && cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index != -1) {
                    result = cursor.getString(index)
                }
            }
        } finally {
            cursor?.close()
        }
    }
    if (result == null) {
        result = uri.path
        val cut = result?.lastIndexOf('/') ?: -1
        if (cut != -1) {
            result = result?.substring(cut + 1)
        }
    }
    return result ?: ""
}

@Composable
fun HeaderCell(
    text: String, 
    width: androidx.compose.ui.unit.Dp,
    column: SortColumn,
    currentSortColumn: SortColumn,
    sortOrder: SortOrder,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .width(width)
            .clickable { onClick() }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (currentSortColumn == column) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        if (currentSortColumn == column) {
            Icon(
                imageVector = if (sortOrder == SortOrder.ASC) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun DataCell(text: String, width: androidx.compose.ui.unit.Dp) {
    Text(
        text = text,
        modifier = Modifier.width(width).padding(horizontal = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        fontSize = 14.sp
    )
}

@Composable
fun HorizontalScrollbar(
    scrollState: androidx.compose.foundation.ScrollState,
    modifier: Modifier = Modifier
) {
    val scrollValue = scrollState.value.toFloat()
    val maxScroll = scrollState.maxValue.toFloat()
    
    if (maxScroll > 0) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f), shape = CircleShape)
        ) {
            val viewPortRatio = 1f / (1f + maxScroll / 400f)
            val offsetRatio = scrollValue / maxScroll
            val thumbWidthFraction = viewPortRatio.coerceIn(0.1f, 1f)
            
            Box(
                modifier = Modifier
                    .fillMaxWidth(thumbWidthFraction)
                    .fillMaxHeight()
                    .align(Alignment.CenterStart)
                    .offset(x = (offsetRatio * (1f - thumbWidthFraction) * 300).dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), shape = CircleShape)
            )
        }
    }
}

@Composable
fun VerticalScrollbar(
    lazyListState: LazyListState,
    modifier: Modifier = Modifier
) {
    val layoutInfo = lazyListState.layoutInfo
    val totalItems = layoutInfo.totalItemsCount
    
    if (totalItems > 0) {
        val firstVisibleItemIndex = lazyListState.firstVisibleItemIndex
        val visibleItemsCount = layoutInfo.visibleItemsInfo.size
        
        if (visibleItemsCount < totalItems) {
            Box(
                modifier = modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f), shape = CircleShape)
            ) {
                val thumbHeightFraction = (visibleItemsCount.toFloat() / totalItems).coerceIn(0.1f, 1f)
                val thumbOffsetFraction = firstVisibleItemIndex.toFloat() / totalItems
                
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(thumbHeightFraction)
                        .offset(y = (thumbOffsetFraction * 400).dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), shape = CircleShape)
                )
            }
        }
    }
}

internal data class FilterRangeValidation(
    val isMinError: Boolean,
    val isMaxError: Boolean
) {
    val hasError: Boolean get() = isMinError || isMaxError
}

internal fun parseFilterNumber(raw: String): Double? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val parsed = trimmed.replace(',', '.').toDoubleOrNull() ?: return null
    return if (parsed.isFinite() && parsed >= 0.0) parsed else null
}

internal fun validateFilterRange(minRaw: String, maxRaw: String): FilterRangeValidation {
    val minTrimmed = minRaw.trim()
    val maxTrimmed = maxRaw.trim()
    val minVal = parseFilterNumber(minTrimmed)
    val maxVal = parseFilterNumber(maxTrimmed)

    val minFormatInvalid = minTrimmed.isNotEmpty() && minVal == null
    val maxFormatInvalid = maxTrimmed.isNotEmpty() && maxVal == null
    val invertedRange = minVal != null && maxVal != null && minVal > maxVal

    return FilterRangeValidation(
        isMinError = minFormatInvalid || invertedRange,
        isMaxError = maxFormatInvalid || invertedRange
    )
}

internal fun isFilterDateRangeInvalid(startDate: Date?, endDate: Date?): Boolean {
    return startDate != null && endDate != null && startDate.after(endDate)
}
