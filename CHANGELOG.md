# Changelog — SportApp

Wszystkie istotne zmiany w aplikacji SportApp (`:mobile` i `:wear`) są dokumentowane w tym pliku zgodnie z konwencją [Keep a Changelog](https://keepachangelog.com/pl/1.1.0/) i zasadami [Semantic Versioning](https://semver.org/lang/pl/).

## [Unreleased]

## [0.8.0] - 2027-01-01

### Dodano
- Boczny pasek opcji (menu Hamburger `☰`, `ModalNavigationDrawer`) na ekranie `LiveTrackingScreen` (`:mobile`) z akcjami **Wstrzymaj / Wznów**, **Zakończ trening**, przełącznikiem **„Ekran zawsze włączony”** (`FLAG_KEEP_SCREEN_ON`, domyślnie włączony, stan w `SavedStateHandle`), przełącznikiem **„Tryb Ambient”** oraz **„Wróć do ekranu głównego”**; dodano obsługę `BackHandler` oraz automatyczne zamykanie menu przy blokadzie ekranu lub wejściu w mapę pełnoekranową.
- **Tryb Ambient** w `LiveTrackingScreen` (`:mobile`): czarne tło AMOLED (`#000000`) z kontrastowym czasem treningu oraz siatką maksymalnie 6 głównych metryk (bez mapy i wykresów, z wstrzymanym potokiem wykresów Vico i wyłączoną animacją kamery mapy), utrzymywany aż do odznaczenia lub zakończenia sesji.
- Komplet 5 nowych kluczy tłumaczeń bocznego menu i trybu Ambient (`LIVE_DRAWER_MENU`, `LIVE_DRAWER_KEEP_SCREEN_ON`, `LIVE_DRAWER_AMBIENT_MODE`, `LIVE_DRAWER_AMBIENT_DESC`, `LIVE_DRAWER_EXIT_TO_HOME`) we wszystkich 7 językach `MobileTexts` (`PL`, `EN`, `DE`, `ES`, `FR`, `IT`, `PT`).
- Wspólny helper `MapMarkerHelper` (`:mobile`) z proporcjonalnym skalowaniem w `dp`, jasną obwódką kontrastową dla ciemnego motywu, bezpiecznym zwalnianiem bitmap pośrednich (`recycle()`) oraz synchronizacją pozycji markera (`rememberSyncedMarkerState`) po przycinaniu trasy.
- Nowe i rozszerzone testy jednostkowe i Compose UI (`MapMarkerHelperTest`, `LiveTrackingViewModelTest`, `LiveTrackingChartsUiTest` — `290/290` zielonych: `213` `:mobile`, `77` `:wear`).

### Zmieniono
- Podniesiono wersję aplikacji w `gradle.properties` do `0.8.0` (`APP_BASE_VERSION_CODE=9`: `:mobile = 10009`, `:wear = 20009`).
- Uproszczono `TopAppBar` na ekranie `LiveTrackingScreen`: usunięto zdublowane przyciski Pauza i Stop przeniesione do bocznego menu (pozostawiono menu Hamburger `☰`, przełącznik Wykresy/Mapa oraz Blokadę ekranu; w Trybie Ambient wyłącznie Hamburger i Blokada).

### Naprawiono
- Precyzyjne zakotwiczenie znacznika mety (`finish_flag.png`) na wszystkich 5 mapach w `:mobile` (`ActivityDetailScreen`: `MapCard`, `FullScreenMap`; `ActivityCompareScreen`: `CompareMap`, `FullScreenCompareMap`, `MapSmall`), tak aby linia trasy kończyła się dokładnie pod dolną podstawą drzewca flagi (`FINISH_FLAG_POLE_CENTER_X_RATIO = 33.5f / 459f`, `v = 1.0f`).

## [0.7.0] - 2027-01-01

### Dodano
- Tryb **„Sport halowy” (`isIndoor`)** w definicjach sportów (`WorkoutDefinition`) oraz jako snapshot per trening (`WorkoutEntity`) w `:mobile` i `:wear`:
  - Idempotentne migracje Room (`:mobile` `27 -> 28`, `:wear` `25 -> 26`, helper `addColumnIfNotExists`) z deterministycznym backfillem `BaseType.DEFAULT_INDOOR_BASE_TYPES` (`Bouldering`, `Treadmill`, `StrengthTraining`, `Yoga`, `IndoorCycling`, `SwimmingPool`, `RowingMachine`, `Elliptical`, `StairClimbingMachine`, `Pilates`, `Aerobics`, `Calisthenics`, `Dancing`, `CrossFit`, `TableTennis`, `Badminton`, `Squash`) oraz dopasowaniem historycznych treningów po znormalizowanych nazwach definicji (`Locale.ROOT` z pełną obsługą polskich znaków UTF-8).
  - Checkbox **„Sport halowy”** z opisem w `WorkoutDefinitionEditScreen` (auto-podpowiedź wartości dla nowej definicji na podstawie `BaseType`, odpięcie automatycznego wymuszania `map` (GPS) przez sensory wysokości przy `isIndoor = true`) oraz tłumaczenia `DEF_INDOOR_SPORT` / `DEF_INDOOR_SPORT_DESC` we wszystkich 7 językach `MobileTexts`.
  - Pełna propagacja `isIndoor` odporna na rolling upgrade `0.6.0 <-> 0.7.0` i minifikację R8 (`@SerializedName("isIndoor")`): `/workout_definitions` (z ochroną lokalnego `isIndoor` przed zaległym payloadem bez tego pola w `WearSyncService`), `/db_workouts/<id>`, `/mobile_workout_summaries/<startTime>` (z `existing.isIndoor || incoming.isIndoor` w obu `WorkoutDao`), format eksportu `.SAE` oraz `PhoneActiveSessionStore`.
- Dedykowany **profil halowy barometru** w `ElevationProcessor` (`:mobile` i `:wear` 1:1), aktywowany wyłącznie dla `isIndoor && source == ElevationSource.BAROMETER`: `Median(3)`, szybkie `EMA (τ = 1.0 s)`, histereza `1.5 m` (`AppConstants.ELEVATION_THRESHOLD_INDOOR_BAROMETER`), asymetryczny limit prędkości pionowej (`+3.0 m/s` w górę / `-6.0 m/s` w dół) i wyłączone bramkowanie postoju — z zachowaniem **100% niezmienionego algorytmu outdoor (`3.0 m`) i GPS-only (`5.0 m`)**.
- **Fallback barometru bez fixu GPS** w `AltitudeManager` (`:wear` i `:mobile` 1:1): natychmiastowe kotwiczenie wysokości względnej od `0.0 m` (lub ostatniej znanej wysokości po crash recovery), pełny early-return w `setGpsAltitude()` (blokujący skoki wysokości GPS i kompensację dryftu GPS w trybie względnym), wyłączenie kalibracyjnego GPS oraz wymogu `ACCESS_FINE_LOCATION` w `WorkoutHardwarePlanner`, `WorkoutPermissionManager` i `PhoneSensorCapabilityResolver` dla sportów halowych bez mapy/trasy GPS, a także rozdzielenie `useBarometerForAltitude` w `:mobile` chroniące treningi pressure-only.
- Jednorazowa, bezpieczna **migracja historycznych treningów halowych v2** (`TARGET_MIGRATION_VERSION = 2` w `ElevationMigrationManager` `:mobile` i `WearElevationMigrationManager` `:wear`): filtrowanie kandydatów `isIndoor = 1` przed utworzeniem kopii zapasowej `pre_migration_v2.json` dla aktualizacji `v1 -> v2`, przeliczenie obu profili w ścieżce `v0 -> v2`, weryfikacja spójności po zapisie i atomowy rollback 1:1.
- Nowe i rozszerzone testy jednostkowe, Room i Compose UI (`DatabaseMigration27To28Test`, `DatabaseMigration25To26Test`, `WorkoutDefinitionEditScreenUiTest`, rozszerzone `ElevationProcessorTest`, `AltitudeManagerTest`, `ElevationMigrationManagerTest`, `WearElevationMigrationManagerTest`, `ElevationAndRecalculationTest`, `PhoneWorkoutTest`, `WorkoutSensorActivationTest`, `OrphanedWorkoutRecoveryTest`, `WearPhoneSyncProtocolTest`, `MobileSummarySyncTest`, `GsonSerializationRoundTripTest` — `284/284` zielonych: `207` `:mobile`, `77` `:wear`).

### Zmieniono
- Podniesiono wersję aplikacji w `gradle.properties` do `0.7.0` (`APP_BASE_VERSION_CODE=8`: `:mobile = 10008`, `:wear = 20008`).

### Naprawiono
- Zerowanie sumy przewyższeń (`totalAscent` / `totalDescent = 0`) podczas krótkich, kilkusekundowych wstawek boulderowych (~`2–3 m` wysokości i szybkie odpadnięcia od ściany) oraz degradację batchowego `inferSourceFromPoints(points, isIndoor)` do progu GPS (`5.0 m`) w sesjach halowych bez zapisanej kolumny `pressure`.
- Wyciek wysokości z GPS przy `isIndoor = true` i braku sprzętowego barometru (`elevationSource = NONE` w `WorkoutService` i `PhoneWorkoutService`) oraz kosmetyczne wyświetlanie `"-0 m"` dla wysokości z zakresu `(-0.5, 0.0)` w `LiveMetricsCodec`, `DynamicWorkoutScreen` i `PhoneWorkoutLogger`.

## [0.6.0] - 2026-12-30

### Dodano
- Wspólny deterministyczny procesor serii wykresów `ChartSeriesProcessor` oraz `RawValueChartEntry` (`:mobile`): wygładzanie krzywych średnią kroczącą z 5 ostatnich wyników (trailing SMA-5) dla metryk chwilowych (`bpm`, `kalorie_min`, `kroki_min`, `wysokosc`, `predkosc`, `predkosc_kroki`, `pressure`, `avg_step_length_over_time`) przy jednoczesnym zachowaniu dokładnej, surowej wartości pomiaru w tooltipie (także po downsamplingu LTTB do 500 pkt i podczas animacji Vico `withY`). Serie kumulatywne oraz sumy dzienne w `OverallStatsScreen` pozostają bez wygładzania.
- Wyrównanie wspólnej siatki osi X (`ChartSeriesProcessor.buildCompareSeries`) i dwukolorowy resolver tooltipu (`resolveCompareTooltipRows`) dla ekranu porównania dwóch aktywności (`ActivityCompareScreen`), dzięki czemu tooltip zawsze wyświetla dokładne surowe wartości obu porównywanych treningów w przypisanych kolorach (niebieski / pomarańczowy), również dla długich treningów `> 500` pkt oraz z czytelnym `--` gdy jedna sesja zakończyła się wcześniej lub miała lukę odczytu.
- Blokada poziomego przesuwania wykresów prawo-lewo w domyślnym widoku (`zoom = 1x`) na wszystkich 3 ekranach z wykresami (`ActivityDetailScreen`, `ActivityCompareScreen`, `OverallStatsScreen`): funkcja `computeLockedDefaultSpacingDp` uwzględniająca `fontScale`, rezerwę osi Y i `addExtremeLabelPadding` z Vico `HorizontalAxis`, `getXStep = { 1f }` oraz dokładne metadane `ChartSeriesMeta(xSpan, pointCount)` / `chartDaySpan` — płynne przesuwanie palcem po tooltipie bez dryfu wykresu oraz natychmiastowe odblokowanie przewijania poziomego po `pinch-to-zoom > 1x`.
- Pełna obsługa obrotu ekranu (`Portrait` <-> `Landscape`) oraz zmiany szerokości okna / zakresu danych na ekranach wykresów: reset stanu zoom/scroll przez `key(orientation, maxWidth, effectiveSteps)`, responsywna wysokość wykresu w poziomie (`180.dp` / `220.dp`) oraz zachowanie stanu sekcji/mapy w `rememberSaveable`.
- Nowe testy jednostkowe i Compose UI (`ChartSeriesProcessorAndLayoutTest`, `CommonChartSectionUiTest`, rozszerzone `DownsamplingLttbTest` i `SessionRepositoryTest` — `259/259` zielonych: `193` `:mobile`, `66` `:wear`).

### Zmieniono
- Podniesiono wersję aplikacji w `gradle.properties` do `0.6.0` (`APP_BASE_VERSION_CODE=7`: `:mobile = 10007`, `:wear = 20007`).
- Ujednolicono formatowanie liczb w osiach i tooltipach wykresów (`#,##0.##` / `#,##0.#` z wiodącym zerem dla wartości `< 1`, np. `0.78 m`) oraz przywrócono adaptacyjne rozmieszczanie etykiet dat w `OverallStatsScreen`.

### Naprawiono
- Usunięto podwójne wygładzanie w `SessionRepository` (`SMA-60` dla `kalorie_min` i `SMA-3` dla `avg_step_length_over_time`), które wcześniej nadpisywało surowe pomiary przekazywane do tooltipu.
- Naprawiono wyświetlanie 1-punktowych serii sensorów (przekazywanie `pointCountOverride` i bezpieczny zakres osi X przy `minX == maxX`) oraz wyeliminowano generowanie pustych kontenerów wykresów dla serii z samymi wartościami `null` w `ActivityCompareScreen`.

## [0.5.0] - 2026-12-30

### Dodano
- Tryb startu i pełnej rejestracji aktywności bezpośrednio z telefonu (bez podłączonego zegarka) pod flagą `feature.phone_workout.enabled=true`:
  - Uprawnienia Android 14/15 (`targetSdk=35`): `ACTIVITY_RECOGNITION`, `FOREGROUND_SERVICE_HEALTH`, `WAKE_LOCK` oraz niezależny `PhoneWorkoutService` (`foregroundServiceType="location|health"`) z dynamicznym wyliczaniem dozwolonej maski FGS (`resolveForegroundServiceType`) bez ryzyka `SecurityException`.
  - Warstwa sensorów i obliczeń telefonu: `PhoneSensorCapabilities` / `PhoneSensorCapabilityResolver` (GPS, barometr z fallbackiem na wysokość GPS, krokomierz z degradacją przy braku sensora lub uprawnienia), współdzielony z `GpxImporter` kalkulator kalorii `PhoneCalorieEstimator` (model MET z korektą prędkości oraz spadkiem do spoczynkowego `1.5 MET` na postoju na podstawie 20-sekundowego okna chwilowej kadencji), buforowany logger 1 Hz `PhoneWorkoutLogger` (z `ElevationProcessor` i 3 s kubełkami `live_metric_samples`), `PhoneActiveSessionStore` (checkpointy DataStore i crash recovery w `PhoneWorkoutSessionController` oraz 10 h `PARTIAL_WAKE_LOCK`).
  - Przełącznik `Zegarek | Telefon` w arkuszu wyboru sportu (`+`) na `HomeScreen` (domyślnie `Zegarek` gdy zegarek połączony, automatyczne przełączenie na `Telefon` gdy zegarek offline), podgląd dostępnych czujników telefonu, baner aktywnej sesji telefonu oraz blokada równoległego startu sesji telefon + zegarek.
  - Obsługa trybu `LiveSessionSource.PHONE` w `LiveTrackingViewModel` i `LiveTrackingScreen`: lokalne Pauza/Wznów/Stop (z wyrejestrowaniem sensorów w pauzie), ukrycie czerwonej pigułki tętna HR na mapie oraz pustego wykresu HR w `LiveChartCatalog`, nieblokujące banery `Permission Denied` (GPS i Aktywność fizyczna z odświeżaniem uprawnień po powrocie z Ustawień) oraz automatyczne przejście do `ActivityDetailScreen` po zakończeniu treningu.
- Jednokierunkowa synchronizacja lekkich podsumowań treningów `:mobile -> :wear` (`/mobile_workout_summaries/<startTime>` bez `workout_points`): `MobileWorkoutSummarySyncManager` z dedykowaną kolejką DataStore wyłącznie dla treningów nagranych na telefonie, obsługa w `WearSyncService` + `wear/src/main/AndroidManifest.xml`, deduplikacja w `wear/.../WorkoutDao.upsertMobileSummaryWorkout` z inwariantem anty-pętlowym (`isSynced = true, isFinished = true`) oraz zachowaniem pól lokalnych, reaktywne statystyki `StatisticsViewModel` i automatyczne odświeżanie komplikacji `MainComplicationService`.
- Komplet 13 nowych kluczy tłumaczeń trybu treningu na telefonie we wszystkich 7 językach `MobileTexts` (`PL`, `EN`, `DE`, `ES`, `FR`, `IT`, `PT`).
- Nowe testy jednostkowe i integracyjne: `PhoneWorkoutTest` (`:mobile`) oraz `MobileSummarySyncTest` (`:wear`), a także rozszerzone testy w `FeatureFlagGatingTest` i `MobileLocalizationConsistencyTest` (`247/247` zielonych: `181` `:mobile`, `66` `:wear`).

### Zmieniono
- Podniesiono wersję aplikacji w `gradle.properties` do `0.5.0` (`APP_BASE_VERSION_CODE=6`: `:mobile = 10006`, `:wear = 20006`).
- Wydzielono tabelę bazowych MET i przeliczanie kalorii w `GpxImporter` do współdzielonego `PhoneCalorieEstimator`.

## [0.4.1] - 2026-12-30

### Dodano
- Deterministyczny silnik filtracji wysokości `ElevationProcessor` w `:wear` i `:mobile`: filtr medianowy (okno 5 próbek), 3-próbkowy warmup punktu odniesienia, limit prędkości pionowej zakotwiczony na poprzedniej medianie (`2.5 m/s`; `5.0 m/s` dla `Skiing`/`Snowboarding`), czasowa EMA zależna od `dt` (`τ = 4.4814 s`, `α = 0.20` przy 1 Hz), kierunkowa histereza (`FLAT`/`ASCENDING`/`DESCENDING`, próg `3.0 m` dla barometru i `5.0 m` dla samego GPS) oraz bramkowanie postoju z 10 s re-anchorem dryftu pogodowego (wyłączone dla sportów pionowych: `StairClimbing`, `StairClimbingMachine`, `RockClimbing`, `Bouldering`).
- Przebudowany `AltitudeManager` (`:wear` i `:mobile`): kalibracja offsetu barometru dopiero po 3 stabilnych fixach GPS (`verticalAccuracyMeters <= 15 m`), preferencja `Location.mslAltitudeMeters` na API 34+, blokada spójności układu odniesienia (MSL vs WGS84 bez skoków geoidy), odrzucanie nieprawidłowych `verticalAccuracyMeters <= 0f / NaN`, fallback po 5 fixach w kanionie miejskim z zachowaniem wcześniejszych precyzyjnych próbek, podsekundowa mediana(5) ciśnienia z czyszczeniem na granicy pauzy, powolna kompensacja dryftu pogodowego (`<= 0.02 m`/fix przy dokładności `<= 10 m`) oraz automatyczny fallback na wysokość GPS (`<= 35 m`) przy braku barometru.
- Jednorazowa, automatyczna migracja przewyższeń dla wszystkich zapisanych historycznych aktywności przy starcie po aktualizacji (`ElevationMigrationManager` w `:mobile` oraz `WearElevationMigrationManager` w `:wear`, zastępująca ręczny przycisk z niezmergowanego `0.4.0`): strumieniowa kopia zapasowa w `filesDir/elevation_migration_backup/` przed pierwszą zmianą (z obsługą `NaN`/`Infinity`), celowany 4-kolumnowy SQL `UPDATE` bez nadpisywania flag synchronizacji (`isSynced`, `hc_session_id`, `isExportedToStrava`) i bez osieroconych punktów, rygorystyczna weryfikacja spójności po ponownym odczycie z Room (w tym początkowych punktów `altitude == null` oraz `workout_laps`), atomowy rollback 1:1 w razie problemu oraz trwały dialog na `HomeScreen` z listą konkretnych nieprzeliczonych aktywności (w 7 językach `MobileTexts`).
- Nowe i rozszerzone testy jednostkowe/integracyjne: `ElevationProcessorTest`, `AltitudeManagerTest`, `ElevationMigrationManagerTest`, `WearElevationMigrationManagerTest`, `ElevationAndRecalculationTest`, `HomeViewModelTest`, `WorkoutMathTest`, `OrphanedWorkoutRecoveryTest` i `MobileLocalizationConsistencyTest` (`232/232` zielonych: `168` `:mobile`, `64` `:wear`).

### Zmieniono
- Podniesiono wersję aplikacji w `gradle.properties` do `0.4.1` (`APP_BASE_VERSION_CODE=5`: `:mobile = 10005`, `:wear = 20005`, z pominięciem niezmergowanego `0.4.0` / `4` dla zachowania monotoniczności kodów wersji).
- Ujednolicono obliczanie przewyższeń we wszystkich ścieżkach aplikacji przez `ElevationProcessor`: `WorkoutService`, `WorkoutLogger`, `WorkoutMath`, `OrphanedWorkoutRecoveryManager` (`:wear`) oraz `SessionRepository`, `GpxImporter` i `WorkoutRepository.trimWorkout` (`:mobile`); podniesiono progi histerezy w `AppConstants` (`ELEVATION_THRESHOLD_BAROMETER = 3.0`, `ELEVATION_THRESHOLD_GPS = 5.0`).
- Zaktualizowano [agents.md](agents.md) o zasadę usuwania lokalnych instalatorów z `/releases/` natychmiast po zweryfikowanym wgraniu wszystkich 4 APK na Dysk Google (`SportApp_Wersje`), oraz zapisano plany prac w `ELEVATION_AND_PHONE_WORKOUT_PLAN.md` i `TODO.md` (w tym 4-tygodniowy checkpoint empiryczny przewyższeń ~`2027-01-27` oraz 2 nowe zadania usprawnień wykresów).

### Naprawiono
- Zawyżone sumy podejść i zejść (`totalAscent`/`totalDescent`) na trasach z szumem barometru, podmuchami wiatru oraz podczas postoju.
- `WorkoutService` / `WorkoutLogger`: zachowanie granic pauzy/wznowienia w `performSave()`, synchronizacja `elevationLock`, brak fałszywego postoju po zakończeniu kalibracyjnego GPS oraz poprawne zapisywanie `minAltitude`.
- `GpxImporter`: przypisywanie właściwego `baseType = definition.baseType` do zaimportowanego `WorkoutEntity` oraz uwzględnianie rzeczywistego `dt` nad lukami bez wysokości.

## [0.3.0] - 2026-12-29

### Dodano
- Backfill historii metryk na żywo `/live_metrics_backfill` (`:wear` + `:mobile`, Faza 2): przy powrocie na `LiveTrackingScreen` (`ON_START`), późnym wejściu w trakcie treningu oraz po zaniku sygnału BT (`> 15 s`) zegarek jednorazowo wysyła kompaktowy, kolumnowy pakiet historii (kubełki 3 s, max `300` próbek, `< 32 KB` dla 4 h × 12 sensorów), a telefon scala go bez nadpisywania próbek live (`OnConflictStrategy.IGNORE`) w `live_metric_samples` z adaptacyjnym progiem luki `hasTimeGaps` — zero dodatkowego zużycia baterii przy zgaszonym ekranie.
- Skrypt `scripts/verify_device_baseline.ps1` (`Snapshot` / `Verify` / `CleanCheck`) weryfikujący czystość i zgodność baz SQLite (`workout_definitions`, `workouts`, `live_metric_samples`) na obu urządzeniach przed i po testach fizycznych.
- Testy regresyjne `LiveMetricsBackfillCodecTest`, `WorkoutDefinitionListScreenUiTest` oraz rozszerzone testy w `LiveTrackingViewModelTest`, `LiveChartSeriesBuilderTest`, `WorkoutDefinitionViewModelTest` i `GsonSerializationRoundTripTest` (`198/198`).

### Zmieniono
- Podniesiono wersję aplikacji w `gradle.properties` do `0.3.0` (`APP_BASE_VERSION_CODE=3`: `:mobile = 10003`, `:wear = 20003`).
- Ustabilizowano CI na GitHub Actions: mirror Google Maven Central dla Robolectric w `:mobile` i `:wear`, cache `~/.m2/repository/org/robolectric`, ujednolicenie na JDK 21 (`actions/setup-java@v5`, `gradle/actions/setup-gradle@v4`), pełny `testLogging` w `:wear`, usunięcie `|| true` w `android_tests.yml` oraz usunięcie nieużywanego duplikatu `android.yml`.
- Dodano w `agents.md` zasadę automatycznego wypuszczania kolejnej wersji SemVer po każdym mergu zmian aplikacji do `master` (bez dodatkowego pytania użytkownika) oraz obowiązkową bramkę DB `verify_device_baseline.ps1`.

### Naprawiono
- `WorkoutDefinitionListScreen`: dodano `bottom = 88.dp` w `contentPadding` listy `LazyColumn`, dzięki czemu przycisk FAB `+` nie zasłania już ikony `Usuń definicję` ostatniego sportu na liście.

## [0.2.0] - 2026-12-29

### Dodano
- Wykresy na żywo podczas aktywności w `:mobile` (MVP Opcja 1A): tabela Room v27 `live_metric_samples` (`MIGRATION_26_27`, klucz złożony `(sessionStartTime, elapsedBucket)`), flaga `feature.live_charts.enabled`, ikona przełączania `Wykresy/Trening` w `TopAppBar.actions` z czasem trwania jako podtytułem oraz warunkowym `HorizontalPager` (ochrona gestów `GoogleMap` i `Lock Overlay`), współdzielona konfiguracja wykresów z `ActivityDetailSettingsManager` z filtrem `Kluczowe | Wszystkie`, statyczne pasy stref tętna `Z0–Z5`, `LttbDownsampler` (max 200 pkt), stany `0/1/2+`, banery `PAUZA` / brak sygnału BT (`> 15 s`) / luka czasowa oraz 9 nowych kluczy w 7 językach `MobileTexts`.
- Wyłączenie animacji `diffAnimationSpec` i `runInitialAnimation` na wykresach live w Vico (`LiveChartsSection`), elipsowanie `TextOverflow.Ellipsis` tytułu w `TopAppBar` oraz minimalny zakres `maxY >= 4f` dla wykresów całkowitoliczbowych.

### Zmieniono
- Podniesiono wersję aplikacji w `gradle.properties` do `0.2.0` (`APP_BASE_VERSION_CODE=2`: `:mobile = 10002`, `:wear = 20002`).

## [0.1.0] - 2026-12-27

### Dodano
- Wyświetlanie aktualnego numeru wersji aplikacji (`Wersja 0.1.0`) na ekranie Ustawień w `:mobile` (bezpośrednio pod logotypami MRF i eMeReF) oraz w `:wear` (na końcu listy ustawień) we wszystkich 7 obsługiwanych językach (`PL`, `EN`, `DE`, `ES`, `FR`, `IT`, `PT`).
- Konfiguracja `signingConfigs.release` w `:mobile` i `:wear` odczytywana z `local.properties` lub zmiennych środowiskowych (klucz podpisujący przechowywany poza repozytorium Git).
- Zadania Gradle `exportDebugInstallers`, `exportReleaseInstallers` i `exportAllInstallers` generujące instalatory `SportApp_<Debug/Release>_<Wersja>_<Mobile/Wear>.apk` w ignorowanym przez Git katalogu `/releases/`.
- Zasady wersjonowania SemVer, monotonicznego `APP_BASE_VERSION_CODE`, prowadzenia `CHANGELOG.md` oraz archiwizacji instalatorów na Dysku Google (`SportApp_Wersje`) w `agents.md`.
- Automatyczne testy spójności tłumaczeń (`MobileLocalizationConsistencyTest`, `WearLocalizationConsistencyTest`) oraz nowe testy jednostkowe, Robolectric i `androidTest` (`LiveTrackingServiceTest`, `WorkoutDefinitionViewModelTest`, `FilterDialogUiTest`, `PermissionDeniedScreenTest`).

### Zmieniono
- Ustawiono bazową wersję aplikacji w `gradle.properties` na `0.1.0` (`APP_BASE_VERSION_CODE=1`: `:mobile = 10001`, `:wear = 20001`).
- Podniesiono `espresso-core` z `3.6.1` do `3.7.0` dla pełnej kompatybilności testów instrumentowanych z Android 17 (API 37).
- Przeprowadzono kontekstowy audyt i korektę tłumaczeń w 14 plikach `TextsMobile*.kt` i `TextsWear*.kt` (PL, EN, DE, ES, FR, IT, PT).
- Poszerzono kolumny tabeli `ActivityListScreen` (`Kalorie`, `Dystans (GPS)`, `Dystans (kroki)`) oraz poprawiono odstępy i elipsowanie stopki `FilterDialog` (krótsze `DE`: `"Leeren"`).

### Naprawiono
- `BUG-6`: bezpieczne zatrzymywanie `LiveTrackingService` bez crasha `SecurityException` / `IllegalStateException` przy braku uprawnień lokalizacji lub restarcie z `null` intentem (`START_NOT_STICKY`).
- `BUG-7`: zachowywanie `isDefault`, `sortOrder` i `displayOrder` podczas edycji definicji sportu.
- `BUG-2`: usunięcie zdublowanego przycisku resetu oraz przypięty nagłówek i stopka w `FilterDialog`.
- `BUG-5`: natychmiastowe anulowanie subskrypcji `/subscribe_live` po zakończeniu sesji i wznawianie jej dla kolejnej aktywnej sesji bez opuszczania `LiveTrackingScreen` (`DIFF-03`, `DIFF-04`).
- `BUG-4`, `OBS-3`, `OBS-5`: szerokość kolumny `Czas trwania`, usunięcie zduplikowanego opisu `Tętno maksymalne`, kontrast pigułki HR w Dark Mode oraz usunięcie zdublowanej jednostki `Tętno (bpm) (bpm)` w `ActivityTrimScreen`.
- `BUG-1`: naprawa uruchamiania `androidTest` na API 37 (`espresso-core:3.7.0`) oraz wybudzania ekranu w `PermissionDeniedScreenTest` na Wear OS.
- `DIFF-06`, `DIFF-08`: deterministyczna elizja francuskich miesięcy (`d'avril`, `d'août`, `d'octobre`), zgodność rodzaju `COLOR_CUSTOM = "Personalizada"` w PT oraz pełne etykiety `PERM_CONTINUE_WITHOUT` w PL (`"Kontynuuj mimo to"`) i EN (`"Continue anyway"`).
