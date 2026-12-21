package com.example.sportapp.presentation.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.example.sportapp.LocalWearTexts
import com.example.sportapp.WearTexts
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.presentation.components.wearRotaryScroll
import com.example.sportapp.presentation.workout.WorkoutHardwarePlanner

enum class MissingPermissionType {
    LOCATION,
    BODY_SENSORS,
    ACTIVITY_RECOGNITION
}

object WorkoutPermissionManager {

    /**
     * Wyznacza listę uprawnień wymaganych wyłącznie przez sensory aktywnej definicji sportu.
     */
    fun requiredPermissions(definition: WorkoutDefinition?): List<String> {
        val hw = WorkoutHardwarePlanner.resolve(definition)
        val result = mutableListOf<String>()
        if (hw.heartRate) result.add(Manifest.permission.BODY_SENSORS)
        if (hw.gps) result.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (hw.stepCounter) result.add(Manifest.permission.ACTIVITY_RECOGNITION)
        return result
    }

    fun missingPermissions(
        definition: WorkoutDefinition?,
        isGranted: (String) -> Boolean
    ): List<String> {
        return requiredPermissions(definition).filterNot(isGranted)
    }

    fun missingPermissions(
        context: Context,
        definition: WorkoutDefinition?
    ): List<String> {
        return missingPermissions(definition) { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun describeMissingTypes(missingPermissions: List<String>): List<MissingPermissionType> {
        val types = linkedSetOf<MissingPermissionType>()
        missingPermissions.forEach { permission ->
            when (permission) {
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION -> types.add(MissingPermissionType.LOCATION)
                Manifest.permission.BODY_SENSORS -> types.add(MissingPermissionType.BODY_SENSORS)
                Manifest.permission.ACTIVITY_RECOGNITION -> types.add(MissingPermissionType.ACTIVITY_RECOGNITION)
            }
        }
        return types.toList()
    }

    fun formatMissingLabels(missingPermissions: List<String>, texts: WearTexts): String {
        return describeMissingTypes(missingPermissions).joinToString(", ") { type ->
            when (type) {
                MissingPermissionType.LOCATION -> texts.PERM_LABEL_LOCATION
                MissingPermissionType.BODY_SENSORS -> texts.PERM_LABEL_BODY_SENSORS
                MissingPermissionType.ACTIVITY_RECOGNITION -> texts.PERM_LABEL_ACTIVITY_RECOGNITION
            }
        }
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}

@Composable
fun PermissionDeniedScreen(
    missingPermissions: List<String>,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    onContinueWithoutSensor: () -> Unit
) {
    val texts = LocalWearTexts.current
    val listState = rememberScalingLazyListState()
    val missingLabels = WorkoutPermissionManager.formatMissingLabels(missingPermissions, texts)

    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .wearRotaryScroll(listState),
        state = listState,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            Text(
                text = texts.PERM_DENIED_TITLE,
                style = MaterialTheme.typography.title3,
                color = MaterialTheme.colors.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
        item {
            Text(
                text = "${texts.PERM_DENIED_DESC}: $missingLabels",
                style = MaterialTheme.typography.caption2,
                color = Color.LightGray,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }
        item {
            Chip(
                onClick = onRequestPermissions,
                label = { Text(texts.PERM_REQUEST_BTN) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            )
        }
        item {
            Chip(
                onClick = onOpenSettings,
                label = { Text(texts.PERM_OPEN_SETTINGS) },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            )
        }
        item {
            Chip(
                onClick = onContinueWithoutSensor,
                label = { Text(texts.PERM_CONTINUE_WITHOUT) },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            )
        }
    }
}
