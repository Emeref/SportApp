package com.example.sportapp.presentation.workout

import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.google.gson.Gson
import com.google.gson.stream.JsonWriter
import java.io.OutputStream
import java.io.OutputStreamWriter

object WorkoutAssetStreamingCodec {
    private val gson = Gson()

    fun writeWorkoutToStream(
        outputStream: OutputStream,
        workout: WorkoutEntity,
        points: List<WorkoutPointEntity>
    ) {
        JsonWriter(OutputStreamWriter(outputStream, Charsets.UTF_8)).use { writer ->
            writer.beginObject()
            writer.name("workout")
            gson.toJson(workout, WorkoutEntity::class.java, writer)
            writer.name("points")
            writer.beginArray()
            for (point in points) {
                gson.toJson(point, WorkoutPointEntity::class.java, writer)
            }
            writer.endArray()
            writer.endObject()
            writer.flush()
        }
    }
}
