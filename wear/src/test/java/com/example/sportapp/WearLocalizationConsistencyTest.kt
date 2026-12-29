package com.example.sportapp

import com.example.sportapp.data.model.isDefaultActivityName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearLocalizationConsistencyTest {

    private val allLanguages: List<Pair<String, WearTexts>> = listOf(
        "PL" to TextsWearPL,
        "EN" to TextsWearEN,
        "DE" to TextsWearDE,
        "ES" to TextsWearES,
        "FR" to TextsWearFR,
        "IT" to TextsWearIT,
        "PT" to TextsWearPT
    )

    @Test
    fun `all 7 WearTexts implementations have no blank string values`() {
        val stringGetters = WearTexts::class.java.methods
            .filter { it.parameterCount == 0 && it.returnType == String::class.java }
            .sortedBy { it.name }

        assertTrue("Expected WearTexts string getters to be discovered", stringGetters.size > 80)

        for ((lang, texts) in allLanguages) {
            for (method in stringGetters) {
                val value = method.invoke(texts) as String
                assertTrue(
                    "Blank string in TextsWear$lang.${method.name}",
                    value.isNotBlank()
                )
            }
        }
    }

    @Test
    fun `default activity names stay recognized and formatting functions handle singular and plural`() {
        assertEquals("1 rok", TextsWearPL.healthAgeValue(1))
        assertEquals("12 lat", TextsWearPL.healthAgeValue(12))
        assertEquals("22 lata", TextsWearPL.healthAgeValue(22))
        assertEquals("41 lat", TextsWearPL.healthAgeValue(41))
        assertEquals("42 lata", TextsWearPL.healthAgeValue(42))

        for ((lang, texts) in allLanguages) {
            assertTrue(
                "CHOOSE_SPORT_DEFAULT_NAME not recognized in TextsWear$lang: '${texts.CHOOSE_SPORT_DEFAULT_NAME}'",
                isDefaultActivityName(texts.CHOOSE_SPORT_DEFAULT_NAME)
            )
            assertTrue(
                "statsPeriodCustom(1) blank in TextsWear$lang",
                texts.statsPeriodCustom(1).isNotBlank()
            )
            assertTrue(
                "statsPeriodCustom(7) missing '7' in TextsWear$lang: '${texts.statsPeriodCustom(7)}'",
                texts.statsPeriodCustom(7).contains("7")
            )
            assertTrue(
                "healthAgeValue(1) missing '1' in TextsWear$lang: '${texts.healthAgeValue(1)}'",
                texts.healthAgeValue(1).contains("1")
            )
        }
    }

    @Test
    fun `known Wear terminology, context bugs and 480x480 length budgets hold`() {
        // PL
        assertFalse(TextsWearPL.SENSOR_TOTAL_DESCENT.contains("do dołu"))
        assertFalse(TextsWearPL.SUMMARY_TOTAL_DESCENT.contains("do dołu"))

        // DE
        assertFalse(TextsWearDE.SENSOR_STEPS_MIN.contains("Trittfrequenz"))
        assertFalse(TextsWearDE.STATS_WIDGET_MAX_AVG_CADENCE.contains("Trittfrequenz"))
        assertFalse(TextsWearDE.SETTINGS_CLOCK_COLOR.contains("Uhrfarbe"))

        // ES
        assertEquals("Finalizar", TextsWearES.WORKOUT_FINISH)
        assertFalse(TextsWearES.PERM_CONTINUE_WITHOUT.endsWith(" sin"))

        // FR
        assertFalse(TextsWearFR.STATS_WIDGET_MAX_CALORIES.contains("Brûlage"))
        assertFalse(TextsWearFR.PERM_CONTINUE_WITHOUT.endsWith(" sans"))

        // IT
        assertFalse(TextsWearIT.SETTINGS_HEALTH_DATA.contains("Dati sanitari"))
        assertFalse(TextsWearIT.PERM_CONTINUE_WITHOUT.endsWith(" senza"))

        // PT
        assertFalse(TextsWearPT.WORKOUT_LABEL_HR.contains("Pulsatilidade"))
        assertFalse(TextsWearPT.RECOVERY_PAUSED_SUBTITLE.contains("salvar"))
        assertFalse(TextsWearPT.PERM_LABEL_BODY_SENSORS.contains("Pulso"))
        assertEquals("Nenhuma", TextsWearPT.COLOR_NONE)
        assertEquals("Personalizada", TextsWearPT.COLOR_CUSTOM)
        assertFalse(TextsWearPT.PERM_CONTINUE_WITHOUT.endsWith(" sem"))
        assertFalse(TextsWearPL.PERM_CONTINUE_WITHOUT.endsWith(" bez"))
        assertFalse(TextsWearEN.PERM_CONTINUE_WITHOUT.endsWith(" without"))
        assertEquals("Wersja", TextsWearPL.SETTINGS_VERSION)
        assertEquals("Version", TextsWearEN.SETTINGS_VERSION)
        assertTrue(
            "VERSION_NAME must match SemVer MAJOR.MINOR.PATCH, got ${BuildConfig.VERSION_NAME}",
            BuildConfig.VERSION_NAME.matches(Regex("""^\d+\.\d+\.\d+$"""))
        )
        assertTrue(
            "Wear VERSION_CODE must be in 20001..29999, got ${BuildConfig.VERSION_CODE}",
            BuildConfig.VERSION_CODE in 20_001..29_999
        )

        for ((lang, texts) in allLanguages) {
            assertTrue("MENU_SPORT too long in $lang", texts.MENU_SPORT.length <= 16)
            assertTrue("MENU_STATISTICS too long in $lang", texts.MENU_STATISTICS.length <= 16)
            assertTrue("MENU_SETTINGS too long in $lang", texts.MENU_SETTINGS.length <= 16)
            assertTrue("WORKOUT_READY_START too long in $lang", texts.WORKOUT_READY_START.length <= 12)
            assertTrue("PERM_REQUEST_BTN too long in $lang", texts.PERM_REQUEST_BTN.length <= 22)
        }
    }
}
