package com.example.sportapp.presentation.menu

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.example.sportapp.LocalWearTexts
import com.example.sportapp.R
import com.example.sportapp.presentation.components.LocalIsAmbient
import com.example.sportapp.presentation.components.wearRotaryScroll
import com.example.sportapp.presentation.getAppLogoRes

@Composable
fun MainMenuScreen(navController: NavHostController, activeIconTier: Int) {
    val texts = LocalWearTexts.current
    val isAmbient = LocalIsAmbient.current
    val listState = rememberScalingLazyListState()
    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isAmbient) Modifier.background(Color.Black) else Modifier)
            .wearRotaryScroll(listState),
        state = listState,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Logo na górze menu
        if (!isAmbient) {
            item {
                Image(
                    painter = painterResource(id = getAppLogoRes(activeIconTier)),
                    contentDescription = texts.APP_LOGO_DESC,
                    modifier = Modifier
                        .size(48.dp)
                        .padding(bottom = 8.dp)
                )
            }
        }

        item {
            Chip(
                label = { Text(texts.MENU_SPORT) },
                onClick = { navController.navigate("choose_sport") },
                icon = { Icon(Icons.Default.DirectionsRun, contentDescription = texts.MENU_SPORT) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            )
        }
        item {
            Chip(
                label = { Text(texts.MENU_STATISTICS) },
                onClick = { navController.navigate("statistics") },
                icon = { Icon(Icons.Default.BarChart, contentDescription = texts.MENU_STATISTICS) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                colors = ChipDefaults.secondaryChipColors()
            )
        }
        item {
            Chip(
                label = { Text(texts.MENU_SETTINGS) },
                onClick = { navController.navigate("settings") },
                icon = { Icon(Icons.Default.Settings, contentDescription = texts.MENU_SETTINGS) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                colors = ChipDefaults.secondaryChipColors()
            )
        }
    }
}
