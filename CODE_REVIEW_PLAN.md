# Kompleksowy Audyt Kodu, Architektury, Bezpieczeństwa, Wydajności i Plan Rozwoju — SportApp

> **Przeznaczenie dokumentu**: Główny, żywy plan inżynieryjny realizowany na nowej gałęzi **po domknięciu i zmergowaniu gałęzi `filtry`** (opisanej osobno w `FILTRY_MERGE_PLAN.md`).
> Wszystkie wykryte błędy, luki bezpieczeństwa, optymalizacje wydajnościowe, wdrożenie systemu **Feature Flag** (w tym wygaszenie Strava API) oraz testy automatyczne zostały pogrupowane według priorytetów w **7 niezależnych Sekcji (Etapów)**. **Po ukończeniu każdej Sekcji (oraz każdego kroku `[ ]` wewnątrz niej) aplikacja mobilna i zegarkowa kompiluje się bezbłędnie, przechodzi wszystkie testy i jest w pełni działająca.**

---

## 1. Zrozumienie Aplikacji, Architektury i Weryfikacja Założeń Biznesowych

### 1.1. Co aplikacja robi i jak jest zbudowana
- **Cel systemu**: Ekosystem sportowy składający się z aplikacji na zegarek **Wear OS (`:wear`)** oraz aplikacji towarzyszącej na telefon **Android (`:mobile`)** pod wspólnym identyfikatorem pakietu `com.example.sportapp` (`minSdk = 30`, `targetSdk = 35`, `compileSdk = 36`, Kotlin `2.2.10`, AGP `9.1.1`).
- **Moduł `:wear` (Zegarek)**:
  - Rejestracja treningów w tle przez usługę pierwszoplanową `WorkoutService` (`foregroundServiceType="health|location"`) z blokadą `PARTIAL_WAKE_LOCK`, `OngoingActivity` na tarczy zegarka i buforowanym zapisem punktów 1 Hz (`WorkoutLogger` -> baza Room `AppDatabase` v24).
  - Odczyt surowych sensorów (`SensorManager`: tętno, krokomierz, barometr + `FusedLocationProviderClient` GPS z kalibracją wysokości `AltitudeManager`) oraz wyliczanie kalorii modelem HRR (`CalorieCalculator`).
  - Dynamiczny ekran treningu `DynamicWorkoutScreen` (Wear Compose `1.5.0`, `SwipeDismissableNavHost`, `AmbientLifecycleObserver`), podsumowanie lokalnych statystyk `StatisticsScreen`, kafelek szybkiego startu `WorkoutTileService` oraz dwukierunkowa komunikacja `DataLayerManager` / `WearSyncService`.
- **Moduł `:mobile` (Telefon)**:
  - Centrum konfiguracji, analizy i integracji (Jetpack Compose Material 3, Hilt `2.59.2`, Room `AppDatabase` v25, Jetpack DataStore).
  - Kreator własnych dyscyplin sportowych `WorkoutDefinitionEditScreen` (wybór nazwy, typu bazowego, ikony, dystansu autolapa oraz macierzy `widoczność / nagrywanie / kolejność` dla 14 sensorów), synchronizowany na zegarek przez `/workout_definitions`.
  - Ekran główny z konfigurowalnymi widgetami okresowymi (`HomeScreen`), ekran trendów ogólnych (`OverallStatsScreen` z wykresami Vico), tabela historii aktywności (`ActivityListScreen` z sortowaniem, filtrowaniem, przycinaniem `ActivityTrimScreen`, porównywaniem `ActivityCompareScreen` oraz importem/eksportem `.GPX`, `.FIT`, `.SAE`, `.ZIP`).
  - Szczegóły treningu (`ActivityDetailScreen`) z interaktywną mapą Google Maps, automatycznymi okrążeniami (`LapManager`), strefami tętna (`HeartRateMath`) i do 13 wykresami serii czasowych.
  - Podgląd aktywności na żywo (`LiveTrackingScreen` + `LiveTrackingService`), dwukierunkowa integracja z **Google Health Connect**, eksport OAuth/REST do **Strava** (`StravaSyncWorker`) oraz system wsparcia autora **Google Play Billing** odblokowujący 6 wariantów ikon (`SupportScreen`, `IconManager`).
- **Mocne strony obecnego kodu**:
  - Konsekwentne użycie Hilt DI, Room KTX, Kotlin Coroutines/Flow oraz Material 3 / Wear Compose.
  - Buforowanie punktów w RAM w `WorkoutLogger` (zamiast zapisu SQLite co 1 sekundę) i algorytm dwóch wskaźników dla Best 1km Split w `WorkoutMath.kt:106`.
  - Bogata wielojęzyczność (7 języków na Mobile i Wear) oparta na typowanych interfejsach `MobileTexts` i `WearTexts` dostarczanych przez `CompositionLocal`.

### 1.2. Weryfikacja 7 Założeń Biznesowych względem Obecnego Kodu (Gap Analysis)

| # | Założenie biznesowe | Stan w obecnym kodzie | Wykryte luki i zagrożenia (`plik:linie`) | Status |
| :--- | :--- | :--- | :--- | :--- |
| **B1** | **Tworzenie dowolnych sportów zbierających dowolne dane** | Kreator na telefonie obsługuje 14 sensorów (`isVisible`, `isRecording`, `autoLapDistance`, `baseType`) i wysyła je na zegarek. | 1. Przycisk `+` na ekranie głównym telefonu filtruje wyłącznie sporty z GPS (`HomeViewModel.kt:56–61`), ukrywając wszystkie sporty halowe/siłowe.<br>2. Zmiana nazwy istniejącego sportu odłącza jego ustawienia widoku szczegółów (`ActivityDetailSettingsManager.kt` używa `activityName` zamiast stabilnego ID) oraz rozdziela statystyki historyczne.<br>3. `WorkoutService.kt:249, 393–403, 522–548` fizycznie uruchamia GPS i wszystkie sensory sprzętowe nawet wtedy, gdy użytkownik je wyłączył w definicji sportu. | ⚠️ Wymaga poprawek |
| **B2** | **Wyświetlanie danych w dowolnej kolejności wybranej przez użytkownika** | Działa zmiana kolejności sensorów w definicji sportu (strzałki góra/dół), widgetów na Home/Watch/OverallStats oraz widgetów i wykresów w `ActivityDetail`. | **Doprecyzowanie właściciela**: Mapa **nigdy nie ma być pokazywana na zegarku** (jest wyłącznie na telefonie; `WorkoutSensor.MAP` służy do włączenia zapisu śladu GPS). Na telefonie w `LiveTrackingScreen.kt:284, 369–373` ograniczenie widoku do 4 widgetów pod mapą jest celowe, aby mapa zawsze zajmowała większość ekranu (~75% wysokości) — dodamy poziomą paginację (`HorizontalPager` po 4 widgety) w dolnym pasku 25% bez zmniejszania mapy. | ⚠️ Drobne ulepszenie paginacji na Mobile |
| **B3** | **Dowolne filtrowanie po sportach** | Wielokrotny wybór typów sportów działa w `ActivityListScreen` i `OverallStatsScreen`; gałąź `filtry` dodaje filtry zakresowe metryk. | 1. Błędy na gałęzi `filtry` (brak przycisku Reset, `null` metryki indoor jako `0.0`, ukryte `selectedIds` — patrz `FILTRY_MERGE_PLAN.md`).<br>2. W `OverallStatsScreen.kt:180–218` brak możliwości wyczyszczenia raz ustawionego filtra dat. | ⚠️ Po domknięciu `filtry` + poprawce `OverallStats` |
| **B4** | **Łączenie komórki z zegarkiem Wear OS** | Działa wymiana przez `DataClient`, `MessageClient`, `NodeClient` pod wspólnym `applicationId`. | 1. Brak `CapabilityClient` — wiadomości wysyłane są do każdego węzła z `connectedNodes`, bez sprawdzenia czy ma zainstalowaną aplikację.<br>2. Brak czytelnego wskaźnika stanu połączenia z zegarkiem w UI telefonu. | ⚠️ Wymaga dopracowania |
| **B5** | **Synchronizacja i widoczność treningu po problemach z łącznością Watch <-> Phone** | `DataLayerManager` wysyła treningi jako `Asset` pod `/db_workouts/{id}`, a `WorkoutRepository` wysyła usunięcia pod `/deleted_workouts/{id}`. | **Poważne ryzyko utraty synchronizacji**:<br>1. `DataLayerManager.kt:77–80` ustawia `isSynced = 1` w bazie zegarka **natychmiast po lokalnym `putDataItem`**, bez potwierdzenia (ACK) zapisu z telefonu! Jeśli `SyncService.processWorkoutAsset` rzuci wyjątek (`SyncService.kt:190`) lub bufor Play Services wygaśnie, trening ma już `isSynced = 1` i nawet „Wymuś synchronizację" nigdy go nie ponowi.<br>2. Zsynchronizowane `DataItem` (`/db_workouts/*`, `/deleted_workouts/*`, `/id_updates/*`) **nigdy nie są usuwane** z `DataClient`, bez końca powiększając magazyn Play Services.<br>3. `SyncService.kt:120, 169` nadpisuje rekord przez `REPLACE`, co kaskadowo kasuje `workout_laps` i nie wywołuje `LapManager`.<br>4. `SyncService.kt:50` używa niezwiązanego `CoroutineScope` bez `onDestroy()` / `WorkManager` dla ciężkich transferów. | 🔴 Krytyczne luki |
| **B6** | **Przesyłanie danych na żywo do komórki w trakcie aktywności (np. rower)** | Zegarek wysyła `/workout_data`, a telefon prezentuje `ActiveWorkoutCard` oraz `LiveTrackingScreen` z blokadą dotyku i mapą. | **Doprecyzowanie właściciela**: Rysowanie trasy z GPS telefonu (`LiveTrackingService`) było celowe, aby ograniczyć ciągłe wybudzanie Bluetooth zegarka. Obecnie jednak zegarek i tak wysyła `DataClient.putDataItem` co 1–2 s nawet przy wygaszonym telefonie! Rozwiązanie: wyłączyć ciągły 1 Hz `DataClient`, przejść na transmisję na żądanie (`MessageClient` co `3–5 s` tylko gdy ekran `LiveTrackingScreen` jest otwarty + jednorazowe dociągnięcie dotychczasowego śladu po otwarciu ekranu) przy zachowaniu rysowania trasy na telefonie i niskiego zużycia baterii. Dodatkowo `HomeViewModel.kt:99–104` wymaga sprawdzania świeżości `timestamp`. | 🔴 Wysoki potencjał oszczędności baterii |
| **B7** | **Odporność na koniec baterii w zegarku i komórce (brak utraty danych po naładowaniu)** | Zegarek tworzy rekord z `isFinished = false`, wykonuje autosave co 60 s i ma `batteryReceiver` dla `1..5%`. | **Krytyczna luka utraty danych**:<br>1. Gdy zegarek wyłączy się nagle (np. spadek napięcia z `8% -> 0%` na mrozie z GPS, restart OS, crash), trening zostaje w bazie zegarka z `isFinished = 0` (`WorkoutService.kt:197, 515`), a bufor RAM z ostatnich do 60 s (`WorkoutLogger.kt:36`) przepada.<br>2. Po naładowaniu i włączeniu aplikacji **brak jakiegokolwiek mechanizmu Startup Recovery**, a `WorkoutDao.getUnsyncedWorkouts()` (`wear/.../WorkoutDao.kt:41`) pobiera **wyłącznie `WHERE isSynced = 0 AND isFinished = 1`** — osierocony trening z zapisanymi punktami zostaje na zawsze niewidoczny dla synchronizacji!<br>3. Gdy bateria spadnie do `5%`, `batteryReceiver` (`WorkoutService.kt:118`) zapisuje `isFinal = true` **bez zatrzymania treningu**, powodując niespójność stanu przy dalszym działaniu lub podłączeniu ładowarki.<br>4. Na telefonie po rozładowaniu baterii tabela `live_location_points` zachowuje śmieciowe punkty poprzedniej sesji. | 🔴 Krytyczna luka utraty danych |

---

## 2. Wykryte Problemy Techniczne (Bezpieczeństwo, Stabilność, Wydajność)

### 2.1. Bezpieczeństwo i Prywatność (Security Review)

#### 🔴 [SEC-01] Zahardkodowane poświadczenia prywatne (`STRAVA_CLIENT_SECRET`, klucze API) w kodzie źródłowym
- **Lokalizacja**: `mobile/src/main/java/com/example/sportapp/data/strava/network/StravaAuthenticator.kt` (linie `28–29`) oraz `mobile/build.gradle.kts` (linie `30–31`)
- **Wpływ i przyczyna**: W `StravaAuthenticator.kt` wpisano jawnie `clientId` oraz produkcyjny `clientSecret` wprost w pliku `.kt` śledzonym przez Git. Właściciel zrotował już klucz w panelu Strava i nowy sekret został zapisany wyłącznie w ignorowanym przez Git `local.properties`.
- **Koszt i ryzyko**: `S` | Zakres: `StravaAuthenticator.kt`, `mobile/build.gradle.kts`, `wear/build.gradle.kts` | Ryzyko: Niskie.
- **Proponowane rozwiązanie**:
  1. Usunąć wszystkie zahardkodowane sekrety i identyfikatory prywatne z kodu źródłowego (`.kt` / `build.gradle.kts`).
  2. Pobierać dane prywatne (`clientId`, `clientSecret`, `MAPS_API_KEY`) wyłącznie z ignorowanego w Git `local.properties` (lokalnie) lub zmiennych środowiskowych `System.getenv(...)` / GitHub Secrets (na CI), a przy wyłączonej fladze `feature.strava.enabled=false` wstrzykiwać puste ciągi `""` do `BuildConfig`.

