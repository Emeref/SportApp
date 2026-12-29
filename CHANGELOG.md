# Changelog — SportApp

Wszystkie istotne zmiany w aplikacji SportApp (`:mobile` i `:wear`) są dokumentowane w tym pliku zgodnie z konwencją [Keep a Changelog](https://keepachangelog.com/pl/1.1.0/) i zasadami [Semantic Versioning](https://semver.org/lang/pl/).

## [Unreleased]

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
