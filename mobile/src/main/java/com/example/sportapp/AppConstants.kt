package com.example.sportapp

/**
 * Globalne stałe konfiguracyjne dla aplikacji.
 */
object AppConstants {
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

    /**
     * Promień (w kilometrach) używany do sprawdzania, czy trasy są blisko siebie
     * w celu wyświetlenia ich na jednej mapie w ekranie porównania.
     */
    const val MAP_COMPARISON_RADIUS_KM = 3.0

    /**
     * Próg obrotu mapy (w stopniach).
     * Zmiana orientacji mapy następuje tylko, gdy różnica kąta przekroczy tę wartość.
     */
    const val MAP_ROTATION_THRESHOLD_DEGREES = 15.0
}