#### 🟠 [SEC-02] Błąd wygasania subskrypcji Google Play Billing oraz objęcie testowego odblokowania progów wsparcia flagą konfiguracyjną
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/support/SupportScreen.kt` (linie `48–53`)
  - `mobile/src/main/java/com/example/sportapp/presentation/support/SupportViewModel.kt` (linie `77–79`)
  - `mobile/src/main/java/com/example/sportapp/data/billing/BillingRepository.kt` (linie `104–121`, `164–166`)
- **Wpływ i przyczyna**:
  1. **Doprecyzowanie właściciela**: Długie przytrzymanie nagłówka `"Wesprzyj autora"` (`onLongClick = { viewModel.debugUnlockAll() }`) jest obecnie **celowe i potrzebne do testów — ma nadal działać**. Zamiast je usuwać, obejmiemy je dedykowaną flagą `feature.billing_test_unlock.enabled=true` w `feature-flags.properties`, aby działało podczas testów i mogło zostać wyłączone jedną linią przed publiczną publikacją w Google Play.
  2. W `BillingRepository.processPurchases` dla rzeczywistych zakupów użyto operatora `_purchasedTiers.value += activeTiers` (linia `120`), który nigdy nie usuwa wygasłych subskrypcji miesięcznych, a ponadto wywołania `INAPP` i `SUBS` nadpisują się asynchronicznie bez atomowego złożenia obu list i bez resetu `activeIconTier` po wygaśnięciu subskrypcji.
- **Koszt i ryzyko**: `S` | Zakres: `SupportScreen.kt`, `SupportViewModel.kt`, `BillingRepository.kt`, `feature-flags.properties` | Ryzyko: Niskie.
- **Proponowane rozwiązanie**: Zachować działanie `onLongClick -> debugUnlockAll()` sterowane flagą `featureFlags.isBillingTestUnlockEnabled` (domyślnie `true` na czas testów, z osobną flagą w pamięci/DataStore tak, aby odświeżenie Play Billing nie kasowało testowego odblokowania, dopóki flaga jest włączona), a dla rzeczywistych zakupów złożyć wynik `queryPurchasesAsync(INAPP)` + `queryPurchasesAsync(SUBS)` atomowo (`inappTiers + subsTiers`) oraz resetować `activeIconTier` do `0` po wygaśnięciu subskrypcji (gdy tryb testowego odblokowania nie jest aktywny).

#### 🔴 [SEC-03] Logowanie tokenów `Bearer`, `refresh_token` i pełnych śladów GPS do `Logcat` w buildzie produkcyjnym
- **Lokalizacja**: `mobile/src/main/java/com/example/sportapp/di/StravaNetworkModule.kt` (linie `24–30`, `52–54`)
- **Wpływ i przyczyna**: `HttpLoggingInterceptor` ma na stałe ustawiony poziom `Level.BODY` (bez sprawdzenia `BuildConfig.DEBUG`) i jest dodany **po** `StravaInterceptor`, przez co każdy request wypisuje do systemowego logu pełny nagłówek `Authorization: Bearer <token>`, parametry `client_secret`/`refresh_token` oraz binarną/XML zawartość wysyłanej trasy GPS domu użytkownika.
- **Koszt i ryzyko**: `S` | Zakres: `StravaNetworkModule.kt` | Ryzyko: Zerowe.
- **Proponowane rozwiązanie**:
  ```kotlin
  // Przed:
  level = HttpLoggingInterceptor.Level.BODY
  // Po:
  level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
  redactHeader("Authorization")
  ```

#### 🟠 [SEC-04] Niezaszyfrowane tokeny OAuth w DataStore oraz eksport wrażliwych danych przez Auto Backup / Device Transfer
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/data/strava/StravaStorage.kt` (linie `13–38`)
  - `mobile/src/main/res/xml/backup_rules.xml` (linie `8–13`)
  - `mobile/src/main/res/xml/data_extraction_rules.xml` (linie `6–19`)
  - `mobile/src/main/AndroidManifest.xml` (linie `51–53`) oraz `wear/src/main/AndroidManifest.xml` (linia `27`)
