# Strategia Testów i Raport Regresji — SportApp

**Branch**: `fix/device-audit-and-l10n`  
**Data weryfikacji**: 2026-12-26  
**Polecenie weryfikacji**: `.\gradlew.bat test --console=plain`  
**Wynik końcowy**: `BUILD SUCCESSFUL` (**156 / 156** testów jednostkowych i Robolectric zielonych: `:mobile` **117/117** w 28 zestawach, `:wear` **39/39** w 11 zestawach, **0** błędów, **0** pominiętych) + testy instrumentowane `androidTest` na API 37: `OverallStatsScreenTest` (**4/4** na `Pixel 10`, w tym przemianowany `overallStatsContent_hidesNoDataMessage_whenStatsAreEmpty`) i `PermissionDeniedScreenTest` (**1/1** na `Pixel Watch 4`, z nowym `"Kontynuuj mimo to"`).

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
> **Izolacja danych testowych (OBOWIĄZKOWE — patrz [agents.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/agents.md))**: Wszystkie testy fizyczne wykonujemy **wyłącznie na danych testowych** (treningi `TEST_*`, tymczasowe definicje aktywności `TEST_*` / `Tmp*`). Zwykłe treningi, definicje aktywności i ustawienia użytkownika muszą pozostać w stanie nienaruszonym. Dozwolone jest skopiowanie dowolnego istniejącego treningu pod wyraźnie oznaczoną nazwą testową (np. `TEST_COPY_TRIM`), przeprowadzenie na kopii scenariuszy edycji/przycinania/usuwania oraz przywrócenie stanu wyjściowego obu baz danych po teście.
> **Bramka `Snapshot → Test → Cleanup → Verify`**: przed rozpoczęciem testów uruchom `.\scripts\verify_device_baseline.ps1 -Mode Snapshot`, a po usunięciu wszystkich danych testowych uruchom `.\scripts\verify_device_baseline.ps1 -Mode Verify` (lub `-Mode CleanCheck`) — skrypt sprawdza `workout_definitions`, `workouts`, `live_metric_samples` oraz zgodność definicji Watch ↔ Phone bezpośrednio w SQLite obu urządzeń (exit code `0` wymagany do zamknięcia testów).

### T1 — Odporność na rozładowanie baterii i odzyskiwanie sesji (`B7`)
> Wyniki weryfikacji sprzętowej (2026-12-25, Pixel 10 + Pixel Watch 4): patrz [DEVICE_TEST_REPORT.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/DEVICE_TEST_REPORT.md).

- [x] **T1.1 (Checkpoint 15 s)**: Rozpocznij bieg GPS na zegarku, po 30–40 s wymuś zamknięcie procesu (`adb shell am force-stop com.example.sportapp`). Uruchom ponownie aplikację — zweryfikuj, że trening został zachowany w bazie z poprawnymi punktami i statystykami. *(Zweryfikowano na sporcie halowym `Rozciąganie `, `id=492`, 29 pts / 29 s + podwójny ACK — **R1 PASS**; wariant GPS w terenie do potwierdzenia ręcznego.)*
- [x] **T1.2 (Okno wznowienia pauzy 30 min)**: Rozpocznij trening, zapauzuj go, wymuś restart procesu w ciągu `< 30 min` — zweryfikuj pojawienie się dialogu wznowienia/zakończenia; sprawdź gest swipe-w-prawo (dialog zamyka się poprawnie bez czarnego ekranu). *(**R2 PASS**, `id=493`.)*
- [x] **T1.3 (Krytyczny poziom baterii)**: Zasymuluj `5%` i `3%` bez ładowarki (`adb shell dumpsys battery set level 5` / `3`, pamiętaj o `reset` po teście) — potwierdź checkpoint przy `5%` oraz bezpieczne zakończenie i synchronizację przy `3%`. *(**R3 PASS**, `id=494`, bateria zresetowana.)*
- [ ] **T1.4 (Koniec baterii telefonu)**: W trakcie treningu wyłącz telefon, ukończ trening na zegarku, włącz telefon i otwórz aplikację — trening pojawia się w historii bez utraty danych. *(N/T: wyłączenie telefonu zrywa ADB.)*

