# Plan Prac — Naprawa Przewyższeń, Aktywność na Samej Komórce i Google Play

> **Data decyzji:** `2026-12-29`  
> **Status:** Zatwierdzony przez użytkownika — gotowy do wdrażania (implementacja kodu od kolejnej sesji).  
> **Wersja bazowa:** `0.3.0` (`master` `0380111`).  
> **Branch dokumentacyjny:** `docs/roadmap-elevation-phone-workout`

---

## 1. Kolejność realizacji

1. [x] Aktualizacja zasady czyszczenia lokalnego `/releases/` w [agents.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/agents.md#L58-L59) (niniejszy PR `docs/roadmap-elevation-phone-workout`).
2. [x] **Etap 1 — Zadanie #2:** Naprawa zawyżonych przewyższeń (branch `fix/elevation-accuracy`) + PR z zielonym CI + automatyczne wydanie kolejnej wersji SemVer.
3. [x] **Etap 2 — Zadanie #3:** Start i rejestracja aktywności z samej komórki + synchronizacja podsumowań `:mobile -> :wear` (branch `feat/phone-only-workout`) + PR z zielonym CI + automatyczne wydanie kolejnej wersji SemVer.
4. [ ] **Checkpoint za 4 tygodnie od wdrożenia Etapu 1** (~`2027-01-27`): empiryczna weryfikacja nowych realnych treningów pod kątem poprawności naliczania przewyższeń (decyzja: utrzymanie algorytmu vs kalibracja/przebudowa).
5. [ ] **Etap przyszły — Zadanie #1:** Przygotowanie produkcyjne pod Google Play i Google Maps (osobny etap przed ewentualną publikacją w Sklepie Play).
6. [ ] **Etap przyszły — Usprawnienia wykresów (`:mobile`):** wygładzenie linii wykresów (np. SMA-5) przy zachowaniu dokładnej wartości surowej w tooltipie oraz blokada przesuwania wykresu prawo-lewo w widoku domyślnym (odblokowanie dopiero po przybliżeniu).

---

## 2. Zatwierdzone decyzje użytkownika (`2026-12-29`)

- **D1 — Kolejność prac:** Plan zatwierdzony; startujemy od naprawy przewyższeń (Etap 1), następnie tryb treningu z samej komórki (Etap 2); migrację `applicationId` i konfigurację Google Play zostawiamy na osobny etap przed publikacją.
- **D2 — Przewyższenia (bez zewnętrznego DEM + przegląd po 4 tygodniach):** Rezygnujemy z zewnętrznych API wysokościowych (Open-Meteo / Google Elevation API). Wdrażamy wyłącznie lokalny silnik filtracji oraz opcję lokalnego przeliczania historycznych treningów. Po **4 tygodniach** od wdrożenia ocenimy nowe treningi użytkownika i podejmiemy decyzję, czy algorytm się sprawdza, czy wymaga kalibracji/przebudowy.
- **D3 — Trening z samej komórki (przełącznik + synchronizacja podsumowań na zegarek):**
  - Przełącznik `Zegarek | Telefon` w arkuszu wyboru sportu (`+`) na [HomeScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/home/HomeScreen.kt#L112-L148): gdy zegarek jest podłączony — domyślnie `Zegarek`; gdy brak zegarka — automatycznie `Telefon` (bez błędu `ERROR_NO_WATCH_CONNECTED`).
  - Zbieranie danych ze wszystkich dostępnych w telefonie sensorów: GPS (`FusedLocationProviderClient`), barometr (`TYPE_PRESSURE`) z fallbackiem na wysokość GPS, krokomierz (`TYPE_STEP_COUNTER` po przyznaniu `ACTIVITY_RECOGNITION`), kalorie MET z korektą prędkości/postoju; `bpm = null` (gotowość architektoniczna pod przyszły pas BLE HR).
  - **Obowiązkowa synchronizacja podsumowań treningów `:mobile -> :wear`:** po zakończeniu treningu nagranego na telefonie telefon wysyła lekki DataItem `/mobile_workout_summaries/<startTime>` (wyłącznie podsumowanie `WorkoutEntity` w JSON ~500 B, bez `workout_points`), a [WearSyncService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WearSyncService.kt) (z dodanym `pathPrefix="/mobile_workout_summaries/"` w [wear/src/main/AndroidManifest.xml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/AndroidManifest.xml)) deduplikuje po `(startTime, activityName)` i zapisuje w Room zegarka z flagami **`isSynced = true, isFinished = true`**.
    - **Inwariant anty-pętlowy:** [DataLayerManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/DataLayerManager.kt#L63) pobiera wyłącznie rekordy z `isSynced = 0`, więc zegarek nigdy nie odeśle i nie nadpisze pełnego treningu z punktami na telefonie.
    - Dzięki temu [SummaryManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/SummaryManager.kt) (`StatisticsScreen`) oraz komplikacja zegarka (`MainComplicationService`) prezentują te same podsumowania co telefon.
    - Usuwanie treningów na telefonie jest już zsynchronizowane po `(startTime, activityName)` (`/delete_workout` i `/deleted_workouts/*`).
- **D4 — Dystrybucja APK:** Lokalny folder `/releases/` jest czyszczony po zweryfikowanym wgraniu wszystkich 4 APK na Dysk Google (`SportApp_Wersje`, ID `1HiPCWmVEVaLY5Zkw2bVAEylJ7Wdr7SHR`); kopie instalatorów trzymamy wyłącznie zdalnie.

---

## 3. Zadanie #1 — Checklista Google Maps i publikacji w Google Play (na przyszłość)

### Zweryfikowany stan obecny
- Aplikacja używa wyłącznie natywnego **`Maps SDK for Android`** (`play-services-maps:18.2.0`, `maps-compose:4.3.3` w [mobile/build.gradle.kts](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/build.gradle.kts#L180-L182)) z kluczem z `local.properties` wstrzykiwanym do [mobile/src/main/AndroidManifest.xml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/AndroidManifest.xml#L65-L67).
- Wszystkie wywołania `GoogleMap(...)` ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L378), [ActivityDetailScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt#L769), [ActivityCompareScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityCompareScreen.kt#L557)) korzystają wyłącznie ze standardowej mapy natywnej i lokalnego stylu JSON (`R.raw.map_style_dark`). Brak `Map ID`, Street View, Places, Routes/Directions czy Elevation API.
- **Model cenowy Google Maps Platform (stan po zmianie z marca 2025):** SKU `Maps SDK` (`6DE1-4D9C-5B67`, kategoria *Essentials*) — koszt **`$0.00`**, **brak limitu użytkowników i załadowań (Unlimited)**. Wymagane aktywne konto rozliczeniowe (Billing) w Google Cloud (zalecany Budget Alert `$1`). Dodanie `Map ID` (Cloud Styling), Street View lub Google Elevation API (`5 000 req/mies.` gratis, potem `$5 / 1 000 req`) przełącza na płatne SKU.

### Checklista przed publikacją w Google Play
- [ ] Zmiana `applicationId` z `com.example.sportapp` na własny unikalny identyfikator w **obu** modułach ([mobile/build.gradle.kts](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/build.gradle.kts#L27) i [wear/build.gradle.kts](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/build.gradle.kts#L26) — muszą pozostać identyczne dla Wear Data Layer API) + wcześniejszy backup/migracja lokalnych danych przez eksport `.SAE`.
- [ ] Zamiana zahardkodowanego `com.example.sportapp.fileprovider` na `${applicationId}.fileprovider` w [mobile/src/main/AndroidManifest.xml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/AndroidManifest.xml#L245).
- [ ] Konfiguracja `MAPS_API_KEY` w Google Cloud Console:
  - *API restrictions*: ograniczenie **wyłącznie do `Maps SDK for Android`**.
  - *Application restrictions (`Android apps`)*: nowy `applicationId` + 3 odciski SHA-1 (Play Console *App signing key* z `Release -> App Integrity`, lokalny klucz Release/Upload, lokalny klucz Debug).
  - Aktywne konto Billing + Budget Alert `$1`.
- [ ] Ustawienie `feature.billing_test_unlock.enabled=false` w [feature-flags.properties](file:///c:/Users/konra/AndroidStudioProjects/SportApp/feature-flags.properties#L9).
- [ ] Weryfikacja i usunięcie zbędnego `ACCESS_BACKGROUND_LOCATION` z [mobile/src/main/AndroidManifest.xml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/AndroidManifest.xml#L11) (przy `ForegroundService` z powiadomieniem nie jest wymagane i utrudnia recenzję w Play Store).
- [ ] Wypełnienie formularza deklaracji uprawnień `Health Connect` w Google Play Console.

---

## 4. Zadanie #2 — Naprawa zawyżonych przewyższeń (branch `fix/elevation-accuracy`)

### Twarde dane z realnych treningów (Pixel 10 / Pixel Watch 4, analiza read-only)

| Trening (ID) | Dystans | Rozpiętość `min..max` (netto) | Zapisane dziś (`raw 1m`) | Skoki `\|Δwys/s\| >= 1m` (max) | Po `Med(5)+EMA(0.2)+3m` |
| :--- | ---: | :--- | ---: | ---: | ---: |
| `501` Spacer | 2,29 km | `30,3..36,5 m` (`6,2 m`, `-2,0 m`) | `+95,8 / -97,9 m` | 85 (`2,48 m/s`) | `+0,0 / -0,0 m` |
| `481` Spacer | 3,25 km | `147,3..161,9 m` (`14,6 m`, `-7,8 m`) | `+197,3 / -205,0 m` | 192 (`5,17 m/s`) | `+6,1 / -12,1 m` |
| `500` Spacer | 5,29 km | `146,3..159,1 m` (`12,8 m`, `+4,8 m`) | `+159,9 / -154,6 m` | 138 (`3,29 m/s`) | `+21,3 / -18,3 m` |
| `489` Spacer | 4,85 km | `139,7..161,0 m` (`21,3 m`, `-6,2 m`) | `+101,3 / -107,4 m` | 75 (`3,58 m/s`) | `+33,4 / -39,6 m` |
| `482` Spacer | 6,26 km | `133,8..163,0 m` (`29,2 m`, `-3,3 m`) | `+130,4 / -133,9 m` | 30 (`3,71 m/s`) | `+64,0 / -67,2 m` |
| `478` Rower | 36,57 km | `135,7..219,0 m` (`83,3 m`, `-5,2 m`) | `+435,9 / -440,9 m` | 155 (`2,92 m/s`) | `+232,1 / -236,0 m` |

### Zweryfikowane przyczyny źródłowe
1. **Brak filtrowania surowego barometru:** [AltitudeManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/AltitudeManager.kt#L28-L35) i [WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L1051-L1055) przekazują surowe odczyty `TYPE_PRESSURE` prosto do `altitude` — machanie ręką i podmuchy wiatru dają piki `1–5 m/s`.
2. **Zbyt niski próg histerezy `ELEVATION_THRESHOLD = 1.0`:** zdefiniowany w [wear/AppConstants.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/AppConstants.kt#L18) i [mobile/AppConstants.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/AppConstants.kt#L11) — każde wahnięcie `±1,1 m` nabija jednocześnie podejście i zejście.
3. **Jednorazowa kalibracja na pierwszym (zimnym) fixie GPS + brak fallbacku GPS bez barometru:** [AltitudeManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/AltitudeManager.kt#L16-L21) nie sprawdza `verticalAccuracyMeters`, nie preferuje `mslAltitudeMeters` (API 34+) i nie zapewnia fallbacku na wysokość GPS na urządzeniach bez barometru.
4. **4 niespójne implementacje i brak bramkowania postoju:** logika jest powielona w [WorkoutLogger.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutLogger.kt#L99-L115), [WorkoutMath.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutMath.kt#L68-L84), [SessionRepository.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/SessionRepository.kt#L101-L116) oraz [GpxImporter.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/GpxImporter.kt#L66-L67) (bez jakiegokolwiek progu). Podczas postoju na wietrze bez pauzy nadal naliczają się przewyższenia.

### Atomowe kroki wdrożenia
- [x] **Krok 2.1 — Deterministyczny `ElevationProcessor` (`:wear` i `:mobile`):**
  - Pipeline: filtr medianowy (okno 5 próbek) -> warmup 3 próbek -> limit prędkości pionowej (`<= 2.5 m/s`, `<= 5.0 m/s` dla `Skiing`/`Snowboarding`, zakotwiczony na poprzedniej medianie) -> EMA zależna od `dt` (`τ = 4.4814 s`, `α = 0.20` przy 1 Hz) -> kierunkowa histereza (`FLAT`/`ASCENDING`/`DESCENDING`, `3.0 m` barometr / `5.0 m` GPS) + bramkowanie postoju z 10 s re-anchorem dryftu pogodowego (wyłączone dla `StairClimbing`, `StairClimbingMachine`, `RockClimbing`, `Bouldering`).
- [x] **Krok 2.2 — Przebudowa `AltitudeManager` (`:wear` + odpowiednik w `:mobile`):**
  - Kalibracja offsetu barometru dopiero po 3 stabilnych fixach GPS (`verticalAccuracyMeters <= 15 m`, preferencja `Location.mslAltitudeMeters` na API 34+, spójność datum MSL vs WGS84 bez mieszania geoidy, fallback 5 fixów w kanionie miejskim z zachowaniem wcześniejszych precyzyjnych próbek), powolna kompensacja dryftu pogodowego (`<= 0.02 m`/fix przy `verticalAccuracyMeters <= 10 m`), podsekundowa mediana(5) ciśnienia z czyszczeniem przy pauzie oraz automatyczny fallback na wysokość GPS (`<= 35 m`) przy braku barometru.
- [x] **Krok 2.3 — Ujednolicone podpięcie we wszystkich punktach obliczeń:**
  - `:wear`: `WorkoutService`, `WorkoutLogger`, `WorkoutMath`, `OrphanedWorkoutRecoveryManager`, `AppConstants` (`ELEVATION_THRESHOLD_BAROMETER = 3.0`, `ELEVATION_THRESHOLD_GPS = 5.0`).
  - `:mobile`: `SessionRepository`, `GpxImporter`, `WorkoutRepository.trimWorkout`, `AppConstants`.
- [x] **Krok 2.4 — Automatyczna jednorazowa migracja historycznych treningów po aktualizacji (100% offline, bez zewnętrznego DEM, bez ręcznego przycisku):**
  - Usunięcie ręcznego przycisku „Przelicz przewyższenia” z `ActivityDetailScreen`.
  - Jednorazowy `ElevationMigrationManager` (`:mobile`) i `WearElevationMigrationManager` (`:wear`) uruchamiany przy pierwszym starcie po aktualizacji: strumieniowa kopia zapasowa przed zmianą (`filesDir/elevation_migration_backup/`), przeliczenie wszystkich zakończonych aktywności z danymi wysokości, ścisła weryfikacja spójności po zapisie do Room (pola nie-wysokościowe 1:1 + niezmienniki matematyczne + odcinki), atomowy rollback w razie problemu oraz dialog z listą konkretnych nieprzeliczonych aktywności (w 7 językach `MobileTexts`).
- [x] **Krok 2.5 — Testy, PR, CI i wydanie:**
  - Nowe testy `ElevationProcessorTest`, `AltitudeManagerTest`, `ElevationAndRecalculationTest` i `ActivityDetailViewModelTest` oraz regresja `GpxImporterTest`, `WorkoutMathTest`, `OrphanedWorkoutRecoveryTest`, `WorkoutTrimAndLapIntegrityTest` i `MobileLocalizationConsistencyTest`.
  - Przegląd niezależnego `diff-reviewer`, PR z zielonym CI (`test` + `📊 Raport Jakości Kodu (Testy)`), merge do `master` i automatyczne wydanie SemVer (+ upload na Drive i czyszczenie `/releases/`).
- [ ] **Krok 2.6 — Przegląd po 4 tygodniach od wdrożenia (~`2027-01-27`):**
  - Empiryczna analiza nowych treningów GPS z Pixel Watch 4 / Pixel 10: weryfikacja, czy przewyższenia zgadzają się z rzeczywistością, i decyzja o utrzymaniu, dostrojeniu progów lub przebudowie algorytmu.

---

## 5. Zadanie #3 — Start i rejestracja aktywności z samej komórki + synchronizacja podsumowań na zegarek (branch `feat/phone-only-workout`)

### Macierz sensorów telefonu
| Grupa metryk | Źródło na telefonie | Zachowanie przy braku sensora / uprawnienia |
| :--- | :--- | :--- |
| Mapa, Dystans GPS, Prędkość GPS | `FusedLocationProviderClient` (`PRIORITY_HIGH_ACCURACY`, 1–2 s, odrzucanie skoków `accuracy > 25 m`) | Czytelny baner „Brak uprawnień” z przejściem do ustawień; sporty indoor działają bez GPS |
| Wysokość, Przewyższenia, Ciśnienie | `Sensor.TYPE_PRESSURE` + automatyczny fallback na wysokość GPS (`mslAltitudeMeters` / `altitude`) przez `ElevationProcessor` z Zadania #2 | Gdy brak barometru -> tryb GPS (`5.0 m`); gdy brak obu -> `null` |
| Kroki, Kadencja, Dystans/Prędkość z kroków | `Sensor.TYPE_STEP_COUNTER` (wymaga runtime permission `ACTIVITY_RECOGNITION` w `:mobile`) | Gdy brak czujnika lub odmowa -> wartości `null`, trening nadal działa |
| Kalorie/min i Suma kalorii | `PhoneCalorieEstimator` (model MET z `baseType` + `healthData.weight` + korekta prędkości/postoju, wydzielony z [GpxImporter.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/GpxImporter.kt#L260-L277)) | Zawsze dostępne |
| Tętno (`bpm`) | Brak w telefonie (gotowość pod przyszły pas BLE HR) | `bpm = null`, ukrycie czerwonej pigułki HR na mapie i pustej karty wykresu tętna |

### Wymagania Android 14/15 (`targetSdk = 35`)
- W [mobile/src/main/AndroidManifest.xml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/AndroidManifest.xml): uprawnienia `FOREGROUND_SERVICE_HEALTH`, `ACTIVITY_RECOGNITION`, `WAKE_LOCK` oraz rejestracja `PhoneWorkoutService` z `android:foregroundServiceType="location|health"`.
- Dynamiczny dobór flagi w `startForeground(...)` zgodnie z realnie przyznanymi uprawnieniami (`LOCATION` dla sportów GPS, `HEALTH` po przyznaniu `ACTIVITY_RECOGNITION`).

### Protokół synchronizacji podsumowań `:mobile -> :wear`
- **Ścieżka DataLayer:** `/mobile_workout_summaries/<startTime>` (lekki JSON ~500 B z podsumowaniem `WorkoutEntity`, bez `workout_points`).
- **Odbiór na zegarku:** `WearSyncService` + wpis `pathPrefix="/mobile_workout_summaries/"` w [wear/src/main/AndroidManifest.xml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/AndroidManifest.xml).
- **Deduplikacja i brak pętli zwrotnej:** dopasowanie po `(startTime, activityName)`; zapis/aktualizacja z **`isSynced = true, isFinished = true`**, dzięki czemu `DataLayerManager.syncActivities()` (`WHERE isSynced = 0`) nigdy nie odeśle treningu z powrotem na telefon.
- **Efekt:** spójne statystyki w `SummaryManager` (`StatisticsScreen`) oraz komplikacji zegarka (`MainComplicationService`).

### Atomowe kroki wdrożenia
- [x] **Krok 3.1 — Manifest, uprawnienia i feature flag:**
  - Dodanie `ACTIVITY_RECOGNITION`, `FOREGROUND_SERVICE_HEALTH`, `WAKE_LOCK`, rejestracja `PhoneWorkoutService`, flaga `feature.phone_workout.enabled=true` w [feature-flags.properties](file:///c:/Users/konra/AndroidStudioProjects/SportApp/feature-flags.properties) + `FeatureFlags`.
- [x] **Krok 3.2 — Warstwa domenowa i sensory:**
  - `PhoneSensorCapabilities`, `PhoneCalorieEstimator` (współdzielony z `GpxImporter`), `PhoneWorkoutLogger` (na bazie `ElevationProcessor` z Zadania #2), `PhoneActiveSessionStore` w DataStore.
- [x] **Krok 3.3 — `PhoneWorkoutService` i `PhoneWorkoutSessionController`:**
  - Oddzielna usługa (zero regresji dla `LiveTrackingService`), pętla 1 Hz, bufor RAM + flush co 15 s / pauza / stop, `PARTIAL_WAKE_LOCK`, zapis do `workouts`, `workout_points`, `workout_laps` (`LapManager`), `live_location_points` i `live_metric_samples`, crash recovery, opcjonalny auto-eksport Health Connect.
- [x] **Krok 3.4 — Synchronizacja podsumowań `:mobile -> :wear`:**
  - `MobileWorkoutSummarySyncManager` w `:mobile` wysyłający `/mobile_workout_summaries/<startTime>` po zakończeniu treningu na telefonie (i przy ręcznym syncu), obsługa w `WearSyncService` + `wear/src/main/AndroidManifest.xml`, deduplikacja po `(startTime, activityName)` z `isSynced = true, isFinished = true`, odświeżenie statystyk i komplikacji zegarka.
- [x] **Krok 3.5 — UI i tłumaczenia (7 języków `MobileTexts`):**
  - `HomeScreen` + `HomeViewModel`: przełącznik `Zegarek | Telefon` w arkuszu `+`, domyślny `Zegarek` gdy podłączony i auto-wybór `Telefon` gdy brak zegarka, podgląd dostępnych sensorów telefonu, obsługa „Brak uprawnień”.
  - `LiveTrackingViewModel` + `LiveTrackingScreen`: obsługa `LiveSessionSource.PHONE`, lokalne Pauza/Wznów/Stop, ukrycie pigułki HR na mapie, blokada jednoczesnej sesji telefon + zegarek, przejście do `ActivityDetailScreen` po zakończeniu.
- [x] **Krok 3.6 — Testy, weryfikacja sprzętowa, PR, CI i wydanie:**
  - Testy jednostkowe i UI w `:mobile` (dostępność sensorów, brak barometru/kroków, MET, pauza/wznów, zapis Room + okrążenia + `live_metric_samples`, brak regresji trybu zegarka) oraz w `:wear` (odbiór `/mobile_workout_summaries/`, deduplikacja, anty-pętla `isSynced = true`).
  - Weryfikacja sprzętowa na Pixel 10 + Pixel Watch 4 z bramką `scripts/verify_device_baseline.ps1` (`Snapshot` -> `Verify`).
  - PR z zielonym CI (`test` + `📊 Raport Jakości Kodu (Testy)`), merge do `master` i automatyczne wydanie kolejnej wersji SemVer (+ upload na Drive i czyszczenie `/releases/`).

---

## 6. Zaplanowane usprawnienia wykresów (`:mobile` — decyzja `2026-12-30`)

1. [x] **Wygładzanie krzywej wykresu z zachowaniem surowej wartości w tooltipie:**
   - Wdrożono wspólny `ChartSeriesProcessor` + `RawValueChartEntry` (trailing SMA-5 dla metryk chwilowych `bpm`, `kalorie_min`, `kroki_min`, `wysokosc`, `predkosc`, `predkosc_kroki`, `pressure`, `avg_step_length_over_time`; serie kumulatywne i sumy dzienne w `OverallStats` bez wygładzania), usunięto podwójne wygładzanie w `SessionRepository`, zachowano `rawValue` przez LTTB (`IndexedPoint`) i animacje Vico (`withY`), a `rememberMarkerCustom` wyświetla dokładne surowe pomiary — także dla **obu** porównywanych serii (ze wspólną siatką osi X i fallbackiem `--` w kolorze serii) w `ActivityCompareScreen`.
2. [x] **Blokada przesuwania wykresów prawo-lewo w widoku domyślnym (`zoom = 1x`) + rotacja ekranu:**
   - W `CommonChartSection` wdrożono `computeLockedDefaultSpacingDp` (uwzględniające `fontScale`, rezerwę osi Y i `addExtremeLabelPadding` z Vico `HorizontalAxis`), `getXStep = { 1f }`, metadane `ChartSeriesMeta(xSpan, pointCount)` / `chartDaySpan` we wszystkich 3 ekranach (`ActivityDetailScreen`, `ActivityCompareScreen`, `OverallStatsScreen`) oraz reset stanu zoom/scroll przy zmianie orientacji, szerokości okna lub zakresu danych (`key(orientation, maxWidth, effectiveSteps)` + responsywna wysokość w `Landscape` i `rememberSaveable`).
   - Zweryfikowano pełnym zestawem testów jednostkowych i Compose UI (`ChartSeriesProcessorAndLayoutTest`, `CommonChartSectionUiTest`, `DownsamplingLttbTest`, `SessionRepositoryTest`), niezależnym `diff-reviewer` (`APPROVE`) oraz testami na Pixel 10 (Portrait + Landscape + brak dryfu scrolla + tooltip pojedynczy i porównawczy).