- **Wpływ i przyczyna**: Tokeny OAuth Stravy są zapisywane jawnym tekstem w `strava_prefs.preferences_pb`. Jednocześnie oba pliki reguł backupu (`backup_rules.xml` i `data_extraction_rules.xml`) są zakomentowanymi szablonami Android Studio, a `wear/AndroidManifest.xml` ma `android:allowBackup="true"` bez żadnych reguł wykluczeń. Tokeny sesyjne trafiają bez szyfrowania do kopii chmurowej i transferu D2D.
- **Koszt i ryzyko**: `S/M` | Zakres: `StravaStorage.kt`, `backup_rules.xml`, `data_extraction_rules.xml`, `wear/AndroidManifest.xml` | Ryzyko: Niskie.
- **Proponowane rozwiązanie**: Szyfrować tokeny w `StravaStorage` kluczem AES-GCM z `AndroidKeyStore` (z bezpiecznym blokiem `runCatching`, który przy błędzie deszyfrowania starych jawnych tokenów po aktualizacji lub migracji D2D czyści preferencje do stanu „niepołączono" zamiast crashować aplikację) oraz jawnie wykluczyć `datastore/strava_prefs.preferences_pb` z `<cloud-backup>` i `<device-transfer>` w `data_extraction_rules.xml` i `backup_rules.xml`.

#### 🟠 [SEC-05] Brak ochrony CSRF (`state`) w przepływie OAuth `sportapp://strava` i błędny `android:autoVerify="true"`
- **Lokalizacja**:
  - `mobile/src/main/AndroidManifest.xml` (linie `73–78`)
  - `mobile/src/main/java/com/example/sportapp/presentation/settings/StravaSettingsScreen.kt` (linie `117–127`)
  - `mobile/src/main/java/com/example/sportapp/MainActivity.kt` (linie `535–564`)
- **Wpływ i przyczyna**: `android:autoVerify="true"` działa wyłącznie dla zweryfikowanych linków `https://` (Android App Links), a nie dla własnego schematu `sportapp://`. Ponadto żądanie OAuth nie generuje jednorazowego losowego parametru `state`, więc dowolna aplikacja lub link w przeglądarce wywołujący `sportapp://strava?code=...` może wymusić podpięcie obcego konta Strava (OAuth CSRF).
- **Koszt i ryzyko**: `S` | Zakres: `AndroidManifest.xml`, `StravaSettingsScreen.kt`, `MainActivity.kt`, `StravaStorage.kt` | Ryzyko: Niskie.
- **Proponowane rozwiązanie**: Generować kryptograficzny `UUID`/`SecureRandom` `oauth_state`, zapisywać go tymczasowo przed otwarciem Custom Tab i weryfikować zgodność `data.getQueryParameter("state")` w `MainActivity.handleStravaCallback`, a `<intent-filter>` schematu `sportapp://strava` przenieść z `.MainActivity` (bez nieskutecznego `autoVerify="true"`) do dedykowanego `<activity-alias android:name=".StravaCallbackAlias" android:targetActivity=".MainActivity" android:exported="true" android:enabled="${ENABLE_STRAVA_DEEPLINK}">`, który można całkowicie wyłączyć manifest placeholderem przy `feature.strava.enabled=false`.

#### 🟠 [SEC-06] Zbyt szeroki `FileProvider`, wycieki plików tymczasowych w `cacheDir` oraz brak sanityzacji nazw plików (Path Traversal)
- **Lokalizacja**:
  - `mobile/src/main/res/xml/file_paths.xml` (linia `3`)
  - `mobile/src/main/java/com/example/sportapp/data/strava/StravaSyncWorker.kt` (linie `57–58`, `95`)
  - `mobile/src/main/java/com/example/sportapp/data/export/FitExporter.kt` (linie `20`, `139`)
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListViewModel.kt` (linie `314–323`)
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailViewModel.kt` (linie `428–434`, `486–489`)
- **Wpływ i przyczyna**:
  1. `file_paths.xml` udostępnia cały katalog główny `cacheDir` (`path="."`) zamiast izolowanego podkatalogu `path="exports/"`.
  2. `StravaSyncWorker` i `FitExporter` usuwają pliki tymczasowe treningów tylko w ścieżce sukcesu — przy błędzie sieci lub wyjątku pliki z pełną trasą GPS zostają na stałe w `cacheDir`.
  3. Nazwa eksportowanego pliku budowana jest bezpośrednio z `workout.activityName` (którą użytkownik wpisuje ręcznie lub importuje z zewnętrznego pliku `.sae`), zastępując tylko spację i dwukropek — nazwa zawierająca `../` lub `/` może wyjść poza katalog `exports/`.
- **Koszt i ryzyko**: `S` | Zakres: 5 plików w `:mobile` | Ryzyko: Niskie.
- **Proponowane rozwiązanie**: Zawęzić `file_paths.xml` do `<cache-path name="export_cache" path="exports/" />`, opakować pliki tymczasowe w `try { ... } finally { tempFile.delete() }` oraz wydzielić wspólną funkcję `sanitizeExportFileName(raw: String)` zastępującą wszystkie znaki spoza `[\p{L}\p{N}._-]` znakiem `_` i sprawdzającą `file.canonicalPath.startsWith(exportDir.canonicalPath)`.

#### 🟠 [SEC-07] Brak limitów rozmiaru i zabezpieczeń parsera przy imporcie zewnętrznych plików `.SAE` i `.GPX`
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/data/ExportImportManager.kt` (linie `46–63`)
  - `mobile/src/main/java/com/example/sportapp/data/GpxImporter.kt` (linie `126–180`)
- **Wpływ i przyczyna**:
  1. `importFromSae` wczytuje cały plik `InputStreamReader.readText()` do pojedynczego `String` w RAM bez sprawdzenia rozmiaru pliku (ryzyko `OutOfMemoryError` przy dużym lub złośliwym pliku) oraz wykonuje 3 osobne inserty (`insertWorkout`, `insertPoints`, `insertLaps`) bez `@Transaction` (częściowy zapis przy błędzie w połowie pliku) i bez walidacji zakresów współrzędnych / duplikatów.
  2. `GpxImporter.parseGpx` nie ustawia limitu rozmiaru strumienia / liczby punktów i nie blokuje jawnie `FEATURE_PROCESS_DOCDECL` w parserze XML.
- **Koszt i ryzyko**: `S` | Zakres: `ExportImportManager.kt`, `GpxImporter.kt`, `WorkoutDao.kt` | Ryzyko: Niskie.
- **Proponowane rozwiązanie**: Dodać limit rozmiaru importowanego strumienia (np. `50 MB`) i limit punktów (np. `200 000`), jawnie wyłączyć `XmlPullParser.FEATURE_PROCESS_DOCDECL`, walidować zakresy `lat in -90.0..90.0`, `lon in -180.0..180.0`, `durationSeconds >= 0` oraz zapisywać importowany trening wraz z punktami i okrążeniami w jednej transakcji Room `@Transaction`.

#### 🟠 [SEC-08] Wyłączony R8/ProGuard (`isMinifyEnabled = false`) i puste `proguard-rules.pro` w buildach Release
- **Lokalizacja**:
  - `mobile/build.gradle.kts` (linia `38`) oraz `mobile/proguard-rules.pro`
  - `wear/build.gradle.kts` (linia `35`) oraz `wear/proguard-rules.pro`
- **Wpływ i przyczyna**: Wydania `release` nie obfuskują kodu ani nie usuwają nieużywanych zasobów (`isShrinkResources`), co zwiększa rozmiar AAB/APK (szczególnie krytyczne na Wear OS z pełnym zestawem `material-icons-extended`!) i ułatwia analizę wsteczną. Jednocześnie oba pliki `proguard-rules.pro` są puste, a projekt intensywnie korzysta z refleksji Gson (`TypeToken<List<WorkoutDefinition>>`, `TypeToken<List<WidgetItem>>`, `WorkoutEntity`, `WorkoutPointEntity`, `HealthData`, DTO Stravy) — samo przełączenie `isMinifyEnabled = true` bez reguł `-keep` zepsułoby synchronizację Data Layer i DataStore w `release`!
- **Koszt i ryzyko**: `M` | Zakres: `build.gradle.kts` i `proguard-rules.pro` obu modułów | Ryzyko: Średnie (wymaga testu `assembleRelease` i weryfikacji serializacji Gson).

---

### 2.2. Stabilność, Niezawodność, Baza Danych i Komunikacja (Reliability & Correctness)

#### 🔴 [BUG-01] Utrata treningu po rozładowaniu baterii lub nagłym wyłączeniu zegarka (brak Startup Recovery dla `isFinished = 0`)
- **Lokalizacja**:
  - `wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt` (linie `105–124`, `197`, `383`, `510–520`)
  - `wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutLogger.kt` (linie `36`, `138–156`)
  - `wear/src/main/java/com/example/sportapp/data/db/WorkoutDao.kt` (linie `41–42`)
- **Wpływ i przyczyna**:
  1. W trakcie treningu rekord w tabeli `workouts` ma `isFinished = false`, a autosave działa tylko co `60 s`. Jeśli bateria zegarka spadnie gwałtownie (np. z `8%` do `0%` na chłodzie przy włączonym GPS) lub system ubije proces przed odebraniem `1..5%` w `batteryReceiver`:
     - ostatnie do `60 s` punktów z `pointBuffer` w RAM ginie;
     - wszystkie wcześniejsze zapisane punkty zostają w Room pod rekordem z `isFinished = 0`, którego `getUnsyncedWorkouts()` (`WHERE isSynced = 0 AND isFinished = 1`) **nigdy nie zwróci i nigdy nie zsynchronizuje z telefonem**.
  2. Z kolei gdy `batteryReceiver` zadziała przy `5%`, wywołuje `performSave(isFinal = true)` i `syncAll()` **bez zatrzymania treningu** (`status` pozostaje `ACTIVE`), więc dalszy bieg lub późniejsza pauza (`performSave(isFinal = false)`) wprowadza sprzeczny stan `isFinished` i duplikuje pół-ukończone eksporty do Health Connect / Stravy!
- **Koszt i ryzyko**: `M` | Zakres: `WorkoutService.kt`, `WorkoutLogger.kt`, `WorkoutDao.kt`, `WearApp.kt` / `MainActivity.kt` | Ryzyko: Średnie.
- **Proponowane rozwiązanie**:
  1. Zmniejszyć interwał flushowania `WorkoutLogger.flushPoints()` i checkpointu nagłówka treningu z `60 s` do `15 s` (nadal `15x` mniej operacji I/O niż zapis 1 Hz, a maksymalna strata przy twardym odcięciu zasilania spada do kilku sekund).
  2. W `batteryReceiver`: przy osiągnięciu progu krytycznego (`<= 3%` bez podłączonej ładowarki `EXTRA_STATUS != BATTERY_STATUS_CHARGING`) wykonać kontrolowane `stopWorkout()` (zapis finalny + zwolnienie GPS/WakeLocka + próba syncu), a przy `5%` wykonać jedynie bezpieczny checkpoint `performSave(isFinal = false)`.
  3. Dodać **`OrphanedWorkoutRecoveryManager`** oraz lekki zapis metadanych aktywnej sesji w `DataStore` (`activeWorkoutId`, `status`, `lastCheckpointAt`): przy świeżym restarcie procesu podczas krótkiej pauzy (`PAUSED`) zaproponować użytkownikowi na zegarku wznowienie lub zakończenie treningu, natomiast po rozładowaniu/reboocie zegarka (gdy `WorkoutService` jest w stanie `IDLE`) automatycznie przeliczyć finalne statystyki (`WorkoutMath.calculateSessionStats`) dla osieroconych rekordów `WHERE isFinished = 0` na podstawie zapisanych `workout_points` (lub usunąć puste rekordy `0 pkt` i `durationSeconds == 0`), ustawić `isFinished = true, isSynced = false` i wyzwolić `dataLayerManager.syncActivities()`.

#### 🔴 [BUG-02] Zawodna synchronizacja offline Watch -> Phone (brak potwierdzenia ACK, brak czyszczenia `DataClient`, kasowanie `workout_laps`, niezwiązany `CoroutineScope`)
- **Lokalizacja**:
  - `wear/src/main/java/com/example/sportapp/presentation/workout/DataLayerManager.kt` (linie `51–87`)
  - `mobile/src/main/java/com/example/sportapp/data/SyncService.kt` (linie `50`, `69–81`, `122–193`)
  - `mobile/src/main/java/com/example/sportapp/data/db/WorkoutDao.kt` (linie `118–123`)
  - `wear/src/main/java/com/example/sportapp/presentation/workout/WearSyncService.kt` (linie `51`, `127–239`)
- **Wpływ i przyczyna**:
  1. **Przedwczesny `markAsSynced`**: `DataLayerManager.syncActivities()` wywołuje `workoutDao.markAsSynced(workout.id)` od razu po lokalnym `dataClient.putDataItem(...)`, zanim telefon w ogóle odbierze i zapisze trening w swojej bazie Room. W razie błędu po stronie telefonu przycisk „Wymuś synchronizację" nie wyśle już tego treningu ponownie.
  2. **Zapchanie bufora Data Layer**: Elementy `/db_workouts/{id}`, `/deleted_workouts/{id}` oraz `/id_updates/{id}` nigdy nie są usuwane (`dataClient.deleteDataItems(...)`) po przetworzeniu.
  3. **Kasowanie okrążeń (`workout_laps`) przy synchronizacji**: `WorkoutDao.updateWorkoutWithPoints` robi `insertWorkout` z `OnConflictStrategy.REPLACE`, co w SQLite oznacza `DELETE + INSERT` i wyzwala `ON DELETE CASCADE` na tabeli `workout_laps` (`AppDatabase.kt:117`), a `SyncService` nie wywołuje `LapManager.processLaps(...)` po zapisie punktów!
  4. **Cykl życia usługi**: Zarówno `SyncService`, jak i `WearSyncService` tworzą `CoroutineScope(SupervisorJob() + Dispatchers.IO)`, którego nie anulują w `onDestroy()`, a ciężkie przetwarzanie pliku Asset odbywa się po powrocie z `onDataChanged`, gdzie system Android może ubić odwiązaną `WearableListenerService`.
  5. **Krytyczna utrata niezsynchronizowanych treningów przy kolizji ID (`wear/.../WorkoutDao.kt:57–71`)**: Gdy na telefonie istnieje już trening o `id = 1` (np. zaimportowany z GPX/HC), a zegarek offline nagra dwa biegi (`id = 1` i `id = 2`), telefon zapisuje bieg `1` pod `localId = 2` i odsyła `/update_workout_id` (`1 -> 2`). Metoda `WorkoutDao.updateWorkoutId(1, 2)` na zegarku wywołuje `insertWorkout(id = 2)` z `OnConflictStrategy.REPLACE` — **bezpowrotnie nadpisując niezsynchronizowany bieg `id = 2` na zegarku i mieszając punkty obu biegów**! Ponadto budowanie w RAM pełnego `String` + `ByteArray` JSON (`DataLayerManager.kt:69`) oraz podwójna deserializacja przez `Map<String, Any>` (`SyncService.kt:130–136`) grozi `OutOfMemoryError` na zegarku przy całodniowych treningach (`10–12 h`, `36 000+` pkt).
- **Koszt i ryzyko**: `M/L` | Zakres: `DataLayerManager.kt`, `SyncService.kt`, `WearSyncService.kt`, `WorkoutDao.kt`, manifesty | Ryzyko: Średnie.
- **Proponowane rozwiązanie**:
  1. Wprowadzić dwustopniowe potwierdzenie **ACK** (`/workout_sync_ack/{wearId}`, z rejestracją `<intent-filter>` w `wear/src/main/AndroidManifest.xml`): zegarek oznacza `isSynced = 1` dopiero po otrzymaniu ACK z telefonu, po czym usuwa `/db_workouts/{wearId}` z `DataClient`. **Zrezygnować z nadpisywania klucza głównego `id` na zegarku (`updateWorkoutId`)** — zachować niezależne lokalne ID zegarka, a usuwanie i deduplikację między urządzeniami opierać na unikalnej parze `(startTime, activityName)` (lub osobnej kolumnie `remoteMobileId: Long?`).
  2. Strumieniować zapis/odczyt assetu JSON przez `JsonWriter` / `JsonReader` i plik tymczasowy (`Asset.createFromFd`), eliminując pełne kopie `Map<String, Any>` w RAM.
  3. W `SyncService.processWorkoutAsset`: używać bezpiecznego upsertu (`@Update` dla istniejącego rekordu zamiast `REPLACE`) oraz automatycznie generować i zapisywać `workout_laps` przez `LapManager`, gdy `autoLapDistance != null && autoLapDistance > 0`.
  4. Anulować `scope.cancel()` w `onDestroy()` usług nasłuchujących, a zapis dużych assetów delegować do `OneTimeWorkRequest`.

#### 🟢 [BUG-03] Uproszczone podejście do migracji Room (tylko bieżąca migracja pod indeksy `@Index`)
- **Lokalizacja**:
  - `wear/src/main/java/com/example/sportapp/data/db/AppDatabase.kt` (linia `16`)
  - `mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt` (linia `20`)
- **Doprecyzowanie właściciela**: Aplikacja działa obecnie wyłącznie na prywatnym urządzeniu właściciela — historyczne migracje ze starych wersji pośrednich (`19..23 -> 24`) nie są potrzebne i nie marnujemy na nie czasu. Wystarczy prosta migracja w przód (`24 -> 25` na `:wear` oraz `25 -> 26` na `:mobile`) wykonująca `CREATE INDEX IF NOT EXISTS ...`, aby nie utracić lokalnych treningów na urządzeniu właściciela przy dodawaniu indeksów wydajnościowych z `[PERF-01]`.

#### 🔴 [BUG-04] Kolizja `versionCode = 1` między aplikacją mobilną a zegarkową w Google Play
- **Lokalizacja**: `mobile/build.gradle.kts` (linie `17–21`) oraz `wear/build.gradle.kts` (linie `16–20`)
- **Wpływ i przyczyna**: Oba moduły używają tego samego `applicationId = "com.example.sportapp"` (wymagane przez Wearable Data Layer API!) oraz identycznego `versionCode = 1`. Google Play Console odrzuca wgranie dwóch artefaktów AAB (Phone + Wear OS) o tym samym `versionCode` w ramach jednej aplikacji.
- **Koszt i ryzyko**: `S` | Zakres: `mobile/build.gradle.kts`, `wear/build.gradle.kts` | Ryzyko: Zerowe.
- **Proponowane rozwiązanie**: Wprowadzić schemat prefiksowania `versionCode` (zgodny z zaleceniami Google dla Multi-APK/AAB Wear OS), np. `mobile`: `10_001` (`1xxxx`), `wear`: `20_001` (`2xxxx`) wyliczany ze wspólnej wersji bazowej w `gradle.properties`.

#### 🟠 [BUG-05] Wyciek natywnego kursora `DataItemBuffer`, obejście DI `MobileSettingsManager` i fałszywa karta aktywnego treningu w `HomeViewModel`
- **Lokalizacja**: `mobile/src/main/java/com/example/sportapp/presentation/home/HomeViewModel.kt` (linie `34`, `56–61`, `99–107`, `155–206`)
- **Wpływ i przyczyna**:
  1. W linii `99` `val dataItems = dataClient.dataItems.await()` nie wywołuje `dataItems.release()` w bloku `finally`, powodując wyciek pamięci natywnej Google Play Services przy każdym utworzeniu `HomeViewModel`.
  2. W linii `34` tworzona jest ręcznie nowa instancja `MobileSettingsManager(context)` zamiast wstrzyknięcia `@Singleton` przez Hilt `@Inject`, co utrudnia testy i dubluje obiekt menedżera.
  3. Przy starcie `HomeViewModel` (linie `100–104`) odczytywany jest stary `/workout_data` bez sprawdzenia jego `timestamp`. Jeśli poprzedni trening skończył się poza zasięgiem BT lub po rozładowaniu zegarka (`isFinished == false`), na ekranie głównym pojawia się fałszywa karta trwającego treningu z tykającym zegarem.
  4. W linii `59` `locationDefinitions` filtruje tylko sporty posiadające czujnik GPS, blokując start sportów indoor z przycisku `+`.
- **Koszt i ryzyko**: `S` | Zakres: `HomeViewModel.kt` | Ryzyko: Niskie.

#### 🟠 [BUG-06] Optymalizacja Live Tracking: oszczędność baterii zegarka przy zachowaniu rysowania mapy na telefonie, paginacja dolnego paska 4 widgetów i zdalne sterowanie
- **Lokalizacja**:
  - `wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt` (linie `459–508`)
  - `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt` (linie `95–176`, `220–272`)
  - `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt` (linie `190–206`, `369–418`)
- **Wpływ i przyczyna**:
  1. Zgodnie z założeniem właściciela telefon rysuje bieżącą trasę z własnego GPS (`LiveTrackingService`), aby nie zmuszać zegarka do ciągłego utrzymywania gęstego transferu GPS po Bluetooth, natomiast zegarek obecnie i tak wysyła `DataClient.putDataItem` co 1–2 s przez cały trening (nawet gdy telefon jest wygaszony w kieszeni!). Przejście na subskrypcję na żądanie (`/subscribe_live` -> `MessageClient` `/live_metrics` co `3–5 s` tylko przy otwartym ekranie na telefonie + jednorazowe dogranie śladu sprzed otwarcia ekranu) drastycznie obniży zużycie baterii zegarka przy zachowaniu pełnych danych na żywo.
  2. Brak możliwości zdalnego zapauzowania/wznowienia i zakończenia treningu z poziomu ekranu `LiveTrackingScreen` na kierownicy roweru (`/pause_resume_activity` i `/stop_activity`).
  3. Pod mapą celowo wyświetlane są maksymalnie 4 widgety naraz, aby mapa zajmowała ~75% ekranu (`weight(3f)` vs `weight(1f)`) — dodanie `HorizontalPager` (strony po 4 widgety) wewnątrz dolnego paska `weight(1f)` pozwoli przewijać kolejne metryki bez zabierania ani piksela mapie.
- **Koszt i ryzyko**: `M` | Zakres: `WorkoutService.kt`, `WearSyncService.kt`, `LiveTrackingViewModel.kt`, `LiveTrackingScreen.kt` | Ryzyko: Średnie.

#### 🟠 [BUG-07] Błędy matematyki treningowej, edycji (`trimWorkout`), okrążeń `>= 24h`, importu tras Health Connect i wielowątkowości `SimpleDateFormat`
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/data/WorkoutRepository.kt` (linie `110–175`, `327`)
  - `mobile/src/main/java/com/example/sportapp/data/LapManager.kt` (linie `76–79`)
  - `mobile/src/main/java/com/example/sportapp/healthconnect/ExerciseSyncUseCase.kt` (linie `180–210`)
  - `mobile/src/main/java/com/example/sportapp/data/GpxImporter.kt` (linie `32`, `210–231`)
  - `mobile/src/main/java/com/example/sportapp/data/export/FitExporter.kt` (linie `34–38`, `52`)
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailSettingsManager.kt` + `WorkoutDefinitionViewModel.kt:76–85`
- **Wpływ i przyczyna**:
  1. **`trimWorkout` nie przelicza prędkości, tempa ani okrążeń**: po przycięciu treningu w `WorkoutRepository.trimWorkout` pola `avgSpeedGps`, `avgSpeedSteps`, `avgPace`, `bestPace1km`, `maxSpeed`, `avgCadence`, `avgStepLength` oraz tabela `workout_laps` zachowują stare wartości sprzed przycięcia (psując zarówno ekran szczegółów, jak i nowe filtry z gałęzi `filtry`!).
  2. **`LapManager` psuje treningi `>= 24h`**: `LocalTime.parse(firstPoint.time)` rzuca wyjątek dla `"24:00:00"`, wpada w fallback `LocalTime.MIN` i daje ujemny `durationMillis`. Zwykłe parsowanie `"HH:mm:ss"` na sekundy (`h*3600 + m*60 + s`) całkowicie eliminuje problem.
  3. **Import tras GPS z Health Connect nigdy nie działa**: `ExerciseSyncUseCase.kt:183` wywołuje refleksję `sessionRecord.javaClass.getMethod("getExerciseRoute")`, która nie istnieje w Health Connect `1.1.0` (właściwe API to `sessionRecord.exerciseRouteResult`) i po cichu połyka `NoSuchMethodException`, zawsze zwracając pustą trasę `emptyList()`. Dodatkowo w `mobile/src/main/AndroidManifest.xml` oraz `HealthConnectManager.workoutPermissions` brakuje uprawnienia `android.permission.health.READ_EXERCISE_ROUTES` (oraz obsługi zgody `ExerciseRouteRequestContract` dla `ConsentRequired`).
  4. **`GpxImporter` ignoruje wagę i profil użytkownika (`healthData`)**, a **`FitExporter` wpisuje na sztywno `Gender.MALE, Age = 30`** dla każdego użytkownika.
  5. **Współdzielony `SimpleDateFormat`** w `WorkoutRepository.getActivityItemsFlow()` (`linia 327`) jest używany wielokrotnie wewnątrz operatora `Flow.map` bez synchronizacji (`SimpleDateFormat` nie jest thread-safe — należy użyć `DateTimeFormatter` z `java.time`).
  6. **Zmiana nazwy sportu** w `WorkoutDefinitionEditScreen` nie migruje ustawień w `ActivityDetailSettingsManager` (kluczowanych po `name`).

#### 🟠 [BUG-08] Naruszenia standardów Wear OS i `AGENTS.md` (brak UI odmowy uprawnień, `Column`, `Ambient`, lokalizacja powiadomień/kafelka)
- **Lokalizacja**:
  - `wear/src/main/java/com/example/sportapp/presentation/MainActivity.kt` (linie `78`, `153–159`, `181–344`)
  - `wear/src/main/java/com/example/sportapp/presentation/menu/WorkoutReadyScreen.kt` (linia `63`)
  - `wear/src/main/java/com/example/sportapp/presentation/menu/StatisticsScreen.kt` (linie `29–34`, `48`)
  - `wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt` (linie `20`, `96`, `270`, `602–603`)
  - `wear/src/main/java/com/example/sportapp/presentation/tiles/WorkoutTileService.kt` (linie `141`, `172`, `194`)
  - `wear/src/main/java/com/example/sportapp/complication/MainComplicationService.kt` (linie `14–41`)
- **Wpływ i przyczyna**:
  1. **Brak obsługi stanu `Permission Denied`**: `MainActivity.kt:153` ignoruje wynik `RequestMultiplePermissions() { }`. Gdy użytkownik odmówi `BODY_SENSORS` lub `ACCESS_FINE_LOCATION`, zegarek uruchamia trening bez żadnego komunikatu i zapisuje zera (wprost wbrew `AGENTS.md`).
  2. **Mapa tylko na telefonie (nieużywane zależności Maps w `:wear`)**: Zgodnie z decyzją właściciela mapa nie jest nigdy pokazywana na zegarku (`DynamicWorkoutScreen.kt:85` słusznie pomija `WorkoutSensor.MAP` w UI zegarka), natomiast w `wear/build.gradle.kts` i `wear/AndroidManifest.xml` pozostały nieużywane zależności `play-services-maps` / `maps-compose` oraz `com.google.android.geo.API_KEY` zwiększające rozmiar APK zegarka.
  3. **`WorkoutReadyScreen` używa `Column` zamiast `ScalingLazyColumn`**, co na małych okrągłych ekranach `192dp` lub przy powiększonej czcionce przycina przycisk powrotu.
  4. **Brak przekazania `isAmbient`** do pozostałych ekranów nawigacji na zegarku.
  5. **Zahardkodowany język polski (`TextsWearPL`)** w powiadomieniach `WorkoutService` i kafelku `WorkoutTileService`, a w `StatisticsScreen` wyświetlanie `widget.label` przesłanego w języku telefonu zamiast lokalizacji `widget.id` przez `LocalWearTexts`.
  6. **Szablonowa komplikacja `MainComplicationService`** wyeksportowana w `wear/AndroidManifest.xml:45–58` zwraca dni tygodnia po angielsku (`"Mon"`, `"Fri!"`).

#### 🔴 [BUG-09] Błąd eksportu dowolnej aktywności (`Missing android.support.FILE_PROVIDER_PATHS meta-data`)
- **Lokalizacja**:
  - `mobile/src/main/AndroidManifest.xml` (linia `249`)
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListViewModel.kt` (linie `354`, `363`)
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailViewModel.kt` (linia `430`)
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListScreen.kt` (linie `276–290`)
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt` (linie `157–162`)
- **Wpływ i przyczyna (potwierdzona w `git log`)**: W `<provider android:name="androidx.core.content.FileProvider">` wpisano błędną nazwę metadanych `android.support.FILE_PATHS` zamiast wymaganej przez AndroidX `android.support.FILE_PROVIDER_PATHS` (poprawny wpis `<meta-data android:name="android.support.FILE_PROVIDER_PATHS" ... />` został dodany w `83dcd145`, a następnie przypadkowo usunięty w commicie `96d3e889` — pozostał tylko błędny `android.support.FILE_PATHS`). Potwierdzono również w zmergowanych manifestach `debug` i `release`. W efekcie każde wywołanie `FileProvider.getUriForFile(...)` przy eksporcie `.gpx`, `.sae` i `.zip` (zarówno z listy aktywności, jak i z ekranu szczegółów) rzuca `IllegalArgumentException: Missing android.support.FILE_PROVIDER_PATHS meta-data`. Plik `mobile/src/main/res/xml/file_paths.xml` (`<cache-path name="export_cache" path="exports/" />`) oraz katalog zapisu `File(context.cacheDir, "exports")` są już spójne.
- **Koszt i ryzyko**: `S` | Zakres: `mobile/src/main/AndroidManifest.xml`, `ActivityListScreen.kt`, `ActivityDetailScreen.kt`, test regresyjny | Ryzyko: Zerowe.
- **Proponowane rozwiązanie**:
  1. W `mobile/src/main/AndroidManifest.xml:249` zamienić `android:name="android.support.FILE_PATHS"` na `android:name="android.support.FILE_PROVIDER_PATHS"`.
  2. W `ActivityListScreen.kt:276–290` i `ActivityDetailScreen.kt:157–162` dodać `clipData = ClipData.newRawUri(null, state.uri)` do `Intent.ACTION_SEND` (pewne przekazywanie `FLAG_GRANT_READ_URI_PERMISSION` na Android 10–15 / `targetSdk = 35`).
  3. Dodać test regresyjny Robolectric wywołujący prawdziwe `FileProvider.getUriForFile(context, "com.example.sportapp.fileprovider", file)` na pliku w `File(context.cacheDir, "exports")`.

#### 🟢 [CLEAN-01] Śmieciowe i martwe pliki śledzone w repozytorium Git oraz niespójności zależności
- **Lokalizacja**:
  - Śmieciowe pliki w Git: `mobile/src/main/new.xml`, `path/to/new/file.txt`, `wear/src/main/libs.versions.toml`
  - Puste zaślepki w `:mobile`: `TestDataGenerator.kt`, `ActivityListViewModelFactory.kt`, `HomeViewModelFactory.kt`, `ActivityDetailViewModelFactory.kt`, `OverallStatsViewModelFactory.kt`
  - Martwy kod w `:wear`: `tile/MainTileService.kt` ("Hello World!"), `MainDataScreen.kt` + `ActivityConfigParser.kt` + `WorkoutConfig.kt` + `assets/workout_walking.xml`, `WorkoutControlScreen` (funkcja w `WorkoutControlScreen.kt:22`), nieużywane composable w `wear/.../presentation/sensors/{HeartRate,Distance,Speed,StepCounter,Altitude,Pressure}Sensor.kt`
  - `wear/build.gradle.kts:107`: zahardkodowane `"org.robolectric:robolectric:4.11.1"` zamiast `libs.robolectric` (`4.16.1`), oraz `mobile/build.gradle.kts:120` (`ksp("androidx.hilt:hilt-compiler:1.2.0")` zamiast `libs.androidx.hilt.compiler`).

---

### 2.3. Wydajność i Czas Pracy na Baterii (Performance & Battery Optimization)

#### 🔴 [PERF-01] Brak indeksów SQLite (`@Index`) w bazie Room na `workout_points(workoutId)` oraz kolumnach filtrowania
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/data/db/WorkoutEntity.kt` (linie `8`, `53`)
  - `wear/src/main/java/com/example/sportapp/data/db/WorkoutEntity.kt` (linie `7`, `50`)
  - `mobile/src/main/java/com/example/sportapp/data/db/SyncMetadataEntity.kt`
- **Wpływ i przyczyna**: Tabela `workout_points` gromadzi `3 600` wierszy na każdą godzinę treningu (po 50 godzinach to `180 000` wierszy!), a kolumna `workoutId` **nie posiada indeksu `@Index`**. Każde wejście w szczegóły treningu, przycinanie, eksport GPX/FIT/SAE oraz synchronizacja na zegarku wykonuje pełny skan tabeli (`FULL TABLE SCAN`) po wszystkich punktach w historii aplikacji!
- **Proponowane rozwiązanie**: Dodać indeksy z migracją Room w obu modułach:
  - `workout_points`: `Index(value = ["workoutId"])`
  - `workouts`: `Index(value = ["startTime"])`, `Index(value = ["activityName"])`, `Index(value = ["isSynced", "isFinished"])`
  - `sync_metadata` (mobile): `Index(value = ["localRecordId"])`

#### 🔴 [PERF-02] Włączanie wszystkich sensorów sprzętowych i GPS `HIGH_ACCURACY` na zegarku niezależnie od definicji sportu
- **Lokalizacja**: `wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt` (linie `249`, `252`, `393–403`, `522–548`)
- **Wpływ i przyczyna**: `WorkoutService` zawsze uruchamia odbiornik GPS w trybie `PRIORITY_HIGH_ACCURACY`, diodę optyczną HR, licznik kroków oraz barometr — nawet dla treningów stacjonarnych (siłownia, joga, rozciąganie), w których użytkownik wyłączył GPS lub tętno (`isRecording = false`). Powoduje to niepotrzebne zużycie **40–60% baterii zegarka** (zwłaszcza gdy GPS w budynku bezskutecznie szuka satelitów z maksymalną mocą).
- **Proponowane rozwiązanie**: Rejestrować w `registerSensors()` oraz `startLocationUpdates()` wyłącznie te czujniki sprzętowe, od których zależy co najmniej jeden aktywny (`isRecording == true`) `WorkoutSensor` w `sportDefinition` (np. GPS tylko gdy nagrywane jest `MAP`, `DISTANCE_GPS`, `SPEED_GPS` lub `ALTITUDE`/`TOTAL_ASCENT`/`TOTAL_DESCENT` do jednorazowej kalibracji wysokości).

#### 🔴 [PERF-03] Algorytm `O(N^2)` z alokacją `SimpleDateFormat` wewnątrz pętli w `ActivityDetailViewModel.findBest1kmSegment`
- **Lokalizacja**: `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailViewModel.kt` (linie `350–390`)
- **Wpływ i przyczyna**: Kliknięcie kafelka „Najlepsze tempo 1 km" wykonuje podwójną pętlę `for (i) { for (j) }` i w wewnętrznej pętli tworzy **dwa obiekty `SimpleDateFormat("HH:mm:ss")`**! Dla 3-godzinnego roweru (`10 800` pkt) to w pesymistycznym przypadku dziesiątki milionów iteracji i zawieszenie wątku.
- **Proponowane rozwiązanie**: Zastąpić oknem przesuwnym dwóch wskaźników **`O(N)`** (`left`, `right`) operującym na zdekodowanych raz sekundach `IntArray` (analogicznie do `WorkoutMath.kt:106`). Czas wykonania spada z sekund do `< 1 ms`.

#### 🔴 [PERF-04] Mutacja stanu Compose bezpośrednio wewnątrz `Canvas.draw()` markera wykresu Vico (rekompozycja 60–120 Hz)
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt` (linie `374–384`)
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt` (linie `97`, `410`, `432`, `720`)
- **Wpływ i przyczyna**: Przesłonięta metoda `MarkerComponent.draw(...)` wywołuje `onMarkerShown?.invoke(index)` w każdej klatce rysowania wykresu, co aktualizuje stan `selectedIndex` na poziomie całego `ActivityDetailScreen` i wymusza rekompozycję całego drzewa (mapy oraz wszystkich widocznych wykresów!) w każdej klatce przesuwania palca. Dodatkowo po oderwaniu palca marker znika, ale `selectedIndex` nigdy nie wraca do `null`.
- **Proponowane rozwiązanie**: Przenieść aktualizację indeksu do `MarkerVisibilityChangeListener` (`onMarkerShown` / `onMarkerMoved` / `onMarkerHidden -> null`), odfiltrowywać identyczne indeksy (`if (lastIndex != newIndex)`) oraz wydzielić stan markera tak, aby rekomponował wyłącznie okrąg wskaźnika na `MapSection`.

#### 🟠 [PERF-05] Brak próbkowania punktów (LTTB) dla 13 wykresów Vico i polilinii mapy oraz przeliczanie wyłączonych wykresów
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailViewModel.kt` (linie `231–262`)
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityCompareViewModel.kt` (linie `133–171`)
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt` (linie `674–680`)
- **Wpływ i przyczyna**:
  1. `updateCharts` buduje listy obiektów `ChartEntry` dla wszystkich **13 wykresów**, nawet gdy użytkownik zostawił włączone tylko 2 wykresy w `settings.visibleCharts`, i przekazuje pełne `10 000+` punktów bez downsamplingu (otwarty punkt z `TODO.md:54`).
  2. `Polyline(points = data.route)` rysuje na mapie tysiące surowych punktów co 1 sekundę, a `BitmapFactory.decodeResource(..., R.drawable.finish_flag)` dekoduje i skaluje bitmapę synchronicznie na wątku UI podczas kompozycji mapy.
- **Proponowane rozwiązanie**:
  1. Wdrożyć czysty, deterministyczny algorytm **LTTB (Largest-Triangle-Three-Buckets)** redukujący serie wykresów powyżej `500` punktów do `500` reprezentatywnych punktów (zachowujących lokalne ekstrema min/max!).
  2. Generować dane wyłącznie dla aktywnych wykresów z `settings.visibleCharts`.
  3. Dodać uproszczenie polilinii mapy (Douglas-Peucker / tolerancja ~2–3 m powyżej `1 500` pkt) oraz cache'ować ikonę mety poza blokiem `GoogleMap`.

#### 🟠 [PERF-06] Brak wirtualizacji (`Column + verticalScroll` zamiast `LazyColumn`) w `OverallStatsScreen` i `HomeScreen` oraz brak agregacji SQL
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/OverallStatsScreen.kt` (linie `117–123`, `256–288`)
  - `mobile/src/main/java/com/example/sportapp/presentation/home/HomeScreen.kt` (linie `195–201`)
  - `mobile/src/main/java/com/example/sportapp/data/WorkoutRepository.kt` (linie `204–292`)
  - `mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailViewModel.kt` (linie `172–222`)
- **Wpływ i przyczyna**:
  1. `OverallStatsScreen` renderuje do **10 pełnych wykresów Vico naraz** w `Column(Modifier.verticalScroll(...))` bez leniwego ładowania elementów spoza ekranu.
  2. `HomeViewModel` przy każdej zmianie w tabeli `workouts` pobiera wszystkie rekordy do RAM i liczy sumy w Kotlinie zamiast lekkiego zapytania agregującego SQL (`COUNT`, `SUM`, `MAX`, `AVG`) w `WorkoutDao`.
  3. W `ActivityDetailViewModel.startDataObservation` zapis wygenerowanych `workout_laps` do Room wewnątrz `combine(..., lapsFlow)` natychmiast ponownie wyzwala ten sam strumień `combine`, dublując ciężkie obliczenia `SessionRepository` i 13 wykresów przy otwarciu ekranu.
- **Proponowane rozwiązanie**: Zamienić `Column + verticalScroll` na `LazyColumn` z kluczami `key = { it.id }`, wydzielić agregaty SQL w `WorkoutDao` dla ekranu głównego oraz odseparować jednorazową synchronizację `workout_laps` od reaktywnego strumienia renderowania wykresów.

#### 🟠 [PERF-07] Zastąpienie ciągłego 1 Hz `DataClient.putDataItem` lekkim `MessageClient` na żądanie w trakcie Live Tracking
- **Lokalizacja**: `wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt` (linie `460`, `472–508`)
- **Wpływ i przyczyna**: Zapisywanie nowego `DataItem` z flagą `setUrgent()` co sekundę w 2-godzinnym treningu generuje tysiące trwałych transakcji SQLite i replikacji GATT w Google Play Services na obu urządzeniach — nawet wtedy, gdy telefon leży wygaszony w kieszeni i nikt nie ogląda ekranu `LiveTrackingScreen`.
- **Proponowane rozwiązanie**: Używać `DataClient` (`/workout_session_state`) wyłącznie przy zmianach stanu sesji (`START`, `PAUSE`, `RESUME`, `STOP`), a gdy użytkownik faktycznie otworzy `LiveTrackingScreen` na telefonie, zgłaszać subskrypcję `/subscribe_live` (odświeżaną co 30 s, wyłączaną w `onCleared`/`ON_STOP` przez `/unsubscribe_live`), po której zegarek jednorazowo dosyła dotychczasowy ślad sprzed otwarcia ekranu i wysyła lekkie pakiety metryk `MessageClient` (`/live_metrics`) co `3–5 s` przy zachowaniu rysowania bieżącej trasy GPS przez telefon (`LiveTrackingService`).

---

## 3. Architektura i Plan Wprowadzenia Systemu Feature Flag (Wygaszenie Strava API i Innych Funkcji)

### 3.1. Projekt Docelowy Systemu Feature Flag
Cel: Możliwość prostego włączania/wyłączania wybranych funkcji (w szczególności całkowitego ukrycia i wyłączenia **Strava API**) w jednym czytelnym pliku konfiguracyjnym przed zbudowaniem wersji aplikacji, z pełną testowalnością w testach jednostkowych i UI.

1. **Plik konfiguracyjny `feature-flags.properties` w katalogu głównym projektu** (śledzony w Git jako jawna konfiguracja wydania, z opcjonalnym lokalnym nadpisaniem poszczególnych kluczy w `local.properties` dla dewelopera):
   ```properties
   # Integracje zewnetrzne i wsparcie
   feature.strava.enabled=false
   feature.health_connect.enabled=true
   feature.support_billing.enabled=true
   feature.billing_test_unlock.enabled=true

   # Funkcje treningowe i komunikacja
   feature.live_tracking.enabled=true
   feature.maps.enabled=true
   feature.wear_tiles_complications.enabled=true

   # Eksport, import i narzedzia edycji aktywnosci
   feature.export_fit.enabled=true
   feature.export_gpx.enabled=true
   feature.export_sae.enabled=true
   feature.activity_trim.enabled=true
   feature.activity_compare.enabled=true
   ```
2. **Warstwa kompilacji (`mobile/build.gradle.kts` i `wear/build.gradle.kts`)**:
   - Włączenie `buildFeatures { buildConfig = true }` również w `wear/build.gradle.kts` (obecnie włączone tylko w `:mobile`).
   - Odczyt `rootProject.file("feature-flags.properties")` + nadpisania z `local.properties`.
   - Wygenerowanie silnie typowanych pól `BuildConfig.FEATURE_STRAVA_ENABLED` itd. oraz `manifestPlaceholders["ENABLE_STRAVA_DEEPLINK"]` sterujących `<activity-alias android:name=".StravaCallbackAlias" android:enabled="${ENABLE_STRAVA_DEEPLINK}">` w `mobile/src/main/AndroidManifest.xml`.
3. **Warstwa aplikacji (Hilt DI + Compose CompositionLocal)**:
   - Interfejs `FeatureFlagProvider` (oraz `data class AppFeatureFlags(...)`) dostarczany w Hilt jako `@Singleton` (`BuildConfigFeatureFlagProvider`), a w UI udostępniany przez `LocalFeatureFlags` (`staticCompositionLocalOf`) obok `LocalMobileTexts` / `LocalWearTexts`.
   - W testach jednostkowych i UI Compose podstawiamy `FakeFeatureFlagProvider(stravaEnabled = false / true)` bez konieczności przebudowywania `BuildConfig`!

### 3.2. Dokładna Mapa Miejsc Objętych Flagą `feature.strava.enabled` (Deep Gating — 8 Punktów Styku)
Gdy `feature.strava.enabled=false`, aplikacja zachowuje pełną kompatybilność ze schematem bazy danych Room (kolumna `isExportedToStrava` zostaje w bazie, zero migracji destrukcyjnych!), ale **wszystkie ślady Stravy znikają z UI i procesów w tle**:
1. **`SettingsScreen.kt:99–104`**: ukrycie wiersza `Strava` w sekcji Synchronizacja (a jeśli `health_connect` również jest `false` — ukrycie całej sekcji `SETTINGS_SYNC`).
2. **`MainActivity.kt:202–206, 223–234, 535–564` + `mobile/AndroidManifest.xml:73–78`**: brak rejestracji ekranu `"strava_settings"` w `NavHost`, natychmiastowy `return` w `handleStravaCallback` oraz wyłączenie dedykowanego `<activity-alias android:name=".StravaCallbackAlias">` obsługującego `sportapp://strava` poprzez `android:enabled="${ENABLE_STRAVA_DEEPLINK}"` (tag `<intent-filter>` nie wspiera `android:enabled`, więc wydzielenie aliasu chroni `.MainActivity` i pozostałe aliasy ikon).
3. **`ActivityDetailScreen.kt:310, 496, 514–519, 553`**:
   - ukrycie opcji `Strava` w `ExportSelectionDialog`;
   - **ważna poprawka logiki badge'a w `TopAppBar` (linia `310`)**: zamiana `val isFullyExported = hcSessionId != null && isExportedToStrava` na warunek zależny od aktywnych flag integracji chmurowych (gdy Strava jest wyłączona, a Health Connect włączony, zielony znaczek zsynchronizowania pojawia się po eksporcie do Health Connect!).
4. **`ActivityDetailViewModel.kt:408–410`**: blokada wywołania `enqueueStravaSync(id)`.
5. **`SyncService.kt:184–186`**: blokada automatycznego kolejkowania `enqueueStravaSync(localId)` po odebraniu treningu z zegarka (nawet jeśli użytkownik miał dawniej zapisane `autoExportToStrava = true` w `DataStore`!).
6. **`StravaSyncWorker.kt:35`**: strażnik na samym początku `doWork()` — jeśli `!featureFlags.isStravaEnabled`, zwraca `Result.success()` bez wykonywania połączeń sieciowych (bezpieczne wygaszenie ewentualnych starych zadań w `WorkManager`).
7. **`SyncStatusScreen.kt:93, 145` / `SyncStatusViewModel.kt:34`**: odfiltrowanie wpisów `syncDirection == "TO_STRAVA"` z listy historii synchronizacji, gdy Strava jest wyłączona.
8. **`mobile/build.gradle.kts:30–31`**: gdy `feature.strava.enabled=false`, pola `STRAVA_CLIENT_ID` i `STRAVA_CLIENT_SECRET` otrzymują pusty ciąg `""`, więc żadne poświadczenia Stravy nie trafiają do binarki APK/AAB.

### 3.3. Zatwierdzony Pełny Katalog Feature Flag (12 Flag — Pełen Zakres)
*(Zatwierdzono pełen zakres flag modułowych i narzędziowych + flagę testowego odblokowania progów wsparcia).*

| Grupa | Flaga (`feature-flags.properties`) | Domyślnie | Co kontroluje (UI + logika w tle) | Kiedy przydatna (scenariusz wydania) |
| :---: | :--- | :---: | :--- | :--- |
| **Core** | `feature.strava.enabled` | `false` | Wiersz w Ustawieniach, ekran OAuth Stravy, alias deep-linku, opcja w dialogu eksportu, auto-sync w `SyncService`, `StravaSyncWorker`, wpisy w historii syncu. | Wyłączenie integracji po zamknięciu / zmianie limitów Strava API bez usuwania kodu na wypadek przyszłego przywrócenia. |
| **Core** | `feature.health_connect.enabled` | `true` | Ustawienia Health Connect, import sesji i profilu zdrowotnego, auto/ręczny eksport do HC, `HealthConnectSyncWorker`. | Wydania na telefony bez Google Mobile Services / starsze ROM-y lub wersja „Offline-Only". |
| **Core** | `feature.support_billing.enabled` | `true` | Ekran `SupportScreen` („Wesprzyj autora"), inicjalizacja `BillingRepository` i zmiana ikon progów wsparcia (`IconManager` — przy `false` automatycznie wymusza powrót do `.DefaultAlias` `tier = 0`, aby ikona aplikacji nie zniknęła z launchera!). | Dystrybucja APK poza Google Play (np. F-Droid, bezpośrednie APK dla testerów), gdzie Play Billing nie jest dostępny. |
| **Core / Test** | `feature.billing_test_unlock.enabled` | `true` | Gest długiego przytrzymania nagłówka `"Wesprzyj autora"` (`onLongClick -> debugUnlockAll()`) odblokowujący ikony wsparcia na potrzeby testów. | Włączona (`true`) w buildach testowych i prywatnych właściciela; przełączana na `false` jedną linią przed publicznym wydaniem w Google Play. |
| **Core** | `feature.live_tracking.enabled` | `true` | Przycisk `FAB +` i `ActiveWorkoutCard` na `HomeScreen`, `LiveTrackingScreen`, `LiveTrackingService`, strumień live z zegarka. | Wydanie „Classic Analytics" (zgodne z pierwotnym `mobile_agents.md`, gdzie telefon służy wyłącznie do analizy po treningu). |
| **Core** | `feature.maps.enabled` | `true` | Komponenty `GoogleMap` wyłącznie na telefonie (`ActivityDetailScreen`, `ActivityCompareScreen`, `LiveTrackingScreen`). | Środowiska testowe/CI bez klucza `MAPS_API_KEY`, oszczędność limitów SDK lub urządzenia bez Play Services Maps. |
| **Core** | `feature.wear_tiles_complications.enabled` | `true` | Aktywność `WorkoutTileService` i `MainComplicationService` w manifeście `:wear` (`manifestPlaceholders`). | Wyłączenie niedokończonej komplikacji tarczy zegarka w wydaniu produkcyjnym do czasu jej pełnej implementacji. |
| **Tools** | `feature.export_fit.enabled` | `true` | Opcja eksportu binarnego `.FIT` w `ActivityDetailScreen` i format domyślny auto-eksportu. | Szybkie wyłączenie w razie błędu kompatybilności Garmin FIT SDK dla nietypowej dyscypliny. |
| **Tools** | `feature.export_gpx.enabled` | `true` | Eksport `.GPX` / `.ZIP` oraz przycisk importu `.GPX` na `ActivityListScreen`. | Wersje okrojone / kontrola funkcji wymiany plików. |
| **Tools** | `feature.export_sae.enabled` | `true` | Eksport i import pełnych kopii zapasowych `.SAE` (JSON). | Kontrola własnego formatu backupu (np. przy migracji na backup Google Drive). |
| **Tools** | `feature.activity_trim.enabled` | `true` | Przycisk `Edytuj` (przycinanie treningu) na `ActivityListScreen` i trasa `activity_trim/{id}`. | Możliwość czasowego wyłączenia edycji destrukcyjnej bez blokowania wydania. |
| **Tools** | `feature.activity_compare.enabled` | `true` | Przycisk `Porównaj` (przy zaznaczeniu 2 treningów) i trasa `compare/{id1},{id2}`. | Różnicowanie wariantów produktu (np. Lite vs Pro) lub izolacja modułu porównań. |

### 3.4. Decyzje Architektoniczne i Analiza Krytyczna (`protocol-critical-thinking`)

| Decyzja | Rozważane opcje | Wybór i uzasadnienie | Koszt / Ryzyko i mitygacja | Warunek zmiany decyzji |
| :--- | :--- | :--- | :--- | :--- |
| **Mechanizm Feature Flag** | **A)** Plik `feature-flags.properties` -> `BuildConfig` + interfejs `FeatureFlagProvider` (Hilt)<br>**B)** Runtime `DataStore` z ukrytym menu deweloperskim<br>**C)** Firebase Remote Config | **Opcja A** — spełnia wprost wymóg konfiguracji w pliku przed budowaniem wersji, pozwala wyłączać komponenty Manifestu (`manifestPlaceholders`) i nie pakować sekretów Stravy do APK, a dzięki interfejsowi `FeatureFlagProvider` zachowuje 100% testowalności w JVM/Compose. | Niski koszt (`S/M`). Mitygacja: nadpisania lokalne przez `local.properties` nie brudzą Gita podczas testów deweloperskich. | Przejść na hybrydę **A + C** (Remote Config jako warstwa nad `FeatureFlagProvider`), jeśli pojawi się wymóg zdalnego wyłączania funkcji u użytkowników po publikacji w Google Play bez wydawania nowej wersji AAB. |
| **Gwarancja dostarczenia treningów Watch -> Phone** | **A)** Dotychczasowe `putDataItem` + natychmiastowy `markAsSynced` na zegarku<br>**B)** Dwufazowy protokół `Asset PutDataItem` (strumieniowany `JsonWriter`/`JsonReader`) + potwierdzenie `ACK` z telefonu przed `markAsSynced` i usunięciem `DataItem`<br>**C)** Strumieniowy `ChannelClient` | **Opcja B** — działa również przy odłożonej synchronizacji w tle przez Play Services Data Layer (gdy urządzenia nie są połączone w momencie końca biegu), eliminuje cichą utratę synchronizacji i zapobiega zapychaniu magazynu Data Layer. | Średni koszt (`M`). Mitygacja: idempotentna deduplikacja po `(startTime, activityName)` bez nadpisywania lokalnego ID zegarka chroni przed kolizją ID i podwójnym zapisem. | Przejść na **Opcję C (`ChannelClient`)** dla transferu punktów przy połączeniu bezpośrednim, gdyby pojedyncze wielodniowe sesje ultra (`> 100 000` pkt) przekraczały praktyczny limit pojedynczego `Asset` w Play Services. |
| **Kanał transmisji Live Tracking** | **A)** `DataClient.putDataItem` co 1 s przez cały trening<br>**B)** `DataClient` tylko dla zmian stanu sesji + subskrypcja na żądanie `/subscribe_live` z `MessageClient` (co `3–5 s`) gdy ekran telefonu jest aktywny + lokalny GPS telefonu (`LiveTrackingService`) z jednorazowym dociągnięciem wcześniejszego śladu | **Opcja B** — eliminuje budzenie Bluetooth/SQLite zegarka, gdy telefon leży wygaszony w kieszeni, zachowuje płynną mapę z GPS telefonu podczas jazdy na rowerze i uzupełnia początek trasy przy późniejszym otwarciu ekranu. | Średni koszt (`M`). Mitygacja: wygaśnięcie subskrypcji po `60 s` bez odnowienia `/subscribe_live` automatycznie wycisza wysyłkę `MessageClient` na zegarku. | Pozostać wyłącznie przy `DataClient` dla zmian stanu sesji bez `MessageClient`, jeśli `feature.live_tracking.enabled=false`. |

