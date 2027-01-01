# Plan Architektury i Implementacji — Tryb „Sport halowy”, Fallback Barometru bez GPS i Przeliczenie Historyczne

> **Data utworzenia:** `2027-01-01`  
> **Branch:** `feat/indoor-elevation-barometer-fallback` (z `master` `45bb945`, wersja bazowa `0.6.0`)  
> **Status:** Zrealizowany (Kroki 1–6 ukończone, `284 / 284` testy jednostkowe, Release R8, niezależny `diff-reviewer` **`APPROVE`**).

---

## 1. Cel, Zakres i Założenia

- **Cel biznesowy / użytkowy:**
  1. Wyeliminować zerowanie sumy przewyższeń (`totalAscent` / `totalDescent = 0`) w sportach halowych z krótkimi i niskimi wstawkami pionowymi — w szczególności w boulderingu (`1,8–3,5 m`, kilkusekundowe próby z szybkim odpadnięciem/zeskokiem na materac), przy zachowaniu **100% dotychczasowej ochrony przed szumem wiatru** dla aktywności zewnętrznych (spacery, bieg, rower, kajak).
  2. Umożliwić niezawodny zapis wysokości i przewyższeń z barometru **bez oczekiwania na fix GPS** (na halach pod grubym dachem, bez włączonej mapy i bez zbędnego zużycia baterii przez GPS oraz w trybie „Kontynuuj bez lokalizacji”).
  3. Bezpiecznie, jednorazowo przeliczyć historyczne treningi halowe — zweryfikowano na bazie Pixel 10, że na `45` historycznych treningów halowych (`Bieżnia `, `Siłownia `, `Rozciąganie `, `Wspinaczka `) dane `altitude` posiada **dokładnie `16` sesji** i wszystkie `16` to `Wspinaczka ` / `wspinaczka ` (`id=38`).

- **W zakresie (In Scope):**
  - Pole `isIndoor: Boolean = false` w definicji sportu (`WorkoutDefinition`) i snapshot w `WorkoutEntity` w obu modułach (`:mobile`, `:wear`) wraz z idempotentnymi migracjami Room (`:mobile` `27 -> 28`, `:wear` `25 -> 26`, helper `addColumnIfNotExists`) oraz deterministycznym backfillem dla `BaseType.DEFAULT_INDOOR_BASE_TYPES` i dopasowaniem nazw definicji w Kotlinie (`trim().lowercase(Locale.ROOT)` — pełna obsługa polskich znaków UTF-8, bez ograniczeń ASCII SQLite `LOWER()`).
  - Checkbox **„Sport halowy”** z opisem w [WorkoutDefinitionEditScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/definitions/WorkoutDefinitionEditScreen.kt), auto-podpowiedź wartości dla nowej definicji, odpięcie automatycznego wymuszania `map` (GPS) przez metryki wysokości w trybie halowym oraz tłumaczenia w 7 językach (`MobileTexts`).
  - Pełna propagacja `isIndoor` przez wszystkie warstwy synchronizacji i eksportu (odporna na rolling upgrade `0.6.0 <-> 0.7.0` i R8 `@SerializedName`): `/workout_definitions` (z ochroną przed wyzerowaniem `isIndoor` przez zaległy DataItem bez tego klucza w `WearSyncService`), `/db_workouts/<id>`, `/mobile_workout_summaries/<startTime>` (z `existing.isIndoor || safeSummary.isIndoor` w obu DAO), `.SAE` i `PhoneActiveSessionStore`.
  - Dedykowany **profil halowy barometru** w `ElevationProcessor` (`:mobile` i `:wear` 1:1), aktywowany **wyłącznie dla `isIndoor && source == ElevationSource.BAROMETER`**: `Median(3)`, szybkie `EMA (τ = 1.0 s)`, histereza `1.5 m` (`AppConstants.ELEVATION_THRESHOLD_INDOOR_BAROMETER`), asymetryczny limit prędkości pionowej (`+3.0 m/s` w górę, `-6.0 m/s` w dół), wyłączone bramkowanie postoju oraz naprawa `inferSourceFromPoints(points, isIndoor)` (rozpoznanie `BAROMETER` w sesjach halowych z `altitude != null` mimo `pressure = null`). Dla `isIndoor && GPS` i całego outdoor (`isIndoor == false`) zachowane są **100% dotychczasowe parametry**.
  - **Fallback barometru bez fixu GPS** w `AltitudeManager` (`:wear` i `:mobile`): natychmiastowy tryb względny (`0.0 m` względem poziomu startowego lub `recoveredLastAltitude` przy wznowieniu po crashu) z wczesnym wyjściem (`return currentAltitude`) na górze `setGpsAltitude()` (blokującym zarówno kalibrację, jak i kompensację dryftu `isDriftAccuracy` -> zero skoków `+140 m` i zero dryftu `+1,2 m/min`); zablokowanie wycieku wysokości GPS na `:wear` i `:mobile` gdy `isIndoor && !hasBarometer`; aktualizacja `WorkoutHardwarePlanner`, `WorkoutPermissionManager` i `PhoneSensorCapabilityResolver`; ochrona przed kosmetycznym `"-0 m"` dla wysokości z zakresu `(-0.5, 0.0)`.
  - Jednorazowa migracja historycznych przewyższeń **v2** (`TARGET_MIGRATION_VERSION = 2`) w [ElevationMigrationManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/ElevationMigrationManager.kt) (`:mobile`) i [WearElevationMigrationManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WearElevationMigrationManager.kt) (`:wear`) z filtrowaniem `onlyIndoor` **przed** `createPreMigrationBackup(...)`.

