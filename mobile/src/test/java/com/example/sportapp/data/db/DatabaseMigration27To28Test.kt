package com.example.sportapp.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigration27To28Test {

    private lateinit var context: Context
    private val dbName = "migration_27_28_test.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun hasColumn(db: androidx.sqlite.db.SupportSQLiteDatabase, table: String, column: String): Boolean {
        db.query("PRAGMA table_info($table)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx != -1 && cursor.getString(nameIdx) == column) return true
            }
        }
        return false
    }

    private fun dropColumnCompat(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
        column: String
    ) {
        val tableSql = db.query("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { c ->
            require(c.moveToFirst()) { "Table $table not found" }
            c.getString(0)
        }
        val indexSqls = mutableListOf<String>()
        db.query("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name=? AND sql IS NOT NULL", arrayOf(table)).use { c ->
            while (c.moveToNext()) indexSqls.add(c.getString(0))
        }
        val keptColumns = mutableListOf<String>()
        db.query("PRAGMA table_info($table)").use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                val colName = c.getString(nameIdx)
                if (colName != column) keptColumns.add(colName)
            }
        }
        val strippedSql = tableSql
            .replace(Regex(""",\s*`?${Regex.escape(column)}`?\s+INTEGER\s+NOT\s+NULL\s+DEFAULT\s+0"""), "")
            .replaceFirst(Regex("""CREATE\s+TABLE\s+`?${Regex.escape(table)}`?"""), "CREATE TABLE `${table}_pre_mig`")
        require(!strippedSql.contains(column)) { "Failed to strip $column from: $tableSql" }

        val colsCsv = keptColumns.joinToString(", ") { "`$it`" }
        db.execSQL("PRAGMA foreign_keys=OFF")
        db.execSQL(strippedSql)
        db.execSQL("INSERT INTO `${table}_pre_mig` ($colsCsv) SELECT $colsCsv FROM `$table`")
        db.execSQL("DROP TABLE `$table`")
        db.execSQL("ALTER TABLE `${table}_pre_mig` RENAME TO `$table`")
        indexSqls.forEach { db.execSQL(it) }
        db.execSQL("PRAGMA foreign_keys=ON")
    }

    @Test
    fun `MIGRATION_27_28 adds isIndoor columns, backfills default indoor baseTypes and Polish names, and is idempotent`() = runBlocking {
        val bootstrapDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .allowMainThreadQueries()
            .build()

        val sensors = listOf(SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true))
        val climbDefId = bootstrapDb.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(name = "Wspinaczka ", iconName = "Terrain", sensors = sensors, baseType = BaseType.BOULDERING, isIndoor = false)
        )
        val polishDefId = bootstrapDb.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(name = "Ścianka", iconName = "Terrain", sensors = sensors, baseType = BaseType.BOULDERING, isIndoor = false)
        )
        val walkDefId = bootstrapDb.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(name = "Spacer", iconName = "DirectionsWalk", sensors = sensors, baseType = BaseType.WALKING, isIndoor = false)
        )
        val bikeDefId = bootstrapDb.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(name = "Rower", iconName = "DirectionsBike", sensors = sensors, baseType = BaseType.CYCLING, isIndoor = false)
        )

        val climbWorkoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Wspinaczka ",
                baseType = BaseType.BOULDERING,
                startTime = 1_700_000_001_000L,
                durationFormatted = "00:40:00",
                durationSeconds = 2400L,
                isIndoor = false
            )
        )
        val legacyClimbWorkoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "wspinaczka ",
                baseType = BaseType.OTHER,
                startTime = 1_700_000_002_000L,
                durationFormatted = "00:46:55",
                durationSeconds = 2815L,
                isIndoor = false
            )
        )
        val polishWorkoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "ścianka",
                baseType = BaseType.OTHER,
                startTime = 1_700_000_003_000L,
                durationFormatted = "00:20:00",
                durationSeconds = 1200L,
                isIndoor = false
            )
        )
        val walkWorkoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_700_000_004_000L,
                durationFormatted = "00:30:00",
                durationSeconds = 1800L,
                isIndoor = false
            )
        )

        // Rebuild tables without isIndoor to construct a genuine pre-migration v27 SQLite schema (SQLite < 3.35 compat)
        val rawDb = bootstrapDb.openHelper.writableDatabase
        dropColumnCompat(rawDb, "workout_definitions", "isIndoor")
        dropColumnCompat(rawDb, "workouts", "isIndoor")
        assertFalse(hasColumn(rawDb, "workout_definitions", "isIndoor"))
        assertFalse(hasColumn(rawDb, "workouts", "isIndoor"))
        rawDb.version = 27
        bootstrapDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .addMigrations(AppDatabase.MIGRATION_27_28)
            .allowMainThreadQueries()
            .build()

        try {
            assertTrue(migratedDb.workoutDefinitionDao().getDefinitionById(climbDefId)!!.isIndoor)
            assertTrue(migratedDb.workoutDefinitionDao().getDefinitionById(polishDefId)!!.isIndoor)
            assertFalse(migratedDb.workoutDefinitionDao().getDefinitionById(walkDefId)!!.isIndoor)
            assertFalse(migratedDb.workoutDefinitionDao().getDefinitionById(bikeDefId)!!.isIndoor)

            val climbW = migratedDb.workoutDao().getWorkoutById(climbWorkoutId)
            val legacyClimbW = migratedDb.workoutDao().getWorkoutById(legacyClimbWorkoutId)
            val polishW = migratedDb.workoutDao().getWorkoutById(polishWorkoutId)
            val walkW = migratedDb.workoutDao().getWorkoutById(walkWorkoutId)
            assertNotNull(climbW)
            assertTrue(climbW!!.isIndoor)
            assertTrue("Legacy lowercase 'wspinaczka ' should match 'Wspinaczka '", legacyClimbW!!.isIndoor)
            assertTrue("Polish diacritic 'ścianka' should match 'Ścianka'", polishW!!.isIndoor)
            assertFalse(walkW!!.isIndoor)
            assertEquals(2400L, climbW.durationSeconds)
            assertEquals(1800L, walkW.durationSeconds)

            // Idempotency: running MIGRATION_27_28 again must not fail with duplicate column error
            AppDatabase.MIGRATION_27_28.migrate(migratedDb.openHelper.writableDatabase)
            assertTrue(migratedDb.workoutDao().getWorkoutById(climbWorkoutId)!!.isIndoor)
            assertFalse(migratedDb.workoutDao().getWorkoutById(walkWorkoutId)!!.isIndoor)
        } finally {
            migratedDb.close()
        }
    }
}