#### Lens Pass — Wprowadzenie systemu Feature Flag (`feature-flags.properties` + `FeatureFlagProvider`)
| Perspektywa (Lens) | Werdykt | Dowód (anchor) | Co uwzględnić w implementacji |
| :--- | :---: | :--- | :--- |
| **Security & privacy** | **OK (Poprawa)** | `mobile/build.gradle.kts:30–31`, `AndroidManifest.xml:73–78` | Przy `feature.strava.enabled=false` wyzerować `STRAVA_CLIENT_*` w `BuildConfig` i wyłączyć `intent-filter` `sportapp://strava` przez `manifestPlaceholders`. |
| **Concurrency & lifecycle** | **Ryzyko -> Mitygacja** | `SyncService.kt:184`, `StravaSyncWorker.kt:35` | Samo ukrycie UI nie wystarczy — trzeba zablokować `StravaSyncWorker` i `SyncService`, bo użytkownik mógł mieć wcześniej `autoExportToStrava = true` w DataStore. |
| **Battery / performance / Wear UX** | **OK (Poprawa)** | `WorkoutService.kt:472`, `wear/AndroidManifest.xml:45` | Flagi `feature.live_tracking.enabled` i `feature.wear_tiles_complications.enabled` pozwalają całkowicie wyłączyć transmisję live i nieużywaną komplikację tarczy. |
| **Maintainability & testability** | **OK** | `ActivityDetailScreen.kt:310` | Wstrzykiwać `FeatureFlagProvider` zamiast bezpośrednich odwołań do statycznego `BuildConfig` w UI/ViewModelach, aby testować oba warianty (`ON`/`OFF`) w JUnit/Robolectric. |
| **Release & compatibility** | **OK** | `mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt:20` | Nie usuwać kolumn Room (`isExportedToStrava`, `hc_session_id`) przy wyłączaniu flag — zachowuje to pełną kompatybilność wsteczną bazy danych przy włączaniu/wyłączaniu flag między wersjami. |

