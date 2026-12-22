# Strategia Testów i Raport Regresji — SportApp

**Branch**: `poprawki-audyt`  
**Data weryfikacji**: 2026-12-21  
**Polecenie weryfikacji**: `.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease`  
**Wynik końcowy**: `BUILD SUCCESSFUL` (**136 / 136** testów jednostkowych i Robolectric zielonych, **0** błędów, **0** pominiętych; zbudowane APK `Debug` oraz zminifikowane `Release` R8 dla `:mobile` i `:wear`).

---

## 1. Architektura i piramida testów

Projekt składa się z dwóch niezależnych aplikacji Android/Wear OS: `:mobile` (telefon, Android 8–15, `targetSdk = 35`) oraz `:wear` (zegarek Wear OS, `minSdk = 30`, `targetSdk = 35`). Strategia testów dobiera techniki adekwatne do ryzyka architektury:

| Warstwa | Narzędzia | Zakres odpowiedzialności |
| :--- | :--- | :--- |
| **Testy jednostkowe logiki** | JUnit 4, MockK, Turbine, Coroutines Test | Matematyka treningowa, okna przesuwne `O(N)`, LTTB i Douglas-Peucker, filtry i sortowanie, protokoły synchronizacji, flagi funkcji, BVA 3-wartościowe, tablice decyzyjne |
| **Testy integracyjne Room & migracji** | Room in-memory + Robolectric (SDK 34) | Indeksy SQLite (`EXPLAIN QUERY PLAN`), migracje (`wear 24 -> 25`, `mobile 25 -> 26`), atomowe transakcje (`trimWorkoutWithLaps`, zmiana nazwy sportu), agregacja `PeriodStatsAggregate` |
| **Testy UI Compose & bezpieczeństwa** | Compose UI Test (Robolectric), Shadows | Bramkowanie 12 feature flag w UI, walidacja importów GPX/SAE (limity rozmiaru/punktów, blokada DOCTYPE), AES-GCM + CSRF state Stravy, uprawnienia runtime Wear OS |
| **Weryfikacja Release / R8** | `assembleRelease`, `lintVitalRelease`, `mapping.txt` | Potwierdzenie minifikacji, shrinkowania zasobów, zachowania nazw encji Room i DTO Gson (`@Keep` / `proguard-rules.pro`) |
| **Checklista sprzętowa `T1–T4`** | Fizyczny telefon Android + zegarek Wear OS | Odporność na rozładowanie baterii, łączność BT/Data Layer, Live Tracking na żywo, uprawnienia systemowe, Ambient Mode i korona (Rotary) |

---

## 2. Macierz pokrycia wymagań biznesowych (`B1–B7`)

