package com.example.sportapp.presentation.workout

import android.location.Location
import android.os.Build
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow

/**
 * Zarządza źródłem wysokości sesji:
 * - Preferuje barometr skalibrowany na podstawie stabilnych fixów GPS (`verticalAccuracyMeters <= 15 m`,
 *   z preferencją `Location.mslAltitudeMeters` na API 34+, mediana z 3 próbek).
 * - Zachowuje spójność układu odniesienia wysokości (MSL vs WGS84) w obrębie jednej sesji,
 *   eliminując skoki geoidy (+/- 30–45 m).
 * - Stosuje podsekundowy filtr medianowy surowego ciśnienia (~5 Hz) przed publikacją wysokości 1 Hz.
 * - Powoli kompensuje dryft pogodowy barometru (`<= 0.02 m` na fix przy dokładności pionowej `<= 10 m`).
 * - Zapewnia automatyczny fallback na wysokość GPS, gdy urządzenie nie posiada sprzętowego barometru.
 */
@Singleton
class AltitudeManager @Inject constructor() {

    private var hasBarometer: Boolean = true
    private var relativeBarometerMode: Boolean = false
    private var initialReferenceAltitude: Double = 0.0
    private var initialOffset: Double? = null
    private var lastBarometricAltitude: Double? = null
    private var lastGpsAltitude: Double? = null
    private var sessionDatumIsMsl: Boolean? = null

    private val pressureWindow = ArrayDeque<Float>(PRESSURE_MEDIAN_WINDOW)
    private val calibrationOffsets = mutableListOf<Double>()
    private var fallbackFixCount: Int = 0
    private var bestFallbackOffset: Double? = null
    private var bestFallbackAccuracy: Float = Float.MAX_VALUE

    @Volatile
    var currentAltitude: Double? = null
        private set

    @Volatile
    var activeSource: ElevationSource = ElevationSource.NONE
        private set

    /**
     * Przetwarza obiekt Android [Location] — wybiera `mslAltitudeMeters` na API 34+ (jeśli dostępne),
     * w przeciwnym razie `location.altitude`, wraz z oceną dokładności pionowej i flagą datum MSL/WGS84.
     */
    fun onGpsLocation(location: Location): Double? {
        val altitudeMeters: Double
        val verticalAccuracy: Float?
        val isMsl: Boolean

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude()) {
            altitudeMeters = location.mslAltitudeMeters
            isMsl = true
            verticalAccuracy = if (location.hasMslAltitudeAccuracy()) {
                location.mslAltitudeAccuracyMeters
            } else if (location.hasVerticalAccuracy()) {
                location.verticalAccuracyMeters
            } else {
                null
            }
        } else if (location.hasAltitude()) {
            altitudeMeters = location.altitude
            isMsl = false
            verticalAccuracy = if (location.hasVerticalAccuracy()) {
                location.verticalAccuracyMeters
            } else {
                null
            }
        } else {
            return currentAltitude
        }