- **Gdzie perspektywy są zgodne**: Konfiguracja kompilacyjna `feature-flags.properties` + wstrzykiwany `FeatureFlagProvider` daje jednocześnie wyższy poziom bezpieczeństwa (brak sekretów i eksportowanych komponentów IPC dla wyłączonych funkcji), zerowy narzut runtime i łatwe testowanie.
- **Rozstrzygnięte decyzje właściciela projektu**:
  1. **Pełen zakres Feature Flag**: wdrażamy wszystkie **12 flag** z Tabeli 3.3 (w tym `feature.billing_test_unlock.enabled=true` dla długiego przytrzymania nagłówka na ekranie wsparcia).
  2. **Czyszczenie martwego kodu i `AGENTS.md`**: usuwamy wszystkie nieużywane pliki (w tym `remember*Sensor.kt` oraz nieużywane zależności Google Maps z modułu `:wear`) i aktualizujemy `AGENTS.md`.
  3. **Mapa wyłącznie na komórce**: zegarek nigdy nie wyświetla mapy; na telefonie w `LiveTrackingScreen` mapa zachowuje ~75% wysokości ekranu, a dolny pasek max 4 widgetów otrzymuje poziomą paginację (`HorizontalPager`).
  4. **Sekrety i migracje**: wszystkie klucze prywatne czytane wyłącznie z `local.properties` / sekretów CI (zero sekretów w repozytorium); brak historycznych migracji Room (tylko prosta migracja w przód pod nowe indeksy `@Index`).

