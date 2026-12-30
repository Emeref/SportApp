package com.example.sportapp.presentation.settings

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.sportapp.data.FailedElevationMigrationItem
import com.example.sportapp.data.WearNodeResolver
import com.example.sportapp.healthconnect.ConflictResolutionPolicy
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mobile_settings")

@Singleton
class MobileSettingsManager @Inject constructor(@ApplicationContext private val context: Context) {
    private val gson = Gson()
    private val dataClient by lazy { Wearable.getDataClient(context) }
    private val messageClient by lazy { Wearable.getMessageClient(context) }

    companion object {
        private val WIDGETS_JSON = stringPreferencesKey("widgets_json")
        private val PERIOD = stringPreferencesKey("period")
        private val CUSTOM_DAYS = intPreferencesKey("custom_days")
        
        private val WATCH_WIDGETS_JSON = stringPreferencesKey("watch_widgets_json")
        private val WATCH_PERIOD = stringPreferencesKey("watch_period")
        private val WATCH_CUSTOM_DAYS = intPreferencesKey("watch_custom_days")
        
        private val HEALTH_DATA_JSON = stringPreferencesKey("health_data_json")
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val LANGUAGE = stringPreferencesKey("language")
        private val MAP_TYPE = stringPreferencesKey("map_type")
        private val AUTO_EXPORT_HC = booleanPreferencesKey("auto_export_hc")
        private val AUTO_EXPORT_STRAVA = booleanPreferencesKey("auto_export_strava")
        private val DEFAULT_EXPORT_FORMAT = stringPreferencesKey("default_export_format")
        private val HC_PERMISSIONS_DENIED_COUNT = intPreferencesKey("hc_permissions_denied_count")
        private val CONFLICT_POLICY = stringPreferencesKey("conflict_policy")
        private val ACTIVE_ICON_TIER = intPreferencesKey("active_icon_tier")
        private val TEST_BILLING_UNLOCKED = booleanPreferencesKey("test_billing_unlocked")
        private val ELEVATION_MIGRATION_VERSION = intPreferencesKey("elevation_migration_version")
        private val ELEVATION_MIGRATION_FAILED_JSON = stringPreferencesKey("elevation_migration_failed_json")
    }

    val settingsFlow: Flow<MobileSettingsState> = context.dataStore.data.map { preferences ->
        val defaultState = MobileSettingsState()
        
        val widgetsJson = preferences[WIDGETS_JSON]
        val widgets = if (widgetsJson != null) {
            try {
                val type = object : TypeToken<List<WidgetItem>>() {}.type
                gson.fromJson<List<WidgetItem>>(widgetsJson, type) ?: defaultState.widgets
            } catch (e: Exception) {
                defaultState.widgets
            }
        } else {
            defaultState.widgets
        }

        val watchWidgetsJson = preferences[WATCH_WIDGETS_JSON]
        val watchWidgets = if (watchWidgetsJson != null) {
            try {
                val type = object : TypeToken<List<WidgetItem>>() {}.type
                gson.fromJson<List<WidgetItem>>(watchWidgetsJson, type) ?: defaultState.watchStatsWidgets
            } catch (e: Exception) {
                defaultState.watchStatsWidgets
            }
        } else {
            defaultState.watchStatsWidgets
        }

        val healthDataJson = preferences[HEALTH_DATA_JSON]
        val healthData = if (healthDataJson != null) {
            try {
                gson.fromJson(healthDataJson, HealthData::class.java) ?: defaultState.healthData
            } catch (e: Exception) {
                defaultState.healthData
            }
        } else {
            defaultState.healthData
        }

        val langCode = preferences[LANGUAGE]
        val language = AppLanguage.entries.find { it.code == langCode } ?: defaultState.language

        MobileSettingsState(
            widgets = widgets,
            period = ReportingPeriod.valueOf(preferences[PERIOD] ?: defaultState.period.name),
            customDays = preferences[CUSTOM_DAYS] ?: defaultState.customDays,
            watchStatsWidgets = watchWidgets,
            watchStatsPeriod = ReportingPeriod.valueOf(preferences[WATCH_PERIOD] ?: defaultState.watchStatsPeriod.name),
            watchStatsCustomDays = preferences[WATCH_CUSTOM_DAYS] ?: defaultState.watchStatsCustomDays,
            healthData = healthData,
            themeMode = ThemeMode.valueOf(preferences[THEME_MODE] ?: defaultState.themeMode.name),
            language = language,
            mapType = AppMapType.valueOf(preferences[MAP_TYPE] ?: defaultState.mapType.name),
            autoExportToHC = preferences[AUTO_EXPORT_HC] ?: defaultState.autoExportToHC,
            autoExportToStrava = preferences[AUTO_EXPORT_STRAVA] ?: defaultState.autoExportToStrava,
            defaultExportFormat = ExportFormat.valueOf(preferences[DEFAULT_EXPORT_FORMAT] ?: defaultState.defaultExportFormat.name),
            hcPermissionsDeniedCount = preferences[HC_PERMISSIONS_DENIED_COUNT] ?: defaultState.hcPermissionsDeniedCount,
            conflictResolutionPolicy = ConflictResolutionPolicy.valueOf(
                preferences[CONFLICT_POLICY] ?: defaultState.conflictResolutionPolicy.name
            ),
            activeIconTier = preferences[ACTIVE_ICON_TIER] ?: defaultState.activeIconTier,
            testBillingUnlocked = preferences[TEST_BILLING_UNLOCKED] ?: defaultState.testBillingUnlocked
        )
    }

