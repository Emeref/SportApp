# Plan Napraw i Kontekstowego Audytu Tłumaczeń — SportApp

**Status**: **Sekcje 1 i 2 (`Kroki 1.1–1.7` oraz `2.0–2.4`) UKOŃCZONE I ZWERYFIKOWANE** na branchu `fix/device-audit-and-l10n` (niezcommitowane); **153 / 153** testów JVM + **5 / 5** testów `androidTest` na API 37 zielonych  
**Data**: 2026-12-26  
**Podstawa**: wyniki testów fizycznych na `Pixel 10` (API 37) + `Pixel Watch 4` (API 37) opisane w [DEVICE_TEST_REPORT.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/DEVICE_TEST_REPORT.md) oraz skan 14 plików tłumaczeń.

> [!IMPORTANT]
> **Zasada izolacji danych testowych (OBOWIĄZKOWE — zapisana w [AGENTS.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/AGENTS.md))**: Wszystkie testy manualne i fizyczne wykonujemy **wyłącznie na treningach testowych**. Zwykłe treningi użytkownika muszą pozostać nienaruszone. Dozwolone jest skopiowanie istniejącego treningu pod inną nazwą testową (np. `TEST_COPY_TRIM`), przetestowanie na kopii edycji/przycinania/usuwania, a następnie usunięcie danych testowych i przywrócenie stanu wyjściowego baz danych (telefon + zegarek).

---

## Sekcja 1 — Naprawa błędów wykrytych w testach fizycznych (kolejność wg priorytetu)