| ID | Wymaganie biznesowe | Zaimplementowane zabezpieczenia | Automatyczne testy dowodowe |
| :--- | :--- | :--- | :--- |
| **B1** | Dowolne sporty z dowolnym zestawem danych (także bez GPS) | Udostępnienie sportów bez GPS w menu `+` na `HomeScreen`, selektywne rejestrowanie HR/kroków/barometru/GPS (`WorkoutHardwarePlanner`), wyłączanie GPS po kalibracji barometru, atomowa migracja zmiany nazwy sportu w Room/DataStore/Wear | [HomeViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/home/HomeViewModelTest.kt), [WorkoutSensorActivationTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/presentation/workout/WorkoutSensorActivationTest.kt), [WorkoutTrimAndLapIntegrityTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/WorkoutTrimAndLapIntegrityTest.kt), [WearPermissionDeniedUiTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/presentation/permissions/WearPermissionDeniedUiTest.kt) |
| **B2** | Dowolna kolejność wyświetlania danych; brak mapy na zegarku; mapa ~75% na telefonie | Brak zależności Maps w `:wear`; etykieta `DEF_MAP_PHONE_ONLY_NOTE` w kreatorze sportu; `HorizontalPager` (max 4 widgety/strona) w dolnym pasku `weight(1f)` pod mapą `weight(3f)` na `LiveTrackingScreen` | [LiveTrackingViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModelTest.kt), [HomeViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/home/HomeViewModelTest.kt) |
| **B3** | Dowolne filtrowanie po sportach, datach i metrykach | Reaktywne filtry zakresowe i walidacja (`FilterDialog`), ochrona zaznaczeń przed usunięciem ukrytych treningów, reset filtra dat w `OverallStatsScreen` | [ActivityListViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/activities/ActivityListViewModelTest.kt), [HomeViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/home/HomeViewModelTest.kt), [OverallStatsViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/stats/OverallStatsViewModelTest.kt) |
| **B4** | Niezawodne łączenie telefonu z zegarkiem Wear OS | Wykrywanie osiągalnych węzłów przez `CapabilityClient` (`WearNodeResolver`, `PhoneNodeResolver`, `wear.xml` z `tools:keep`) | [WearPhoneSyncProtocolTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/WearPhoneSyncProtocolTest.kt) |
| **B5** | Widoczność offline i bezstratny sync po ponownym połączeniu | Strumieniowanie JSON (`JsonWriter`/`JsonReader` + `Asset.createFromFd`), dwufazowy `/workout_sync_ack`, nie-kaskadowy upsert zachowujący `workout_laps` i flagi eksportu, usuwanie po `(startTime, activityName)` | [WearPhoneSyncProtocolTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/WearPhoneSyncProtocolTest.kt), [WearSyncAckAndDeleteTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/presentation/workout/WearSyncAckAndDeleteTest.kt) |
| **B6** | Energooszczędne przesyłanie danych na żywo i sterowanie zdalne | `DataClient` (`/workout_data`) wyłącznie na `START`/`PAUSE`/`RESUME`/`STOP`; `MessageClient` (`/subscribe_live` -> `/live_metrics` co `3 s` + jednorazowy `/live_trace_backfill`, TTL `60 s`); zdalne `/pause_resume_activity` i `/stop_activity`; atomowe `drainPendingBackfill` + ponawianie per węzeł | [WorkoutSensorActivationTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/presentation/workout/WorkoutSensorActivationTest.kt), [LiveTrackingViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModelTest.kt) |
| **B7** | Odporność na koniec baterii zegarka i telefonu | Checkpoint co `15 s`, `batteryReceiver` (`5–4%` checkpoint, `<= 3%` kontrolowany stop bez ładowarki), `ActiveWorkoutSessionStore`, `OrphanedWorkoutRecoveryManager` (30-min okno wznowienia pauzy, czyszczenie pustych `0 pt / 0 s`, przeliczenie statystyk + sync) | [OrphanedWorkoutRecoveryTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/presentation/workout/OrphanedWorkoutRecoveryTest.kt) |

### Pokrycie poprzeczne (Bezpieczeństwo, Feature Flagi, Wydajność, R8)

| Obszar | Testy dowodowe |
| :--- | :--- |
| **Bezpieczeństwo (`SEC-01..08`) & Play Billing** | [BillingAndSecurityTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/security/BillingAndSecurityTest.kt), [FileProviderExportTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/export/FileProviderExportTest.kt) (AES-GCM, CSRF state, brak sekretów w kodzie, `FileNameSanitizer`, `FileProvider` `FILE_PROVIDER_PATHS` + XML `<cache-path name="export_cache" path="exports/" />`, `attachInfo` i blokada ścieżek spoza `exports/` — oraz testy `.gpx`/`.sae`/`.zip` na hostach POSIX, limity GPX/SAE + blokada DOCTYPE, niezależność `INAPP` vs `SUBS`, `debugUnlockAllTiers`) |
| **System 12 Feature Flag (w tym wygaszenie Stravy)** | [FeatureFlagGatingTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/config/FeatureFlagGatingTest.kt), [SettingsAndDetailFeatureFlagsUiTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/config/SettingsAndDetailFeatureFlagsUiTest.kt), [WearFeatureFlagGatingTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/config/WearFeatureFlagGatingTest.kt) |
| **Indeksy Room & agregacja SQL** | [DatabaseIndexMigrationTest.kt (mobile)](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/db/DatabaseIndexMigrationTest.kt), [DatabaseIndexMigrationTest.kt (wear)](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/data/db/DatabaseIndexMigrationTest.kt), [WorkoutRepositoryTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/WorkoutRepositoryTest.kt) |
| **Import/Eksport, `trimWorkout`, `LapManager >= 24h`** | [WorkoutTrimAndLapIntegrityTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/WorkoutTrimAndLapIntegrityTest.kt), [GpxAndHcImportTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/GpxAndHcImportTest.kt), [FitExporterTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/export/FitExporterTest.kt), [LapManagerTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/LapManagerTest.kt) |
| **Wydajność (LTTB, Douglas-Peucker, `O(N)` Best 1km)** | [DownsamplingLttbTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/stats/DownsamplingLttbTest.kt), [Best1kmSlidingWindowTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/stats/Best1kmSlidingWindowTest.kt) |
| **R8 / ProGuard & serializacja Gson round-trip** | [GsonSerializationRoundTripTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/GsonSerializationRoundTripTest.kt) + weryfikacja `mapping.txt` |

