package com.example.sportapp.presentation.definitions

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.LocalMobileTexts
import com.example.sportapp.TextsMobilePL
import com.example.sportapp.data.WorkoutDefinitionSyncManager
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutDefinitionEditScreenUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var viewModelStore: ViewModelStore
    private lateinit var syncedLists: CopyOnWriteArrayList<List<WorkoutDefinition>>
    private lateinit var syncManager: WorkoutDefinitionSyncManager
    private lateinit var settingsManager: MobileSettingsManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        syncedLists = CopyOnWriteArrayList()
        syncManager = mockk<WorkoutDefinitionSyncManager>(relaxed = true) {
            coEvery { syncDefinitions(any()) } answers {
                syncedLists.add(firstArg())
                Unit
            }
        }
        settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns flowOf(MobileSettingsState())
        }
        viewModelStore = ViewModelStore()
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        db.close()
    }

    private fun createViewModel(): WorkoutDefinitionViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return WorkoutDefinitionViewModel(
                    dao = db.workoutDefinitionDao(),
                    syncManager = syncManager,
                    mobileSettingsManager = settingsManager,
                    context = context
                ) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)[WorkoutDefinitionViewModel::class.java]
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: suspend () -> Boolean) = runBlocking {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            composeTestRule.waitForIdle()
            if (condition()) return@runBlocking
            Thread.sleep(20)
        }
        composeTestRule.waitForIdle()
        assertTrue("Condition was not met within ${timeoutMs}ms", condition())
    }

    @Test
    fun `new definition auto-suggests isIndoor from BaseType, respects manual toggle, and persists isIndoor=true`() = runBlocking {
        // Seed one existing def so ensureDefaultDefinition does not insert extra row
        db.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(
                name = "Spacer",
                iconName = "DirectionsWalk",
                sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, true, true)),
                baseType = BaseType.WALKING,
                isDefault = true,
                sortOrder = 0,
                isIndoor = false
            )
        )
        val vm = createViewModel()
        var backCalled = false

        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                WorkoutDefinitionEditScreen(
                    definitionId = null,
                    onBack = { backCalled = true },
                    viewModel = vm
                )
            }
        }

        // Initially BaseType.OTHER -> checkbox OFF
        composeTestRule.onNodeWithTag("indoor_sport_checkbox").assertIsOff()

        // Selecting Bouldering auto-checks isIndoor
        composeTestRule.onNodeWithText(TextsMobilePL.DEF_OTHER).performClick()
        composeTestRule.onNodeWithText(TextsMobilePL.DEF_BOULDERING).performClick()
        composeTestRule.onNodeWithTag("indoor_sport_checkbox").assertIsOn()

        // Selecting Walking auto-unchecks isIndoor (since user hasn't manually toggled yet)
        composeTestRule.onNode(hasText(TextsMobilePL.DEF_BOULDERING) and hasSetTextAction().not()).performClick()
        composeTestRule.onNodeWithText(TextsMobilePL.DEF_WALKING).performClick()
        composeTestRule.onNodeWithTag("indoor_sport_checkbox").assertIsOff()

        // Manual click enables isIndoor and locks user choice against further BaseType changes
        composeTestRule.onNodeWithTag("indoor_sport_checkbox").performClick()
        composeTestRule.onNodeWithTag("indoor_sport_checkbox").assertIsOn()
        composeTestRule.onNode(hasText(TextsMobilePL.DEF_WALKING) and hasSetTextAction().not()).performClick()
        composeTestRule.onNodeWithText(TextsMobilePL.DEF_RUNNING).performClick()
        composeTestRule.onNodeWithTag("indoor_sport_checkbox").assertIsOn()

        // Save persists isIndoor=true and triggers sync
        composeTestRule.onNodeWithText(TextsMobilePL.DEF_SAVE).performClick()
        awaitCondition { db.workoutDefinitionDao().getAllDefinitionsOnce().size == 2 }
        assertTrue(backCalled)
        val saved = db.workoutDefinitionDao().getAllDefinitionsOnce().find { it.name != "Spacer" }!!
        assertTrue(saved.isIndoor)
        assertEquals(BaseType.RUNNING, saved.baseType)
    }

    @Test
    fun `editing indoor definition allows enabling altitude without forcing map GPS recording on`() = runBlocking {
        val defId = db.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(
                name = "Wspinaczka",
                iconName = "Terrain",
                sensors = listOf(
                    SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = false, isRecording = false),
                    SensorConfig(WorkoutSensor.MAP.id, isVisible = false, isRecording = false)
                ),
                baseType = BaseType.BOULDERING,
                isIndoor = true
            )
        )
        val vm = createViewModel()
        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                WorkoutDefinitionEditScreen(
                    definitionId = defId,
                    onBack = {},
                    viewModel = vm
                )
            }
        }

        awaitCondition { vm.definitions.value.any { it.id == defId } }
        composeTestRule.onNodeWithTag("indoor_sport_checkbox").assertIsOn()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(TextsMobilePL.SENSOR_ALTITUDE))
        val sensorToggles = composeTestRule.onAllNodes(
            androidx.compose.ui.test.isToggleable() and androidx.compose.ui.test.hasTestTag("indoor_sport_checkbox").not()
        )
        // First sensor toggle belongs to ALTITUDE (visibility -> also enables recording)
        sensorToggles[0].performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(TextsMobilePL.DEF_SAVE).performClick()
        awaitCondition {
            db.workoutDefinitionDao().getDefinitionById(defId)
                ?.sensors?.find { it.sensorId == WorkoutSensor.ALTITUDE.id }?.isRecording == true
        }
        val updated = db.workoutDefinitionDao().getDefinitionById(defId)!!
        assertTrue(updated.isIndoor)
        assertTrue(updated.sensors.find { it.sensorId == WorkoutSensor.ALTITUDE.id }!!.isRecording)
        assertFalse(
            "Enabling altitude on an indoor sport must NOT force map (GPS) recording ON",
            updated.sensors.find { it.sensorId == WorkoutSensor.MAP.id }!!.isRecording
        )
    }
}
