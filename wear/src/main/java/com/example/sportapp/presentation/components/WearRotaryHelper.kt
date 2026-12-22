package com.example.sportapp.presentation.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import com.example.sportapp.AppConstants
import kotlinx.coroutines.launch

/**
 * Spójna obsługa korony zegarka dla wszystkich przewijalnych ekranów Wear OS
 * z użyciem globalnej czułości z [AppConstants.ROTARY_SENSITIVITY].
 */
fun Modifier.wearRotaryScroll(listState: ScalingLazyListState): Modifier = composed {
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    this
        .onRotaryScrollEvent { event ->
            scope.launch {
                listState.scrollBy(event.verticalScrollPixels * AppConstants.ROTARY_SENSITIVITY)
            }
            true
        }
        .focusRequester(focusRequester)
        .focusable()
}

/** Globalna flaga trybu Ambient przekazywana z `MainActivity` na ekrany Wear OS. */
val LocalIsAmbient = compositionLocalOf { false }
