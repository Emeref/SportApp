package com.example.sportapp.data.model

object BaseType {
    const val WALKING = "Walking"
    const val SPEED_WALKING = "SpeedWalking"
    const val RUNNING = "Running"
    const val TREADMILL_RUNNING = "TreadmillRunning"
    const val STAIR_CLIMBING = "StairClimbing"
    const val STAIR_CLIMBING_MACHINE = "StairClimbingMachine"
    const val CYCLING = "Cycling"
    const val CYCLING_STATIONARY = "CyclingStationary"
    const val MOUNTAIN_BIKING = "MountainBiking"
    const val ROAD_BIKING = "RoadBiking"
    const val HIKING = "Hiking"
    const val ROCK_CLIMBING = "RockClimbing"
    const val BOULDERING = "Bouldering"
    const val HIIT = "HIIT"
    const val ELLIPTICAL = "Elliptical"
    const val ROWING_MACHINE = "RowingMachine"
    const val STRENGTH_TRAINING = "StrengthTraining"
    const val CALISTHENICS = "Calisthenics"
    const val YOGA = "Yoga"
    const val PILATES = "Pilates"
    const val AEROBICS = "Aerobics"
    const val DANCING = "Dancing"
    const val SWIMMING_POOL = "SwimmingPool"
    const val SWIMMING_OPEN_WATER = "SwimmingOpenWater"
    const val KAYAKING = "Kayaking"
    const val PADDLE_BOARDING = "PaddleBoarding"
    const val SURFING = "Surfing"
    const val SAILING = "Sailing"
    const val FOOTBALL = "Football"
    const val BASKETBALL = "Basketball"
    const val TENNIS = "Tennis"
    const val SQUASH = "Squash"
    const val VOLLEYBALL = "Volleyball"
    const val GOLF = "Golf"
    const val MARTIAL_ARTS = "MartialArts"
    const val SKIING = "Skiing"
    const val SNOWBOARDING = "Snowboarding"
    const val SKATING = "Skating"
    const val ICE_SKATING = "IceSkating"
    const val OTHER = "Other"

    val DEFAULT_INDOOR_BASE_TYPES: Set<String> = setOf(
        BOULDERING,
        TREADMILL_RUNNING,
        STAIR_CLIMBING_MACHINE,
        CYCLING_STATIONARY,
        ELLIPTICAL,
        ROWING_MACHINE,
        STRENGTH_TRAINING,
        CALISTHENICS,
        YOGA,
        PILATES,
        AEROBICS,
        DANCING,
        SWIMMING_POOL,
        SQUASH,
        MARTIAL_ARTS
    )

    fun isDefaultIndoor(baseType: String): Boolean = baseType in DEFAULT_INDOOR_BASE_TYPES
}