### 3.5. Assumption Attack & Pre-Mortem (Niezależny Przegląd `plan-reviewer` — Tier L)

#### Assumption Attack (3 kluczowe założenia)
| # | Założenie (anchor) | Jak się łamie (konkretny scenariusz) | Wczesny sygnał ostrzegawczy (obserwowalny) | Mitygacja w planie |
| :--- | :--- | :--- | :--- | :--- |
| **A1** | Usunięcie `remember*Sensor.kt` w Kroku 1.3 nie narusza intencji właściciela projektu (`AGENTS.md:18`). | Właściciel trzymał wzorzec `remember*` pod przyszłe ekrany diagnostyczne zegarka. | Rozbieżność `git diff` Kroku 1.3 z `AGENTS.md:18`. | **Rozstrzygnięte przez właściciela**: usuwamy nieużywane pliki i aktualizujemy `AGENTS.md` (Krok 1.3). |
| **A2** | Każdy rekord `isFinished = 0` przy `WorkoutService == IDLE` to porzucony trening po rozładowaniu baterii (Krok 3.2). | System tymczasowo ubija proces podczas długiej pauzy w schronisku, a powrót do aplikacji przedwcześnie zamyka trwającą wycieczkę. | Test restartu procesu w stanie `PAUSED` (`lastCheckpoint < 30 min`) w `OrphanedWorkoutRecoveryTest`. | Zapis stanu aktywnej sesji w `DataStore` + dialog „Wznów / Zakończ i zapisz" dla świeżo wstrzymanej sesji (Krok 3.2). |
| **A3** | Serializacja całego treningu do pojedynczego `String` i `ByteArray` w RAM zadziała dla każdego czasu trwania (Krok 3.3). | Całodniowy trening (`10–12 h`, `36 000+` pkt) wywołuje `OutOfMemoryError` na stercie Wear OS (`64–128 MB`). | Test `WearPhoneSyncProtocolTest` dla `36 000` pkt z ograniczonym budżetem pamięci. | Strumieniowy `JsonWriter` / `JsonReader` + `Asset.createFromFd` bez pośredniej mapy `Map<String, Any>` (Krok 3.3). |

#### Pre-Mortem (5 najbardziej prawdopodobnych przyczyn awarii po 6 miesiącach)
| # | Przyczyna porażki (anchor) | [Likelihood \| Impact] | Tania mitygacja wdrożona w planie |
| :--- | :--- | :---: | :--- |
| **PM1** | Włączenie R8 (`isMinifyEnabled = true`, Krok 6.3) po cichu psuje refleksyjną serializację Gson (`TypeToken`) w Data Layer i DataStore. | `[High \| High]` | Adnotacje `@Keep` i `@SerializedName` na wszystkich modelach DTO/encji przesyłanych przez Gson + test round-trip na wariancie `release` (Krok 6.3). |
| **PM2** | Całkowite wyłączenie GPS podczas krótkiej pauzy w lesie/górach (Krok 5.1) powoduje długie szukanie satelitów po wznowieniu i ścięcie trasy. | `[High \| Medium]` | Przełączanie `LocationRequest` podczas pauzy `< 3 min` w tryb podtrzymania fixa (`15 s`, bez naliczania dystansu), a pełne wyłączenie dopiero po dłuższej pauzie (Krok 5.1). |
| **PM3** | Pozostawienie nieużywanych zależności `play-services-maps` / `maps-compose` w `:wear` powiększa binarkę zegarka mimo decyzji, że mapa jest wyłącznie na telefonie. | `[Medium \| Low]` | Usunięcie zależności Maps i `com.google.android.geo.API_KEY` z modułu `:wear` oraz wygaszenie przełącznika widoczności `MAP` na zegarku przy zachowaniu `isRecording` dla GPS (Krok 1.3 / 6.2). |
| **PM4** | Szyfrowanie `StravaStorage` (Krok 1.2) rzuca `GeneralSecurityException` na istniejących jawnych tokenach po aktualizacji aplikacji. | `[Medium \| Medium]` | Bezpieczny fallback `runCatching` czyszczący nieczytelne preferencje do stanu „niepołączono" + test migracji preferencji (Krok 1.2). |
| **PM5** | Zmiana nazwy sportu (Krok 4.1) aktualizuje definicję, ale zostawia starą nazwę `activityName` w historycznych wierszach `workouts`, rozbijając filtry i statystyki. | `[Medium \| Medium]` | Obowiązkowa transakcja Room aktualizująca `workouts.activityName` przy zmianie nazwy definicji sportu na telefonie i zegarku (Krok 4.1). |

---

## 4. Kompleksowa Lista Testów do Dodania (Strategia Testowania Aplikacji)

Zgodnie z `AGENTS.md` i `protocol-testing` rezygnujemy z powierzchownych testów „happy-path" na rzecz testów brzegowych (**3-wartościowe BVA**, **Tablice Decyzyjne**, **Przejścia Dwukierunkowe**, **Testy Migracji Room** oraz **Testy Odporności na Rozładowanie i Rozłączenie**).

### 4.1. Testy Jednostkowe Logiki i ViewModeli (JVM / Robolectric + Coroutines Test + Turbine)
1. **`FeatureFlagGatingTest` (Nowy)**:
   - Tablica decyzyjna kombinacji `(stravaEnabled: T/F) x (hcEnabled: T/F)` dla statusu `isFullyExported`, blokady `SyncService` auto-eksportu, no-op w `StravaSyncWorker` oraz filtrowania `TO_STRAVA` w `SyncStatusViewModel`.
2. **`OrphanedWorkoutRecoveryTest` (`:wear`, Nowy)**:
   - Scenariusze końca baterii zegarka:
     - Trening z `isFinished = false` i `120` zapisanymi punktami w Room -> po restarcie zostaje przeliczony (`durationSeconds`, dystans, `avgBpm`, `totalAscent`), oznaczony `isFinished = true, isSynced = false` i przekazany do synchronizacji.
     - Pusty osierocony rekord (`isFinished = false`, `0` punktów, `0 s`) -> bezpiecznie usuwany bez śmieci w historii.
     - Aktywnie trwający trening (`WorkoutService` w stanie `ACTIVE` / `PAUSED`) -> recovery **nie** zamyka bieżącej sesji!
3. **`WearPhoneSyncProtocolTest` (`:mobile` & `:wear`, Nowy)**:
   - Przejścia dwukierunkowe łączności: `Online -> Offline (3 treningi na zegarku) -> Reconnect -> Sync -> ACK -> markAsSynced & deleteDataItem`.
   - Błąd zapisu w `SyncService` -> brak wysłania ACK -> trening pozostaje `isSynced = false` na zegarku i ponawia się przy `triggerSync()`.
   - Deduplikacja idempotentna: dwukrotne odebranie tego samego Assetu `/db_workouts/{id}` nie tworzy duplikatu i **nie kasuje** wyliczonych `workout_laps`.
4. **`WorkoutSensorActivationTest` (`:wear`, Nowy)**:
   - Tablica decyzyjna rejestracji sensorów w `WorkoutService`: sport tylko z HR (brak rejestracji GPS i barometru), sport tylko z GPS (brak rejestracji HR), sport ze wszystkimi sensorami, pauza -> wznowienie (brak skoku dystansu i kroków po 10-minutowej pauzie w ruchu!).
5. **`WorkoutTrimAndLapIntegrityTest` (`:mobile`, Rozszerzenie `ActivityTrimViewModelTest` i `LapManagerTest`)**:
   - Weryfikacja, że po `trimWorkout` przeliczane są również `avgSpeedGps`, `avgSpeedSteps`, `avgPace`, `bestPace1km`, `maxSpeed`, `avgCadence`, `avgStepLength` oraz tabela `workout_laps`.
   - 3-wartościowe BVA w `LapManagerTest` dla czasu trwania na granicy doby: `23:59:59`, `24:00:00`, `24:00:01` oraz dystansu autolapa (`999 m`, `1000 m`, `1001 m`).
6. **`DownsamplingLttbTest` i `Best1kmSlidingWindowTest` (`:mobile`, Nowy)**:
   - Weryfikacja algorytmu LTTB: tablice `0`, `1`, `2`, `499`, `500`, `501`, `36 000` punktów, obsługa wartości `null`/`NaN` oraz gwarancja zachowania pików ekstremalnych (np. maksymalnego tętna).
   - Porównanie wyników nowego okna przesuwnego `O(N)` `findBest1kmSegment` z referencyjnym wynikiem na trasach z przerwami GPS i zmiennym tempem + asercja wydajnościowa (`10 800` punktów poniżej `50 ms`).
7. **`BillingAndSecurityTest` (`:mobile`, Nowy)**:
   - Przejście dwukierunkowe subskrypcji: `Zakup Tier 3 Monthly -> Ustawienie ikony Tier 3 -> Wygaśnięcie subskrypcji (pusta lista SUBS) -> Odebranie uprawnienia Tier 3 i powrót ikony do Default (0)`.
   - Sanityzacja nazw plików eksportu (`"../../secret"`, `"Bieg / Las: 2026"` -> bezpieczna nazwa w `exports/`), walidacja OAuth `state` (odrzucenie callbacku z błędnym lub pustym `state`), limity rozmiaru/transakcyjność importu `.SAE` i `.GPX`.
8. **`HomeViewModelTest` oraz `LiveTrackingViewModelTest` (`:mobile`, Nowe)**:
   - Zwolnienie `DataItemBuffer.release()` nawet przy wyjątku, odrzucanie przeterminowanego `/workout_data` przy starcie, dostępność sportów bez GPS na liście startowej `+`.

### 4.2. Testy Indeksów i Schematu Bazy Danych Room (Robolectric SQLite)
9. **`DatabaseIndexMigrationTest` (`:mobile` & `:wear`, Nowy)**:
   - Lekki test weryfikujący poprawność migracji dodającej indeksy `@Index` (`24 -> 25` na `:wear` oraz `25 -> 26` na `:mobile`) z zachowaniem istniejących treningów i punktów na urządzeniu (bez budowania historycznej macierzy `14..23`).

### 4.3. Testy UI Compose (Robolectric / Instrumented `androidTest`)
10. **`SettingsAndDetailFeatureFlagsUiTest` (`:mobile`, Nowy)**:
    - Weryfikacja, że przy `stravaEnabled = false` wiersz Strava nie istnieje w drzewie semantycznym `SettingsScreen` ani w `ExportSelectionDialog` na `ActivityDetailScreen`, a przy `stravaEnabled = true` jest widoczny.
11. **`WearPermissionDeniedUiTest` (`:wear`, Nowy)**:
    - Weryfikacja czytelnego ekranu „Brak uprawnień — otwórz ustawienia" na zegarku przed startem sportu wymagającego odrzuconego uprawnienia `BODY_SENSORS` lub `ACCESS_FINE_LOCATION`.

### 4.4. Checklista Weryfikacji Manualnej / Sprzętowej (Telefon + Fizyczny Zegarek Wear OS)
- **T1 (Rozłączenie Bluetooth w terenie)**: Start biegu na zegarku -> wyłączenie Bluetooth w telefonie -> zakończenie biegu na zegarku -> włączenie Bluetooth po 10 min -> weryfikacja automatycznego pojawienia się treningu z okrążeniami na telefonie i oznaczenia `isSynced = true` dopiero po ACK.
- **T2 (Symulacja padnięcia baterii zegarka)**: Start treningu -> po 2 minutach ubicie procesu / twardy restart zegarka `adb reboot` -> po uruchomieniu otwarcie aplikacji na zegarku -> weryfikacja domknięcia osieroconego treningu i jego synchronizacji z telefonem.
- **T3 (Rower — Live Tracking z kierownicy)**: Start jazdy na zegarku przy zamkniętej aplikacji na telefonie -> po 5 minutach otwarcie `LiveTrackingScreen` na telefonie -> weryfikacja dociągnięcia dotychczasowego śladu z zegarka, płynnej aktualizacji HR/prędkości/mapy, blokady dotyku i zdalnej pauzy.
- **T4 (Ergonomia Wear OS)**: Weryfikacja przewijania kółkiem fizycznym (Rotary), braku przycinania krawędzi na okrągłej tarczy oraz czytelności i wygaszenia animacji w `Ambient Mode`.

---

## 5. Wieloetapowy Plan Wdrożenia (Pogrupowany Priorytetami — „Po Każdej Sekcji Działająca Aplikacja")

> **Definition of Done (Całość)**: Wszystkie 7 założeń biznesowych spełnione bez luk utraty danych; brak sekretów i backdoorów w kodzie/APK; pełny system Feature Flag z domyślnie wyłączoną i niewidoczną Stravą konfiguracją w `feature-flags.properties`; zaindeksowana baza Room z przetestowanymi migracjami; zoptymalizowane wykresy (LTTB + `O(N)`) i sensory zegarka; zminifikowany build Release z regułami R8; pełny zestaw testów jednostkowych, migracyjnych i UI przechodzący na zielono (`./gradlew testDebugUnitTest`).

---

### SEKCJA 1 (Priorytet P0 — Krytyczny): Bezpieczeństwo, Higiena Sekretów, Wersjonowanie i Czyszczenie Repozytorium
*Cel sekcji: Natychmiastowe zamknięcie krytycznych luk bezpieczeństwa, naprawa kolizji `versionCode` oraz usunięcie martwych/śmieciowych plików. Po tej sekcji aplikacja jest czysta, bezpieczna i w pełni działająca.*