---

## 3. Wyniki finalnego przebiegu automatycznego

### Moduł `:mobile` — **100 / 100 PASSED** (0 błędów, 0 pominiętych)

| Zestaw testów | Testy | Błędy |
| :--- | ---: | ---: |
| `FeatureFlagGatingTest` | 12 | 0 |
| `SettingsAndDetailFeatureFlagsUiTest` | 8 | 0 |
| `LiveTrackingViewModelTest` | 10 | 0 |
| `ActivityListViewModelTest` | 7 | 0 |
| `BillingAndSecurityTest` | 7 | 0 |
| `WorkoutRepositoryTest` | 6 | 0 |
| `ActivityTrimViewModelTest` | 4 | 0 |
| `Best1kmSlidingWindowTest` | 4 | 0 |
| `DownsamplingLttbTest` | 4 | 0 |
| `HeartRateMathTest` | 4 | 0 |
| `HomeViewModelTest` | 4 | 0 |
| `LapManagerTest` | 4 | 0 |
| `WorkoutTrimAndLapIntegrityTest` | 4 | 0 |
| `FitExporterTest` | 3 | 0 |
| `GpxAndHcImportTest` | 3 | 0 |
| `WearPhoneSyncProtocolTest` | 3 | 0 |
| `FileProviderExportTest` | 2 | 0 |
| `GsonSerializationRoundTripTest` | 2 | 0 |
| `MobileSettingsIntegrationTest` | 2 | 0 |
| `OverallStatsViewModelTest` | 2 | 0 |
| `SessionRepositoryTest` | 2 | 0 |
| `ActivityDetailViewModelTest` | 1 | 0 |
| `DatabaseIndexMigrationTest` | 1 | 0 |
| `StravaSyncWorkerTest` | 1 | 0 |
| **RAZEM `:mobile`** | **100** | **0** |

### Moduł `:wear` — **36 / 36 PASSED** (0 błędów, 0 pominiętych)

| Zestaw testów | Testy | Błędy |
| :--- | ---: | ---: |
| `WorkoutSensorActivationTest` | 9 | 0 |
| `OrphanedWorkoutRecoveryTest` | 6 | 0 |
| `WorkoutMathTest` | 6 | 0 |
| `CalorieCalculatorTest` | 4 | 0 |
| `WearPermissionDeniedUiTest` | 3 | 0 |
| `DistanceCalculatorTest` | 2 | 0 |
| `DynamicWorkoutViewModelTest` | 2 | 0 |
| `WearSyncAckAndDeleteTest` | 2 | 0 |
| `DatabaseIndexMigrationTest` | 1 | 0 |
| `WearFeatureFlagGatingTest` | 1 | 0 |
| **RAZEM `:wear`** | **36** | **0** |

### Artefakty Debug i Release (R8 + `isShrinkResources`)

