package com.example.sportapp.data.db

import androidx.room.*
import com.example.sportapp.data.model.WorkoutDefinition
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutDefinitionDao {
    @Query("SELECT * FROM workout_definitions ORDER BY sortOrder ASC, id ASC")
    fun getAllDefinitions(): Flow<List<WorkoutDefinition>>

    @Query("SELECT * FROM workout_definitions ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllDefinitionsOnce(): List<WorkoutDefinition>

    @Query("SELECT * FROM workout_definitions WHERE id = :id")
    suspend fun getDefinitionById(id: Long): WorkoutDefinition?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDefinition(definition: WorkoutDefinition): Long

    @Update
    suspend fun updateDefinition(definition: WorkoutDefinition)

    @Delete
    suspend fun deleteDefinition(definition: WorkoutDefinition)

    @Query("SELECT COUNT(*) FROM workout_definitions WHERE isDefault = 1")
    suspend fun getDefaultCount(): Int
    
    @Transaction
    suspend fun updateDefinitions(definitions: List<WorkoutDefinition>) {
        definitions.forEach { updateDefinition(it) }
    }

    @Query("UPDATE workouts SET activityName = :newName WHERE activityName = :oldName")
    suspend fun renameWorkoutsActivityName(oldName: String, newName: String)

    @Query("UPDATE sync_metadata SET activityName = :newName WHERE activityName = :oldName")
    suspend fun renameSyncMetadataActivityName(oldName: String, newName: String)

    @Transaction
    suspend fun updateDefinitionAndRenameHistory(definition: WorkoutDefinition): String? {
        val previous = getDefinitionById(definition.id)
        updateDefinition(definition)
        val oldName = previous?.name
        if (!oldName.isNullOrBlank() && oldName != definition.name) {
            renameWorkoutsActivityName(oldName, definition.name)
            renameSyncMetadataActivityName(oldName, definition.name)
            return oldName
        }
        return null
    }
}