- [x] **Krok 1.1: Ukrycie wszystkich sekretów w `local.properties` / sekretach CI, wyłączenie logowania `BODY` w Release oraz naprawa wygasania subskrypcji Play Billing**
  - **Warunek wstępny**: Zmergowana gałąź `filtry` do `master` i utworzona nowa gałąź robocza (spełnione po wykonaniu `FILTRY_MERGE_PLAN.md`).
  - **Rozwiązywane problemy**: `[SEC-01]`, `[SEC-02]`, `[SEC-03]`
  - **Zakres zmian**:
    1. `StravaAuthenticator.kt` + `mobile/build.gradle.kts`: usunąć wszystkie zahardkodowane literały `clientId`, `clientSecret` oraz klucze prywatne z kodu źródłowego; odczytywać `clientId`, `clientSecret` i `MAPS_API_KEY` wyłącznie z ignorowanego w Git `local.properties` lub `System.getenv(...)` (GitHub Secrets na CI), z bezpiecznym `if (clientId.isBlank() || clientSecret.isBlank()) return@runBlocking null`.
    2. `StravaNetworkModule.kt`: przełączyć `HttpLoggingInterceptor` na `Level.NONE` w `!BuildConfig.DEBUG` + `redactHeader("Authorization")`.
    3. `SupportScreen.kt`, `SupportViewModel.kt`, `BillingRepository.kt`: **zachować testowe odblokowanie długim przytrzymaniem nagłówka (`onLongClick -> debugUnlockAll()`)** (docelowo podpięte pod `feature.billing_test_unlock.enabled=true` w Kroku 2.1/2.3), odseparowując flagę testowego odblokowania od listy realnych zakupów Play Billing, oraz naprawić atomowe odświeżanie `_purchasedTiers.value` dla `INAPP + SUBS` (zamiast `+=`) wraz z resetem ikony po wygaśnięciu rzeczywistej subskrypcji.
    4. Dodać `BillingAndSecurityTest.kt` (wygasanie subskrypcji oraz działanie trybu `billing_test_unlock`).
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 1.2: Utwardzenie `FileProvider`, sanityzacja nazw plików, OAuth CSRF `state`, szyfrowanie `StravaStorage` i reguły Auto Backup**
  - **Warunek wstępny**: Ukończony `Krok 1.1`.
  - **Rozwiązywane problemy**: `[SEC-04]`, `[SEC-05]`, `[SEC-06]`, `[SEC-07]`
  - **Zakres zmian**:
    1. `mobile/src/main/res/xml/file_paths.xml`: zawęzić ścieżkę do `<cache-path name="export_cache" path="exports/" />`.
    2. Dodać helper `FileNameSanitizer` i użyć go w `ActivityListViewModel.kt` oraz `ActivityDetailViewModel.kt`; dodać `try / finally { tempFile.delete() }` w `StravaSyncWorker.kt` oraz `FitExporter.kt`.
    3. `StravaStorage.kt` + `backup_rules.xml` + `data_extraction_rules.xml`: zaszyfrować tokeny kluczem z `AndroidKeyStore` (z bezpiecznym fallbackiem `runCatching` czyszczącym stare niezaszyfrowane wpisy bez crasha) i wykluczyć plik `strava_prefs.preferences_pb` z backupu chmurowego oraz transferu urządzenia.
    4. `StravaSettingsScreen.kt` + `MainActivity.kt` + `mobile/AndroidManifest.xml`: dodać generowanie i weryfikację parametru `state` w OAuth oraz przenieść `<intent-filter>` schematu `sportapp://strava` (bez `autoVerify="true"`) do dedykowanego `<activity-alias android:name=".StravaCallbackAlias" android:targetActivity=".MainActivity" android:exported="true">`.
    5. `ExportImportManager.kt` + `GpxImporter.kt` + `mobile/.../WorkoutDao.kt`: dodać limity rozmiaru importu, wyłączenie `FEATURE_PROCESS_DOCDECL`, walidację zakresów współrzędnych i atomowy zapis importu w `@Transaction`.
    6. Rozszerzyć `BillingAndSecurityTest.kt` o testy sanityzacji ścieżek, limitów importu i walidacji OAuth `state`.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 1.3: Rozdzielenie schematu `versionCode` Mobile/Wear oraz usunięcie martwych i śmieciowych plików z repozytorium**
  - **Warunek wstępny**: Ukończony `Krok 1.2`.
  - **Rozwiązywane problemy**: `[BUG-04]`, `[CLEAN-01]`
  - **Zakres zmian**:
    1. `gradle.properties`, `mobile/build.gradle.kts`, `wear/build.gradle.kts`: wprowadzić wspólne `APP_VERSION_NAME` i rozłączne `versionCode` (`10001` dla `:mobile`, `20001` dla `:wear`), ujednolicić zależności `libs.robolectric` i `libs.androidx.hilt.compiler` oraz synchronizację `AppConstants.kt`.
    2. Usunąć wszystkie śmieciowe i nieużywane pliki: `mobile/src/main/new.xml`, `path/to/new/file.txt`, `wear/src/main/libs.versions.toml`, puste pliki `*ViewModelFactory.kt` i `TestDataGenerator.kt`, nieużywane `MainTileService.kt`, `MainDataScreen.kt`, `ActivityConfigParser.kt`, `WorkoutConfig.kt`, `workout_walking.xml`, nieużywaną funkcję `WorkoutControlScreen`, nieużywane pliki `remember*Sensor.kt` w `:wear` (zachowując używane klasy `CalorieCalculator`, `WorkoutTimerState`, `WorkoutStatus`), usunąć nieużywane zależności `play-services-maps` / `maps-compose` oraz `MAPS_API_KEY` z modułu `:wear` (mapa jest wyłącznie na komórce) oraz zaktualizować `AGENTS.md`.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

---

### SEKCJA 2 (Priorytet P0 — Krytyczny Biznesowo): System Feature Flag i Pełne Wygaszenie Strava API
*Cel sekcji: Wprowadzenie pliku konfiguracyjnego `feature-flags.properties` oraz objęcie flagami Stravy i pozostałych modułów opcjonalnych. Po tej sekcji aplikacja działa z całkowicie ukrytą i wyłączoną Stravą (lub dowolną inną kombinacją flag).*

- [x] **Krok 2.1: Infrastruktura `feature-flags.properties` -> `BuildConfig` / `manifestPlaceholders` -> `FeatureFlagProvider` (Hilt & Compose)**
  - **Warunek wstępny**: Ukończona `Sekcja 1`.
  - **Zakres zmian**:
    1. Utworzyć w katalogu głównym `feature-flags.properties` z `feature.strava.enabled=false` i pozostałymi flagami z Tabeli 3.3.
    2. W `wear/build.gradle.kts` dodać `buildFeatures { buildConfig = true }`; w `mobile/build.gradle.kts` i `wear/build.gradle.kts` wczytać flagi (z możliwością lokalnego nadpisania w `local.properties`), wygenerować pola `BuildConfig.FEATURE_*` (oraz wyzerować `STRAVA_CLIENT_*` gdy `feature.strava.enabled=false`) i ustawić `manifestPlaceholders["ENABLE_STRAVA_DEEPLINK"]` na `.StravaCallbackAlias`.
    3. Dodać `AppFeatureFlags`, `FeatureFlagProvider`, `BuildConfigFeatureFlagProvider`, moduł Hilt `FeatureFlagModule` oraz `LocalFeatureFlags` w `MainActivity` (`mobile` i `wear`).
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 2.2: Pełne wygaszenie Strava API pod flagą `feature.strava.enabled` (wszystkie 8 punktów styku) + testy `FeatureFlagGatingTest`**
  - **Warunek wstępny**: Ukończony `Krok 2.1`.
  - **Zakres zmian**:
    1. `SettingsScreen.kt`: warunkowe renderowanie wiersza `Strava` (oraz całej sekcji `SETTINGS_SYNC`, gdy `strava` i `health_connect` są `false`).
    2. `MainActivity.kt` + `mobile/AndroidManifest.xml`: warunkowa trasa `"strava_settings"`, strażnik w `handleStravaCallback` oraz `android:enabled="${ENABLE_STRAVA_DEEPLINK}"` na `.StravaCallbackAlias`.
    3. `ActivityDetailScreen.kt` + `ActivityDetailViewModel.kt`: ukrycie Stravy w `ExportSelectionDialog`, poprawka logiki zielonego znaczka `isFullyExported` z uwzględnieniem aktywnych flag oraz strażnik w `exportActivity`.
    4. `SyncService.kt` + `StravaSyncWorker.kt` + `SyncStatusScreen.kt` / `SyncStatusViewModel.kt`: blokada auto-syncu w tle, strażnik no-op w workerze i filtrowanie historii `TO_STRAVA`.
    5. Zaktualizować istniejące testy `StravaSyncWorkerTest.kt` (przekazując `FakeFeatureFlagProvider(isStravaEnabled = true)`) i `ActivityDetailViewModelTest.kt` oraz dodać nowe `FeatureFlagGatingTest.kt` i `SettingsAndDetailFeatureFlagsUiTest.kt` weryfikujące oba stany flagi (`true` i `false`).
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 2.3: Podpięcie wszystkich pozostałych 11 flag z Tabeli 3.3 (Health Connect, Support/Billing, Billing Test Unlock, Live Tracking, Mapy Mobile, Wear Tiles/Complications oraz 5 flag eksportu/edycji)**
  - **Warunek wstępny**: Ukończony `Krok 2.2`.
  - **Zakres zmian**:
    1. Owinąć punkty wejścia UI, nawigacji i workerów w `:mobile` (w tym `onLongClick` odblokowania testowego pod `feature.billing_test_unlock.enabled` oraz opcje eksportu `.FIT`/`.GPX`/`.SAE`, `Edytuj` i `Porównaj`) oraz `manifestPlaceholders` dla `WorkoutTileService` / `MainComplicationService` w `:wear` odpowiednimi flagami z `FeatureFlagProvider`.
    2. W `IconManager` (`:mobile` i `:wear`): gdy `feature.support_billing.enabled=false`, przy starcie automatycznie przywracać `.DefaultAlias` (`tier = 0`), aby użytkownik mający wcześniej ustawioną ikonę wsparcia nie stracił ikony aplikacji z launchera.
    3. Rozszerzyć `FeatureFlagGatingTest.kt` o macierz włączania/wyłączania wszystkich 12 flag.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

---

### SEKCJA 3 (Priorytet P0/P1 — Niezawodność Danych): Migracje i Indeksy Room, Odporność na Koniec Baterii oraz Protokół Synchronizacji Offline z ACK
*Cel sekcji: Gwarancja zerowej utraty treningów przy rozładowaniu baterii lub braku łączności Bluetooth oraz ciągłości migracji bazy danych. Po tej sekcji aplikacja jest w pełni odporna na awarie zasilania i rozłączenia.*

- [x] **Krok 3.1: Dodanie indeksów wydajnościowych SQLite (`@Index`) w bazie Room z prostą migracją zachowującą lokalne dane**
  - **Warunek wstępny**: Ukończona `Sekcja 2`.
  - **Rozwiązywane problemy**: `[PERF-01]`, `[BUG-03]`
  - **Zakres zmian**:
    1. Podbić wersję bazy (`wear`: `24 -> 25`, `mobile`: `25 -> 26`) dodając `@Index` na `workout_points(workoutId)`, `workouts(startTime)`, `workouts(activityName)`, `workouts(isSynced, isFinished)` oraz `sync_metadata(localRecordId)` wraz z prostymi obiektami `MIGRATION_24_25` (wear) i `MIGRATION_25_26` (mobile) wykonującymi `CREATE INDEX IF NOT EXISTS ...`.
    2. Dodać lekki test `DatabaseIndexMigrationTest.kt` weryfikujący zachowanie danych po dodaniu indeksów.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 3.2: Odporność na koniec baterii i śmierć procesu (checkpoint co 15 s, poprawka `batteryReceiver` i `OrphanedWorkoutRecoveryManager`)**
  - **Warunek wstępny**: Ukończony `Krok 3.1`.
  - **Rozwiązywane problemy**: `[BUG-01]` (Założenie biznesowe **B7**)
  - **Zakres zmian**:
    1. `WorkoutService.kt` + `WorkoutLogger.kt`: skrócić cykl flushowania punktów i aktualizacji checkpointu w Room do `15 s`; poprawić `batteryReceiver` (checkpoint przy `5%`, kontrolowane zakończenie `stopWorkout()` przy `<= 3%` bez ładowania, brak nadpisywania `isFinal = true` podczas aktywnego biegu).
    2. Utworzyć w `:wear` `OrphanedWorkoutRecoveryManager` wraz z zapisem metadanych aktywnej sesji w `DataStore` (`activeWorkoutId`, `status`, `lastCheckpointAt`): oferować wznowienie lub zakończenie świeżo wstrzymanej sesji (`PAUSED`), a po rozładowaniu/reboocie zegarka automatycznie domykać osierocone sesje `isFinished = 0` na podstawie zapisanych `workout_points`, usuwać puste rekordy `0 s / 0 pkt` i przekazywać odzyskane treningi do synchronizacji.
    3. Na telefonie w `LiveTrackingService` / `LiveTrackingViewModel`: użyć istniejącej metody `LiveLocationDao.deletePointsBefore(sessionStartTime)` (`LiveLocationEntity.kt:32`) do czyszczenia osieroconych punktów poprzedniej sesji przy starcie po rozładowaniu telefonu (bez modyfikacji schematu tabeli).
    4. Dodać `OrphanedWorkoutRecoveryTest.kt`.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 3.3: Niezawodna synchronizacja Watch <-> Phone z potwierdzeniem ACK, strumieniowym JSON, brakiem kolizji ID, sprzątaniem `DataClient` i zachowaniem okrążeń `workout_laps`**
  - **Warunek wstępny**: Ukończony `Krok 3.2`.
  - **Rozwiązywane problemy**: `[BUG-02]` (Założenie biznesowe **B4**, **B5**)
  - **Zakres zmian**:
    1. `DataLayerManager.kt` + `WearSyncService.kt` + `SyncService.kt` + `wear/src/main/AndroidManifest.xml`: zarejestrować `<intent-filter>` dla `pathPrefix="/workout_sync_ack"` w `wear/src/main/AndroidManifest.xml` i wprowadzić potwierdzenie `/workout_sync_ack/{wearId}` z telefonu do zegarka — dopiero po odebraniu ACK zegarek wywołuje `workoutDao.markAsSynced(wearId)` oraz usuwa przetworzone elementy `/db_workouts/{wearId}` (analogicznie sprzątanie `/deleted_workouts/*` i `/id_updates/*`).
    2. Usunąć destrukcyjne nadpisywanie klucza głównego `WorkoutDao.updateWorkoutId` (`OnConflictStrategy.REPLACE`) na zegarku — dopasowywać synchronizację i usuwanie między urządzeniami po `(startTime, activityName)` oraz strumieniować zapis/odczyt assetu JSON przez `JsonWriter` / `JsonReader` + plik tymczasowy (`Asset.createFromFd`), eliminując ryzyko `OutOfMemoryError` dla długich treningów.
    3. W `SyncService.processWorkoutAsset`: zastąpić kasujący `REPLACE` bezpiecznym upsertem bez kaskadowej utraty relacji oraz automatycznie przeliczać i zapisywać `workout_laps` przez `LapManager`.
    4. Poprawić zarządzanie cyklem życia (`onDestroy()` + `WorkManager` dla ciężkich operacji synchronizacji) oraz użyć `CapabilityClient` do wykrywania węzłów z zainstalowaną aplikacją SportApp.
    5. Dodać `WearPhoneSyncProtocolTest.kt` (w tym test kolizji lokalnych ID zegarka i telefonu oraz test dużego treningu).
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

---

### SEKCJA 4 (Priorytet P1 — Poprawność Logiki): Matematyka Treningowa, Edycja, Importy, Pauza i Stan Startowy
*Cel sekcji: Wyeliminowanie wszystkich przekłamań w wyliczeniach statystyk, przycinaniu treningu, okrążeniach `>= 24h`, imporcie Health Connect / GPX, eksporcie FIT oraz na ekranie głównym.*

