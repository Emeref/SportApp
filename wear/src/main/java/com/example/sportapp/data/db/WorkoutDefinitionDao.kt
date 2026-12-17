package com.example.sportapp.data.db

import androidx.room.*
import com.example.sportapp.data.model.WorkoutDefinition
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutDefinitionDao {
    @Query("SELECT * FROM workout_definitions ORDER BY sortOrder ASC, id ASC")
    fun getAllDefinitions(): Flow<List<WorkoutDefinition>>

    @Query("SELECT * FROM workout_definitions WHERE id = :id")
    suspend fun getDefinitionById(id: Long): WorkoutDefinition?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDefinitions(definitions: List<WorkoutDefinition>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDefinition(definition: WorkoutDefinition): Long

    @Query("SELECT COUNT(*) FROM workout_definitions WHERE isDefault = 1")
    suspend fun getDefaultCount(): Int

    @Query("SELECT COUNT(*) FROM workout_definitions")
    suspend fun getCount(): Int

    @Query("DELETE FROM workout_definitions")
    suspend fun deleteAllDefinitions()

    @Transaction
    suspend fun syncDefinitions(definitions: List<WorkoutDefinition>) {
        deleteAllDefinitions()
        insertDefinitions(definitions)
    }

    @Query("SELECT * FROM workout_definitions ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllDefinitionsOnce(): List<WorkoutDefinition>

    @Query("UPDATE workouts SET activityName = :newName WHERE activityName = :oldName")
    suspend fun renameWorkoutsActivityName(oldName: String, newName: String)

    @Transaction
    suspend fun syncDefinitionsAndMigrateRenames(definitions: List<WorkoutDefinition>) {
        val previousById = getAllDefinitionsOnce().associateBy { it.id }
        definitions.forEach { incoming ->
            val oldName = previousById[incoming.id]?.name
            if (!oldName.isNullOrBlank() && oldName != incoming.name) {
                renameWorkoutsActivityName(oldName, incoming.name)
            }
        }
        deleteAllDefinitions()
        insertDefinitions(definitions)
    }
}