- [x] **Krok 1.1 — `BUG-6` (KRYTYCZNY P1): Pętla crashy `LiveTrackingService` przy braku uprawnień lokalizacji** *(ZWERYFIKOWANO 2026-12-26: `LiveTrackingServiceTest` 4/4 PASS; `T4.1` `pm revoke` podczas `Rower` na `Pixel 10` → 0 `SecurityException` / crash loop, bezpieczny relaunch, uprawnienia user 0 przywrócone.)*
  - **Pliki**:
    - [LiveTrackingService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingService.kt#L63-L101)
    - Test regresyjny w `mobile/src/test/java/com/example/sportapp/presentation/livetracking/`
  - **Przyczyna**: `onStartCommand` bezwarunkowo wywołuje `startForeground(..., ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)` (`:69`) bez sprawdzenia `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` (throws `SecurityException` na API 34+/targetSdk 35) oraz zwraca `START_STICKY` (`:100`), co po ubiciu procesu lub cofnięciu uprawnień powoduje pętlę restartów z `intent == null`. (`LiveTrackingViewModel.kt:196` sprawdza uprawnienia tylko przy inicjalnym starcie.)
  - **Naprawa**:
    1. Na początku `onStartCommand` obsłużyć `intent == null` i brak uprawnień lokalizacji — jeśli brak `ACCESS_FINE_LOCATION` i `ACCESS_COARSE_LOCATION`, nie wywoływać `startForeground(..., LOCATION)`; zalogować ostrzeżenie, wyczyścić `serviceRunning = false`, wywołać `stopSelf()` i zwrócić `START_NOT_STICKY`.
    2. Dodatkowo owinąć `startForeground` w `try/catch (e: SecurityException)` jako bezpiecznik awaryjny.
    3. Zmienić wartość zwracaną na `START_NOT_STICKY`.
  - **Ryzyko**: niskie; brak zmian w bazie Room i protokole Data Layer.
  - **Weryfikacja**: nowy test jednostkowy/Robolectric + `./gradlew :mobile:testDebugUnitTest` + re-test manualny/ADB `T4.1` na `Pixel 10` (cofnięcie lokalizacji w trakcie `Rower` → brak crasha, widoczny baner na `LiveTrackingScreen`).

- [x] **Krok 1.2 — `BUG-7` (ŚREDNI): Reset `sortOrder`, `displayOrder` i `isDefault` przy edycji definicji sportu** *(ZWERYFIKOWANO 2026-12-26: `WorkoutDefinitionViewModelTest` 2/2 PASS; na `Pixel 10` `TmpSortOrderCheck → TmpSortOrderRenamed` zachował `sortOrder=10` za `Attività standard`, następnie usunięty.)*
  - **Pliki**:
    - [WorkoutDefinitionEditScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/definitions/WorkoutDefinitionEditScreen.kt#L72-L83)
    - Test jednostkowy w `mobile/src/test/java/com/example/sportapp/presentation/definitions/` (lub `WorkoutDefinitionViewModelTest`)
  - **Przyczyna**: Podczas zapisu tworzony jest nowy obiekt `WorkoutDefinition(...)` bez skopiowania pól `isDefault`, `sortOrder` i `displayOrder` z edytowanej definicji — wartości spadają do domyślnych (`false`, `0`, `0`), przez co zmieniony sport przeskakuje na początek listy (zaobserwowane w `T2.4` na `t24_w_renamed.png`).
  - **Naprawa**: Przekazać/skopiować `existingDefinition.copy(name = ..., iconName = ..., sensors = ..., baseType = ..., autoLapDistance = ...)` podczas edycji ( zachowując `isDefault`, `sortOrder`, `displayOrder`).
  - **Weryfikacja**: test sprawdzający zachowanie `sortOrder`/`displayOrder`/`isDefault` po zmianie nazwy + re-test `T2.4`.

- [x] **Krok 1.3 — `BUG-2` (ŚREDNI): Ucięte przyciski dolne i zdublowane `Wyczyść` w dialogu `Filtry`** *(ZWERYFIKOWANO 2026-12-26: `FilterDialogUiTest` 2/2 PASS; `retest_filter_dialog.png` na `Pixel 10`: dokładnie 1 przycisk `Wyczyść`, przypięta nieucięta stopka `Wyczyść`, `Anuluj`, `Filtruj`.)*
  - **Pliki**:
    - [ActivityListScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListScreen.kt#L716-L885)
    - Test UI Compose (Robolectric) w `mobile/src/test/java/com/example/sportapp/presentation/activities/`
  - **Przyczyna**: Cały `Column` (nagłówek + wszystkie pola + stopka przycisków) siedzi w jednym `verticalScroll`, bez ograniczenia wysokości/przypięcia stopki, a przycisk `FILTER_RESET` (`Wyczyść`) jest wyrenderowany zarówno w nagłówku (`:735–740`), jak i w stopce (`:844–849`).
  - **Naprawa**:
    1. Stały nagłówek (tytuł `Filtry`).
    2. Środkowa sekcja pól w `Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))`.
    3. Stała, nieucinana stopka akcji (`Wyczyść` po lewej, `Anuluj` i `Filtruj` po prawej) — usunąć duplikat z nagłówka.
  - **Weryfikacja**: test UI Compose potwierdzający 1 wystąpienie `FILTER_RESET` i widoczność przycisków + re-test zrzutu na `Pixel 10`.

- [x] **Krok 1.4 — `BUG-5` (NISKI): Wysyłanie `/subscribe_live` ~12 s po zakończeniu treningu** *(ZWERYFIKOWANO 2026-12-26: `LiveTrackingViewModelTest` 11/11 PASS; logcat `Pixel Watch 4`: `/stop_activity` → `/unsubscribe_live` po `0.36 s` → podwójny ACK `id=499` → `0` `/subscribe_live` przez `16 s`.)*
  - **Pliki**:
    - [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L263-L279), `:361–365`, `:406–410`, `:482–486`
    - [LiveTrackingViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModelTest.kt)
  - **Przyczyna**: Po przejściu sesji w `STATUS_FINISHED` nie jest anulowany `liveSubscriptionJob` ani nie jest wysyłane `/unsubscribe_live`; pętla odnawiania wysyła jeszcze `/subscribe_live` (zaobserwowane w `X3` i `X4b`).
  - **Naprawa**: Wprowadzić prywatną metodę `stopLiveSubscription()` (anulowanie joba + `sendUnsubscribe()`), wywoływać ją we wszystkich 3 ścieżkach zakończenia (`FINISHED`) oraz dodać strażnik `if (_isFinished.value) return` na początku `setScreenVisible(true)`.
  - **Weryfikacja**: test w `LiveTrackingViewModelTest` sprawdzający brak kolejnych `/subscribe_live` po `FINISHED`.

- [x] **Krok 1.5 — `BUG-4` i `OBS-3` (NISKI): Przycięty nagłówek kolumny `Czas trwania`, duplikat helpera HR Max i biała pigułka HR w Dark Mode** *(ZWERYFIKOWANO 2026-12-26 na `Pixel 10`: `retest_activity_list_scrolled.png` pełne `Czas trwania` w `130.dp`; `retest_health_data.png` dokładnie 1 wystąpienie `Tętno maksymalne`; `retest_livetracking_hr_pill.png` ciemna półprzezroczysta pigułka HR.)*
  - **Pliki**:
    - [ActivityListScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListScreen.kt#L528) (i `:537`, `:566`): poszerzyć kolumnę `ACTIVITY_DURATION` ze `100.dp` do `130.dp` (dostosować `empty` placeholder szerokości tabeli) i ustawić `maxLines = 1`.
    - [HealthDataScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/settings/HealthDataScreen.kt#L279-L280) + `TextsMobile*.kt`: nadać `HEALTH_MAX_HR_DESC` realną treść pomocniczą (np. wzór / zakres) lub usunąć zbędny `supportingText`, jeśli duplikuje etykietę (finalnie spiąć z Krokiem 2.1).
    - [LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt): dostosować tło pigułki tętna na mapie do motywu (`MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)` zamiast sztywnej bieli w trybie ciemnym).
  - **Weryfikacja**: testy jednostkowe + wizualny zrzut na `Pixel 10`.

- [x] **Krok 1.6 — `BUG-1` (WYSOKI / Test Infra): Kompatybilność Espresso z Android 17 (API 37) + testy `:wear`** *(ZWERYFIKOWANO 2026-12-26: `espressoCore = "3.7.0"`; `OverallStatsScreenTest` na `Pixel 10` API 37 → `OK (4 tests)` w `3.726 s`; nowy `PermissionDeniedScreenTest` na `Pixel Watch 4` API 37 → `OK (1 test)` w `8.84 s`; pakiety `com.example.sportapp.test` odinstalowane.)*
  - **Pliki**:
    - [libs.versions.toml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/gradle/libs.versions.toml#L7) (`espressoCore = "3.6.1"` → wersja wspierająca API 37, po weryfikacji zgodności z `composeBom` i `androidx.test.ext:junit`)
    - [OverallStatsScreenTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/androidTest/java/com/example/sportapp/presentation/stats/OverallStatsScreenTest.kt) (już zaktualizowany i kompilujący się!)
    - Nowy katalog `wear/src/androidTest/` z bazowym testem UI (`MainMenuScreen` / `PermissionDeniedScreen`).
  - **Weryfikacja**: `am instrument` na `Pixel 10` (API 37) → `OK (4 tests)` (bez `NoSuchMethodException: InputManager.getInstance`) oraz test na `Pixel Watch 4` lub emulatorze Wear OS.

- [x] **Krok 1.7 — Uzupełnienie testów edycji i usuwania treningów (unit/integracyjny + fizyczny `T2.5`)** *(ZWERYFIKOWANO 2026-12-26: test `WorkoutRepositoryTest.deleteWorkout...` PASS; fizyczny `T2.5` na kopii `TEST_COPY_TRIM` `id=500`: przycięcie `165 s → 133 s`, `163 → 133 pkt`, `270.42 m → 181.0 m`, oryginał `id=265` nietknięty `165 s / 163 pkt / 1 lap`, kopia i `.sae` usunięte.)*
  - **Luka w obecnych testach**:
    - Brak testu integracyjnego dla [WorkoutRepository.deleteWorkout](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/WorkoutRepository.kt#L53-L63) (kaskadowe usunięcie `workouts` + `workout_points` + `workout_laps` w Room, zachowanie pozostałych treningów bez zmian, wysłanie `/delete_workout` + tombstone na zegarek).
    - Brak testu fizycznego **T2.5** (edycja / przycinanie i usuwanie treningu na kopii testowej — dodany do [TEST_STRATEGY.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TEST_STRATEGY.md)).
  - **Zakres zmian**:
    1. Dodać test integracyjny (Room in-memory + Robolectric + MockK dla `WearNodeResolver`/Data Layer) w `mobile/src/test/java/com/example/sportapp/data/` weryfikujący `WorkoutRepository.deleteWorkout` (usunięcie docelowego treningu wraz z punktami i okrążeniami, nienaruszony drugi trening, poprawne wywołanie `/delete_workout` i tombstone po kluczu `(startTime, activityName)`).
    2. Przeprowadzić fizyczny test **`T2.5`** na `Pixel 10` wyłącznie na kopii istniejącego treningu GPS+HR pod nazwą `TEST_COPY_TRIM` (oryginał nietknięty): przycięcie w `ActivityTrimScreen` → weryfikacja przeliczonych metryk/wykresów/okrążeń → usunięcie kopii przez UI telefonu → weryfikacja powrotu obu baz do stanu wyjściowego.
  - **Weryfikacja**: `./gradlew :mobile:testDebugUnitTest` + udokumentowane wyniki `T2.5` w [DEVICE_TEST_REPORT.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/DEVICE_TEST_REPORT.md) i odhaczenie w [TEST_STRATEGY.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TEST_STRATEGY.md).

---

## Sekcja 2 — Kontekstowy audyt i naprawa tłumaczeń (7 języków, PL jako baza)

**Zakres**: **14 plików** tłumaczeń (`TextsMobile{PL,EN,DE,ES,FR,IT,PT}.kt` — **454 klucze/język**; `TextsWear{PL,EN,DE,ES,FR,IT,PT}.kt` — **139 kluczy/język**) + interfejsy `MobileTexts.kt` / `WearTexts.kt`.

**Wynik wstępnego skanu automatycznego**:
- Brak brakujących kluczy (`missing = 0`) i pustych stringów (`empty = 0`) we wszystkich 14 plikach.
- **Znalezione błędy bezpośrednio w bazie `TextsMobilePL.kt`**:
  - `:54` `SETTINGS_WIDGETS_HOME_DESC = "Wierz i ustal kolejność"` → `"Wybierz i ustal kolejność"`
  - `:147` `HEALTH_AGE = "Awiek"` → `"Wiek"`
  - `:154` `HEALTH_MAX_HR_DESC = "Tętno maksymalne"` → duplikat etykiety
  - `:175` `ACTIVITY_DATE = "Date"` → `"Data"`
  - Nieprzetłumaczone angielskie klucze w PL: `SYNC_UNSYNCED_COUNT = "Unsynced records"`, `SYNC_LAST_WORKOUT = "Last workout sync"`, `SYNC_LAST_HEALTH = "Last health sync"`, `SUPPORT_LIFETIME_BUY = "Lifetime"`, `DEF_WIDGET_IN_ACTIVITY = "Widget in activity"` (+ ocena kontekstowa `LIVE_TRACKING_TITLE = "Live Tracking"` i `ACTIVITY_IMPORT_GPX = "Import GPX"`).
- **Anomalia strukturalna**: `TextsMobileFR.kt` liczy `673` linie (pozostałe języki `642–643` linii) — wymaga sprawdzenia formatowania / duplikatów / nadmiarowych wpisów.

**Metodyka kontekstowa (obowiązująca dla wszystkich 7 języków)**:
1. Dla **każdego klucza** najpierw sprawdzamy **faktyczne miejsce i funkcję użycia w kodzie UI** (nagłówek wąskiej kolumny tabeli, przycisk akcji vs etykieta stanu, tytuł dialogu, etykieta pola tekstowego, opis pomocniczy, okrągły ekran Wear OS 480×480, powiadomienie `WorkoutService`, kafelek `WorkoutTileService`, komplikacja `MainComplicationService`, funkcje z parametrami `%s`/`%d` i pluralizacja).
2. Jako punkt odniesienia przyjmujemy **skorygowany język polski (PL)**.
3. W **każdym z pozostałych języków (`EN, DE, ES, FR, IT, PT`)** weryfikujemy poprawność tłumaczenia **w stosunku do funkcji elementu UI** (czasownik dla przycisków akcji vs rzeczownik dla nagłówków/etykiet, właściwa terminologia sportowa zamiast dosłownych kalek, brak niejednoznaczności, dopasowanie długości do wąskich kolumn tabel i okrągłego ekranu 480×480, poprawne placeholdery `%s`/`%d` i odmiana liczby mnogiej).

- [x] **Krok 2.0 — Mapa kontekstu UI (wszystkie klucze: klucz → ekran / komponent / rola UI)** *(ZWERYFIKOWANO 2026-12-26: zmapowano 475 kluczy `MobileTexts` i 147 kluczy `WearTexts` do rzeczywistych wywołań w `src/main/`, wykryto 59 nieużywanych kluczy `:mobile` i 31 `:wear` oraz podwójną jednostkę `Tętno (bpm) (bpm)` w `ActivityTrimScreen.kt:130` — naprawiono `OBS-5`.)*
  - Przeskanować referencje wszystkich **454 kluczy `MobileTexts`** i **139 kluczy `WearTexts`** w `src/main/`.
  - Zbudować kompletną mapę kontekstu (`klucz -> plik:linia, ekran, rola: przycisk / nagłówek kolumny / etykieta / opis pomocniczy / powiadomienie / kafelek / komplikacja / komunikat błędu / nieużywany`), aby każda korekta w Kroki 2.1–2.3c była oparta na rzeczywistej funkcji elementu UI.

- [x] **Krok 2.1 — Korekta bazy referencyjnej PL (`:mobile` i `:wear`) w oparciu o mapę kontekstu** *(ZWERYFIKOWANO 2026-12-26: poprawiono literówki `Awiek`, `Wierz`, `Date`, `Łyżwiarstwa`, `do dołu`, 5 angielskich stringów, `HEALTH_MAX_HR_DESC`, `ACTIVITY_IMPORT_GPX` GPX/SAE oraz polską odmianę w `hcImportConfirmDesc`, `statsPeriodCustom`, `healthAgeValue`.)*
  - Poprawić wszystkie literówki i nieprzetłumaczone klucze w `TextsMobilePL.kt` (`BUG-3`, `HEALTH_MAX_HR_DESC`, 5–7 angielskich stringów) oraz zweryfikować trafność każdego polskiego tekstu względem roli UI z Kroku 2.0.
  - Przejrzeć cały `TextsWearPL.kt` (139 kluczy) pod kątem literówek, funkcji UI, spójności terminologii z `:mobile` i czytelności na ekranie 480×480.

- [x] **Krok 2.2 — Kontekstowy audyt i poprawki `:wear` (`EN, DE, ES, FR, IT, PT`)** *(ZWERYFIKOWANO 2026-12-26: poprawiono m.in. DE `Trittfrequenz`/`Uhrfarbe`, FR `Brûlage`/rodzajnik, IT `Dati sanitari`/`Frequenza`, PT `Pulsatilidade`/`salvar`/`Pulso`/`COLOR_NONE`, ES `Finalizar`, urwane przyimki w `PERM_CONTINUE_WITHOUT`, odmianę `1` w `statsPeriodCustom` i `healthAgeValue`, sentence case EN.)*
  - Przejrzeć wszystkie `139 × 6` wpisów względem skorygowanego `TextsWearPL.kt` **i mapy kontekstu z Kroku 2.0**.
  - Zweryfikować poprawność gramatyczną i funkcjonalną w każdym języku (akcja vs etykieta, terminologia sportowa, brak kalek), zwięzłość (ryzyko zawijania na okrągłym ekranie `ScalingLazyColumn` 480×480), spójność nazw sportów, powiadomień `WorkoutService`, kafelka i komplikacji oraz zgodność `%s`/`%d` i pluralizacji.

- [x] **Krok 2.3a — Kontekstowy audyt i poprawki `:mobile` (`EN` i `DE`)** *(ZWERYFIKOWANO 2026-12-26: DE `Statisktiktage`, `Trainingseinzelheiten`, `Trittfrequenz`, `Ergebnisse im`, łączniki złożeniowe, `Zuschneiden und speichern`, EN spójny sentence case, `HEALTH_MAX_HR_DESC`, `ACTIVITY_IMPORT_GPX`, odmiana liczby pojedynczej.)*
  - Przejrzeć `454 × 2` klucze z uwzględnieniem **dokładnej funkcji i miejsca wyświetlenia** z Kroku 2.0 (`ActivityList`, `FilterDialog`, `ActivityDetail`, `OverallStats`, `Settings`, `HealthData`, `HealthConnect`, `LiveTracking`, `Support`, `WorkoutDefinitionEdit`).
  - Zweryfikować poprawność idiomów, form czasownikowych vs rzeczownikowych, terminologii sportowej oraz długości złożeń DE w wąskich kolumnach tabel i przyciskach.

- [x] **Krok 2.3b — Kontekstowy audyt i poprawki `:mobile` (`ES` i `FR`)** *(ZWERYFIKOWANO 2026-12-26: `TextsMobileFR.kt` 673 linie = wyłącznie zawijanie wierszy przez formater; poprawiono elizję `d'` w `homeResultsMonth()`, FR `Plus de calories`/`Brûlage calorique`/`Effacer`/`Tous`/`Aucun`, ES `Definic.`/`stats`/`Finalizar`/`Limpiar`/`Todos`/`Ninguno`.)*
  - Przejrzeć `454 × 2` klucze względem funkcji UI z Kroku 2.0 + wyjaśnić różnicę długości `TextsMobileFR.kt` (`673` vs `642` linie).
  - Sprawdzić poprawność akcentów, rodzajów gramatycznych, form czasownikowych/rzeczownikowych, terminologii sportowej, braku niejednoznacznych kalek oraz krótkich etykiet w przyciskach/tabelach.

- [x] **Krok 2.3c — Kontekstowy audyt i poprawki `:mobile` (`IT` i `PT`)** *(ZWERYFIKOWANO 2026-12-26: IT `Dati sanitari`, `format`, `Pattini`, `Mensile`, `Tutti`/`Nessuno`; PT `Híbrido`, `Mensal`, `Todos`/`Nenhum`, spójny rejestr `HOME_SECRET_TITLE`.)*
  - Przejrzeć `454 × 2` klucze względem funkcji UI z Kroku 2.0.
  - Zweryfikować spójność terminów treningowych (kadencja, tempo, przewyższenia, tętno, strefy HR, synchronizacja), formy akcji vs nagłówków, brak kalek oraz dopasowanie długości i placeholderów `%s`/`%d`.

- [x] **Krok 2.4 — Automatyczne testy regresyjne L10N i weryfikacja** *(ZWERYFIKOWANO 2026-12-26: `MobileLocalizationConsistencyTest` 4/4 + `WearLocalizationConsistencyTest` 3/3; niezależny `diff-reviewer` → **`APPROVE`**; wdrożono `DIFF-01`..`DIFF-08`, pełny `.\gradlew.bat test` → **156 / 156 PASSED**, `androidTest` API 37 → **5 / 5 PASSED**, oraz weryfikacja fizyczna Rundy 4 w [DEVICE_TEST_REPORT.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/DEVICE_TEST_REPORT.md).)*
  - Dodać lekkie testy jednostkowe w `:mobile` i `:wear` weryfikujące: brak pustych tłumaczeń, brak znanych przecieków/literówek (`Awiek`, `Wierz`, `Date` w PL, `Unsynced records` w PL), `HEALTH_MAX_HR != HEALTH_MAX_HR_DESC`, identyczne placeholdery (`%s`, `%d`) w funkcjach formatujących oraz limity długości dla kluczowych nagłówków kolumn i menu zegarka.
  - Uruchomić `./gradlew test` (docelowo: wszystkie testy zielone).

---

## Sekcja 3 — TODO / Roadmapa na przyszłość: Wykresy na żywo podczas aktywności (tylko `:mobile`)

*(Dopisane jako pozycja backlogu w [TODO.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TODO.md); brak implementacji w tym etapie.)*

- **Cel**: Podczas trwania aktywności użytkownik na ekranie `LiveTrackingScreen` (wyłącznie w `:mobile`, bez zmian na `:wear`) może **przesunąć ekran w lewo** od głównego widoku (mapa/widgety), aby zobaczyć **wykres tętna** oraz **inne wykresy zdefiniowane dla danego sportu** (np. prędkość, wysokość, kadencja, kalorie/min), obejmujące dane zebrane od startu sesji do bieżącego momentu.
- **Wstępny zarys techniczny**:
  - **UI**: Zewnętrzny `HorizontalPager` w `LiveTrackingScreen` (strona `0`: obecny widok mapa/widgety; strona `1` po swipe w lewo: `LazyColumn` z wykresami Vico dla aktywnych wykresów z `ActivityDetailSettingsManager` dla bieżącego sportu) + widoczny wskaźnik stron / przełącznik w pasku górnym.
  - **Dane**: Bufor punktów serii czasowej bieżącej sesji w `LiveTrackingViewModel` (zasilany z przychodzących `/live_metrics` oraz rozszerzonego jednorazowego `/live_trace_backfill` przy późnym otwarciu ekranu), downsampling `LttbDownsampler` do max ~500 pkt dla płynnego renderowania i oszczędności baterii.
  - **Główne ryzyko UX**: kolizja poziomego gestu swipe między Google Maps (przesuwanie mapy), dolnym `HorizontalPager` widgetów a przejściem na stronę wykresów. Rozwiązanie do wybrania przy projektowaniu: dedykowany przełącznik/tab w `TopAppBar` + swipe z krawędzi lub wyłączenie swipe na obszarze samej mapy (`userScrollEnabled` tylko poza mapą).