- **Poza zakresem (Out of Scope):**
  - Zmiany parametrów algorytmu outdoor (`isIndoor == false`) oraz progu GPS-only (`5.0 m`).
  - Zewnętrzne API wysokościowe (DEM) i automatyczny quiet-reanchor dryftu (przetestowany na realnych sesjach — zaniżał wstawki o ~25% przy chwilowym odpoczynku w ścianie).
  - Retroaktywne nadpisywanie historycznych treningów po późniejszym ręcznym przełączeniu checkboxa `Sport halowy` w edycji definicji.
  - Zmiana etykiet `UNIT_M_ASL` w [ActivityDetailScreen.kt:1320](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt#L1320) oraz [LiveChartCatalog.kt:69](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveChartCatalog.kt#L69) (wykresy historii używają już neutralnego `m` i `useDataYRange = true`).

- **Otwarte pytania decyzyjne:**
  1. *(Najwyższa wartość — spójność historii po przyszłych edycjach definicji):* W planie przyjęto, że jednorazowa migracja **v2** przeliczy automatycznie całą dotychczasową historię sportów domyślnie halowych (wszystkie `16` sesji `Wspinaczka ` / `wspinaczka `), a późniejsza ręczna zmiana checkboxa `Sport halowy` na definicji dotyczy wyłącznie **nowych** treningów (tak jak `baseType` i `autoLapDistance`, chroniąc ewentualne dawne sesje outdoor pod tą samą nazwą). Czy to podejście jest OK?

- **Definition of Done (całość):**
  - [x] Room w `:mobile` migruje bez utraty danych `27 -> 28`, a w `:wear` `25 -> 26` (idempotentnie przez `addColumnIfNotExists`), ustawiając `isIndoor = 1` dla domyślnych sportów halowych i powiązanych historycznych treningów (w tym polskich znaków UTF-8) — potwierdzone nowymi testami migracji z realnym schematem v27/v25 bez kolumn `isIndoor` oraz zielonymi 3 istniejącymi testami migracji.
  - [x] Dla `isIndoor = true` + `BAROMETER`: 4-sekundowy boulder `+3,0 m` + 1 s odpadnięcia (`-3..-5 m/s`) daje `>= 2,7 m` podejścia i zejścia; ruch nadgarstka `+1,2 m` oraz pojedyncza 1 s szpilka `+2,5 m` dają `0,0 m`; dla `isIndoor = false` oraz `isIndoor = true + GPS` wszystkie testy outdoor/GPS przechodzą z `0` regresji.
  - [x] Dla `isIndoor = true` z barometrem i **bez** GPS: `AltitudeManager` natychmiast publikuje wysokość względną od `0,0 m`, nie uruchamia GPS i nie żąda `ACCESS_FINE_LOCATION` (gdy `map`/`distanceGps`/`speedGps` są wyłączone), oraz ignoruje zarówno kalibrację jak i kompensację dryftu z 50 kolejnych fixów GPS (zero skoku `+140 m` i zero dryftu `+1,2 m/min`). Gdy `isIndoor = true` i `!hasBarometer`, GPS nigdy nie zasila `altitude` na `:wear` ani `:mobile`.
  - [x] Checkbox `Sport halowy` w `WorkoutDefinitionEditScreen` zapisuje się, synchronizuje na zegarek (`/workout_definitions` odporne na legacy JSON bez `"isIndoor"`), nie wymusza `map` dla sensorów wysokości gdy zaznaczony, i posiada kompletne tłumaczenia w 7 językach (`MobileLocalizationConsistencyTest` zielony).
  - [x] Automatyczna migracja v2 (`TARGET_MIGRATION_VERSION = 2`) przy aktualizacji `v1 -> v2` filtruje kandydatów **przed** `createPreMigrationBackup`, przelicza wyłącznie zakończone treningi z `isIndoor = 1` (nie dotykając 500+ outdoor), przechodzi `verifyPostUpdateConsistency` i poprawnie wykonuje 1:1 rollback po wstrzykniętym błędzie.
  - [x] `./gradlew :mobile:testDebugUnitTest :wear:testDebugUnitTest :mobile:assembleDebug :wear:assembleDebug :mobile:assembleRelease :wear:assembleRelease` oraz `lint` przechodzą w 100% bez błędów (R8 round-trip zielony w obu modułach; w `:wear:lintDebug` występuje wyłącznie pre-existing crash wewnętrzny AGP `ActivityIconColorDetector` na niezmienionych ikonach WebP, przy czystym `:wear:lintVitalRelease` i `:mobile:lintDebug`).

---

## 2. Projekt Docelowy (Architektura i Kontrakty)

### 2.1. Przepływ danych i stanów

```mermaid
flowchart TD
    DefUI["WorkoutDefinitionEditScreen (Mobile)<br/>Checkbox: Sport halowy (isIndoor)"] --> DefDB["workout_definitions.isIndoor<br/>(Room Mobile v28 -> /workout_definitions -> Wear v26)"]
    DefDB -->|"Snapshot przy starcie sesji"| WorkoutRow["workouts.isIndoor<br/>(WorkoutService / PhoneWorkoutService)"]
    DefDB --> HWPlan["WorkoutHardwarePlanner (Wear)<br/>PhoneSensorCapabilityResolver (Mobile)"]
    HWPlan -->|"isIndoor=true i brak GPS track"| NoGPS["GPS = OFF, brak wymogu lokalizacji"]
    HWPlan -->|"isIndoor=false lub GPS track ON"| WithGPS["GPS aktywny wg definicji"]
    WorkoutRow --> AltMgr["AltitudeManager (Wear & Mobile)"]
    AltMgr -->|"relativeBarometerMode = hasBaro && (isIndoor || !hasLocationPerm)"| RelBaro["Wysokość względna od 0.0 m (lub lastAlt po crashu)<br/>Early-return w setGpsAltitude: zero skoków i zero dryftu GPS"]
    AltMgr -->|"outdoor + GPS perm"| CalBaro["Kalibracja MSL/WGS84 z 3 fixów GPS<br/>(bez zmian vs 0.6.0)"]
    RelBaro --> ElevProc["ElevationProcessor (Wear & Mobile 1:1)"]
    CalBaro --> ElevProc
    ElevProc -->|"isIndoor=true & BAROMETER"| IndProf["Profil halowy:<br/>Med(3), EMA tau=1.0s, hyst=1.5m,<br/>vUp=3.0 / vDn=6.0 m/s, gating=false"]
    ElevProc -->|"isIndoor=false lub GPS"| OutProf["Profil outdoor/GPS (bez zmian):<br/>Med(5), EMA tau=4.48s, hyst=3.0/5.0m,<br/>v=2.5/5.0 m/s, gating wg baseType"]
    WorkoutRow --> MigV2["ElevationMigrationManager v2 (Mobile)<br/>WearElevationMigrationManager v2 (Wear)<br/>v1->v2: filtr isIndoor=1 PRZED backupem + rollback"]
```

### 2.2. Dotknięte moduły i pliki

#### Moduł `:mobile`
- **Stałe i model bazowy:**
  - [AppConstants.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/AppConstants.kt#L9-L19) — dodanie `ELEVATION_THRESHOLD_INDOOR_BAROMETER = 1.5`.
  - [BaseType.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/model/BaseType.kt#L3-L44) — `DEFAULT_INDOOR_BASE_TYPES` + `fun isDefaultIndoor(baseType: String): Boolean`.
  - [WorkoutDefinition.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/model/WorkoutDefinition.kt#L58-L69) — `@ColumnInfo(defaultValue = "0") @SerializedName("isIndoor") val isIndoor: Boolean = false`.
  - [WorkoutEntity.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/WorkoutEntity.kt#L19-L61) — `@ColumnInfo(defaultValue = "0") @SerializedName("isIndoor") val isIndoor: Boolean = false`.
- **Room i migracja `27 -> 28`:**
  - [AppDatabase.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt#L11-L231) — `version = 28`, `MIGRATION_27_28` (idempotentne `addColumnIfNotExists` + backfill `DEFAULT_INDOOR_BASE_TYPES` + dopasowanie nazw definicji w Kotlinie z `Locale.ROOT`).
  - [DatabaseModule.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/di/DatabaseModule.kt#L29-L44) — rejestracja `AppDatabase.MIGRATION_27_28`.
  - [WorkoutDao.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/WorkoutDao.kt#L168-L179) — w `upsertSyncedWorkoutPreservingRelations`: `isIndoor = incoming.isIndoor || existing.isIndoor`.
  - Istniejące testy migracji do aktualizacji w Kroku 1: [DatabaseIndexMigrationTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/db/DatabaseIndexMigrationTest.kt#L38-L117) i [DatabaseMigration26To27Test.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/db/DatabaseMigration26To27Test.kt#L38-L89) (dodanie `MIGRATION_27_28` do listy migracji).
- **Silnik wysokości i obliczenia:**
  - [ElevationProcessor.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/ElevationProcessor.kt#L34-L360) — parametr `isIndoor: Boolean = false`, asymetryczne `maxAscentSpeedMps`/`maxDescentSpeedMps`, profil halowy **wyłącznie** dla `isIndoor && source == ElevationSource.BAROMETER`, `inferSourceFromPoints(points, isIndoor)`.
  - [AltitudeManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/AltitudeManager.kt#L18-L215) — `relativeBarometerMode`, `initialReferenceAltitude`, `isRelativeMode()`, wczesny `return currentAltitude` na samym początku `setGpsAltitude()` gdy `hasBarometer && relativeBarometerMode`.
  - [SessionRepository.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/SessionRepository.kt#L47), [WorkoutRepository.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/WorkoutRepository.kt#L139), [GpxImporter.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/GpxImporter.kt#L48-L51) (jawnie `source = ElevationSource.GPS`, `isIndoor = false`).
- **Tryb treningu na telefonie (`:mobile`):**
  - [PhoneSensorCapabilities.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneSensorCapabilities.kt#L68-L103) — `useGpsForAltitude = wantsElevation && capabilities.canTrackGps && !definition.isIndoor`, zaktualizowany `needsLocationPermissionWarning`.
  - [PhoneActiveSessionStore.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneActiveSessionStore.kt#L21-L97) — `isIndoor: Boolean = false` + `KEY_IS_INDOOR`.
  - [PhoneWorkoutLogger.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneWorkoutLogger.kt#L27-L40) — przekazanie `isIndoor` do `ElevationProcessor` + normalizacja `"-0 m"` -> `"0 m"` w `buildLiveMetricsMap` ([L338](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneWorkoutLogger.kt#L338)).
  - [PhoneWorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneWorkoutService.kt#L297-L355) — snapshot `isIndoor = definition.isIndoor` w `WorkoutEntity` oraz w `saveCheckpoint()` ([L790-L807](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneWorkoutService.kt#L790-L807)); `altitudeManager.reset(hasBarometer = hardwarePlan.useBarometer, relativeBarometerMode = hardwarePlan.useBarometer && (definition.isIndoor || !hardwarePlan.useGpsForAltitude))`; w `handleResume()` ([L596](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneWorkoutService.kt#L596)) i `handleRefreshPermissions()` ([L630](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneWorkoutService.kt#L630)) warunek `!altitudeManager.isRelativeMode()` przy kalibracyjnym GPS.
  - [PhoneWorkoutSessionController.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneWorkoutSessionController.kt#L239-L243) — przekazanie `isIndoor = workout.isIndoor || persisted.isIndoor` w crash recovery.
- **Sync, eksport `.SAE` i migracja historyczna:**
  - [MobileWorkoutSummarySyncManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/MobileWorkoutSummarySyncManager.kt#L20-L160) — `@SerializedName("isIndoor") val isIndoor: Boolean = false` w `WorkoutSummarySyncDto`.
  - *(Uwaga: [WorkoutSyncProcessor.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/WorkoutSyncProcessor.kt) pozostaje bez modyfikacji — zachowujemy snapshot `incoming.isIndoor` wysłany z zegarka, a ochronę przed re-syncem ze starszego zegarka zapewnia `incoming.isIndoor || existing.isIndoor` w `WorkoutDao`.)*
  - [ActivityExportModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/model/ActivityExportModel.kt#L13-L43) i [ExportImportManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/ExportImportManager.kt#L82-L145) — `val isIndoor: Boolean = false` w `.SAE`.
  - [ElevationMigrationManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/ElevationMigrationManager.kt#L111-L441) — `TARGET_MIGRATION_VERSION = 2`, filtrowanie `candidateWorkouts = if (onlyIndoor) workouts.filter { it.isIndoor } else workouts` **przed** `createPreMigrationBackup(candidateWorkouts)`, przekazanie `isIndoor = originalWorkout.isIndoor` do `ElevationProcessor.processPoints(...)`.
- **UI i L10N (7 języków):**
  - [WorkoutDefinitionEditScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/definitions/WorkoutDefinitionEditScreen.kt#L40-L235) — stan `isIndoor`, wiersz z `Checkbox` + opis, auto-podpowiedź z `BaseType.isDefaultIndoor` dla nowej definicji, warunkowe `dependentOnLocation` bez metryk wysokości gdy `isIndoor == true`.
  - [MobileTexts.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/MobileTexts.kt#L265-L276) + `TextsMobile{PL,EN,DE,ES,FR,IT,PT}.kt` — 2 nowe klucze: `DEF_INDOOR_SPORT` i `DEF_INDOOR_SPORT_DESC`.

#### Moduł `:wear`
- **Stałe i model:**
  - [AppConstants.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/AppConstants.kt#L14-L28) — `ELEVATION_THRESHOLD_INDOOR_BAROMETER = 1.5`.
  - [WorkoutDefinition.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/data/model/WorkoutDefinition.kt#L68-L81) — `@ColumnInfo(defaultValue = "0") @SerializedName("isIndoor") val isIndoor: Boolean = false`.
  - [WorkoutEntity.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/data/db/WorkoutEntity.kt#L18-L58) — `@ColumnInfo(defaultValue = "0") @SerializedName("isIndoor") val isIndoor: Boolean = false`.
- **Room, migracja `25 -> 26` i sync:**
  - [AppDatabase.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/data/db/AppDatabase.kt#L10-L103) — `version = 26`, `MIGRATION_25_26` (idempotentne `addColumnIfNotExists` + backfill `DEFAULT_INDOOR_BASE_TYPES` + dopasowanie nazw w Kotlinie `Locale.ROOT`).
  - [DatabaseModule.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/di/DatabaseModule.kt#L25-L34) — rejestracja `AppDatabase.MIGRATION_25_26`.
  - [wear/.../WorkoutDao.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/data/db/WorkoutDao.kt#L143-L162) — w `upsertMobileSummaryWorkout`: `isIndoor = existing.isIndoor || safeSummary.isIndoor`.
  - [WearSyncService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WearSyncService.kt#L195-L212) — w handlerze `/workout_definitions`: przy deserializacji JSON z `JsonParser` jeśli obiekt definicji **nie zawiera** klucza `"isIndoor"` (legacy payload `0.6.0`), zachować dotychczasowe `previousById[def.id]?.isIndoor ?: false` (rolling-upgrade safety).
  - Istniejący test migracji do aktualizacji w Kroku 1: [wear/.../DatabaseIndexMigrationTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/test/java/com/example/sportapp/data/db/DatabaseIndexMigrationTest.kt#L37-L84) (dodanie `MIGRATION_25_26`).
- **Silnik wysokości, hardware i usługi:**
  - [ElevationProcessor.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/ElevationProcessor.kt#L40-L370) — identyczny 1:1 z `:mobile`.
  - [AltitudeManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/AltitudeManager.kt#L20-L240) — identyczny 1:1 z `:mobile`.
  - [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L25-L62) (`WorkoutHardwarePlanner` + normalizacja `"-0 m"` -> `"0 m"` w `LiveMetricsCodec.buildMetricsMap` [L163](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L163)).
  - [DynamicWorkoutScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/DynamicWorkoutScreen.kt#L378) — normalizacja `"-0 m"` -> `"0 m"` przy wyświetlaniu wysokości względnej.
  - [WorkoutLogger.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutLogger.kt#L13-L30), [WorkoutMath.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutMath.kt#L26-L56), [OrphanedWorkoutRecoveryManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/OrphanedWorkoutRecoveryManager.kt#L245-L255), [WearElevationMigrationManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WearElevationMigrationManager.kt#L75-L315) (`TARGET_MIGRATION_VERSION = 2`, filtr `onlyIndoor` **przed** `createPreMigrationBackup`).
  - [WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L230-L460):
    - Snapshot `activeIsIndoor = existingWorkout?.isIndoor ?: sportDefinition?.isIndoor ?: false` i `activeBaseType = existingWorkout?.baseType ?: sportDefinition?.baseType ?: "Other"` (chroni przed usunięciem/edycją definicji przed crash recovery lub `performSave`).
    - Przeniesienie `requiredHardware = WorkoutHardwarePlanner.resolve(sportDefinition)` **przed** `altitudeManager.reset(...)` oraz odczyt `hasLocationPermission` w `startWorkout()`.
    - Ustalenie `elevationSource = when { hasHardwareBarometer -> BAROMETER; activeIsIndoor -> NONE; else -> GPS }` (także w `performSave` [L684](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L684)).
    - W `onLocationResult` ([L885-L888](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L885-L888)): pominięcie `altitudeManager.onGpsLocation(location)` gdy `activeIsIndoor && !hasHardwareBarometer` (eliminuje wyciek wysokości GPS w trybie halowym bez barometru).

### 2.3. Kontrakty Bazy Danych i Synchronizacji

#### Migracje Room (`MIGRATION_27_28` w `:mobile` oraz `MIGRATION_25_26` w `:wear`)
1. Idempotentne dodanie kolumn przez helper `addColumnIfNotExists(...)` oparty o `PRAGMA table_info(...)`:
   - `workout_definitions.isIndoor INTEGER NOT NULL DEFAULT 0`
   - `workouts.isIndoor INTEGER NOT NULL DEFAULT 0`
2. Deterministyczny backfill dla domyślnie halowych `baseType`:
   - `UPDATE workout_definitions SET isIndoor = 1 WHERE baseType IN (...)`
   - `UPDATE workouts SET isIndoor = 1 WHERE baseType IN (...)`
3. Dopasowanie po znormalizowanej nazwie definicji w Kotlinie (`name.trim().lowercase(Locale.ROOT)` — pełna obsługa polskich/Unicode znaków diakrytycznych):
   - Odczyt znormalizowanych nazw z `SELECT name FROM workout_definitions WHERE isIndoor = 1`.
   - Odczyt `(id, activityName)` z `SELECT id, activityName FROM workouts WHERE isIndoor = 0` i `UPDATE workouts SET isIndoor = 1 WHERE id = ?` dla dopasowań.
   - *Weryfikacja na realnej bazie Pixel 10:* `DEF 3` (`Bieżnia `), `DEF 5` (`Siłownia `), `DEF 6` (`Wspinaczka `), `DEF 7` (`Rozciąganie `) -> `isIndoor = 1`; `45` treningów halowych -> `isIndoor = 1` (w tym `id=38` `'wspinaczka '` z `Other`); dokładnie `16` z nich ma `altitude != null` (wyłącznie sesje wspinaczkowe); wszystkie `Spacer`, `Rower`, `koszenie trawnika`, `Kajak` -> `isIndoor = 0`.

#### Zgodność wersji Wear ↔ Mobile (rolling upgrade)
- Wszystkie nowe pola `isIndoor` w JSON (`WorkoutDefinition`, `WorkoutEntity`, `WorkoutSummarySyncDto`, `WorkoutExportDto`) mają wartość domyślną `false` oraz `@SerializedName("isIndoor")` (plus `@Keep`).
- W `WearSyncService` (`/workout_definitions`) jeśli przychodzący JSON pochodzi ze starszej wersji aplikacji (brak klucza `"isIndoor"` w obiekcie JSON), zegarek zachowuje swoje lokalne `isIndoor` dla pasującego `id` definicji, zamiast zerować wynik `MIGRATION_25_26`.
- W obu `WorkoutDao` (`upsertSyncedWorkoutPreservingRelations` w `:mobile`, `upsertMobileSummaryWorkout` w `:wear`) obowiązuje `isIndoor = existing.isIndoor || incoming.isIndoor`, chroniąc przed przypadkowym wyzerowaniem flagi przy re-syncu ze starszego urządzenia.

### 2.4. Obsługa błędów, offline, uprawnień i cyklu życia
- **Brak GPS na hali (`isIndoor = true` + barometr):** `AltitudeManager` nie czeka na GPS — pierwsza poprawna próbka `hPa` kotwiczy `initialOffset = initialReferenceAltitude - rawAltitude` (`0,0 m` przy starcie) i ustawia `activeSource = BAROMETER`. W `setGpsAltitude()` wczesny `if (hasBarometer && relativeBarometerMode) return currentAltitude` blokuje zarówno kalibrację, jak i gałąź `isDriftAccuracy` -> zero skoków `+140 m` i zero dryftu `+1,2 m/min` przy włączonej mapie.
- **Odmowa uprawnień lokalizacji w sporcie outdoor (`isIndoor = false` + barometr):** na zegarku („Kontynuuj mimo to”) i telefonie (`!hardwarePlan.useGpsForAltitude && hardwarePlan.useBarometer`) `AltitudeManager` włącza `relativeBarometerMode = true`, dzięki czemu wysokość względna i przewyższenia (profil outdoor `3,0 m`) działają bez GPS. Późniejsze przyznanie uprawnienia lokalizacji w trakcie sesji (`handleRefreshPermissions`) nie uruchamia już kalibracyjnego GPS (`!altitudeManager.isRelativeMode()`) i nie zmienia offsetu.
- **Brak sprzętowego barometru w sporcie halowym (`isIndoor = true`, `hasBarometer = false`):** zarówno `:mobile` jak i `:wear` ustawiają `elevationSource = NONE` i nie zasilają `altitude` z GPS (nawet gdy `map = true`), dzięki czemu batchowe `inferSourceFromPoints(points, isIndoor = true)` nigdy nie dostanie zaszumionej wysokości GPS do profilu `1,5 m`.
- **Pauza / wznowienie i crash recovery:** `AltitudeManager.onPauseOrResume()` zachowuje `initialOffset`; `:wear` `ACTION_RESUME_RECOVERED` kotwiczy `initialReferenceAltitude = existingPoints.lastOrNull { it.altitude != null }?.altitude ?: 0.0` oraz używa `activeIsIndoor = existingWorkout?.isIndoor ?: sportDefinition?.isIndoor ?: false`; `:mobile` `PhoneActiveSessionStore` przechowuje `isIndoor`, a `PhoneWorkoutSessionController` przekazuje `workout.isIndoor || persisted.isIndoor`.
- **Android 14/15 FGS w trybie telefonu bez uprawnień (`fgsType == 0`):** gdy użytkownik nagrywa halowy trening na samym telefonie bez uprawnień `LOCATION` ani `ACTIVITY_RECOGNITION`, system może ograniczyć barometr przy wygaszonym ekranie po ~1 min (weryfikowane w Teście 2; w praktyce na telefonie `ACTIVITY_RECOGNITION` dla kroków daje FGS `health`).
- **Bezpieczeństwo migracji historycznej v2:** `candidateWorkouts` jest filtrowane (`if (onlyIndoor) workouts.filter { it.isIndoor } else workouts`) **przed** utworzeniem kopii zapasowej `pre_migration_v2.json` — zero serializacji 500+ treningów outdoorowych przy `v1 -> v2`. Każdy trening aktualizowany jest transakcyjnie, weryfikowany `verifyPostUpdateConsistency`, a przy błędzie przywracany 1:1 przez `restoreAndVerifyOriginal`.

---

## 3. Decyzje Architektoniczne, Kompromisy i Ryzyka

### 3.1. Tabela decyzji i warunków zmiany decyzji

| Decyzja | Rozważane opcje | Wybór i uzasadnienie | Koszt / Ryzyko i mitygacja | Warunek zmiany decyzji |
| :--- | :--- | :--- | :--- | :--- |
| **1. Model flagi halowej** | (A) `isIndoor` w `WorkoutDefinition` + snapshot w `WorkoutEntity` vs (B) tylko reguła po `BaseType` | **(A)** — ten sam sport (`Wspinaczka`, `Schody`, `Other`) bywa halowy lub na wietrze; snapshot w `WorkoutEntity` gwarantuje spójność `trimWorkout`, `SessionRepository`, `.SAE` i syncu ([WorkoutEntity.kt:49](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/WorkoutEntity.kt#L49)) | Średni koszt (migracje Room `27->28` i `25->26`, sync JSON, `.SAE`). Mitygacja: idempotentne `addColumnIfNotExists`, domyślne `0`/`false`, ochrona legacy JSON w `WearSyncService` | Wrócić do (B) tylko jeśli projekt wprowadziłby politykę zamrożenia schematu Room bez dalszych migracji |
| **2. Parametry profilu halowego (`isIndoor && BAROMETER`)** | (A) `Med(3) + EMA τ=1.0s + hyst 1.5m + vUp 3 / vDn 6 m/s` vs (B) `raw / hyst 1.0m` vs (C) dodanie quiet-reanchoru 25 s | **(A)** — zweryfikowane na 16 realnych sesjach Pixel 10: (B) daje `+38..+41 m` fałszywych podejść w `id=439` od ruchu ręki; (C) zaniża realne sesje (`id=476`: `22,1 m` zamiast `30,0 m`); (A) daje `0 m` fałszywych wejść w `439` i `24–43 m` w 9–15 wstawkach na pełnych sesjach | Powolny dryft pogody na hali (`~3–4 m` na 40 min) doda jednorazowo ~`3 m` do jednej ze stron (`id=439`: `-3,0 m`). Mitygacja: akceptowalne w granicach dokładności barometru; weryfikacja w checkpoincie empirycznym `~2027-01-27` | Zmienić progi/parametry jeśli testy empiryczne po 4 tygodniach wykażą fałszywe podejścia `> 5 m/h` na płaskich sportach halowych lub pomijanie realnych boulderów `>= 2,0 m` |
| **3. Tryb względnego barometru bez GPS** | (A) Natychmiastowy start od `0,0 m` dla `isIndoor=true` z pełnym early-return w `setGpsAltitude()` vs (B) 10 s timeout na GPS, potem względny | **(A)** — w hali GPS ma błąd `±20–50 m` przez dach, a (B) traci pierwsze 10 s wspinaczki i wybudza GPS. (A) daje `0,0 m -> +3,0 m -> 0,0 m` od 1. s, zero skoków `+140 m`, zero dryftu `+1,2 m/min` i oszczędza baterię | Wykres wysokości halowej pokazuje metry nad podłogą (`0..3 m`) zamiast m n.p.m. Mitygacja: `ActivityDetailScreen` ma `useDataYRange = true` ([L464](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt#L464)), `LiveMetricParser` przyjmuje `-500..9000 m` ([L45](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveMetricParser.kt#L45)), a `"-0 m"` jest normalizowane do `"0 m"` | Przełączyć na (B) tylko jeśli użytkownik wymagałby bezwzględnej wysokości m n.p.m. także na hali |
| **4. Wykrywanie źródła w batchu bez kolumny `pressure`** | (A) `inferSourceFromPoints(points, isIndoor)`: `isIndoor=true` + skończone `altitude` -> `BAROMETER` + blokada GPS altitude dla `isIndoor && !hasBarometer` w obu modułach vs (B) nowa kolumna `elevationSource` | **(A)** — eliminuje rozjazd live vs batch dla 16 historycznych sesji `Wspinaczka ` (`pressure = null`) bez dodatkowej kolumny w DB; blokada zapisu wysokości GPS dla `isIndoor && !hasBarometer` w `WorkoutService` i `PhoneWorkoutService` domyka lukę na urządzeniach bez barometru | Jeśli kiedyś pojawi się zewnętrzny importer wprowadzający zaszumioną wysokość GPS przy `isIndoor=true`, `GpxImporter` już jawnie przekazuje `source = ElevationSource.GPS, isIndoor = false` | Dodać kolumnę `elevationSource` w `workouts` jeśli pojawi się wymaganie nagrywania wysokości z GPS (bez barometru) w trybie `isIndoor=true` |
| **5. Zakres automatycznej migracji v2** | (A) `v1 -> v2`: filtr `isIndoor = 1` **przed** backupem; `v0 -> v2`: wszystkie z wysokością vs (B) zawsze przeliczaj wszystkie ~500 treningów | **(A)** — 500+ treningów outdoorowych już przeszło migrację v1; filtrowanie przed `createPreMigrationBackup` minimalizuje I/O, ryzyko regresji i na Pixel 10 obejmuje dokładnie 16 sesji wspinaczkowych | Gdy użytkownik przechodzi z wersji sprzed v1 (`v0`), ścieżka `v0 -> v2` przeliczy wszystkie treningi z uwzględnieniem `workout.isIndoor` | Przejść na (B) tylko gdyby zmieniły się również parametry algorytmu outdoor |
| **6. Wymuszanie `map` w `WorkoutDefinitionEditScreen`** | (A) Dla `isIndoor=true` odpiąć `altitude/totalAscent/totalDescent` od `dependentOnLocation` vs (B) zostawić wymuszanie `map` | **(A)** — bez tego użytkownik nie mógłby wyłączyć GPS w definicji `Wspinaczka `, marnując baterię na hali ([WorkoutDefinitionEditScreen.kt:217-223](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/definitions/WorkoutDefinitionEditScreen.kt#L217-L223)) | Po odznaczeniu `Sport halowy` (powrót na outdoor), `WorkoutHardwarePlanner` i tak automatycznie odpala jednorazowy kalibracyjny GPS | Brak — (B) jest sprzeczne z pracą barometru bez GPS na hali |

### 3.2. Lens Pass (najważniejsza decyzja: profil halowy + względny barometr + migracja Room/v2)

| Lens | Werdykt | Dowód (anchor) | Co zmienić / dopilnować |
| :--- | :--- | :--- | :--- |
| **Security & privacy** (`android-security.md`) | OK | Brak PII w `isIndoor` i w backupie `pre_migration_v2.json` w prywatnym `context.filesDir` ([ElevationMigrationManager.kt:278](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/ElevationMigrationManager.kt#L278)) | Backup `pre_migration_v2.json` usuwany po udanej migracji, zachowywany tylko przy niepustym `failedItems` |
| **Concurrency & lifecycle** (`compose-coroutines-checklist.md`) | Ryzyko -> Mitygowane | `AltitudeManager` wywoływany z wątku sensora i wątku lokalizacji; `WorkoutService.startWorkout` wywoływał `reset` przed `WorkoutHardwarePlanner.resolve` ([L429 vs L453](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L429-L453)) | Wszystkie metody `AltitudeManager` `@Synchronized` + early-return w `setGpsAltitude()`; w `WorkoutService` przenieść `requiredHardware = resolve(...)` przed `altitudeManager.reset(...)`; w `PhoneWorkoutService` sprawdzać `!altitudeManager.isRelativeMode()` przy wznawianiu kalibracyjnego GPS |
| **Battery / performance / Wear UX** (`wear-ux-battery-sync.md`) | OK | `WorkoutHardwarePlanner.resolve` wyłącza GPS dla `isIndoor=true` bez `map`/`distanceGps`/`speedGps` ([LiveStreaming.kt:54-60](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L54-L60)) -> duża oszczędność baterii na hali | Test w `:wear` potwierdzający `gps = false` i brak `ACCESS_FINE_LOCATION` w `WorkoutPermissionManager` |
| **Maintainability & testability** (`protocol-architecture` §2.5) | Ryzyko -> Mitygowane | `ElevationProcessor` i `AltitudeManager` zdublowane w `:mobile` i `:wear` | Identical 1:1 implementation + symetryczne wektory testowe i testy parzystości live vs batch w obu modułach |
| **Release & compatibility** (`wear-release-readiness.md`) | Ryzyko -> Mitygowane | R8 (`isMinifyEnabled = true`) może przemianować nowe pole przy serializacji Gson; rolling upgrade `0.6.0 <-> 0.7.0` może wysłać JSON bez `"isIndoor"` | Jawne `@SerializedName("isIndoor")` w obu modułach, ochrona legacy JSON w `WearSyncService`, testy round-trip w `:mobile` i `:wear`, weryfikacja `assembleRelease` |

- **Gdzie perspektywy są zgodne:** Early-return w `AltitudeManager.setGpsAltitude()`, blokada GPS altitude dla `isIndoor && !hasBarometer`, wyłączenie GPS w hali dla samych metryk wysokości oraz ochrona legacy JSON wzmacniają jednocześnie baterię, stabilność cyklu życia i bezpieczeństwo rolling upgrade / R8.
- **Konflikt do rozstrzygnięcia przez użytkownika:** Brak twardego konfliktu technicznego; jedyne potwierdzenie produktowe dotyczy §1 (czy późniejsza ręczna edycja checkboxa w definicji dotyczy wyłącznie nowych treningów).

---

## 4. Wpływ Międzyfunkcyjny i Strategia Testowania

### 4.1. Wpływ na istniejące funkcje (Analiza regresji)
1. **Treningi outdoor (`Spacer`, `Rower`, `Kajak`, `koszenie trawnika`, GPX):** domyślne `isIndoor = false` -> 100% niezmieniona ścieżka obliczeń; migracja `v1 -> v2` filtruje kandydatów przed backupem i w ogóle nie dotyka outdoor.
2. **Wykresy historii i live przy `0,0 m` i ujemnych wysokościach względnych:** `ActivityDetailScreen` ma `useDataYRange = true`, `LiveMetricParser` akceptuje `-500..9000 m`, a normalizacja `-0.0` eliminuje wyświetlanie `"-0 m"` w `LiveMetricsCodec`, `DynamicWorkoutScreen` i `PhoneWorkoutLogger`.
3. **Synchronizacja Wear ↔ Mobile i `.SAE`:** bezpieczna dla rolling upgrade (`0.6.0 <-> 0.7.0`), bez zerowania `isIndoor` przez starszy DataItem.
4. **Przycinanie (`trimWorkout`) i crash recovery (`OrphanedWorkoutRecoveryManager`, `WorkoutService`, `PhoneWorkoutSessionController`):** korzystają z `workout.isIndoor` (snapshot) zamiast potencjalnie zmienionej/usuniętej definicji.
5. **Uprawnienia Wear OS i Android 14/15 FGS:** halowy sport bez mapy/GPS nie wymaga `ACCESS_FINE_LOCATION`; zachowanie barometru przy wygaszonym ekranie telefonu bez uprawnień weryfikowane w Teście 2.

### 4.2. Plan testów

#### A. Testy jednostkowe, BVA i tablice decyzyjne (`:wear` i `:mobile`)
- **`ElevationProcessorTest` (`:wear`) i `ElevationAndRecalculationTest` (`:mobile`):**
  - **BVA progu halowego `1,5 m`:**
    - czysta histereza (z wyłączonym opóźnieniem EMA): `1,49 m -> 0,0 m`, `1,50 m -> >= 1,5 m`, `1,51 m -> >= 1,51 m`;
    - z pełnym profilem halowym (`Median(3) + EMA τ = 1,0 s`): `1,4 m -> 0,0 m`, `1,6 m -> >= 1,5 m` po ustabilizowaniu EMA.
  - **Krótka próba boulderowa + szybkie odpadnięcie:** 4 s w górę (`+3,0 m`) + 1 s na topie + 1 s spadek (`-3,0 m/s` i `-5,0 m/s`) -> podejście i zejście `>= 2,7 m`.
  - **3 s próba `+2,5 m` bez zatrzymania na topie + 1 s odpadnięcie** -> zaliczone (`> 1,5 m`).
  - **Zejście poniżej poziomu startu (`0,0 m -> -3,0 m -> 0,0 m`, np. schody w dół i powrót)** -> zaliczone `~3,0 m` zejścia i `~3,0 m` podejścia.
  - **Odporność na szum halowy:** podnoszenie nadgarstka `+1,2 m` (15 s góra/dół) -> `0,0 m`; pojedyncza 1 s szpilka `+2,5 m` -> `0,0 m`; płaski `StrengthTraining` z szumem `±1,0 m` -> `0,0 m`.
  - **Brak degradacji w batchu bez `pressure`:** `processPoints(pointsWithoutPressure, baseType = "Bouldering", isIndoor = true)` -> `source == BAROMETER` i zaliczone bouldery; `isIndoor = false` + brak `pressure` -> nadal `GPS (5,0 m)`.
  - **Bramkowanie profilu halowego:** `ElevationProcessor(source = GPS, isIndoor = true)` -> zachowuje pełne parametry outdoor/GPS (`Median(5)`, `EMA 4,48 s`, `5,0 m`).
  - **Regresja outdoor i parzystość live vs batch:** wszystkie istniejące testy outdoor zielone; `WorkoutLogger(isIndoor = true)` == `WorkoutMath(isIndoor = true)` i `PhoneWorkoutLogger(isIndoor = true)` == `SessionRepository(isIndoor = true)`.
- **`AltitudeManagerTest` (`:wear`) i testy w `:mobile`:**
  - `hasBarometer=true, relativeBarometerMode=true`: pierwsza próbka `1013.25 hPa` -> `0,0 m` (`isCalibrated() == true`, `activeSource == BAROMETER`), spadek ciśnienia o `0,36 hPa` -> `~+3,0 m`.
  - **Test anty-skoku i anty-dryftu GPS:** po zakotwiczeniu trybu względnego podać serię **50** dokładnych fixów GPS (`gpsAltitude = 140.0, verticalAccuracyMeters = 5.0f, isMsl = true`) -> `getOffset()` i `currentAltitude` pozostają **identyczne** (`delta == 0.0`, zero skoku `+140 m` i zero dryftu `+1,2 m/min`).
  - `onPauseOrResume()` w trybie względnym zachowuje `initialOffset`.
  - `reset(hasBarometer = true, relativeBarometerMode = true, initialReferenceAltitude = 2.4)` -> pierwsza próbka daje `2,4 m`.
  - `hasBarometer=false, relativeBarometerMode=true`: nie generuje danych z ciśnienia.
  - `hasBarometer=true, relativeBarometerMode=false`: wszystkie dotychczasowe testy kalibracji 3-fix, datum MSL/WGS84, fallbacku 5-fix i dryftu w 100% zielone.
- **Hardware, Permissions i normalizacja `-0 m`:**
  - `WorkoutHardwarePlanner` + `WorkoutPermissionManager` (`:wear`): `isIndoor = true`, `altitude/totalAscent/totalDescent = true`, `map/distanceGps/speedGps = false` -> `gps = false`, `pressure = true`, brak `ACCESS_FINE_LOCATION`; gdy `map = true` -> `gps = true`, `gpsOnlyForAltitudeCalibration = false`.
  - `PhoneSensorCapabilityResolver` (`:mobile`): pełna tablica decyzyjna (`isIndoor × hasBarometer × wantsGpsTrack × hasLocationPermission`).
  - Formatowanie `-0.1 m` -> `"0 m"` (brak `"-0 m"`) w `LiveMetricsCodec` i `PhoneWorkoutLogger`, oraz parsowanie `-3.0 m` w `LiveMetricParser`.

#### B. Testy integracyjne, Room, Sync, UI i L10N
- **Migracje Room:**
  - Nowe `DatabaseMigration27To28Test` (`:mobile`) i `DatabaseMigration25To26Test` (`:wear`) z **realnym schematem v27/v25 bez kolumny `isIndoor`** (np. `ALTER TABLE ... DROP COLUMN isIndoor` przed uruchomieniem migracji lub jawne `CREATE TABLE` v27/v25): weryfikacja `Wspinaczka ` (`Bouldering`), `wspinaczka ` (`Other` ze spacją), polskiej nazwy ze znakami diakrytycznymi (`Ścianka` / `ścianka`), `Spacer` (`Walking` -> `0`), `Rower` (`Cycling` -> `0`) oraz idempotentności ponownego uruchomienia `addColumnIfNotExists`.
  - Aktualizacja istniejących `DatabaseIndexMigrationTest` (`:mobile` i `:wear`) i `DatabaseMigration26To27Test` (`:mobile`).
- **Migracja historyczna v2:**
  - Rozszerzenie `ElevationMigrationManagerTest` (`:mobile`) i `WearElevationMigrationManagerTest` (`:wear`):
    - `v1 -> v2`: przelicza **wyłącznie** `isIndoor = true` (boulder `2,8 m` bez `pressure` -> `~2,8 m`; płaski `StrengthTraining` z szumem `±1,0 m` -> `0,0 m`; outdoor `isIndoor = false` nietknięty i niewpisywany do backupu `pre_migration_v2.json`);
    - `v0 -> v2`: przelicza oba typy z właściwymi profilami;
    - wstrzyknięty błąd zapisu/weryfikacji -> 1:1 rollback + raport błędów + zachowany `pre_migration_v2.json`.
- **Rolling upgrade, R8, `.SAE`, Trim i Crash Recovery:**
  - `GsonSerializationRoundTripTest` (`:mobile`) oraz rozszerzenie `MobileSummarySyncTest` / `WearSyncAckAndDeleteTest` (`:wear`): round-trip `isIndoor = true/false` oraz legacy JSON bez `"isIndoor"` (w tym test `WearSyncService` zachowujący istniejące `isIndoor = true` dla legacy `/workout_definitions`).
  - `ExportImportManager` (`.SAE`): round-trip `isIndoor` i import starego `.SAE` bez `isIndoor`.
  - `ElevationAndRecalculationTest` (`trimWorkout` na `isIndoor = true` bez `pressure`) i crash recovery `:wear` (`OrphanedWorkoutRecoveryTest`) + `:mobile` (`PhoneWorkoutTest`) z usuniętą/zmienioną definicją po starcie sesji (wygrywa snapshot `workout.isIndoor`).
- **UI Compose & L10N:**
  - `WorkoutDefinitionEditScreenUiTest`: checkbox `Sport halowy`, auto-podpowiedź przy zmianie `BaseType` w nowej definicji, brak wymuszania `map` przez `altitude` gdy `isIndoor = true`, zapis `isIndoor = true` w `WorkoutDefinitionViewModel`.
  - `MobileLocalizationConsistencyTest`: niepustość i zwięzłość `DEF_INDOOR_SPORT` i `DEF_INDOOR_SPORT_DESC` we wszystkich 7 językach.

#### C. Weryfikacja manualna / sprzętowa (Pixel 10 + Pixel Watch 4, z bramką `verify_device_baseline.ps1`)
> Zgodnie z `AGENTS.md`: przed testami na żywych urządzeniach obowiązkowe `.\scripts\verify_device_baseline.ps1 -Mode Snapshot`, testy wykonywane wyłącznie na definicji/treningu `TEST_INDOOR_CLIMB`, a po sprzątaniu `Verify` z kodem `0`.

1. **Test 1 (Migracja historyczna v2 po aktualizacji):** po uruchomieniu zaktualizowanej aplikacji na Pixel 10 potwierdzić snackbar migracji (`16` przeliczonych sesji), sprawdzić `Wspinaczka ` (`id=476`, `467`) -> niezerowe przewyższenia (`~30 m` / `~37 m`) przy nietkniętych wynikach `Spacer` / `Rower`.
2. **Test 2 (Nowa definicja halowa bez mapy i bez GPS):** utworzyć `TEST_INDOOR_CLIMB` (`Sport halowy = ON`, `altitude/totalAscent/totalDescent = ON`, `map = OFF`), zsynchronizować na Pixel Watch 4, uruchomić sesję na zegarku (a następnie na telefonie, w tym 2 min z wygaszonym ekranem) — sprawdzić brak wymogu `ACCESS_FINE_LOCATION`, start wysokości od `0 m`, reakcję po wejściu po 1 piętrze (~`+3 m`) i zejściu (`-3 m`), a po zakończeniu usunąć dane `TEST_*`.

---

## 5. Atomowy Plan Implementacji (Backward-planned od DoD)

Łańcuch zależności od DoD wstecz:
`DoD (Krok 6) <- Krok 5 (Migracja historyczna v2) <- Krok 4 (UI Checkbox + 7 języków) <- Krok 3 (Fallback barometru bez GPS + Hardware/Permissions) <- Krok 2 (ElevationProcessor profil halowy + wszystkie ścieżki obliczeń) <- Krok 1 (Stałe + Model/Room 27->28 & 25->26 + Sync/SAE)`.

- [x] **Krok 1: Model `isIndoor`, idempotentne migracje Room (`:mobile` `27->28`, `:wear` `25->26`) oraz kontrakty sync / `.SAE` / R8**
  - **Warunek wstępny:** Czysty branch `feat/indoor-elevation-barometer-fallback` z aktualnym `AppDatabase` (`:mobile` v27 [AppDatabase.kt:21](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt#L21), `:wear` v25 [AppDatabase.kt:16](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/data/db/AppDatabase.kt#L16)).
  - **Pliki do modyfikacji:**
    - `mobile/.../AppConstants.kt`, `wear/.../AppConstants.kt`
    - `mobile/.../data/model/BaseType.kt`
    - `mobile/.../data/model/WorkoutDefinition.kt`, `wear/.../data/model/WorkoutDefinition.kt`
    - `mobile/.../data/db/WorkoutEntity.kt`, `wear/.../data/db/WorkoutEntity.kt`
    - `mobile/.../data/db/AppDatabase.kt`, `mobile/.../di/DatabaseModule.kt`
    - `wear/.../data/db/AppDatabase.kt`, `wear/.../di/DatabaseModule.kt`
    - `mobile/.../data/db/WorkoutDao.kt`, `wear/.../data/db/WorkoutDao.kt`
    - `mobile/.../data/MobileWorkoutSummarySyncManager.kt`, `wear/.../presentation/workout/WearSyncService.kt`
    - `mobile/.../data/model/ActivityExportModel.kt`, `mobile/.../data/ExportImportManager.kt`, `mobile/.../presentation/phoneworkout/PhoneActiveSessionStore.kt`
    - Testy: aktualizacja `mobile/.../DatabaseIndexMigrationTest.kt`, `mobile/.../DatabaseMigration26To27Test.kt`, `wear/.../DatabaseIndexMigrationTest.kt`; nowe `DatabaseMigration27To28Test` (`:mobile`) i `DatabaseMigration25To26Test` (`:wear`); rozszerzenie `GsonSerializationRoundTripTest` (`:mobile`), `MobileSummarySyncTest` i `WearSyncAckAndDeleteTest` (`:wear`).
  - **Zakres techniczny:** Dodanie `ELEVATION_THRESHOLD_INDOOR_BAROMETER = 1.5`, `BaseType.DEFAULT_INDOOR_BASE_TYPES`, kolumn `isIndoor` (`@ColumnInfo(defaultValue = "0") @SerializedName("isIndoor")`), idempotentnych migracji Room (`addColumnIfNotExists` + backfill `baseType` + dopasowanie nazw w Kotlinie `Locale.ROOT`), ochrony legacy JSON w `WearSyncService`, zachowania `isIndoor` w obu `WorkoutDao`, `.SAE` i `PhoneActiveSessionStore`.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest :wear:testDebugUnitTest` w 100% zielone (w tym wszystkie 5 testów migracji Room oraz testy round-trip/legacy JSON).

- [x] **Krok 2: Profil halowy `ElevationProcessor` (`:mobile` i `:wear` 1:1) + podpięcie `isIndoor` we wszystkich punktach obliczeń**
  - **Warunek wstępny:** Krok 1 ukończony (`WorkoutEntity.isIndoor` i `ELEVATION_THRESHOLD_INDOOR_BAROMETER` dostępne w obu modułach).
  - **Pliki do modyfikacji:**
    - `mobile/.../data/ElevationProcessor.kt`, `wear/.../presentation/workout/ElevationProcessor.kt`
    - `wear/.../presentation/workout/WorkoutLogger.kt`, `wear/.../presentation/workout/WorkoutMath.kt`, `wear/.../presentation/workout/WorkoutService.kt` (snapshot `activeIsIndoor` / `activeBaseType`, przekazanie do loggera i `performSave`), `wear/.../presentation/workout/OrphanedWorkoutRecoveryManager.kt`
    - `mobile/.../data/SessionRepository.kt`, `mobile/.../data/WorkoutRepository.kt`, `mobile/.../data/GpxImporter.kt`
    - `mobile/.../presentation/phoneworkout/PhoneWorkoutLogger.kt`, `mobile/.../presentation/phoneworkout/PhoneWorkoutService.kt` (snapshot `isIndoor` w `WorkoutEntity` oraz `saveCheckpoint()` [L790-L807](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/phoneworkout/PhoneWorkoutService.kt#L790-L807)), `mobile/.../presentation/phoneworkout/PhoneWorkoutSessionController.kt`
    - Testy: rozszerzenie `ElevationProcessorTest` (`:wear`), `OrphanedWorkoutRecoveryTest` (`:wear`), `ElevationAndRecalculationTest` (`:mobile`), `PhoneWorkoutTest` (`:mobile`).
  - **Zakres techniczny:** Profil halowy (`Median(3)`, `EMA τ = 1.0 s`, `1.5 m`, `+3.0 / -6.0 m/s`, `stationaryGating = false`) aktywowany wyłącznie dla `isIndoor && source == ElevationSource.BAROMETER`; `inferSourceFromPoints(points, isIndoor)`; podpięcie `isIndoor` we wszystkich loggerach, serwisach, `trimWorkout`, `SessionRepository` i crash recovery.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest :wear:testDebugUnitTest` w 100% zielone (w tym poprawne matematycznie BVA `1.49/1.50/1.51 m` i `1.4/1.6 m`, krótkie 3–4 s bouldery z odpadnięciem, ujemna wysokość `-3 m`, szum `1.2 m`, `isIndoor + GPS = 5.0 m` oraz zero regresji outdoor).

- [x] **Krok 3: Fallback barometru bez fixu GPS w `AltitudeManager` (`:wear` i `:mobile`) oraz selektywny plan sprzętu i uprawnień**
  - **Warunek wstępny:** Krok 2 ukończony (`WorkoutService` i `PhoneWorkoutService` utrzymują `activeIsIndoor` / `definition.isIndoor`).
  - **Pliki do modyfikacji:**
    - `wear/.../presentation/workout/AltitudeManager.kt`, `mobile/.../data/AltitudeManager.kt`
    - `wear/.../presentation/workout/LiveStreaming.kt` (`WorkoutHardwarePlanner` + normalizacja `"-0 m"`), `wear/.../presentation/workout/DynamicWorkoutScreen.kt` (normalizacja `"-0 m"`)
    - `wear/.../presentation/workout/WorkoutService.kt` (przeniesienie `requiredHardware = resolve(...)` przed `altitudeManager.reset(...)`, odczyt `hasLocationPermission`, blokada GPS altitude dla `activeIsIndoor && !hasHardwareBarometer` w `onLocationResult` i `elevationSource = NONE`)
    - `mobile/.../presentation/phoneworkout/PhoneSensorCapabilities.kt`, `mobile/.../presentation/phoneworkout/PhoneWorkoutLogger.kt` (normalizacja `"-0 m"`), `mobile/.../presentation/phoneworkout/PhoneWorkoutService.kt` (tryb względny + `!altitudeManager.isRelativeMode()` w `handleResume` i `handleRefreshPermissions`)
    - Testy: rozszerzenie `AltitudeManagerTest` (`:wear`), `ElevationAndRecalculationTest` (`:mobile`), `WorkoutSensorActivationTest` / `WearPermissionDeniedUiTest` (`:wear`), `PhoneWorkoutTest` (`:mobile`).
  - **Zakres techniczny:** `relativeBarometerMode` + `initialReferenceAltitude` + wczesny `return` w `setGpsAltitude()` (zero skoku `+140 m` i zero dryftu z 50 fixów GPS); odpięcie GPS i `ACCESS_FINE_LOCATION` dla samych metryk wysokości gdy `isIndoor = true`; ciągłość wysokości przy crash recovery (`recoveredLastAltitude`); brak `"-0 m"`.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest :wear:testDebugUnitTest` w 100% zielone (pełna tablica decyzyjna `AltitudeManager`, 50-fix test anty-dryftu, brak GPS altitude przy `isIndoor && !hasBarometer`).

- [x] **Krok 4: UI checkbox „Sport halowy” w `WorkoutDefinitionEditScreen` i tłumaczenia w 7 językach `MobileTexts`**
  - **Warunek wstępny:** Krok 1 ukończony (`WorkoutDefinition.isIndoor` i `BaseType.isDefaultIndoor` dostępne w `:mobile`).
  - **Pliki do modyfikacji:**
    - `mobile/.../presentation/definitions/WorkoutDefinitionEditScreen.kt`
    - `mobile/.../MobileTexts.kt` + `TextsMobile{PL,EN,DE,ES,FR,IT,PT}.kt`
    - Testy: nowy `WorkoutDefinitionEditScreenUiTest` (`:mobile`) + `MobileLocalizationConsistencyTest`.
  - **Zakres techniczny:** Wiersz `Checkbox` + `DEF_INDOOR_SPORT` + `DEF_INDOOR_SPORT_DESC`, auto-ustawianie dla nowej definicji przy zmianie `BaseType` (dopóki użytkownik nie kliknie ręcznie), usunięcie auto-zaznaczania `map` przez `altitude`/`totalAscent`/`totalDescent` gdy `isIndoor = true`, oraz kompletne tłumaczenia w 7 językach.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest` w 100% zielone (w tym `WorkoutDefinitionEditScreenUiTest` i `MobileLocalizationConsistencyTest`).

- [x] **Krok 5: Jednorazowa, bezpieczna migracja historycznych treningów halowych v2 (`:mobile` i `:wear`)**
  - **Warunek wstępny:** Kroki 1–2 ukończone (`MIGRATION_27_28` / `MIGRATION_25_26` backfilują `isIndoor = 1`, a `ElevationProcessor` obsługuje profil halowy).
  - **Pliki do modyfikacji:**
    - `mobile/.../data/ElevationMigrationManager.kt`
    - `wear/.../presentation/workout/WearElevationMigrationManager.kt`
    - Testy: rozszerzenie `ElevationMigrationManagerTest` (`:mobile`) i `WearElevationMigrationManagerTest` (`:wear`).
  - **Zakres techniczny:** Podbicie `TARGET_MIGRATION_VERSION = 2` w obu modułach; wyznaczenie `candidateWorkouts = if (onlyIndoor) workouts.filter { it.isIndoor } else workouts` **przed** `createPreMigrationBackup(candidateWorkouts)` (dla `currentVersion >= 1` -> `onlyIndoor = true`, dla `currentVersion == 0` -> `onlyIndoor = false`); przekazanie `isIndoor = originalWorkout.isIndoor`; weryfikacja spójności i atomowy rollback.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest :wear:testDebugUnitTest` w 100% zielone (scenariusze `v1 -> v2` bez serializowania outdoor w backupie, `v0 -> v2`, idempotentność `v2`, płaski `StrengthTraining` `0,0 m`, rollback po wstrzykniętym błędzie).

- [x] **Krok 6: Pełna weryfikacja Release R8, lint, niezależny review, PR/CI i wydanie `0.7.0`**
  - **Warunek wstępny:** Kroki 1–5 ukończone i zielone w testach jednostkowych.
  - **Zakres techniczny:**
    - Pełne testy `:mobile:testDebugUnitTest :wear:testDebugUnitTest`, `lint`, `assembleDebug`, `assembleRelease` (R8).
    - Niezależny przegląd `diff-reviewer` + testy regresyjne `qa-tester`.
    - Weryfikacja sprzętowa na Pixel 10 + Pixel Watch 4 (z bramką `verify_device_baseline.ps1`).
    - Aktualizacja `INDOOR_ELEVATION_PLAN.md` i `TODO.md`, PR z zielonym CI (`test` + wszystkie check-runs na SHA), merge do `master` oraz automatyczne wydanie `0.7.0` (`APP_BASE_VERSION_CODE = 8`) z wgraniem 4 APK na Dysk Google i usunięciem `/releases/`.
  - **Weryfikacja (DoD):** 100% zielonych testów lokalnie i na CI, `lint` `errors=0`, `0.7.0` na Dysku Google i czysty `/releases/`.
