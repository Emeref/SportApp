package com.example.sportapp.presentation.menu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.Text
import com.example.sportapp.LocalWearTexts
import com.example.sportapp.data.model.getLocalizedActivityName
import com.example.sportapp.presentation.components.wearRotaryScroll

@Composable
fun ChooseSportScreen(
    navController: NavHostController,
    viewModel: ChooseSportViewModel = hiltViewModel()
) {
    val texts = LocalWearTexts.current
    val definitions by viewModel.definitions.collectAsState()
    val listState = rememberScalingLazyListState()

    if (definitions == null) {
        // Stan ładowania - pokazujemy pusty ekran lub spinner, aby nie migał komunikat o braku danych
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize().wearRotaryScroll(listState),
            state = listState,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item { ListHeader { Text(texts.CHOOSE_SPORT_TITLE) } }
            
            val currentDefinitions = definitions!!
            
            if (currentDefinitions.isEmpty()) {
                item {
                    Text(
                        text = texts.CHOOSE_SPORT_NO_DEFINITIONS,
                        modifier = Modifier.padding(16.dp),
                        style = androidx.wear.compose.material.MaterialTheme.typography.body2,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }

            items(currentDefinitions) { definition ->
                Chip(
                    label = { Text(getLocalizedActivityName(definition.name, texts)) },
                    onClick = { navController.navigate("workout_ready/${definition.id}") },
                    icon = { 
                        Icon(
                            imageVector = getIconForName(definition.iconName), 
                            contentDescription = definition.name 
                        ) 
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}