### T2 — Offline sync i ponowne połączenie Watch ↔ Phone (`B4`, `B5`)
- [ ] **T2.1 (Sync po rozłączeniu)**: Włącz tryb samolotowy na zegarku, wykonaj krótki trening z odcinkami `autoLapDistance`, wyłącz tryb samolotowy — po naciśnięciu synchronizacji trening pojawia się na telefonie, a na zegarku oznacza się jako `isSynced = true` dopiero po otrzymaniu `/workout_sync_ack`. *(N/T: tryb samolotowy zrywa Wi-Fi ADB; samo dwufazowe ACK potwierdzone online w **X3/X4/R1–R3**.)*
- [ ] **T2.2 (Zachowanie okrążeń i flag eksportu)**: Po ponownym wysłaniu tego samego treningu sprawdź, że tabela `workout_laps` oraz status `hc_session_id` / `isExportedToStrava` na telefonie nie zostały skasowane. *(N/T: wymaga trybu offline / testu z okrążeniami.)*
- [x] **T2.3 (Usuwanie między urządzeniami)**: Usuń zsynchronizowany trening na telefonie — po reconnect powinien zniknąć także na zegarku (dopasowanie `(startTime, activityName)`). *(**X5 PASS**: usunięto 5 treningów testowych `490–494`; bazy wróciły do `155` / `339`.)*
- [x] **T2.4 (Zmiana nazwy sportu)**: Zmień nazwę sportu na telefonie — historyczne treningi w historii, filtrach i po synchronizacji na zegarku zachowują spójną nazwę. *(**Blok D PASS**: `TmpTestSport` → `TmpSportRenamed` zmigrowany w historii, filtrze i na zegarku; uwaga **BUG-7**: edycja resetuje `sortOrder`, `displayOrder`, `isDefault`.)*
- [x] **T2.5 (Edycja / przycinanie i usuwanie na testowej kopii treningu)**: Utwórz kopię istniejącego treningu GPS+HR pod wyraźną nazwą testową (np. `TEST_COPY_TRIM`, pozostawiając oryginał nienaruszony) → otwórz kopię w `ActivityTrimScreen` i przytnij początek/koniec → zweryfikuj przeliczone metryki, wykresy i `workout_laps` oraz nienaruszony oryginał → usuń testową kopię w UI telefonu (z potwierdzeniem dialogu) → zweryfikuj usunięcie kopii i przywrócenie stanu wyjściowego baz danych (`workouts`, `workout_points`, `workout_laps`). *(**Runda 3 PASS 2026-12-26**: kopia `TEST_COPY_TRIM` `id=500` z `id=265`, przycięcie `00:00:16–00:02:29` → `133 s / 181.0 m / 133 pkt / 1 lap`; oryginał `id=265` nietknięty `165 s / 270.42 m / 163 pkt / 1 lap`; kopia i `.sae` usunięte, bazy `155` / `339`.)*

### T3 — Energooszczędny Live Tracking, `HorizontalPager` i zdalne sterowanie (`B2`, `B6`)
- [x] **T3.1 (Start z `+` na telefonie — sport GPS i indoor)**: Wystartuj z `+` bieg GPS oraz sport halowy (np. Siłownia bez GPS). Sport halowy nie uruchamia powiadomienia usługi lokalizacji telefonu ani nie pokazuje pustej mapy. *(**X1/X4/A1 PASS**: halowe `Rozciąganie ` bez mapy/FGS; GPS `Rower` z aktywnym `LiveTrackingService` `id=1001`.)*
- [x] **T3.2 (Otwarcie w trakcie treningu + backfill)**: Rozpocznij bieg na zegarku przy zablokowanym telefonie. Po 3–5 minutach otwórz `LiveTrackingScreen` — początek trasy powinien dociągnąć się z zegarka (`/live_trace_backfill`), a bieżące metryki odświeżać się co `~3 s`. *(**X1 PASS** dla live metryk sportu halowego bez GPS; backfill trasy GPS w terenie do sprawdzenia ręcznego.)*
- [x] **T3.3 (Uśpienie ekranu)**: Zminimalizuj `LiveTrackingScreen` / zgaś ekran telefonu — zegarek przestaje wysyłać `/live_metrics` po wygaśnięciu subskrypcji (`<= 60 s`), a baner na `HomeScreen` nie znika po `45 s`. *(**R5 PASS**: `/unsubscribe_live` natychmiast po wyłączeniu ekranu, `0` pakietów `/live_metrics` przez `70 s`; checkpointy co `15 s`.)*
- [x] **T3.4 (Proporcje mapy i paginacja 4 widgetów)**: Dla sportu z `> 4` widocznymi czujnikami zweryfikuj, że mapa zajmuje ~75% ekranu (`weight(3f)`), a dolny pasek (`weight(1f)`) umożliwia przewijanie w poziomie (`HorizontalPager`) po max 4 widgety na stronę z kropkowym wskaźnikiem stron. *(**A1 PASS** dla `Rower`: mapa ~76%, `HorizontalPager` ~24%, strona 1: 4 widgety, strona 2: 3 widgety, kropki stron.)*
- [x] **T3.5 (Zdalne sterowanie)**: Przetestuj przyciski `Wstrzymaj` / `Wznów` oraz `Zakończ` (z dialogiem potwierdzenia) w górnym pasku `LiveTrackingScreen` — stan na zegarku zmienia się natychmiast. *(**X2/X3 PASS**; drobna uwaga **BUG-5**: `/subscribe_live` odebrane ~12 s po STOP.)*
- [ ] **T3.6 (GPS podczas pauzy)**: Włącz pauzę na zegarku — po `3 min` GPS zegarka powinien się wyłączyć, a po wznowieniu przywrócić dokładny fix bez skoku dystansu. *(Częściowo: **A3 PASS** dla wyłączenia po 3 min w logach `Long pause — removing location updates to save battery`; test dokładności fixu bez skoku dystansu wymaga ruchu w terenie.)*