| Moduł | Debug APK | Release APK (unsigned, R8) | Redukcja |
| :--- | ---: | ---: | ---: |
| `:mobile` | 84,31 MB | **11,51 MB** | **-86,3%** |
| `:wear` | 75,32 MB | **8,87 MB** | **-88,2%** |

Potwierdzono w `mapping.txt` obu modułów, że klasy `WorkoutEntity`, `HealthData` oraz `LiveMetricsPayload` zachowały oryginalne, nieobfuskowane nazwy.

---

## 4. Checklista weryfikacji manualnej / sprzętowej (`T1–T4`)

> [!IMPORTANT]
> Poniższe scenariusze wymagają fizycznego telefonu Android z aplikacją `:mobile` oraz zegarka Wear OS z aplikacją `:wear`.

### T1 — Odporność na rozładowanie baterii i odzyskiwanie sesji (`B7`)
- [ ] **T1.1 (Checkpoint 15 s)**: Rozpocznij bieg GPS na zegarku, po 30–40 s wymuś zamknięcie procesu (`adb shell am force-stop com.example.sportapp`). Uruchom ponownie aplikację — zweryfikuj, że trening został zachowany w bazie z poprawnymi punktami i statystykami.
- [ ] **T1.2 (Okno wznowienia pauzy 30 min)**: Rozpocznij trening, zapauzuj go, wymuś restart procesu w ciągu `< 30 min` — zweryfikuj pojawienie się dialogu wznowienia/zakończenia; sprawdź gest swipe-w-prawo (dialog zamyka się poprawnie bez czarnego ekranu).
- [ ] **T1.3 (Krytyczny poziom baterii)**: Zasymuluj `5%` i `3%` bez ładowarki (`adb shell dumpsys battery set level 5` / `3`, pamiętaj o `reset` po teście) — potwierdź checkpoint przy `5%` oraz bezpieczne zakończenie i synchronizację przy `3%`.
- [ ] **T1.4 (Koniec baterii telefonu)**: W trakcie treningu wyłącz telefon, ukończ trening na zegarku, włącz telefon i otwórz aplikację — trening pojawia się w historii bez utraty danych.

### T2 — Offline sync i ponowne połączenie Watch ↔ Phone (`B4`, `B5`)
- [ ] **T2.1 (Sync po rozłączeniu)**: Włącz tryb samolotowy na zegarku, wykonaj krótki trening z odcinkami `autoLapDistance`, wyłącz tryb samolotowy — po naciśnięciu synchronizacji trening pojawia się na telefonie, a na zegarku oznacza się jako `isSynced = true` dopiero po otrzymaniu `/workout_sync_ack`.
- [ ] **T2.2 (Zachowanie okrążeń i flag eksportu)**: Po ponownym wysłaniu tego samego treningu sprawdź, że tabela `workout_laps` oraz status `hc_session_id` / `isExportedToStrava` na telefonie nie zostały skasowane.
- [ ] **T2.3 (Usuwanie między urządzeniami)**: Usuń zsynchronizowany trening na telefonie — po reconnect powinien zniknąć także na zegarku (dopasowanie `(startTime, activityName)`).
- [ ] **T2.4 (Zmiana nazwy sportu)**: Zmień nazwę sportu na telefonie — historyczne treningi w historii, filtrach i po synchronizacji na zegarku zachowują spójną nazwę.

