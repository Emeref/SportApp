package com.example.sportapp.presentation.definitions

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.WorkoutDefinitionSyncManager
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutDefinitionViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var syncManager: WorkoutDefinitionSyncManager
    private lateinit var settingsManager: MobileSettingsManager

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        syncManager = mockk(relaxed = true) {
            coEvery { syncDefinitions(any()) } returns Unit
        }
        settingsManager = mockk(relaxed = true) {
            every { settingsFlow } returns flowOf(MobileSettingsState())
        }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: suspend () -> Boolean) = runBlocking {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.runCurrent()
            if (condition()) return@runBlocking
            Thread.sleep(15)
        }
        testDispatcher.scheduler.runCurrent()
        assertTrue("Condition was not met within ${timeoutMs}ms", condition())
    }

    @Test
    fun `saveDefinition on edit preserves sortOrder, displayOrder and isDefault while renaming history`() = runBlocking {
        val defDao = db.workoutDefinitionDao()
        val workoutDao = db.workoutDao()

        val firstId = defDao.insertDefinition(
            WorkoutDefinition(
                name = "Bieganie",
                iconName = "DirectionsRun",
                sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, true, true)),
                baseType = BaseType.RUNNING,
                isDefault = true,
                sortOrder = 0,
                displayOrder = 1
            )
        )
        val editedId = defDao.insertDefinition(
            WorkoutDefinition(
                name = "TmpTestSport",
                iconName = "FitnessCenter",
                sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, true, true)),
                baseType = BaseType.OTHER,
                isDefault = true,
                sortOrder = 5,
                displayOrder = 9
            )
        )
        val workoutId = workoutDao.insertWorkout(
            WorkoutEntity(
                activityName = "TmpTestSport",
                startTime = 1_700_000_000_000L,
                durationFormatted = "00:05:00",
                durationSeconds = 300L
            )
        )

        val vm = WorkoutDefinitionViewModel(
            dao = defDao,
            syncManager = syncManager,
            mobileSettingsManager = settingsManager,
            context = context
        )
        awaitCondition { vm.definitions.value.size == 2 }

        // Symulujemy obiekt z domyślnymi metadanymi (jak przed poprawką w WorkoutDefinitionEditScreen)
        vm.saveDefinition(
            WorkoutDefinition(
                id = editedId,
                name = "TmpSportRenamed",
                iconName = "FitnessCenter",
                sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, true, true)),
                baseType = BaseType.OTHER,
                isDefault = false,
                sortOrder = 0,
                displayOrder = 0
            )
        )
        awaitCondition { defDao.getDefinitionById(editedId)?.name == "TmpSportRenamed" }

        val updated = defDao.getDefinitionById(editedId)
        assertNotNull(updated)
        assertEquals("TmpSportRenamed", updated!!.name)
        assertTrue(updated.isDefault)
        assertEquals(5, updated.sortOrder)
        assertEquals(9, updated.displayOrder)

        val untouchedFirst = defDao.getDefinitionById(firstId)
        assertEquals(0, untouchedFirst!!.sortOrder)

        val renamedWorkout = workoutDao.getWorkoutById(workoutId)
        assertEquals("TmpSportRenamed", renamedWorkout!!.activityName)
    }

    @Test
    fun `saveDefinition for new definition appends sortOrder after existing maximum`() = runBlocking {
        val defDao = db.workoutDefinitionDao()
        val existingId = defDao.insertDefinition(
            WorkoutDefinition(
                name = "Rower",
                iconName = "DirectionsBike",
                sensors = listOf(SensorConfig(WorkoutSensor.DISTANCE_GPS.id, true, true)),
                baseType = BaseType.CYCLING,
                sortOrder = 3,
                displayOrder = 2
            )
        )

        val vm = WorkoutDefinitionViewModel(
            dao = defDao,
            syncManager = syncManager,
            mobileSettingsManager = settingsManager,
            context = context
        )
        awaitCondition { vm.definitions.value.size == 1 }

        vm.saveDefinition(
            WorkoutDefinition(
                id = 0L,
                name = "Pływanie",
                iconName = "Pool",
                sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, true, true)),
                baseType = BaseType.OTHER
            )
        )
        awaitCondition { defDao.getAllDefinitionsOnce().size == 2 }

        val all = defDao.getAllDefinitionsOnce()
        assertEquals(2, all.size)
        assertEquals(3, defDao.getDefinitionById(existingId)!!.sortOrder)
        val created = all.first { it.name == "Pływanie" }
        assertEquals(4, created.sortOrder)
    }

    @Test
    fun `deleteDefinition removes temporary TEST definitions, restores contiguous sortOrder and syncs clean baseline list`() = runBlocking {
        val defDao = db.workoutDefinitionDao()
        val syncedLists = CopyOnWriteArrayList<List<WorkoutDefinition>>()
        val recordingSyncManager = mockk<WorkoutDefinitionSyncManager>(relaxed = true) {
            coEvery { syncDefinitions(any()) } answers {
                syncedLists.add(firstArg())
                Unit
            }
        }

        defDao.insertDefinition(
            WorkoutDefinition(
                name = "Rower",
                iconName = "DirectionsBike",
                sensors = listOf(SensorConfig(WorkoutSensor.DISTANCE_GPS.id, true, true)),
                baseType = BaseType.CYCLING,
                sortOrder = 0
            )
        )
        defDao.insertDefinition(
            WorkoutDefinition(
                name = "Spacer",
                iconName = "DirectionsWalk",
                sensors = listOf(SensorConfig(WorkoutSensor.STEPS.id, true, true)),
                baseType = BaseType.WALKING,
                sortOrder = 1
            )
        )

        val vm = WorkoutDefinitionViewModel(
            dao = defDao,
            syncManager = recordingSyncManager,
            mobileSettingsManager = settingsManager,
            context = context
        )
        awaitCondition { vm.definitions.value.size == 2 }

        vm.saveDefinition(
            WorkoutDefinition(
                id = 0L,
                name = "TEST_LIVE_GPS",
                iconName = "DirectionsRun",
                sensors = listOf(SensorConfig(WorkoutSensor.DISTANCE_GPS.id, true, true)),
                baseType = BaseType.OTHER
            )
        )
        awaitCondition { defDao.getAllDefinitionsOnce().size == 3 && vm.definitions.value.size == 3 }

        vm.saveDefinition(
            WorkoutDefinition(
                id = 0L,
                name = "TEST_LIVE_INDOOR",
                iconName = "FitnessCenter",
                sensors = listOf(SensorConfig(WorkoutSensor.HEART_RATE.id, true, true)),
                baseType = BaseType.OTHER
            )
        )
        awaitCondition { defDao.getAllDefinitionsOnce().size == 4 && vm.definitions.value.size == 4 }

        val tempDefs = defDao.getAllDefinitionsOnce().filter { it.name.startsWith("TEST_") }
        assertEquals(2, tempDefs.size)
        tempDefs.forEach { vm.deleteDefinition(it) }

        awaitCondition {
            defDao.getAllDefinitionsOnce().size == 2 &&
                syncedLists.lastOrNull()?.map { it.name } == listOf("Rower", "Spacer")
        }

        val finalDb = defDao.getAllDefinitionsOnce()
        assertEquals(listOf("Rower", "Spacer"), finalDb.map { it.name })
        assertEquals(listOf(0, 1), finalDb.map { it.sortOrder })
        assertTrue(finalDb.none { it.name.startsWith("TEST_") })

        val lastSynced = syncedLists.last()
        assertEquals(listOf("Rower", "Spacer"), lastSynced.map { it.name })
        assertEquals(listOf(0, 1), lastSynced.map { it.sortOrder })
    }
}
