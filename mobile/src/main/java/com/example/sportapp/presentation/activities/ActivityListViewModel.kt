package com.example.sportapp.presentation.activities

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sportapp.MobileTexts
import com.example.sportapp.config.FeatureFlagProvider
import com.example.sportapp.config.StaticFeatureFlagProvider
import com.example.sportapp.data.ExportImportManager
import com.example.sportapp.data.GpxGenerator
import com.example.sportapp.data.GpxImporter
import com.example.sportapp.data.IWorkoutRepository
import com.example.sportapp.data.ZipManager
import com.example.sportapp.data.export.FileNameSanitizer
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.presentation.settings.AppLanguage
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject

enum class SortOrder {
    ASC, DESC
}

enum class SortColumn {
    TYPE, DATE, DURATION, CALORIES, DISTANCE_GPS, DISTANCE_STEPS
}

sealed class ImportState {
    object Idle : ImportState()
    object Loading : ImportState()
    data class Success(val message: String) : ImportState()
    data class Error(val message: String) : ImportState()
    data class Warning(val warnings: List<String>, val onConfirm: () -> Unit) : ImportState()
}

data class ActivityFilters(
    val startDate: Date? = null,
    val endDate: Date? = null,
    val minDistanceGpsKm: Double? = null,
    val maxDistanceGpsKm: Double? = null,
    val minDistanceStepsKm: Double? = null,
    val maxDistanceStepsKm: Double? = null,
    val minDurationMinutes: Double? = null,
    val maxDurationMinutes: Double? = null,
    val minAvgSpeedGpsKmh: Double? = null,
    val maxAvgSpeedGpsKmh: Double? = null,
    val minAvgSpeedStepsKmh: Double? = null,
    val maxAvgSpeedStepsKmh: Double? = null,
    val minCalories: Double? = null,
    val maxCalories: Double? = null
) {
    val activeCount: Int
        get() = listOf(
            startDate != null || endDate != null,
            minDistanceGpsKm != null || maxDistanceGpsKm != null,
            minDistanceStepsKm != null || maxDistanceStepsKm != null,
            minDurationMinutes != null || maxDurationMinutes != null,
            minAvgSpeedGpsKmh != null || maxAvgSpeedGpsKmh != null,
            minAvgSpeedStepsKmh != null || maxAvgSpeedStepsKmh != null,
            minCalories != null || maxCalories != null
        ).count { it }

    val isActive: Boolean
        get() = activeCount > 0

    fun matches(item: ActivityItem): Boolean {
        val dateMatch = (startDate == null || item.rawTimestamp >= startDate.time) &&
            (endDate == null || item.rawTimestamp <= endDate.time)

        val distGpsMatch = matchesNullableRange(
            value = item.rawDistanceGps,
            min = minDistanceGpsKm?.times(1000.0),
            max = maxDistanceGpsKm?.times(1000.0)
        )

        val distStepsMatch = matchesNullableRange(
            value = item.rawDistanceSteps,
            min = minDistanceStepsKm?.times(1000.0),
            max = maxDistanceStepsKm?.times(1000.0)
        )

        val durationMatch = (minDurationMinutes == null || item.rawDurationSeconds >= minDurationMinutes * 60.0) &&
            (maxDurationMinutes == null || item.rawDurationSeconds <= maxDurationMinutes * 60.0)

        // rawAvgSpeedGps/Steps are stored in km/h in the app model
        val speedGpsMatch = matchesNullableRange(
            value = item.rawAvgSpeedGps,
            min = minAvgSpeedGpsKmh,
            max = maxAvgSpeedGpsKmh
        )

        val speedStepsMatch = matchesNullableRange(
            value = item.rawAvgSpeedSteps,
            min = minAvgSpeedStepsKmh,
            max = maxAvgSpeedStepsKmh
        )

        val caloriesMatch = (minCalories == null || item.rawCalories >= minCalories) &&
            (maxCalories == null || item.rawCalories <= maxCalories)

        return dateMatch && distGpsMatch && distStepsMatch && durationMatch &&
            speedGpsMatch && speedStepsMatch && caloriesMatch
    }

    private fun matchesNullableRange(value: Double?, min: Double?, max: Double?): Boolean {
        if (min == null && max == null) return true
        val actual = value ?: return false
        return (min == null || actual >= min) && (max == null || actual <= max)
    }
}

