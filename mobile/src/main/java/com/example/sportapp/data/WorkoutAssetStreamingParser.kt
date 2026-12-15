package com.example.sportapp.data

import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import java.io.InputStream
import java.io.InputStreamReader

data class ParsedWorkoutPayload(
    val workout: WorkoutEntity,
    val points: List<WorkoutPointEntity>
)

object WorkoutAssetStreamingParser {
    private val gson = Gson()

    fun parseWorkoutStream(inputStream: InputStream): ParsedWorkoutPayload {
        JsonReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
            var parsedWorkout: WorkoutEntity? = null
            val parsedPoints = ArrayList<WorkoutPointEntity>()

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "workout" -> {
                        parsedWorkout = gson.fromJson(reader, WorkoutEntity::class.java)
                    }
                    "points" -> {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            val point = gson.fromJson<WorkoutPointEntity>(reader, WorkoutPointEntity::class.java)
                            if (point != null) {
                                parsedPoints.add(point)
                            }
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            val workout = parsedWorkout
                ?: throw IllegalArgumentException("Missing 'workout' object in synced asset JSON")
            return ParsedWorkoutPayload(workout = workout, points = parsedPoints)
        }
    }
}
