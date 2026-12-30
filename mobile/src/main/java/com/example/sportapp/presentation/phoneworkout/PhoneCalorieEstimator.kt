package com.example.sportapp.presentation.phoneworkout

import com.example.sportapp.data.model.BaseType

/**
 * Współdzielony estymator wydatku energetycznego MET (używany przez `PhoneWorkoutService` oraz `GpxImporter`).
 * Uwzględnia masę ciała, typ sportu oraz korektę prędkości i postoju dla sportów lokomocyjnych.
 */
object PhoneCalorieEstimator {
    private const val DEFAULT_WEIGHT_KG = 75.0
    private const val MIN_WEIGHT_KG = 30.0
    private const val MAX_WEIGHT_KG = 250.0
    private const val IDLE_STANDING_MET = 1.5
    private const val MOVING_SPEED_THRESHOLD_KMH = 0.5
    private const val MOVING_CADENCE_THRESHOLD_SPM = 5.0

    private val LOCOMOTIVE_TYPES = setOf(
        BaseType.WALKING,
        BaseType.SPEED_WALKING,
        BaseType.RUNNING,
        BaseType.HIKING,
        BaseType.CYCLING,
        BaseType.MOUNTAIN_BIKING,
        BaseType.ROAD_BIKING,
        BaseType.SKATING,
        BaseType.SKIING,
        BaseType.SNOWBOARDING
    )

    fun resolveBaseMet(baseType: String): Double {
        return when (baseType) {
            BaseType.RUNNING, BaseType.TREADMILL_RUNNING -> 10.0
            BaseType.CYCLING, BaseType.MOUNTAIN_BIKING, BaseType.ROAD_BIKING -> 8.0
            BaseType.WALKING -> 4.0
            BaseType.SPEED_WALKING -> 5.5
            BaseType.HIKING -> 6.0
            BaseType.STAIR_CLIMBING, BaseType.STAIR_CLIMBING_MACHINE -> 8.0
            BaseType.SWIMMING_POOL, BaseType.SWIMMING_OPEN_WATER -> 8.0
            BaseType.STRENGTH_TRAINING, BaseType.CALISTHENICS -> 5.0
            BaseType.HIIT -> 12.0
            BaseType.YOGA, BaseType.PILATES -> 3.0
            BaseType.FOOTBALL, BaseType.BASKETBALL, BaseType.TENNIS, BaseType.SQUASH -> 8.0
            BaseType.ROWING_MACHINE, BaseType.ELLIPTICAL -> 7.0
            BaseType.SKIING, BaseType.SNOWBOARDING -> 7.0
            else -> 6.0
        }
    }

    fun calculateMetCaloriesPerMinute(met: Double, weightKg: Double): Double {
        val safeWeight = if (weightKg.isFinite() && weightKg > 0.0) {
            weightKg.coerceIn(MIN_WEIGHT_KG, MAX_WEIGHT_KG)
        } else {
            DEFAULT_WEIGHT_KG
        }
        val safeMet = met.coerceAtLeast(1.0)
        return (safeMet * 3.5 * safeWeight) / 200.0
    }

    /**
     * Szacuje chwilowe spalanie (`kcal/min`) bez danych HR:
     * - dla sportów lokomocyjnych z dostępną telemetrią ruchu skaluje MET po prędkości
     *   oraz obniża do spoczynkowego `1.5 MET` podczas postoju;
     * - dla sportów stacjonarnych lub bez telemetrii ruchu stosuje bazowy MET sportu.
     */
    fun estimateCaloriesPerMinute(
        baseType: String,
        weightKg: Double,
        speedKmh: Double? = null,
        stepsPerMin: Double? = null
    ): Double {
        val isLocomotive = baseType in LOCOMOTIVE_TYPES
        val hasTelemetry = speedKmh != null || stepsPerMin != null
        val effectiveMet = if (isLocomotive && hasTelemetry) {
            val movingBySpeed = speedKmh != null && speedKmh >= MOVING_SPEED_THRESHOLD_KMH
            val movingBySteps = stepsPerMin != null && stepsPerMin >= MOVING_CADENCE_THRESHOLD_SPM
            if (!movingBySpeed && !movingBySteps) {
                IDLE_STANDING_MET
            } else {
                resolveSpeedAdjustedMet(baseType, speedKmh)
            }
        } else {
            resolveBaseMet(baseType)
        }
        return calculateMetCaloriesPerMinute(effectiveMet, weightKg)
    }

    private fun resolveSpeedAdjustedMet(baseType: String, speedKmh: Double?): Double {
        if (speedKmh == null || !speedKmh.isFinite() || speedKmh <= 0.0) {
            return resolveBaseMet(baseType)
        }
        return when (baseType) {
            BaseType.RUNNING -> when {
                speedKmh < 6.0 -> 6.0
                speedKmh < 8.0 -> 8.3
                speedKmh < 10.0 -> 9.8
                speedKmh < 12.0 -> 11.5
                speedKmh < 14.5 -> 12.8
                else -> 14.5
            }
            BaseType.WALKING, BaseType.SPEED_WALKING -> when {
                speedKmh < 3.0 -> 2.5
                speedKmh < 4.5 -> 3.3
                speedKmh < 6.0 -> 4.3
                else -> 5.5
            }
            BaseType.HIKING -> when {
                speedKmh < 3.0 -> 4.0
                speedKmh < 5.0 -> 6.0
                else -> 7.5
            }
            BaseType.CYCLING, BaseType.MOUNTAIN_BIKING, BaseType.ROAD_BIKING -> when {
                speedKmh < 12.0 -> 4.5
                speedKmh < 18.0 -> 6.8
                speedKmh < 24.0 -> 8.5
                speedKmh < 30.0 -> 10.5
                else -> 12.5
            }
            else -> resolveBaseMet(baseType)
        }
    }
}