@HiltViewModel
class ActivityListViewModel @Inject constructor(
    private val repository: IWorkoutRepository,
    private val gpxImporter: GpxImporter,
    private val settingsManager: MobileSettingsManager,
    private val exportImportManager: ExportImportManager,
    @ApplicationContext private val context: Context,
    private val featureFlagProvider: FeatureFlagProvider = StaticFeatureFlagProvider()
) : ViewModel() {

    private val _activityTypes = MutableStateFlow<List<String>>(emptyList())
    val activityTypes = _activityTypes.asStateFlow()

    private val _definitions = MutableStateFlow<List<WorkoutDefinition>>(emptyList())
    val definitions = _definitions.asStateFlow()

    private val _selectedTypes = MutableStateFlow<Set<String>?>(null)
    val selectedTypes = _selectedTypes.asStateFlow()

    private val _filters = MutableStateFlow(ActivityFilters())
    val filters = _filters.asStateFlow()

    private val _sortColumn = MutableStateFlow(SortColumn.DATE)
    val sortColumn = _sortColumn.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.DESC)
    val sortOrder = _sortOrder.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedIds = _selectedIds.asStateFlow()

    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState = _exportState.asStateFlow()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState = _importState.asStateFlow()

    val settings = settingsManager.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MobileSettingsState()
    )

    private val filteredActivitiesFlow: Flow<List<ActivityItem>> = repository.getActivityItemsFlow()
        .combine(_selectedTypes) { all, types ->
            if (types == null) all else all.filter { it.type in types }
        }
        .combine(_filters) { filtered, f ->
            filtered.filter { item -> f.matches(item) }
        }

    val activities: StateFlow<List<ActivityItem>> = filteredActivitiesFlow
        .combine(_sortColumn) { filtered, col ->
            val sorted = when (col) {
                SortColumn.TYPE -> filtered.sortedBy { it.type.lowercase() }
                SortColumn.DATE -> filtered.sortedBy { it.rawTimestamp }
                SortColumn.DURATION -> filtered.sortedBy { it.rawDurationSeconds }
                SortColumn.CALORIES -> filtered.sortedBy { it.rawCalories }
                SortColumn.DISTANCE_GPS -> filtered.sortedBy { it.rawDistanceGps ?: 0.0 }
                SortColumn.DISTANCE_STEPS -> filtered.sortedBy { it.rawDistanceSteps ?: 0.0 }
            }
            sorted
        }
        .combine(_sortOrder) { sorted, order ->
            if (order == SortOrder.DESC) sorted.reversed() else sorted
        }
        .onEach { visibleItems ->
            val visibleIds = visibleItems.mapTo(HashSet()) { it.id }
            _selectedIds.update { current -> current.intersect(visibleIds) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        refreshActivityTypes()
        viewModelScope.launch {
            repository.getAllDefinitions().collect {
                _definitions.value = it
            }
        }
    }

    fun refreshActivityTypes() {
        viewModelScope.launch {
            val types = repository.getUniqueActivityTypes()
            val collator = Collator.getInstance(Locale.getDefault())
            _activityTypes.value = types.sortedWith { a, b -> collator.compare(a, b) }
        }
    }

    fun toggleTypeSelection(type: String) {
        val all = _activityTypes.value.toSet()
        val current = _selectedTypes.value ?: all
        val newSet = if (current.contains(type)) current - type else current + type
        
        if (newSet.size == all.size) {
            _selectedTypes.value = null
        } else {
            _selectedTypes.value = newSet
        }
    }

    fun toggleAllTypes() {
        if (_selectedTypes.value == null) {
            _selectedTypes.value = emptySet()
        } else {
            _selectedTypes.value = null
        }
    }

    fun clearTypeSelection() {
        _selectedTypes.value = null
    }

    fun updateFilters(newFilters: ActivityFilters) {
        _filters.value = newFilters
    }

    fun resetFilters() {
        _filters.value = ActivityFilters()
        _selectedTypes.value = null
    }

    fun onSortChanged(column: SortColumn) {
        if (_sortColumn.value == column) {
            _sortOrder.value = if (_sortOrder.value == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
        } else {
            _sortColumn.value = column
            _sortOrder.value = SortOrder.DESC
        }
    }

    fun toggleSelection(id: String) {
        _selectedIds.update { current ->
            if (current.contains(id)) current - id else current + id
        }
    }

    fun toggleAllVisibleSelection() {
        val visibleActivities = activities.value
        if (visibleActivities.isEmpty()) return

        val visibleIds = visibleActivities.map { it.id }.toSet()
        _selectedIds.update { currentlySelected ->
            val visibleSelectedIds = currentlySelected.intersect(visibleIds)
            if (visibleSelectedIds.isNotEmpty()) {
                currentlySelected - visibleIds
            } else {
                currentlySelected + visibleIds
            }
        }
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    fun deleteSelectedActivities() {
        viewModelScope.launch {
            val visibleIds = filteredActivitiesFlow.first().mapTo(HashSet()) { it.id }
            val idsToDelete = _selectedIds.value.intersect(visibleIds)
            idsToDelete.forEach { id ->
                val workoutId = id.toLongOrNull() ?: return@forEach
                val workout = repository.getWorkoutById(workoutId)
                if (workout != null) {
                    repository.deleteWorkout(workout)
                }
            }
            _selectedIds.value = emptySet()
            refreshActivityTypes()
        }
    }

    fun exportSelected(useSae: Boolean = false) {
        if (useSae && !featureFlagProvider.isExportSaeEnabled) return
        if (!useSae && !featureFlagProvider.isExportGpxEnabled) return
        if (_selectedIds.value.isEmpty()) return

        viewModelScope.launch {
            val visibleIds = filteredActivitiesFlow.first().mapTo(HashSet()) { it.id }
            val ids = _selectedIds.value.intersect(visibleIds).toList()
            if (ids.isEmpty()) return@launch
            val texts = getTexts()
            _exportState.value = ExportState.Exporting(0f, texts.VM_EXPORT_INITIALIZING)
            
            try {
                val gpxGenerator = GpxGenerator()
                val exportDir = File(context.cacheDir, "exports")
                if (exportDir.exists()) exportDir.deleteRecursively()
                exportDir.mkdirs()

                val generatedFiles = mutableListOf<File>()
                val sdf = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)
                val usedFileNames = mutableMapOf<String, Int>()

                ids.forEachIndexed { index, idString ->
                    val id = idString.toLongOrNull() ?: return@forEachIndexed
                    val workout = repository.getWorkoutById(id) ?: return@forEachIndexed
                    
                    _exportState.value = ExportState.Exporting(
                        (index.toFloat() / ids.size), 
                        texts.vmExportGenerating(workout.activityName, index + 1, ids.size)
                    )

                    val safeActivity = FileNameSanitizer.sanitizeBaseName(workout.activityName)
                    val baseName = "${safeActivity}_${sdf.format(Date(workout.startTime))}"

                    val count = usedFileNames.getOrDefault(baseName, 0)
                    val extension = FileNameSanitizer.sanitizeExtension(if (useSae) "sae" else "gpx")
                    val fileName = if (count == 0) "$baseName.$extension" else "${baseName}_${count + 1}.$extension"
                    usedFileNames[baseName] = count + 1

                    val file = FileNameSanitizer.resolveSafeExportFile(exportDir, fileName)
                    if (useSae) {
                        val saeContent = exportImportManager.exportToSae(id)
                        file.writeText(saeContent)
                    } else {
                        val points = repository.getPointsForWorkout(id)
                        val gpxContent = gpxGenerator.generateGpx(workout, points)
                        file.writeText(gpxContent)
                    }
                    generatedFiles.add(file)
                }

                if (generatedFiles.isEmpty()) {
                    _exportState.value = ExportState.Error(texts.VM_EXPORT_NO_FILES)
                    return@launch
                }

                if (generatedFiles.size == 1) {
                    val uri = FileProvider.getUriForFile(context, "com.example.sportapp.fileprovider", generatedFiles[0])
                    _exportState.value = ExportState.Success(uri, false)
                } else {
                    _exportState.value = ExportState.Exporting(0.9f, texts.VM_EXPORT_ZIPPING)
                    val zipFile = FileNameSanitizer.resolveSafeExportFile(
                        exportDir,
                        "SportApp_Export_${sdf.format(Date())}.zip"
                    )
                    ZipManager().zipFiles(generatedFiles, zipFile)
                    val uri = FileProvider.getUriForFile(context, "com.example.sportapp.fileprovider", zipFile)
                    _exportState.value = ExportState.Success(uri, true)
                }

            } catch (e: Exception) {
                _exportState.value = ExportState.Error(texts.vmExportError(e.message ?: "Unknown error"))
            }
        }
    }

    private suspend fun getTexts(): MobileTexts {
        return settingsManager.settingsFlow.first().language.texts
    }

    fun resetExportState() {
        _exportState.value = ExportState.Idle
    }

    fun importGpx(uri: Uri, definition: WorkoutDefinition) {
        if (!featureFlagProvider.isExportGpxEnabled) return
        viewModelScope.launch {
            _importState.value = ImportState.Loading
            val texts = getTexts()
            try {
                val settings = settingsManager.settingsFlow.first()
                val result = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        gpxImporter.importGpx(input, definition, settings.healthData, texts)
                    } ?: throw Exception(texts.VM_IMPORT_OPEN_ERROR)
                }

                val isDuplicate = checkDuplicate(result.workout.startTime, result.workout.durationSeconds)
                val warnings = result.warnings.toMutableList()
                if (isDuplicate) {
                    warnings.add(0, texts.VM_IMPORT_DUPLICATE_WARNING)
                }

                if (warnings.isNotEmpty()) {
                    _importState.value = ImportState.Warning(warnings) {
                        saveImportedWorkout(result)
                    }
                } else {
                    saveImportedWorkout(result)
                }
            } catch (e: Exception) {
                _importState.value = ImportState.Error(texts.vmImportError(e.message ?: "Unknown error"))
            }
        }
    }

    fun importSae(uri: Uri) {
        if (!featureFlagProvider.isExportSaeEnabled) return
        viewModelScope.launch {
            _importState.value = ImportState.Loading
            val texts = getTexts()
            try {
                val workoutId = exportImportManager.importFromSae(uri)
                _importState.value = ImportState.Success(texts.VM_IMPORT_SUCCESS)
                refreshActivityTypes()
            } catch (e: Exception) {
                _importState.value = ImportState.Error(texts.vmImportError(e.message ?: "Unknown error"))
            }
        }
    }

    private suspend fun checkDuplicate(startTime: Long, durationSeconds: Long): Boolean {
        val workouts = repository.getAllWorkouts().first()
        return workouts.any { it.startTime == startTime && it.durationSeconds == durationSeconds }
    }

    private fun saveImportedWorkout(result: GpxImporter.ImportResult) {
        viewModelScope.launch {
            val texts = getTexts()
            try {
                repository.insertWorkoutWithPointsAndLaps(
                    workout = result.workout,
                    points = result.points,
                    laps = result.laps
                )

                _importState.value = ImportState.Success(texts.VM_IMPORT_SUCCESS)
                refreshActivityTypes()
            } catch (e: Exception) {
                _importState.value = ImportState.Error(texts.vmImportError(e.message ?: "Unknown error"))
            }
        }
    }

    fun resetImportState() {
        _importState.value = ImportState.Idle
    }
}