- [x] **Krok 4.1: Naprawa `trimWorkout`, `LapManager` (`>= 24h`), wielowątkowości formatowania dat i stabilnego klucza ustawień sportu**
  - **Warunek wstępny**: Ukończona `Sekcja 3`.
  - **Rozwiązywane problemy**: `[BUG-07]` (część 1, 2, 5, 6) oraz założenie **B1**
  - **Zakres zmian**:
    1. `WorkoutRepository.trimWorkout`: przeliczać po przycięciu `avgSpeedGps`, `avgSpeedSteps`, `avgPace`, `bestPace1km`, `maxSpeed`, `avgCadence`, `avgStepLength` oraz odświeżać `workout_laps` przez `LapManager`.
    2. `LapManager.kt`: zastąpić `LocalTime.parse` bezpiecznym parserem sekund czasu trwania `HH:mm:ss` obsługującym dowolną liczbę godzin (`>= 24h`).
    3. `WorkoutRepository.kt`: zastąpić współdzielony `SimpleDateFormat` bezpiecznym wielowątkowo `java.time.format.DateTimeFormatter`.
    4. `WorkoutDefinitionViewModel.kt` + `ActivityDetailSettingsManager.kt` + `WorkoutDao.kt`: przy zmianie nazwy definicji sportu w jednej transakcji migrować zapisane ustawienia widoku szczegółów oraz aktualizować `workouts.activityName` w historycznych treningach (z synchronizacją zmiany na zegarek), aby filtry i statystyki nie rozbijały się na dwie dyscypliny.
    5. Dodać testy w `WorkoutTrimAndLapIntegrityTest` (w tym test regresji po zmianie nazwy sportu).
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 4.2: Naprawa importu tras GPS z Health Connect (`exerciseRouteResult` + `READ_EXERCISE_ROUTES`), kalorii w `GpxImporter` oraz profilu w `FitExporter`**
  - **Warunek wstępny**: Ukończony `Krok 4.1`.
  - **Rozwiązywane problemy**: `[BUG-07]` (część 3, 4)
  - **Zakres zmian**:
    1. `mobile/src/main/AndroidManifest.xml` + `HealthConnectManager.kt` + `ExerciseSyncUseCase.kt` + `ExerciseImportScreen.kt`: dodać uprawnienie `android.permission.health.READ_EXERCISE_ROUTES`, zastąpić niedziałającą refleksję `getMethod("getExerciseRoute")` oficjalnym API `sessionRecord.exerciseRouteResult` (`ExerciseRouteResult.Data`) oraz obsłużyć stan `ExerciseRouteResult.ConsentRequired` przez `ExerciseRouteRequestContract`.
    2. `GpxImporter.kt`: wykorzystać przekazany obiekt `healthData` użytkownika (waga + model HRR `CalorieCalculator` gdy dostępne są próbki HR, lub wzór `MET * 3.5 * weightKg / 200 * minutes` gdy brak HR).
    3. `FitExporter.kt` + wywołujący `ActivityDetailViewModel.kt:468` i `StravaSyncWorker.kt:49`: przekazywać rzeczywiste `HealthData` użytkownika zamiast sztywnego `Gender.MALE, Age = 30` oraz wyliczać znaczniki czasu punktów na podstawie `point.time`.
    4. Rozszerzyć `FitExporterTest.kt` i dodać testy jednostkowe dla `GpxImporter` i `ExerciseSyncUseCase`.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 4.3: Naprawa `HomeViewModel` (wyciek `DataItemBuffer`, Hilt DI `MobileSettingsManager`, sporty bez GPS w `+`, świeżość `/workout_data`), reset dat w `OverallStatsScreen` i weryfikacja pauzy**
  - **Warunek wstępny**: Ukończony `Krok 4.2`.
  - **Rozwiązywane problemy**: `[BUG-05]`, założenia **B1**, **B3** oraz priorytet pauzy z `TODO.md:114`
  - **Zakres zmian**:
    1. `HomeViewModel.kt`: wstrzyknąć `MobileSettingsManager` przez `@Inject`, zamknąć `dataItems.release()` w `finally`, weryfikować świeżość `timestamp` przy odczycie początkowym `/workout_data` i udostępnić wszystkie zdefiniowane sporty w menu `+` (z obsługą braku GPS na ekranie śledzenia).
    2. `OverallStatsScreen.kt` / `OverallStatsViewModel.kt`: dodać przycisk resetowania filtra dat wywołujący istniejący callback `onDateRangeSelected(null, null)` (dzięki czemu `OverallStatsScreenTest.kt` w `androidTest` zachowuje pełną zgodność kompilacji bez zmiany sygnatury `OverallStatsContent`).
    3. Zweryfikować i pokryć testami zachowanie liczników czasu, kroków, dystansu i kalorii podczas wielokrotnego przejścia `ACTIVE -> PAUSED -> ACTIVE` w logice treningowej zegarka (`WorkoutSensorActivationTest`).
    4. Dodać `HomeViewModelTest.kt`.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

---

### SEKCJA 5 (Priorytet P1/P2 — Wydajność i Bateria): Selektywne Sensory Zegarka, Szybki Live Tracking, LTTB i Wirtualizacja UI
*Cel sekcji: Radykalne przyspieszenie aplikacji przy wielogodzinnych treningach i dużej historii oraz oszczędność 40–60% baterii zegarka.*

- [x] **Krok 5.1: Selektywne uruchamianie sensorów sprzętowych na zegarku oraz energooszczędny Live Tracking na żądanie z paginacją paska 4 widgetów pod mapą**
  - **Warunek wstępny**: Ukończona `Sekcja 4`.
  - **Rozwiązywane problemy**: `[PERF-02]`, `[PERF-07]`, `[BUG-06]` (Założenie biznesowe **B2**, **B6**)
  - **Zakres zmian**:
    1. `WorkoutService.kt`: włączać GPS, sensor HR, krokomierz i barometr wyłącznie wtedy, gdy wymaga ich aktywna konfiguracja `sportDefinition.sensors` (`isRecording == true`); podczas krótkiej pauzy (`< 3 min`) przełączać `LocationRequest` w tryb oszczędnego podtrzymania fixa (`15 s`, bez naliczania dystansu), a pełne `removeLocationUpdates()` wykonywać dopiero przy dłuższej pauzie.
    2. Wyłączyć ciągłe wysyłanie 1 Hz `DataClient.putDataItem` na zegarku: używać `DataClient` (`/workout_session_state`) wyłącznie dla zmian stanu sesji (`START`, `PAUSE`, `RESUME`, `STOP`), a transmisję metryk na żywo (`MessageClient` `/live_metrics` co `3–5 s`) uruchamiać **tylko wtedy, gdy telefon ma otwarty ekran i wysyła subskrypcję `/subscribe_live`** (z jednorazowym dociągnięciem śladu sprzed otwarcia ekranu i zachowaniem rysowania bieżącej trasy przez `LiveTrackingService` na telefonie). Zaktualizować `<intent-filter>` w manifestach oraz obsługę w `SyncService.kt` i `HomeViewModel.kt`, dodać zdalne przyciski `Pauza/Wznów` (`/pause_resume_activity`) i `Zakończ` (`/stop_activity`) oraz dodać `HorizontalPager` (strony po max 4 widgety) w dolnym pasku `weight(1f)` na `LiveTrackingScreen`, tak aby mapa zawsze zachowywała ~75% wysokości ekranu (`weight(3f)`).
    3. Dodać `LiveTrackingViewModelTest.kt`.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 5.2: Optymalizacja ekranu szczegółów i porównania (okno przesuwne `O(N)` dla Best 1km, naprawa markera Vico, downsampling LTTB do 500 pkt, decymacja polilinii mapy)**
  - **Warunek wstępny**: Ukończony `Krok 5.1`.
  - **Rozwiązywane problemy**: `[PERF-03]`, `[PERF-04]`, `[PERF-05]`
  - **Zakres zmian**:
    1. `ActivityDetailViewModel.kt`: zastąpić `findBest1kmSegment` algorytmem `O(N)` bez `SimpleDateFormat`, wyeliminować podwójne przeliczanie `combine` przy zapisie `workout_laps` i generować wpisy tylko dla włączonych wykresów.
    2. Wdrożyć `LttbDownsampler` (max `500` punktów na wykres) w `ActivityDetailViewModel` i `ActivityCompareViewModel` oraz decymację `Polyline` i cache bitmapy flagi mety w `ActivityDetailScreen`.
    3. `ChartComponents.kt`: przenieść obsługę markera z `draw()` do `MarkerVisibilityChangeListener` z czyszczeniem `null` po ukryciu markera.
    4. Dodać `DownsamplingLttbTest.kt` i `Best1kmSlidingWindowTest.kt`.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 5.3: Wirtualizacja `LazyColumn` w `OverallStatsScreen` i `HomeScreen` oraz zapytania agregujące SQL w `WorkoutDao`**
  - **Warunek wstępny**: Ukończony `Krok 5.2`.
  - **Rozwiązywane problemy**: `[PERF-06]`
  - **Zakres zmian**:
    1. `OverallStatsScreen.kt` i `HomeScreen.kt`: zastąpić `Column(Modifier.verticalScroll(...))` komponentem `LazyColumn` ze stabilnymi kluczami `key`.
    2. `mobile/.../WorkoutDao.kt` i `WorkoutRepository.kt`: dodać lekkie zapytanie agregujące SQL dla statystyk okresowych ekranu głównego.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

---

### SEKCJA 6 (Priorytet P2 — Jakość Produkcyjna i Wear OS UX): Uprawnienia, Ergonomia Zegarka oraz Minifikacja R8/ProGuard
*Cel sekcji: Pełna zgodność ze wszystkimi zasadami `AGENTS.md` i wymogami Google Play dla Wear OS oraz bezpieczne włączenie minifikacji R8.*

- [x] **Krok 6.1: Czytelna obsługa stanu „Brak uprawnień" (Permission Denied) przed startem aktywności na Wear OS i Mobile**
  - **Warunek wstępny**: Ukończona `Sekcja 5`.
  - **Rozwiązywane problemy**: `[BUG-08]` (część 1) oraz `TODO.md:12`
  - **Zakres zmian**:
    1. Wdrożyć weryfikację wymaganych uprawnień dla wybranych sensorów sportu (`BODY_SENSORS`, `ACCESS_FINE_LOCATION`, `ACTIVITY_RECOGNITION`) na `WorkoutReadyScreen` (Wear) oraz przed startem `LiveTrackingScreen` (Mobile).
    2. Gdy uprawnienie wymagane przez dany sport jest odrzucone — wyświetlić czytelny ekran informacyjny z przyciskiem bezpośredniego przejścia do ustawień aplikacji (`ACTION_APPLICATION_DETAILS_SETTINGS`) lub opcją kontynuacji bez brakującego sensora, ze wszystkimi tekstami w `WearTexts` / `MobileTexts` (7 języków).
    3. Dodać `WearPermissionDeniedUiTest.kt`.
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 6.2: Ergonomia Wear OS (`ScalingLazyColumn`, Rotary, `Ambient Mode`, lokalizacja powiadomień/Tile, jasne oznaczenie `MAP` jako zapisu trasy na telefon i komplikacja tarczy)**
  - **Warunek wstępny**: Ukończony `Krok 6.1`.
  - **Rozwiązywane problemy**: `[BUG-08]` (część 2–6)
  - **Zakres zmian**:
    1. `WorkoutReadyScreen.kt`: zamienić `Column` na `ScalingLazyColumn` bezpieczny dla okrągłych ekranów `192dp`.
    2. Zachować brak renderowania mapy na zegarku (`DynamicWorkoutScreen.kt:85`), a w kreatorze `WorkoutDefinitionEditScreen.kt` jasno oznaczyć przy czujniku `MAP`, że odpowiada on za zapis śladu GPS i podgląd mapy na telefonie (bez przełącznika widoczności ekranowej na zegarku).
    3. Przekazać `isAmbient` i spójną obsługę korony zegarka (`rotaryScrollable` z czułością z `AppConstants.ROTARY_SENSITIVITY`) na wszystkie przewijalne ekrany zegarka.
    4. Usunąć zahardkodowane `TextsWearPL` z `WorkoutService`, `WorkoutTileService` i `StatisticsScreen` na rzecz aktywnego języka z `SettingsManager`.
    5. Zastąpić szablonowe dni tygodnia w `MainComplicationService` rzeczywistą liczbą treningów / dystansem tygodnia z bazy Room (lub wyłączyć usługę domyślną flagą `feature.wear_tiles_complications.enabled` do czasu decyzji produktowej).
  - **Weryfikacja (DoD)**: `./gradlew assembleDebug testDebugUnitTest`

- [x] **Krok 6.3: Adnotacje `@Keep`/`@SerializedName`, kompletne reguły `proguard-rules.pro` i włączenie `isMinifyEnabled = true` + `isShrinkResources = true` dla Release**
  - **Warunek wstępny**: Ukończony `Krok 6.2`.
  - **Rozwiązywane problemy**: `[SEC-08]`
  - **Zakres zmian**:
    1. Dodać jawne adnotacje `@Keep` / `@SerializedName` na klasach serializowanych refleksyjnie przez Gson w Data Layer i DataStore (`WidgetItem`, `HealthData`, `WorkoutDefinition`, `SensorConfig`, `WorkoutEntity`, `WorkoutPointEntity`, DTO Stravy) oraz uzupełnić `mobile/proguard-rules.pro` i `wear/proguard-rules.pro` o reguły `-keep` dla Gson `TypeToken`, encji Room i Garmin FIT SDK.
    2. Włączyć `isMinifyEnabled = true` oraz `isShrinkResources = true` w bloku `buildTypes.release` obu modułów.
    3. Zweryfikować pełne zbudowanie `assembleRelease` oraz testy serializacji round-trip (`testReleaseUnitTest` / `testDebugUnitTest`).
  - **Weryfikacja (DoD)**: `./gradlew assembleRelease testDebugUnitTest`

---

### SEKCJA 7 (Priorytet P2 — Domknięcie Jakości): Pełna Regresja Międzyfunkcyjna i Raport `TEST_STRATEGY.md`
*Cel sekcji: Końcowy audyt pokrycia testami i weryfikacja krzyżowa wszystkich ścieżek użytkownika.*

- [x] **Krok 7.1: Zbiorcze testy regresji międzyfunkcyjnej i publikacja `TEST_STRATEGY.md`**
  - **Warunek wstępny**: Ukończone `Sekcje 1–6`.
  - **Zakres zmian**:
    1. Uzupełnić `TEST_STRATEGY.md` o macierz pokrycia wszystkich wymagań biznesowych `B1–B7`, wyniki zautomatyzowanych zestawów testowych (`:mobile:testDebugUnitTest`, `:wear:testDebugUnitTest`) oraz instrukcję wykonania checklisty sprzętowej `T1–T4`.
    2. Zaktualizować `TODO.md` o zrealizowane punkty zgodnie z `AGENTS.md`.
  - **Weryfikacja (DoD)**: `./gradlew testDebugUnitTest assembleDebug assembleRelease` — 0 błędów kompilacji, 100% testów zielonych.

- [x] **Krok 7.2: Naprawa konfiguracji `FileProvider` (`FILE_PROVIDER_PATHS`) w eksporcie aktywności, `ClipData` dla `ACTION_SEND` i test regresyjny Robolectric**
  - **Warunek wstępny**: Ukończony `Krok 7.1`.
  - **Priorytet**: **P0** | **Rozwiązywane problemy**: `[BUG-09]`
  - **Zakres zmian**:
    1. `mobile/src/main/AndroidManifest.xml:249`: zamienić `android:name="android.support.FILE_PATHS"` na `android:name="android.support.FILE_PROVIDER_PATHS"`.
    2. `ActivityListScreen.kt:276–290` i `ActivityDetailScreen.kt:157–162`: dodać `clipData = ClipData.newRawUri(null, state.uri)` do `Intent.ACTION_SEND`.
    3. Dodać test regresyjny Robolectric wywołujący prawdziwe `FileProvider.getUriForFile(context, "com.example.sportapp.fileprovider", file)` na pliku w `File(context.cacheDir, "exports")`.
  - **Weryfikacja (DoD)**: `./gradlew :mobile:testDebugUnitTest :mobile:assembleDebug :mobile:assembleRelease`