        return setGpsAltitude(
            gpsAltitude = altitudeMeters,
            verticalAccuracyMeters = verticalAccuracy,
            isMsl = isMsl
        )
    }

    /**
     * Kalibruje wysokość barometru na podstawie odczytu GPS (lub aktualizuje wysokość GPS w trybie bez barometru).
     */
    @Synchronized
    fun setGpsAltitude(
        gpsAltitude: Double,
        verticalAccuracyMeters: Float? = null,
        isMsl: Boolean? = null
    ): Double? {
        if (!gpsAltitude.isFinite()) return currentAltitude

        // W trybie względnego barometru (sport halowy lub brak uprawnień lokalizacji)
        // całkowicie blokujemy kalibrację i kompensację dryftu z GPS (brak skoków +140 m i dryftu +1.2 m/min).
        if (hasBarometer && relativeBarometerMode) {
            return currentAltitude
        }

        // Odrzuć błędne wartości dokładności (<= 0f, NaN, Infinity); w Androidzie 0f oznacza brak oszacowania
        if (verticalAccuracyMeters != null && (!verticalAccuracyMeters.isFinite() || verticalAccuracyMeters <= 0f)) {
            return currentAltitude
        }

        val isHighAccuracy = verticalAccuracyMeters == null || verticalAccuracyMeters <= CALIBRATION_MAX_VERTICAL_ACCURACY_M
        val isDriftAccuracy = verticalAccuracyMeters != null && verticalAccuracyMeters <= DRIFT_MAX_VERTICAL_ACCURACY_M
        val isFallbackAcceptable = verticalAccuracyMeters != null && verticalAccuracyMeters <= FALLBACK_MAX_VERTICAL_ACCURACY_M

        if (!hasBarometer) {
            // Tryb wyłącznie GPS (brak sprzętowego barometru): nie mieszamy MSL z WGS84 po ustaleniu datum
            if (isMsl != null && sessionDatumIsMsl != null && isMsl != sessionDatumIsMsl) {
                return currentAltitude
            }
            val isTrackableAccuracy = verticalAccuracyMeters == null || verticalAccuracyMeters <= GPS_ONLY_MAX_VERTICAL_ACCURACY_M
            if (isTrackableAccuracy || (lastGpsAltitude == null && isFallbackAcceptable)) {
                if (sessionDatumIsMsl == null && isMsl != null) {
                    sessionDatumIsMsl = isMsl
                }
                lastGpsAltitude = gpsAltitude
                currentAltitude = gpsAltitude
                activeSource = ElevationSource.GPS
            }
            return currentAltitude
        }

        val currentBaro = lastBarometricAltitude ?: return currentAltitude
        val measuredOffset = gpsAltitude - currentBaro

        val existingOffset = initialOffset
        if (existingOffset == null) {
            // Przed zablokowaniem kalibracji: jeśli pojawi się MSL po wcześniejszym WGS84, przełączamy się na MSL
            if (isMsl != null && sessionDatumIsMsl != null && isMsl != sessionDatumIsMsl) {
                if (isMsl) {
                    sessionDatumIsMsl = true
                    calibrationOffsets.clear()
                    fallbackFixCount = 0
                    bestFallbackOffset = null
                    bestFallbackAccuracy = Float.MAX_VALUE
                } else {
                    return currentAltitude
                }
            } else if (sessionDatumIsMsl == null && isMsl != null) {
                sessionDatumIsMsl = isMsl
            }

            if (verticalAccuracyMeters != null && verticalAccuracyMeters <= FALLBACK_MAX_VERTICAL_ACCURACY_M &&
                verticalAccuracyMeters < bestFallbackAccuracy
            ) {
                bestFallbackAccuracy = verticalAccuracyMeters
                bestFallbackOffset = measuredOffset
            }

            if (isHighAccuracy) {
                calibrationOffsets.add(measuredOffset)
                if (calibrationOffsets.size >= CALIBRATION_SAMPLE_COUNT) {
                    val calibratedOffset = computeMedian(calibrationOffsets)
                    initialOffset = calibratedOffset
                    calibrationOffsets.clear()
                    currentAltitude = calibratedOffset + currentBaro
                    activeSource = ElevationSource.BAROMETER
                }
            } else {
                fallbackFixCount++
                val fallbackOffset = when {
                    calibrationOffsets.isNotEmpty() -> computeMedian(calibrationOffsets)
                    else -> bestFallbackOffset
                }
                if (fallbackFixCount >= FALLBACK_MIN_FIX_COUNT && fallbackOffset != null) {
                    initialOffset = fallbackOffset
                    calibrationOffsets.clear()
                    currentAltitude = fallbackOffset + currentBaro
                    activeSource = ElevationSource.BAROMETER
                }
            }
        } else if (isDriftAccuracy) {
            // Nie wolno kompensować dryftu próbką z innego układu (MSL vs WGS84)
            if (isMsl != null && sessionDatumIsMsl != null && isMsl != sessionDatumIsMsl) {
                return currentAltitude
            }
            val clampedDiff = (measuredOffset - existingOffset).coerceIn(-MAX_DRIFT_ERROR_INPUT_M, MAX_DRIFT_ERROR_INPUT_M)
            val driftStep = (DRIFT_COMPENSATION_ALPHA * clampedDiff).coerceIn(-MAX_DRIFT_STEP_M, MAX_DRIFT_STEP_M)
            val updatedOffset = existingOffset + driftStep
            initialOffset = updatedOffset
            currentAltitude = updatedOffset + currentBaro
            activeSource = ElevationSource.BAROMETER
        }

        return currentAltitude
    }

    /**
     * Przetwarza surowy odczyt ciśnienia z sensora (`hPa`).
     * Stosuje krótkie podsekundowe okno medianowe, aby usunąć pojedyncze szpilki 5 Hz.
     * @return Skorygowana wysokość, jeśli offset GPS jest już znany, w przeciwnym razie `null`.
     */
    @Synchronized
    fun processPressure(pressure: Float): Double? {
        if (!hasBarometer) return currentAltitude
        if (!pressure.isFinite() || pressure <= 0f) return currentAltitude

        if (pressureWindow.size >= PRESSURE_MEDIAN_WINDOW) {
            pressureWindow.removeFirst()
        }
        pressureWindow.addLast(pressure)
        val filteredPressure = computeMedianFloat(pressureWindow)

        val rawAltitude = pressureToAltitudeMeters(filteredPressure)
        lastBarometricAltitude = rawAltitude

        val offset = initialOffset ?: if (relativeBarometerMode) {
            val relativeOffset = initialReferenceAltitude - rawAltitude
            initialOffset = relativeOffset
            relativeOffset
        } else {
            return null
        }
        val calibrated = offset + rawAltitude
        currentAltitude = calibrated
        activeSource = ElevationSource.BAROMETER
        return calibrated
    }

    /**
     * Czyści krótkie okno ciśnienia przy pauzie/wznowieniu, zachowując skalibrowany offset.
     */
    @Synchronized
    fun onPauseOrResume() {
        pressureWindow.clear()
    }

    /**
     * Resetuje manager dla nowej sesji.
     */
    @Synchronized
    fun reset(
        hasBarometer: Boolean = true,
        relativeBarometerMode: Boolean = false,
        initialReferenceAltitude: Double = 0.0
    ) {
        this.hasBarometer = hasBarometer
        this.relativeBarometerMode = hasBarometer && relativeBarometerMode
        this.initialReferenceAltitude = if (initialReferenceAltitude.isFinite()) initialReferenceAltitude else 0.0
        initialOffset = null
        lastBarometricAltitude = null
        lastGpsAltitude = null
        sessionDatumIsMsl = null
        pressureWindow.clear()
        calibrationOffsets.clear()
        fallbackFixCount = 0
        bestFallbackOffset = null
        bestFallbackAccuracy = Float.MAX_VALUE
        currentAltitude = null
        activeSource = if (hasBarometer) ElevationSource.NONE else ElevationSource.GPS
    }

    @Synchronized
    fun isRelativeMode(): Boolean = relativeBarometerMode

    @Synchronized
    fun isCalibrated(): Boolean = if (hasBarometer) initialOffset != null else lastGpsAltitude != null

    @Synchronized
    fun getOffset(): Double = initialOffset ?: 0.0

    companion object {
        const val PRESSURE_MEDIAN_WINDOW = 5
        const val CALIBRATION_SAMPLE_COUNT = 3
        const val CALIBRATION_MAX_VERTICAL_ACCURACY_M = 15.0f
        const val DRIFT_MAX_VERTICAL_ACCURACY_M = 10.0f
        const val GPS_ONLY_MAX_VERTICAL_ACCURACY_M = 35.0f
        const val FALLBACK_MAX_VERTICAL_ACCURACY_M = 50.0f
        const val FALLBACK_MIN_FIX_COUNT = 5
        const val STANDARD_SEA_LEVEL_PRESSURE_HPA = 1013.25
        const val DRIFT_COMPENSATION_ALPHA = 0.0015
        const val MAX_DRIFT_ERROR_INPUT_M = 20.0
        const val MAX_DRIFT_STEP_M = 0.02

        /**
         * Międzynarodowy wzór barometryczny (zgodny z AOSP `SensorManager.getAltitude`).
         */
        fun pressureToAltitudeMeters(
            pressureHpa: Float,
            seaLevelPressureHpa: Double = STANDARD_SEA_LEVEL_PRESSURE_HPA
        ): Double {
            return 44330.0 * (1.0 - (pressureHpa.toDouble() / seaLevelPressureHpa).pow(1.0 / 5.255))
        }

        private fun computeMedian(values: List<Double>): Double {
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
        }

        private fun computeMedianFloat(window: ArrayDeque<Float>): Float {
            val sorted = window.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2f
        }
    }
}
