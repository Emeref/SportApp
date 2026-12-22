package com.example.sportapp.presentation.settings

import androidx.annotation.Keep
import com.example.sportapp.WearTexts

@Keep
data class HealthData(
    val gender: Gender = Gender.MALE,
    val age: Int = 40,
    val weight: Double = 87.0,
    val height: Double = 184.0,
    val restingHR: Int = 56,
    val maxHR: Int = 220 - 40, // Domyślnie 220 - wiek
    val stepLength: Int = 79,
    val vo2Max: Double? = null
)

@Keep
enum class Gender {
    MALE, FEMALE;
    
    fun toText(texts: WearTexts): String = when (this) {
        MALE -> texts.GENDER_MALE
        FEMALE -> texts.GENDER_FEMALE
    }

    @Deprecated("Use toText(texts)", ReplaceWith("toText(texts)"))
    fun toPolish(): String = when (this) {
        MALE -> "Mężczyzna"
        FEMALE -> "Kobieta"
    }
}
