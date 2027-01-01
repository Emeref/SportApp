package com.example.sportapp

/**
 * Globalne stałe konfiguracyjne dla aplikacji Wear OS i Mobile.
 */
object AppConstants {
    /**
     * Mnożnik czułości kółka (Rotary). 
     * Im wyższa wartość, tym szybciej przewija się lista przy jednym obrocie kółka.
     * Domyślnie w systemie jest to około 1.0f.
     */
    const val ROTARY_SENSITIVITY = 7.5f

    /**
     * Próg histerezy wysokości (w metrach) dla obliczeń przewyższeń z barometru (totalAscent/totalDescent).
     * Zmiana wygładzonej wysokości mniejsza niż ten próg jest traktowana jako szum i ignorowana.
     */
    const val ELEVATION_THRESHOLD_BAROMETER = 3.0

    /**
     * Próg histerezy wysokości (w metrach) dla sportów halowych z barometrem (brak podmuchów wiatru,
     * powyżej naturalnego zakresu ruchu nadgarstka 1.0–1.3 m).
     */
    const val ELEVATION_THRESHOLD_INDOOR_BAROMETER = 1.5

    /**
     * Próg histerezy wysokości (w metrach) dla obliczeń przewyższeń wyłącznie z GPS (brak barometru).
     */
    const val ELEVATION_THRESHOLD_GPS = 5.0

    /**
     * Domyślny próg wysokości (alias na próg barometryczny dla wstecznej kompatybilności).
     */
    const val ELEVATION_THRESHOLD = ELEVATION_THRESHOLD_BAROMETER
}
