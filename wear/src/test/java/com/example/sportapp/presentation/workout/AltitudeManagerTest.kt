package com.example.sportapp.presentation.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AltitudeManagerTest {

    @Test
    fun `cold GPS fixes with poor vertical accuracy are ignored until 3 accurate fixes calibrate offset`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = true)

        // Barometr dostarcza stałe ciśnienie ~1013.25 hPa (rawAltitude ~0 m)
        assertNull(manager.processPressure(1013.25f))
        assertFalse(manager.isCalibrated())

        // Zimny fix GPS: 30 m zamiast 150 m, błąd pionowy 80 m -> musi zostać odrzucony!
        assertNull(manager.setGpsAltitude(gpsAltitude = 30.0, verticalAccuracyMeters = 80.0f))
        assertFalse(manager.isCalibrated())

        // 3 stabilne fixy (<= 15 m): 148, 154, 150 -> mediana = 150 m
        assertNull(manager.setGpsAltitude(148.0, verticalAccuracyMeters = 12.0f))
        assertFalse(manager.isCalibrated())
        assertNull(manager.setGpsAltitude(154.0, verticalAccuracyMeters = 10.0f))
        assertFalse(manager.isCalibrated())
        val calibrated = manager.setGpsAltitude(150.0, verticalAccuracyMeters = 8.0f)

        assertTrue(manager.isCalibrated())
        assertNotNull(calibrated)
        assertEquals(150.0, calibrated!!, 0.2)
        assertEquals(ElevationSource.BAROMETER, manager.activeSource)
    }

    @Test
    fun `urban canyon fallback calibrates after 5 moderate fixes choosing best accuracy`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = true)
        manager.processPressure(1013.25f)

        // 5 słabszych fixów (> 15 m, <= 50 m); najlepszy to 160.0 m z dokładnością 22 m
        manager.setGpsAltitude(140.0, verticalAccuracyMeters = 38.0f)
        manager.setGpsAltitude(160.0, verticalAccuracyMeters = 22.0f)
        manager.setGpsAltitude(135.0, verticalAccuracyMeters = 45.0f)
        manager.setGpsAltitude(155.0, verticalAccuracyMeters = 30.0f)
        assertFalse(manager.isCalibrated())

        val result = manager.setGpsAltitude(145.0, verticalAccuracyMeters = 35.0f)
        assertTrue(manager.isCalibrated())
        assertEquals(160.0, result ?: 0.0, 0.2)
    }

    @Test
    fun `pressure sub-second median suppresses single wind spike`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = true)
        repeat(5) { manager.processPressure(1013.25f) }
        repeat(3) { manager.setGpsAltitude(150.0, verticalAccuracyMeters = 6.0f) }

        val baseline = manager.processPressure(1013.25f)!!
        // Pojedyncza szpilka ciśnienia -1.0 hPa (~+8.3 m) powinna zostać wycięta przez medianę(5)
        val afterSpike = manager.processPressure(1012.25f)!!
        assertEquals(baseline, afterSpike, 0.05)
    }

    @Test
    fun `drift compensation adjusts offset smoothly and caps step at 2cm`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = true)
        repeat(5) { manager.processPressure(1013.25f) }
        repeat(3) { manager.setGpsAltitude(150.0, verticalAccuracyMeters = 6.0f, isMsl = true) }
        val initialOffset = manager.getOffset()

        // Precyzyjny GPS wskazuje 160 m (dryft pogodowy +10 m): 0.0015 * 10 = +0.015 m
        manager.setGpsAltitude(160.0, verticalAccuracyMeters = 5.0f, isMsl = true)
        val afterOneStep = manager.getOffset()
        assertEquals(initialOffset + 0.015, afterOneStep, 0.002)

        // Skok +50 m: wejście obcięte do 20 m -> 0.0015 * 20 = 0.03, obcięte do MAX_DRIFT_STEP_M = 0.02 m
        manager.setGpsAltitude(200.0, verticalAccuracyMeters = 5.0f, isMsl = true)
        val afterLargeStep = manager.getOffset()
        assertEquals(afterOneStep + 0.02, afterLargeStep, 0.002)
    }

    @Test
    fun `invalid vertical accuracy values 0f negative and NaN are rejected`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = true)
        repeat(5) { manager.processPressure(1013.25f) }

        assertNull(manager.setGpsAltitude(150.0, verticalAccuracyMeters = 0.0f, isMsl = true))
        assertNull(manager.setGpsAltitude(150.0, verticalAccuracyMeters = -3.0f, isMsl = true))
        assertNull(manager.setGpsAltitude(150.0, verticalAccuracyMeters = Float.NaN, isMsl = true))
        assertFalse(manager.isCalibrated())

        // W trybie GPS-only również odrzucane
        manager.reset(hasBarometer = false)
        assertNull(manager.setGpsAltitude(200.0, verticalAccuracyMeters = 0.0f, isMsl = false))
        assertNull(manager.setGpsAltitude(200.0, verticalAccuracyMeters = Float.NaN, isMsl = false))
        assertFalse(manager.isCalibrated())
    }

    @Test
    fun `MSL and WGS84 datums are never mixed after calibration and MSL wins before lock`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = true)
        repeat(5) { manager.processPressure(1013.25f) }

        // Pojedynczy fix WGS84 przed zablokowaniem kalibracji
        assertNull(manager.setGpsAltitude(185.0, verticalAccuracyMeters = 8.0f, isMsl = false))
        assertFalse(manager.isCalibrated())

        // Pojawiają się 3 fixy MSL -> sesja przełącza się czysto na MSL (bez mieszania z 185 m WGS84)
        manager.setGpsAltitude(150.0, verticalAccuracyMeters = 8.0f, isMsl = true)
        manager.setGpsAltitude(150.0, verticalAccuracyMeters = 8.0f, isMsl = true)
        val calibrated = manager.setGpsAltitude(150.0, verticalAccuracyMeters = 8.0f, isMsl = true)
        assertTrue(manager.isCalibrated())
        assertEquals(150.0, calibrated!!, 0.2)
        val lockedOffset = manager.getOffset()

        // Późniejszy fix WGS84 (+35 m geoida) o wysokiej dokładności NIE może ruszyć offsetu
        manager.setGpsAltitude(185.0, verticalAccuracyMeters = 4.0f, isMsl = false)
        assertEquals(lockedOffset, manager.getOffset(), 0.0001)
    }

    @Test
    fun `urban canyon fallback preserves earlier high-accuracy calibration samples`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = true)
        repeat(5) { manager.processPressure(1013.25f) }

        // 1 precyzyjny fix (150 m, 8 m), potem 5 gorszych (185 m, 30–40 m) -> fallback zachowuje 150 m
        manager.setGpsAltitude(150.0, verticalAccuracyMeters = 8.0f, isMsl = true)
        repeat(4) {
            manager.setGpsAltitude(185.0, verticalAccuracyMeters = 32.0f, isMsl = true)
        }
        assertFalse(manager.isCalibrated())
        val calibrated = manager.setGpsAltitude(185.0, verticalAccuracyMeters = 30.0f, isMsl = true)
        assertTrue(manager.isCalibrated())
        assertEquals(150.0, calibrated!!, 0.2)
    }

    @Test
    fun `onPauseOrResume clears pressure window while keeping calibrated offset`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = true)
        repeat(5) { manager.processPressure(1013.25f) }
        repeat(3) { manager.setGpsAltitude(150.0, verticalAccuracyMeters = 6.0f, isMsl = true) }
        val offsetBeforePause = manager.getOffset()

        manager.onPauseOrResume()
        assertTrue(manager.isCalibrated())
        assertEquals(offsetBeforePause, manager.getOffset(), 0.0001)

        // Po wyczyszczeniu okna pierwszy odczyt niższego ciśnienia od razu odbija zmianę wysokości (bez lagowania starym oknem)
        val afterResume = manager.processPressure(1001.25f)!!
        assertTrue("Expected altitude jump > 80m after pressure drop on resume, got $afterResume", afterResume > 230.0)
    }

    @Test
    fun `GPS fallback activates when hardware barometer is absent and enforces 35m cap plus datum lock`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = false)

        // Odrzucenie skrajnie niedokładnego fixa (> 50 m)
        assertNull(manager.setGpsAltitude(500.0, verticalAccuracyMeters = 90.0f, isMsl = true))
        assertFalse(manager.isCalibrated())

        val alt = manager.setGpsAltitude(212.5, verticalAccuracyMeters = 10.0f, isMsl = true)
        assertTrue(manager.isCalibrated())
        assertEquals(212.5, alt ?: 0.0, 0.01)
        assertEquals(ElevationSource.GPS, manager.activeSource)

        // Fix 32 m (<= 35 m) w tym samym datum aktualizowany
        assertEquals(218.0, manager.setGpsAltitude(218.0, verticalAccuracyMeters = 32.0f, isMsl = true) ?: 0.0, 0.01)

        // Fix 42 m (> 35 m po inicjalizacji) ignorowany
        assertEquals(218.0, manager.setGpsAltitude(260.0, verticalAccuracyMeters = 42.0f, isMsl = true) ?: 0.0, 0.01)

        // Fix z innym datum (WGS84 zamiast MSL) ignorowany
        assertEquals(218.0, manager.setGpsAltitude(255.0, verticalAccuracyMeters = 5.0f, isMsl = false) ?: 0.0, 0.01)
    }
}