    suspend fun saveSettings(state: MobileSettingsState) {
        context.dataStore.edit { preferences ->
            preferences[WIDGETS_JSON] = gson.toJson(state.widgets)
            preferences[PERIOD] = state.period.name
            preferences[CUSTOM_DAYS] = state.customDays
            
            preferences[WATCH_WIDGETS_JSON] = gson.toJson(state.watchStatsWidgets)
            preferences[WATCH_PERIOD] = state.watchStatsPeriod.name
            preferences[WATCH_CUSTOM_DAYS] = state.watchStatsCustomDays
            
            preferences[HEALTH_DATA_JSON] = gson.toJson(state.healthData)
            preferences[THEME_MODE] = state.themeMode.name
            preferences[LANGUAGE] = state.language.code
            preferences[MAP_TYPE] = state.mapType.name
            preferences[AUTO_EXPORT_HC] = state.autoExportToHC
            preferences[AUTO_EXPORT_STRAVA] = state.autoExportToStrava
            preferences[DEFAULT_EXPORT_FORMAT] = state.defaultExportFormat.name
            preferences[HC_PERMISSIONS_DENIED_COUNT] = state.hcPermissionsDeniedCount
            preferences[CONFLICT_POLICY] = state.conflictResolutionPolicy.name
            preferences[ACTIVE_ICON_TIER] = state.activeIconTier
            preferences[TEST_BILLING_UNLOCKED] = state.testBillingUnlocked
        }
        syncAllToWatch(state)
        requestFullSyncFromWatch()
    }

    suspend fun updateMapType(mapType: AppMapType) {
        context.dataStore.edit { preferences ->
            preferences[MAP_TYPE] = mapType.name
        }
    }