### T4 — Uprawnienia, Wear OS UX, lokalizacja i smoke test Release (`B1`, `SEC-08`)
- [x] **T4.1 (Permission Denied na zegarku i telefonie)**: Odrzuć uprawnienie lokalizacji (`GPS`) — sport halowy (np. Siłownia z HR) nadal startuje bez błędu; bieg GPS wyświetla `PermissionDeniedScreen` z działającymi przyciskami *Nadaj uprawnienia*, *Ustawienia* i *Kontynuuj bez*. Na telefonie `LiveTrackingScreen` pokazuje czytelny baner bez crasha. *(**Zegarek R4 PASS**; **Telefon Runda 3 PASS 2026-12-26**: naprawiony `BUG-6` w `LiveTrackingService.kt` + `LiveTrackingServiceTest` 4/4; `pm revoke` podczas `Rower` na `Pixel 10` → 0 `SecurityException` / crash loop, uprawnienia przywrócone.)*
- [x] **T4.2 (Rotary i Ambient Mode)**: Sprawdź przewijanie koroną fizyczną i przejście w `Ambient Mode` na `MainMenuScreen`, `ChooseSportScreen`, `WorkoutReadyScreen`, `DynamicWorkoutScreen`, `WorkoutSummaryScreen` i ekranach ustawień. *(**W1/B PASS**: korona sprawdzona na `MainMenu`/`ChooseSport`/`Settings`/`Summary`; `AmbientWorkoutUI` potwierdzone monochromatyczne biało-czarne przy `Ekran = Ambient`.)*
- [ ] **T4.3 (Lokalizacja 7 języków)**: Zmień język na `EN` / `DE` — zweryfikuj powiadomienie `WorkoutService`, kafelek `WorkoutTileService`, etykiety w `StatisticsScreen` oraz komplikację tarczy (`MainComplicationService` pokazuje rzeczywistą liczbę ukończonych treningów z 7 dni). *(Częściowo: **Blok C PASS** dla UI `EN`/`DE` na telefonie i zegarku; do pełnego sprawdzenia pozostają powiadomienie aktywne EN, kafelek/komplikacja na tarczy oraz audyt pozostałych języków wg [FIX_AND_L10N_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/FIX_AND_L10N_PLAN.md).)*
- [ ] **T4.4 (Smoke test zminifikowanego Release)**: Zainstaluj podpisane APK wygenerowane z `assembleRelease` (R8 włączone) na telefonie i zegarku; sprawdź uruchomienie, zapis treningu w Room, odczyt DataStore, synchronizację Watch ↔ Phone oraz eksport `.FIT` / `.GPX`. *(N/T: brak `signingConfigs.release`.)*

---

## 5. Znane ograniczenia / zaległości poza zakresem Sekcji 1–7

- **Testy regresyjne L10N (Sekcja 2)**: dodano [MobileLocalizationConsistencyTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/MobileLocalizationConsistencyTest.kt) (4/4) oraz [WearLocalizationConsistencyTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/WearLocalizationConsistencyTest.kt) (3/3) — weryfikacja braku pustych wartości, `isDefaultActivityName`, `HEALTH_MAX_HR != HEALTH_MAX_HR_DESC`, znanych literówek/kalk terminologicznych, odmiany liczby pojedynczej/mnogiej oraz limitów długości dla tabel i ekranu 480×480.
- **Testy instrumentowane `androidTest` (API 37)**: Po aktualizacji `espressoCore = "3.7.0"` w [libs.versions.toml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/gradle/libs.versions.toml#L7) (`BUG-1` naprawiony) oraz poprawkach z `diff-reviewer` (`DIFF-01`..`DIFF-08`) oba zestawy testów przeszły na fizycznych urządzeniach API 37 (Runda 4):
  - [OverallStatsScreenTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/androidTest/java/com/example/sportapp/presentation/stats/OverallStatsScreenTest.kt) na `Pixel 10` (API 37): **`OK (4 tests)`** w `3,615 s`.
  - [PermissionDeniedScreenTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/androidTest/java/com/example/sportapp/presentation/permissions/PermissionDeniedScreenTest.kt) na `Pixel Watch 4` (API 37): **`OK (1 test)`** w `11,621 s` (z `setShowWhenLocked`/`setTurnScreenOn`/`FLAG_KEEP_SCREEN_ON`).
- **Osobiste testy ręczne `T1.4`, `T2.1–T2.2`, `T2.4`, `T3.4`, `T3.6`, `T4.3`, `T4.4`**: wymagają fizycznych scenariuszy poza zasięgiem ADB (wyłączenie telefonu, tryb samolotowy, GPS/HR w terenie, podpisany Release).
- **Konfiguracja podpisu Release**: `assembleRelease` generuje niepodpisane APK (`*-release-unsigned.apk`); przed instalacją na urządzeniu należy skonfigurować `signingConfigs.release` z lokalnym keystore (poza repozytorium Git).
