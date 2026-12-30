package com.example.sportapp

import com.example.sportapp.data.model.isDefaultActivityName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileLocalizationConsistencyTest {

    private val allLanguages: List<Pair<String, MobileTexts>> = listOf(
        "PL" to TextsMobilePL,
        "EN" to TextsMobileEN,
        "DE" to TextsMobileDE,
        "ES" to TextsMobileES,
        "FR" to TextsMobileFR,
        "IT" to TextsMobileIT,
        "PT" to TextsMobilePT
    )

    @Test
    fun `all 7 MobileTexts implementations have no blank string values`() {
        val stringGetters = MobileTexts::class.java.methods
            .filter { it.parameterCount == 0 && it.returnType == String::class.java }
            .sortedBy { it.name }

        assertTrue("Expected MobileTexts string getters to be discovered", stringGetters.size > 100)

        for ((lang, texts) in allLanguages) {
            for (method in stringGetters) {
                val value = method.invoke(texts) as String
                assertTrue(
                    "Blank string in TextsMobile$lang.${method.name}",
                    value.isNotBlank()
                )
            }
        }
    }

    @Test
    fun `HEALTH_MAX_HR_DESC differs from HEALTH_MAX_HR and default activity names stay recognized`() {
        for ((lang, texts) in allLanguages) {
            assertNotEquals(
                "HEALTH_MAX_HR_DESC duplicates HEALTH_MAX_HR in TextsMobile$lang",
                texts.HEALTH_MAX_HR,
                texts.HEALTH_MAX_HR_DESC
            )
            assertTrue(
                "DEF_STANDARD_ACTIVITY not recognized by isDefaultActivityName in TextsMobile$lang: '${texts.DEF_STANDARD_ACTIVITY}'",
                isDefaultActivityName(texts.DEF_STANDARD_ACTIVITY)
            )
        }
    }

    @Test
    fun `known typos, anglicisms and contextual terminology bugs remain fixed`() {
        // PL
        assertFalse(TextsMobilePL.HEALTH_AGE.contains("Awiek"))
        assertEquals("Wiek", TextsMobilePL.HEALTH_AGE)
        assertFalse(TextsMobilePL.SETTINGS_WIDGETS_HOME_DESC.contains("Wierz"))
        assertEquals("Data", TextsMobilePL.ACTIVITY_DATE)
        assertFalse(TextsMobilePL.SYNC_UNSYNCED_COUNT.contains("Unsynced"))
        assertFalse(TextsMobilePL.SYNC_LAST_HEALTH.contains("Last health"))
        assertFalse(TextsMobilePL.SYNC_LAST_WORKOUT.contains("Last workout"))
        assertFalse(TextsMobilePL.SUPPORT_LIFETIME_BUY.contains("Lifetime"))
        assertFalse(TextsMobilePL.DEF_WIDGET_IN_ACTIVITY.contains("in activity"))
        assertEquals("Łyżwiarstwo figurowe", TextsMobilePL.DEF_ICE_SKATING)
        assertFalse(TextsMobilePL.WIDGET_DESCENT.contains("do dołu"))

        // DE
        assertFalse(TextsMobileDE.SETTINGS_WATCH_STATS_DAYS_DESC.contains("Statisktik"))
        assertFalse(TextsMobileDE.SENSOR_STEPS_MIN.contains("Trittfrequenz"))
        assertFalse(TextsMobileDE.GPX_WARN_CADENCE.contains("Trittfrequenz"))
        assertFalse(TextsMobileDE.WIDGET_AVG_CADENCE.contains("Trittfrequenz"))
        assertFalse(TextsMobileDE.WIDGET_MAX_CADENCE.contains("Trittfrequenz"))
        assertFalse(TextsMobileDE.HOME_WORKOUT_DETAILS.contains("Trainingseinzelheiten"))
        assertEquals("Zuschneiden und speichern", TextsMobileDE.TRIM_SAVE_BTN)

        // ES
        assertFalse(TextsMobileES.TRIM_PREVIEW_TITLE.contains("stats"))
        assertFalse(TextsMobileES.SETTINGS_DEFINITIONS.contains("Definic."))
        assertEquals("Finalizar", TextsMobileES.LIVE_TRACKING_BTN_FINISH)
        assertEquals("Todos", TextsMobileES.ACTIVITY_ALL)
        assertEquals("Ninguno", TextsMobileES.ACTIVITY_NONE)

        // FR
        assertFalse(TextsMobileFR.WIDGET_MAX_CALORIES_MIN.contains("Brûlage"))
        assertFalse(TextsMobileFR.WIDGET_MAX_CALORIES.contains("Plus de calories"))
        assertEquals("Tous", TextsMobileFR.ACTIVITY_ALL)
        assertEquals("Aucun", TextsMobileFR.ACTIVITY_NONE)
        assertEquals("Effacer", TextsMobileFR.FILTER_RESET)

        // IT
        assertFalse(TextsMobileIT.SETTINGS_HEALTH_DATA.contains("Dati sanitari"))
        assertFalse(TextsMobileIT.HEALTH_TITLE.contains("Dati sanitari"))
        assertFalse(TextsMobileIT.ACTIVITY_EXPORT_FORMAT_SELECT.contains(" format "))
        assertEquals("Pattinaggio", TextsMobileIT.DEF_SKATING)
        assertEquals("Tutti", TextsMobileIT.ACTIVITY_ALL)
        assertEquals("Nessuno", TextsMobileIT.ACTIVITY_NONE)
        assertEquals("Mensile", TextsMobileIT.SUPPORT_MONTHLY_SUB)

        // PT
        assertEquals("Híbrido", TextsMobilePT.MAP_TYPE_HYBRID)
        assertEquals("Todos", TextsMobilePT.ACTIVITY_ALL)
        assertEquals("Nenhum", TextsMobilePT.ACTIVITY_NONE)
        assertEquals("Mensal", TextsMobilePT.SUPPORT_MONTHLY_SUB)
    }

    @Test
    fun `formatting, pluralization and UI length budgets hold across all 7 languages`() {
        assertEquals("Czy chcesz zaimportować 1 trening?", TextsMobilePL.hcImportConfirmDesc(1))
        assertEquals("Czy chcesz zaimportować 2 treningi?", TextsMobilePL.hcImportConfirmDesc(2))
        assertEquals("Czy chcesz zaimportować 5 treningów?", TextsMobilePL.hcImportConfirmDesc(5))
        assertEquals("Do you want to import 1 workout?", TextsMobileEN.hcImportConfirmDesc(1))
        assertEquals("Do you want to import 5 workouts?", TextsMobileEN.hcImportConfirmDesc(5))
        assertEquals("Möchtest du 1 Training importieren?", TextsMobileDE.hcImportConfirmDesc(1))
        assertEquals("Möchtest du 5 Trainings importieren?", TextsMobileDE.hcImportConfirmDesc(5))

        assertFalse(TextsMobileDE.homeResultsMonth().contains("aus "))
        assertEquals("Leeren", TextsMobileDE.FILTER_RESET)
        assertEquals("Wersja", TextsMobilePL.SETTINGS_VERSION)
        assertEquals("Version", TextsMobileEN.SETTINGS_VERSION)
        assertEquals("Résultats d'avril :", TextsMobileFR.formatFrenchMonthResults("avril"))
        assertEquals("Résultats d'août :", TextsMobileFR.formatFrenchMonthResults("août"))
        assertEquals("Résultats d'octobre :", TextsMobileFR.formatFrenchMonthResults("octobre"))
        assertEquals("Résultats de janvier :", TextsMobileFR.formatFrenchMonthResults("janvier"))
        assertEquals("Résultats de décembre :", TextsMobileFR.formatFrenchMonthResults("décembre"))
        assertTrue(TextsMobileFR.homeResultsMonth().isNotBlank())

        for ((lang, texts) in allLanguages) {
            assertTrue(texts.hcImportConfirmDesc(1).isNotBlank())
            assertTrue(texts.homeResultsCustom(1).isNotBlank())
            assertTrue(texts.homeResultsCustom(7).contains("7"))
            assertTrue(texts.periodCustomDays(1).contains("1"))
            assertTrue(texts.periodCustomDays(5).contains("5"))
            assertTrue(texts.hcSyncPreview("70", "180", "48").contains("70"))
            assertTrue(texts.defDeleteConfirm("Run").contains("Run"))
            assertTrue(texts.detailLapsCount(3).contains("3"))
            assertTrue(texts.elevationMigrationSuccess(1).contains("1"))
            assertTrue(texts.elevationMigrationSuccess(5).contains("5"))
            assertTrue(texts.vmExportGenerating("Run", 1, 3).contains("1/3"))

            assertTrue(
                "ACTIVITY_DURATION too long in TextsMobile$lang: '${texts.ACTIVITY_DURATION}'",
                texts.ACTIVITY_DURATION.length <= 16
            )
            assertTrue(
                "FILTER_RESET too long in TextsMobile$lang: '${texts.FILTER_RESET}'",
                texts.FILTER_RESET.length <= 12
            )
            assertTrue(
                "FILTER_APPLY too long in TextsMobile$lang: '${texts.FILTER_APPLY}'",
                texts.FILTER_APPLY.length <= 12
            )
            assertTrue(
                "LIVE_TAB_TRACKING too long in TextsMobile$lang: '${texts.LIVE_TAB_TRACKING}'",
                texts.LIVE_TAB_TRACKING.length <= 12
            )
            assertTrue(
                "LIVE_TAB_CHARTS too long in TextsMobile$lang: '${texts.LIVE_TAB_CHARTS}'",
                texts.LIVE_TAB_CHARTS.length <= 12
            )
            assertTrue(
                "LIVE_CHARTS_FILTER_KEY too long in TextsMobile$lang: '${texts.LIVE_CHARTS_FILTER_KEY}'",
                texts.LIVE_CHARTS_FILTER_KEY.length <= 12
            )
            assertTrue(
                "LIVE_CHARTS_FILTER_ALL too long in TextsMobile$lang: '${texts.LIVE_CHARTS_FILTER_ALL}'",
                texts.LIVE_CHARTS_FILTER_ALL.length <= 12
            )
            assertTrue(
                "START_TARGET_WATCH too long in TextsMobile$lang: '${texts.START_TARGET_WATCH}'",
                texts.START_TARGET_WATCH.length <= 12
            )
            assertTrue(
                "START_TARGET_PHONE too long in TextsMobile$lang: '${texts.START_TARGET_PHONE}'",
                texts.START_TARGET_PHONE.length <= 12
            )
        }
    }
}
