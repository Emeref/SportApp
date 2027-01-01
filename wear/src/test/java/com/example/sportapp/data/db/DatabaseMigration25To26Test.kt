package com.example.sportapp.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.model.SensorConfig
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutSensor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigration25To26Test {

    private lateinit var context: Context
    private val dbName = "wear_migration_25_26_test.db"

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
    fun `MIGRATION_25_26 adds isIndoor columns, backfills indoor definitions and Polish workout names, and is idempotent`() = runBlocking {
        val bootstrapDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .allowMainThreadQueries()
            .build()

        val sensors = listOf(SensorConfig(WorkoutSensor.ALTITUDE.id, isVisible = true, isRecording = true))
        val climbDefId = bootstrapDb.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(name = "Wspinaczka ", iconName = "Terrain", sensors = sensors, baseType = "Bouldering", isIndoor = false)
        )
        val polishDefId = bootstrapDb.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(name = "Ścianka", iconName = "Terrain", sensors = sensors, baseType = "Bouldering", isIndoor = false)
        )
        val walkDefId = bootstrapDb.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(name = "Spacer", iconName = "DirectionsWalk", sensors = sensors, baseType = "Walking", isIndoor = false)
        )

        val climbWorkoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Wspinaczka ",
                baseType = "Bouldering",
                startTime = 1_700_000_001_000L,
                durationFormatted = "40:00",
                durationSeconds = 2400L,
                isIndoor = false
            )
        )
        val legacyPolishWorkoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "ścianka",
                baseType = "Other",
                startTime = 1_700_000_002_000L,
                durationFormatted = "20:00",
                durationSeconds = 1200L,
                isIndoor = false
            )
        )
        val walkWorkoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = "Walking",
                startTime = 1_700_000_003_000L,
                durationFormatted = "30:00",
                durationSeconds = 1800L,
                isIndoor = false
            )
        )

        val rawDb = bootstrapDb.openHelper.writableDatabase
        dropColumnCompat(rawDb, "workout_definitions", "isIndoor")
        dropColumnCompat(rawDb, "workouts", "isIndoor")
        assertFalse(hasColumn(rawDb, "workout_definitions", "isIndoor"))
        assertFalse(hasColumn(rawDb, "workouts", "isIndoor"))
        rawDb.version = 25
        bootstrapDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .addMigrations(AppDatabase.MIGRATION_25_26)
            .allowMainThreadQueries()
            .build()

        try {
            assertTrue(migratedDb.workoutDefinitionDao().getDefinitionById(climbDefId)!!.isIndoor)
            assertTrue(migratedDb.workoutDefinitionDao().getDefinitionById(polishDefId)!!.isIndoor)
            assertFalse(migratedDb.workoutDefinitionDao().getDefinitionById(walkDefId)!!.isIndoor)

            assertTrue(migratedDb.workoutDao().getWorkoutById(climbWorkoutId)!!.isIndoor)
            assertTrue(migratedDb.workoutDao().getWorkoutById(legacyPolishWorkoutId)!!.isIndoor)
            assertFalse(migratedDb.workoutDao().getWorkoutById(walkWorkoutId)!!.isIndoor)

            // Idempotency check
            AppDatabase.MIGRATION_25_26.migrate(migratedDb.openHelper.writableDatabase)
            assertTrue(migratedDb.workoutDao().getWorkoutById(climbWorkoutId)!!.isIndoor)
            assertFalse(migratedDb.workoutDao().getWorkoutById(walkWorkoutId)!!.isIndoor)
        } finally {
            migratedDb.close()
        }
    }
}