### T3 — Energooszczędny Live Tracking, `HorizontalPager` i zdalne sterowanie (`B2`, `B6`)
- [ ] **T3.1 (Start z `+` na telefonie — sport GPS i indoor)**: Wystartuj z `+` bieg GPS oraz sport halowy (np. Siłownia bez GPS). Sport halowy nie uruchamia powiadomienia usługi lokalizacji telefonu ani nie pokazuje pustej mapy.
- [ ] **T3.2 (Otwarcie w trakcie treningu + backfill)**: Rozpocznij bieg na zegarku przy zablokowanym telefonie. Po 3–5 minutach otwórz `LiveTrackingScreen` — początek trasy powinien dociągnąć się z zegarka (`/live_trace_backfill`), a bieżące metryki odświeżać się co `~3 s`.
- [ ] **T3.3 (Uśpienie ekranu)**: Zminimalizuj `LiveTrackingScreen` / zgaś ekran telefonu — zegarek przestaje wysyłać `/live_metrics` po wygaśnięciu subskrypcji (`<= 60 s`), a baner na `HomeScreen` nie znika po `45 s`.
- [ ] **T3.4 (Proporcje mapy i paginacja 4 widgetów)**: Dla sportu z `> 4` widocznymi czujnikami zweryfikuj, że mapa zajmuje ~75% ekranu (`weight(3f)`), a dolny pasek (`weight(1f)`) umożliwia przewijanie w poziomie (`HorizontalPager`) po max 4 widgety na stronę z kropkowym wskaźnikiem stron.
- [ ] **T3.5 (Zdalne sterowanie)**: Przetestuj przyciski `Wstrzymaj` / `Wznów` oraz `Zakończ` (z dialogiem potwierdzenia) w górnym pasku `LiveTrackingScreen` — stan na zegarku zmienia się natychmiast.
- [ ] **T3.6 (GPS podczas pauzy)**: Włącz pauzę na zegarku — po `3 min` GPS zegarka powinien się wyłączyć, a po wznowieniu przywrócić dokładny fix bez skoku dystansu.

### T4 — Uprawnienia, Wear OS UX, lokalizacja i smoke test Release (`B1`, `SEC-08`)
- [ ] **T4.1 (Permission Denied na zegarku i telefonie)**: Odrzuć uprawnienie lokalizacji (`GPS`) — sport halowy (np. Siłownia z HR) nadal startuje bez błędu; bieg GPS wyświetla `PermissionDeniedScreen` z działającymi przyciskami *Nadaj uprawnienia*, *Ustawienia* i *Kontynuuj bez*. Na telefonie `LiveTrackingScreen` pokazuje czytelny baner bez crasha.
- [ ] **T4.2 (Rotary i Ambient Mode)**: Sprawdź przewijanie koroną fizyczną i przejście w `Ambient Mode` na `MainMenuScreen`, `ChooseSportScreen`, `WorkoutReadyScreen`, `DynamicWorkoutScreen`, `WorkoutSummaryScreen` i ekranach ustawień.
- [ ] **T4.3 (Lokalizacja 7 języków)**: Zmień język na `EN` / `DE` — zweryfikuj powiadomienie `WorkoutService`, kafelek `WorkoutTileService`, etykiety w `StatisticsScreen` oraz komplikację tarczy (`MainComplicationService` pokazuje rzeczywistą liczbę ukończonych treningów z 7 dni).
- [ ] **T4.4 (Smoke test zminifikowanego Release)**: Zainstaluj podpisane APK wygenerowane z `assembleRelease` (R8 włączone) na telefonie i zegarku; sprawdź uruchomienie, zapis treningu w Room, odczyt DataStore, synchronizację Watch ↔ Phone oraz eksport `.FIT` / `.GPX`.

---

## 5. Znane ograniczenia / zaległości poza zakresem Sekcji 1–7

- **Test instrumentowany `androidTest`**: [OverallStatsScreenTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/androidTest/java/com/example/sportapp/presentation/stats/OverallStatsScreenTest.kt) posiada nieaktualną (sprzed audytu) sygnaturę wywołania `OverallStatsContent(...)` (`onTypeSelected` zamiast `onTypeToggle`/`onToggleAllTypes`, brak `charts`, `chartMaxValues`, `activeIconTier`). W kolejnym etapie prac warto zaktualizować ten plik przed uruchomieniem `connectedDebugAndroidTest`.
- **Osobiste testy ręczne `T1–T4`**: powyższa checklista wymaga uruchomienia na fizycznych urządzeniach użytkownika.
- **Konfiguracja podpisu Release**: `assembleRelease` generuje niepodpisane APK (`*-release-unsigned.apk`); przed instalacją na urządzeniu należy skonfigurować `signingConfigs.release` z lokalnym keystore (poza repozytorium Git).