    suspend fun updateAutoExport(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_EXPORT_HC] = enabled
        }
    }

    suspend fun updateStravaAutoExport(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_EXPORT_STRAVA] = enabled
        }
    }

    suspend fun updateDefaultExportFormat(format: ExportFormat) {
        context.dataStore.edit { preferences ->
            preferences[DEFAULT_EXPORT_FORMAT] = format.name
        }
    }

    suspend fun updateConflictPolicy(policy: ConflictResolutionPolicy) {
        context.dataStore.edit { preferences ->
            preferences[CONFLICT_POLICY] = policy.name
        }
    }

    suspend fun incrementHcDeniedCount() {
        context.dataStore.edit { preferences ->
            val current = preferences[HC_PERMISSIONS_DENIED_COUNT] ?: 0
            preferences[HC_PERMISSIONS_DENIED_COUNT] = current + 1
        }
    }

    suspend fun resetHcDeniedCount() {
        context.dataStore.edit { preferences ->
            preferences[HC_PERMISSIONS_DENIED_COUNT] = 0
        }
    }

    suspend fun updateActiveIconTier(tier: Int) {
        context.dataStore.edit { preferences ->
            preferences[ACTIVE_ICON_TIER] = tier
        }
        val currentState = settingsFlow.first()
        syncAllToWatch(currentState.copy(activeIconTier = tier))
    }

    private suspend fun requestFullSyncFromWatch() {
        try {
            val nodes = WearNodeResolver.resolveReachableWatchNodes(context)
            nodes.forEach { node ->
                messageClient.sendMessage(node.id, "/request_sync", byteArrayOf()).await()
            }
            Log.d("SettingsSync", "Requested full sync from watch after settings change")
        } catch (e: Exception) {
            Log.e("SettingsSync", "Failed to request sync from watch", e)
        }
    }

    private suspend fun syncAllToWatch(state: MobileSettingsState) {
        try {
            val request = PutDataMapRequest.create("/mobile_settings").apply {
                dataMap.putString("watch_widgets_json", gson.toJson(state.watchStatsWidgets))
                dataMap.putString("watch_period", state.watchStatsPeriod.name)
                dataMap.putInt("watch_custom_days", state.watchStatsCustomDays)
                dataMap.putString("health_data_json", gson.toJson(state.healthData))
                dataMap.putInt("active_icon_tier", state.activeIconTier)
                dataMap.putLong("timestamp", System.currentTimeMillis())
            }
            dataClient.putDataItem(request.asPutDataRequest().setUrgent()).await()
            Log.d("SettingsSync", "Synced all settings to watch via /mobile_settings (tier: ${state.activeIconTier})")
        } catch (e: Exception) {
            Log.e("SettingsSync", "Failed to sync settings to watch", e)
        }
    }

    @Deprecated("Use syncAllToWatch", ReplaceWith("syncAllToWatch(state)"))
    private suspend fun syncWatchStatsSettings(state: MobileSettingsState) {
        // No longer used, handled by syncAllToWatch
    }

    @Deprecated("Use syncAllToWatch", ReplaceWith("syncAllToWatch(state)"))
    private suspend fun syncHealthData(healthData: HealthData) {
        // No longer used, handled by syncAllToWatch
    }

    suspend fun updateTestBillingUnlocked(unlocked: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[TEST_BILLING_UNLOCKED] = unlocked
        }
    }

    suspend fun getElevationMigrationVersion(): Int {
        return context.dataStore.data.first()[ELEVATION_MIGRATION_VERSION] ?: 0
    }

    suspend fun setElevationMigrationVersion(version: Int) {
        context.dataStore.edit { preferences ->
            preferences[ELEVATION_MIGRATION_VERSION] = version
        }
    }

    val elevationMigrationFailedReportFlow: Flow<List<FailedElevationMigrationItem>> =
        context.dataStore.data.map { preferences ->
            val json = preferences[ELEVATION_MIGRATION_FAILED_JSON]
            if (json.isNullOrBlank()) {
                emptyList()
            } else {
                try {
                    val type = object : TypeToken<List<FailedElevationMigrationItem>>() {}.type
                    gson.fromJson<List<FailedElevationMigrationItem>>(json, type) ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }

    suspend fun saveElevationMigrationFailedReport(items: List<FailedElevationMigrationItem>) {
        context.dataStore.edit { preferences ->
            if (items.isEmpty()) {
                preferences.remove(ELEVATION_MIGRATION_FAILED_JSON)
            } else {
                preferences[ELEVATION_MIGRATION_FAILED_JSON] = gson.toJson(items)
            }
        }
    }

    suspend fun clearElevationMigrationFailedReport() {
        context.dataStore.edit { preferences ->
            preferences.remove(ELEVATION_MIGRATION_FAILED_JSON)
        }
    }
}
