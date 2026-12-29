package com.example.sportapp.presentation.definitions

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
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
class WorkoutDefinitionListScreenUiTest {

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

    @After
    fun tearDown() {
        viewModelStore.clear()
        db.close()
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
    fun `deleting last definition on long scrollable list does not overlap FAB and removes definition cleanly`() = runBlocking {
        val defDao = db.workoutDefinitionDao()
        val sensorList = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, true, true))
        val names = listOf(
            "Sport 1", "Sport 2", "Sport 3", "Sport 4", "Sport 5",
            "Sport 6", "Sport 7", "Sport 8", "Sport 9", "Sport 10",
            "TEST_LIVE_GPS", "TEST_LIVE_INDOOR"
        )
        names.forEachIndexed { index, name ->
            defDao.insertDefinition(
                WorkoutDefinition(
                    name = name,
                    iconName = "DirectionsRun",
                    sensors = sensorList,
                    baseType = BaseType.OTHER,
                    isDefault = false,
                    sortOrder = index
                )
            )
        }

        val viewModel = createViewModel()
        val editCalls = CopyOnWriteArrayList<Long>()
        composeTestRule.setContent {
            CompositionLocalProvider(LocalMobileTexts provides TextsMobilePL) {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    WorkoutDefinitionListScreen(
                        viewModel = viewModel,
                        onNavigateToEdit = { editCalls.add(it) },
                        onNavigateBack = {}
                    )
                }
            }
        }

        awaitCondition { viewModel.definitions.value.size == 12 }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("TEST_LIVE_INDOOR"))
        composeTestRule.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()

        val fabBounds = composeTestRule
            .onNodeWithContentDescription(TextsMobilePL.DEF_ADD)
            .fetchSemanticsNode()
            .boundsInRoot
        val lastDeleteNode = composeTestRule
            .onAllNodesWithContentDescription(TextsMobilePL.DEF_DELETE)
            .onLast()
        val deleteBounds = lastDeleteNode.fetchSemanticsNode().boundsInRoot

        assertFalse(
            "Last delete button ($deleteBounds) must not overlap FAB ($fabBounds)",
            deleteBounds.overlaps(fabBounds)
        )

        lastDeleteNode.performClick()
        composeTestRule.waitForIdle()

        assertTrue("Clicking last delete button must not trigger FAB add action", editCalls.isEmpty())
        composeTestRule.onNodeWithText(TextsMobilePL.DEF_DELETE_TITLE).assertIsDisplayed()

        composeTestRule.onNodeWithText(TextsMobilePL.DEF_DELETE).performClick()

        awaitCondition {
            defDao.getAllDefinitionsOnce().size == 11 &&
                syncedLists.lastOrNull()?.size == 11
        }

        val remaining = defDao.getAllDefinitionsOnce()
        assertEquals(11, remaining.size)
        assertTrue(remaining.none { it.name == "TEST_LIVE_INDOOR" })
        assertTrue(syncedLists.last().none { it.name == "TEST_LIVE_INDOOR" })
    }
}
