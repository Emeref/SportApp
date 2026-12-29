# Plan Architektury i Implementacji — Wykresy na żywo podczas aktywności (`:mobile`)

> **Branch:** `feat/live-tracking-charts` (utworzony z `master` `73dd4af`)  
> **Status:** Opcja 1A (MVP wyłącznie `:mobile`, Kroki 1–6) oraz decyzje AD 2, AD 3, AD 4 zatwierdzone przez użytkownika (2026-12-29) — w trakcie realizacji.  
> **Zakres domyślny (MVP):** wyłącznie moduł `:mobile` (zgodnie z [TODO.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TODO.md#L174)), z jasno wydzieloną opcjonalną Fazą 2 rozszerzającą backfill w `:wear`.

---

## 1. Cel, Zakres, Zasadność Zmiany i Analiza Krytyczna

### 1.1. Cel biznesowy i użytkowy
Umożliwienie użytkownikowi podglądu trendów parametrów treningowych na żywo (krzywe w czasie — przede wszystkim tętno na tle stref Z0–Z5, prędkość, profil wysokości, kadencja) na ekranie telefonu ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L60)) podczas trwającej aktywności rejestrowanej przez zegarek, bez degradacji ergonomii mapy, stabilności sesji ani budżetu baterii zegarka (inwariant **B6**).

### 1.2. Krytyczna ocena zasadności zmiany (wartość vs koszt)

| Scenariusz użycia | Wartość użytkowa wykresów live | Koszt / ograniczenie techniczne | Werdykt |
| :--- | :--- | :--- | :--- |
| **Rower / trenażer z telefonem na uchwycie** (ekran stale włączony przez `FLAG_KEEP_SCREEN_ON`, [LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L130-L135)) | **Wysoka** — kontrola dryfu tętna (cardiac drift), utrzymania strefy Z2/Z3/Z4, profilu podjazdu i stabilności kadencji/prędkości na przestrzeni sesji. | Niski w MVP: telefon już odbiera `/live_metrics` co `3_000L` ms ([LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L154)). | **Wysoka zasadność** |
| **Trening indoor na stojaku** (bieżnia, orbitrek, ergometr, siłownia; `showMap = false`) | **Wysoka** — mapa nie zajmuje ekranu, a wykres tętna w strefach + tempo regeneracji HR w przerwach interwałowych dają informację, której pojedyncza liczba w `StatWidget` nie pokaże. | Bardzo niski: brak konfliktu z `GoogleMap`, brak uruchomionego GPS telefonu ([LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L485-L487)). | **Wysoka zasadność** |
| **Bieg w terenie z telefonem w kieszeni / nerce** (sporadyczne wyjmowanie telefonu) | **Niska w MVP, średnia w Fazie 2** — przy wygaszonym ekranie `ON_STOP` wysyła `/unsubscribe_live` ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L111), [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L262-L278)), więc w MVP wykres ma luki z czasu w kieszeni. | Rozwiązanie luk wymaga Fazy 2 (jednorazowego backfillu metryk z `:wear`). | **Warunkowo zasadna** (pełna wartość dopiero z Fazą 2) |
| **Podgląd liczników kumulatywnych na wykresie** (`gps_dystans`, `odl_kroki`, `kalorie_suma`, `przewyzszenia_gora/dol`) | **Bardzo niska** — monotonicznie rosnąca linia od `0` do wartości końcowej nie wnosi w ruchu nic ponad duży kafelek liczbowy `StatWidget` ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L722-L743)). | Zbędny szum wizualny, przewijanie i dodatkowe aktualizacje Vico. | **Wyłączyć domyślnie na live** |

**Wniosek:** Zmiana jest **zasadna w modelu etapowym**:
1. **MVP (Faza 1 — tylko `:mobile`)** dostarcza 80% wartości dla scenariuszy z włączonym ekranem (uchwyt rowerowy, bieżnia, trenażer, otwarty podgląd) przy **zerowym koszcie bateryjnym na zegarku** i niskim ryzyku regresji.
2. **Opcjonalna Faza 2 (`:wear` + `:mobile`)** domyka jedyny realny mankament MVP — luki czasowe po `ON_STOP` oraz późne otwarcie ekranu — przez jednorazowy, zdecymowany pakiet backfillu metryk (`< 20 KB`), z pełnym zachowaniem zasady **B6** (BT śpi, gdy ekran telefonu zgaszony).

### 1.3. Zakres
- **W zakresie (In Scope — MVP `:mobile`):**
  - Przełącznik trybu `Trening` / `Wykresy` **wyłącznie w `TopAppBar.actions`** (przeniesienie `formattedDuration` jako podtytułu pod nazwą sportu w `TopAppBar.title`, `0 dp` straty nad mapą) w [LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt).
  - Zbieranie i parsowanie metryk z istniejących kanałów `/live_metrics` oraz `/workout_data` (`LiveMetricParser`), z persystencją bieżącej sesji w lekkiej tabeli Room (`live_metric_samples`, migracja DB `26 -> 27`).
  - Renderowanie maksymalnie **2 pełnoczytelnych wykresów jednocześnie** w pionowym `LazyColumn` (Vico `1.14.0`, `LttbDownsampler` do `200` pkt, oś X oparta na rzeczywistym czasie aktywnym w 3-sekundowych kubełkach, **wyłącznie pełny zakres sesji `Całość`**, statyczne pasy stref HR `Z0–Z5`).
  - Flaga funkcji `feature.live_charts.enabled` ([feature-flags.properties](file:///c:/Users/konra/AndroidStudioProjects/SportApp/feature-flags.properties)) oraz tłumaczenia w 7 językach ([MobileTexts.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/MobileTexts.kt) — 9 nowych kluczy).
  - Testy jednostkowe, migracyjne Room i testy UI Compose/Robolectric.
- **W zakresie opcjonalnym (Faza 2 — po akceptacji Pytania #1):**
  - Nowy komunikat `/live_metrics_backfill` wysyłany jednorazowo w `serveLiveBackfillRequests()` ([WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L931-L968)) + opcjonalne pole `rawMetrics: Map<String, Double>?` w `LiveMetricsPayload` (wstecznie kompatybilne).
- **Poza zakresem (Out of Scope):**
  - Wykresy na ekranie zegarka (`:wear`).
  - Interaktywny marker dotykowy skorelowany z punktem na mapie live (wysoki koszt gestów w ruchu; pozostaje w [ActivityDetailScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt#L425-L457)).
  - Zmiany w obliczeniach podsumowujących trening po zakończeniu ([SessionRepository.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/SessionRepository.kt), [HeartRateMath.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/HeartRateMath.kt#L11-L64)) oraz zmiana interwału `/live_metrics` (`3_000L` ms).

### 1.4. Assumption Attack (max 3 najbardziej ryzykowne założenia)

| # | Założenie (anchor) | Jak się łamie (konkretny scenariusz) | Wczesny sygnał ostrzegawczy (obserwowalny) | Mitygacja (krok `[ ]` / test / pytanie) |
| :--- | :--- | :--- | :--- | :--- |
| **A1** | Użytkownik widzi na żywo ciągły wykres od `00:00` mimo braku zmian w `:wear` ([TODO.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TODO.md#L174), [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L262-L278)). | Po zgaszeniu ekranu (`ON_STOP`) telefon wysyła `/unsubscribe_live`; zegarek przestaje nadawać `/live_metrics` ([WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L805-L810)). Po 15 min w kieszeni lub po otwarciu telefonu w połowie biegu wykres jest pusty albo ma prostą kreskę przecinającą 15-minutową lukę. | Test lifecycle `ON_STOP -> gap 600s -> ON_START` pokazuje skok `elapsedBucket` o `200` bez punktów pośrednich; log `LiveTrackingVM` rejestruje `/unsubscribe_live`. | **Pytanie #1** (MVP vs Faza 2); w MVP tabela Room `live_metric_samples` (Krok 3 — chroni przed `Back`/process death) + uczciwa oś X + etykieta UI informująca o lukach po wygaszeniu ekranu; pełne zamknięcie luki w **Kroku 7 (Faza 2)**. |
| **A2** | Wartości z `/live_metrics` i `/workout_data` można bezpiecznie zamienić na `Float` i podać wprost do istniejących jednostek wykresów ([LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L160-L177), [ActivityDetailScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt#L1383-L1393)). | (1) `totalDescent` przychodzi jako `"-45 m"` ([LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L172)), a `CommonChartSection` obcina `minY = 0f` ([ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L180)) — cała krzywa znika pod osią X! (2) `distanceGps`/`distanceSteps` przychodzą jako `"%.2f km"` (kwantyzacja 10 m), podczas gdy wykres detail używa metrów (`UNIT_M`). (3) Starszy APK zegarka może sformatować liczby z przecinkiem dziesiętnym albo przesłać `"--"`. | Test jednostkowy `LiveMetricParserTest` z danymi wejściowymi wygenerowanymi przez `LiveMetricsCodec.buildMetricsMap(...)` wykrywa ujemne `totalDescent` i niezgodność jednostek `km` vs `m`. | Dedykowany `LiveMetricParser` z jawnym mapowaniem jednostek, `abs()` dla `totalDescent`, normalizacją `,` -> `.` i odrzucaniem `<= 0` dla `bpm`/`pressure` (**Krok 2**); testy round-trip z `LiveMetricsCodec.buildMetricsMap`. |
| **A3** | Istniejące `CommonChartSection` ([ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L131-L345)) i `HeartRateMath.calculateZones` ([HeartRateMath.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/HeartRateMath.kt#L11-L64)) nadają się wprost do danych 3-sekundowych. | (1) `HeartRateMath.calculateZones` zakłada `1 pkt = 1 s` ([L47](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/HeartRateMath.kt#L47)) i filtr MA-3 (zwraca pustą listę dla `< 3` próbek = pierwsze 9 s live bez tła stref!). (2) `CommonChartSection` ma w kluczach `remember` zmienne `totalPoints` ([L146, L188, L280](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L146)) i `detailTimes` ([L402](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L402)), więc co 3 s realokuje `Brush`, `DynamicShaders`, `AxisValuesOverrider` i `MarkerComponent`, a `isScrollEnabled = true` kradnie gesty z pagera. | Inspekcja rekompozycji w Layout Inspector / Compose recomposition counts + test `HeartRateMathTest` dla 1–2 próbek i odstępu 3 s. | Statyczne pasy stref `HeartRateMath.buildStaticZoneBands(maxHr)` (**Krok 2**); wydzielony lekki komponent `LiveChartCard` ze stałymi kluczami `remember`, `isScrollEnabled = false`, `isZoomEnabled = false` i osią X z `elapsedBucket` (**Krok 5**). |

### 1.5. Pre-Mortem („Za 6 miesięcy ta funkcja okazała się porażką — dlaczego?”)

| # | Przyczyna porażki (anchor) | [Likelihood \| Impact] | Tania mitygacja do wdrożenia od razu |
| :--- | :--- | :--- | :--- |
| **PM1** | **Konflikt gestów z `GoogleMap` i dolnym pagerem widgetów** — użytkownik próbujący przesunąć mapę przypadkowo przełącza ekran na wykresy albo nie może w ogóle otworzyć wykresów gestem nad mapą ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L341), [L514](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L514), [AndroidManifest.xml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/AndroidManifest.xml#L60)). | `[Likelihood: High \| Impact: High]` | Przełącznik ikoną wyłącznie w `TopAppBar.actions` (z przeniesieniem `formattedDuration` pod nazwę sportu w `TopAppBar.title`, aby zmieścić 4 przyciski `48 dp` na `360 dp`) + `HorizontalPager(userScrollEnabled = !showMap \|\| pagerState.currentPage == 1)` + testy UI Compose (**Krok 5, Krok 6**). |
| **PM2** | **Dziury czasowe i utrata historii przy wyjściu z ekranu / zgaszeniu ekranu** (powiązane z **A1**; [LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L105-L119), [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L250-L256)). | `[Likelihood: High \| Impact: High]` | Persystencja zebranych próbek w Room `live_metric_samples` (przeżywa `Back` i process death, **Krok 3**), uczciwa liniowa oś X (`elapsedBucket`), adnotacja UI w przypadku luki, plus gotowy kontrakt Fazy 2 `/live_metrics_backfill` (**Krok 7**). |
| **PM3** | **Thrashing Vico co 3 s, jank UI i grzanie telefonu na 2–4 h treningach** (powiązane z **A3**; [ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L146-L289), [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L154)). | `[Likelihood: Medium \| Impact: High]` | Gate widoczności (aktualizacja `ChartEntryModelProducer` wyłącznie gdy zakładka `Wykresy` jest aktywna!), `LttbDownsampler` max `200` pkt, obliczenia na wstrzykiwanym `Dispatchers.Default`, brak zmian kluczy `remember` w `LiveChartCard` (**Krok 4, Krok 5**). |
| **PM4** | **Przekłamane lub puste krzywe i błędny stan między sesjami** (powiązane z **A2**; np. ujemne `totalDescent`, resztki sesji #1 widoczne na początku sesji #2 przez nieczyszczony `ChartEntryModelProducer` — jak dziś nieczyszczone `_sensorData` w `clearLiveTrackingData()` [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L595-L604)). | `[Likelihood: Medium \| Impact: High]` | Jednoatomowy reset `live_metric_samples` + RAM + `setEntries(emptyList())` przy `isNewSession` i `clearLiveTrackingData()`, testy jednostkowe `Session1 -> Session2` oraz `LiveMetricParserTest` dla wszystkich 13 kluczy (**Krok 2, Krok 4**). |
| **PM5** | **Przekroczenie limitu ~100 KB `MessageClient` lub regresja baterii zegarka w Fazie 2** przy próbie wysłania surowych 1 Hz punktów z 4-godzinnego treningu ([WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L931-L968), [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L155)). | `[Likelihood: Medium \| Impact: Medium]` | Twardy rozdział MVP (0 zmian w `:wear`) od Fazy 2; w Fazie 2 decymacja po stronie zegarka do max `300` próbek + kompaktowy format tablicowy (`< 20 KB`) + test jednostkowy asercji rozmiaru `bytes.size < 32_768` dla 14 400 punktów (4 h) (**Krok 7**). |

### 1.6. Decyzje projektowe (AD 1–AD 4)

1. **[AD 1 — ZATWIERDZONE: Opcja 1A] Zakres luk po `ON_STOP` / późnym otwarciu ekranu — MVP tylko `:mobile` (Opcja 1A) vs Faza 2 `:wear` (Opcja 1B):**  
   *Analiza pod przyszły start treningu „tylko z komórki, bez podpiętego zegarka”:* **Opcja 1A (MVP wyłącznie `:mobile` na lokalnej tabeli Room `live_metric_samples`) jest zdecydowanie lepszym fundamentem.** Warstwa wykresów (`LiveMetricSampleDao` -> `LiveChartSeriesBuilder` -> `LiveChartsSection`) staje się w pełni niezależna od źródła danych (wzorzec port/adapter):
   - Dziś próbkami zasila ją `LiveTrackingViewModel` z pakietów `/live_metrics` zegarka.
   - W przyszłości usługa pierwszoplanowa telefonu (start tylko z komórki, z czujników telefonu) zapisze do **tej samej tabeli `live_metric_samples`** również przy wygaszonym ekranie — **zero luk, zero zmian w UI wykresów i zero zależności od zegarka**.
   - Z kolei Faza 2 (`/live_metrics_backfill` z `:wear`) jest potrzebna *wyłącznie* dla scenariusza treningu z zegarkiem trzymanym przy wygaszonym telefonie w kieszeni i można ją dopiąć później jako czysty dodatek (`INSERT OR IGNORE`).
   - **Opcja 1A (Rekomendowana):** MVP wyłącznie `:mobile` (Kroki 1–6), Faza 2 jako osobny follow-up.
   - **Opcja 1B:** Wdrożenie od razu MVP + Fazy 2 (`:wear` backfill, Kroki 1–7).
2. **[AD 2 — ZATWIERDZONE: Opcja 2A] Źródło konfiguracji wykresów live:**  
   - **Współdzielenie** kolejności i flag `isEnabled` z [ActivityDetailSettingsManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailSettingsManager.kt#L32-L46) (`visible_charts_$typeName`), z filtrem na aktywne sensory definicji sportu (`isRecording == true`) i domyślnym ukryciem krzywych kumulatywnych (`gps_dystans`, `odl_kroki`, `kalorie_suma`, `przewyzszenia_*`) z opcją ich odsłonięcia chipem `Wszystkie`.
3. **[AD 3 — ZATWIERDZONE: Opcja 3B] Zakres osi X na ekranie wykresów:**  
   - **Wyłącznie `Całość`** (od `00:00` do bieżącej sekundy, z downsamplingiem LTTB do `200` pkt). Brak chipów `15 min | 5 min` i brak stanu `selectedTimeRange`.
4. **[AD 4 — ZATWIERDZONE: Opcja 4B] Sterowanie przejściem `Trening <-> Wykresy`:**  
   - **Przełącznik wyłącznie w `TopAppBar.actions`** (brak paska `SingleChoiceSegmentedButtonRow` pod `TopAppBar` -> **`0 dp` straty nad mapą**). Aby na ekranach `360 dp` zmieścić 4 pełne przyciski `48 dp` bez ścisku, zegar `formattedDuration` zostaje przeniesiony z `TopAppBar.actions` do `TopAppBar.title` jako podtytuł pod nazwą sportu.

### 1.7. Definition of Done (całość — MVP)
- [ ] Użytkownik podczas aktywnego treningu może jednym tapem (oraz gestem swipe w sportach bez mapy i przy powrocie z wykresów) przejść do widoku `Wykresy` i wrócić do `Trening` bez konfliktu z `GoogleMap` i dolnym `HorizontalPager` widgetów.
- [ ] Na ekranie `Wykresy` widać jednocześnie **2 pełnoczytelne karty wykresów** (pozostałe dostępne przez pionowy scroll `LazyColumn`), z bieżącą wartością w nagłówku, pasami stref `Z0–Z5` dla `bpm`, uczciwą osią czasu (`elapsedBucket`), downsamplingiem LTTB (`<= 200` pkt) i brakiem alokacyjnego thrashingu co 3 s.
- [ ] Wszystkie stany brzegowe (`0`, `1`, `2` punkty, `PAUSED`, `FINISHED`, `isLocked`, `isFullScreenMap`, `Session 1 -> Session 2`, utrata BT `> 15 s`, `Back`/process death z odtworzeniem z Room) działają deterministycznie bez crashy.
- [ ] Migracja Room `26 -> 27` (`live_metric_samples`) przechodzi automatyczny test migracji z zachowaniem danych wszystkich istniejących tabel.
- [ ] Nowa flaga `feature.live_charts.enabled` poprawnie ukrywa widok/przełącznik gdy `false`, a wszystkie nowe teksty są uzupełnione w 7 językach (`MobileLocalizationConsistencyTest` przechodzi).
- [ ] `./gradlew :mobile:assembleDebug :mobile:testDebugUnitTest` (oraz w razie Fazy 2: `./gradlew :wear:assembleDebug :wear:testDebugUnitTest`) przechodzi w 100% bez regresji.

---

## 2. Analiza Produktowo-UX (Wykresy, Gęstość Ekranu i Nawigacja)

### 2.1. Jakie wykresy powinny się wyświetlać — pełna macierz wszystkich 13 ID + `map`

Źródła zweryfikowane: [ActivityDetailViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailViewModel.kt#L154-L168), [ActivityDetailSettingsManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailSettingsManager.kt#L32-L46), [WorkoutDefinition.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/model/WorkoutDefinition.kt#L9-L23), [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L160-L177), [ActivityDetailScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt#L1383-L1393).

| ID wykresu | Klucz `/live_metrics` (`WorkoutSensor.id`) | Format z `:wear` (`LiveStreaming.kt`) | Pułapki parsowania / jednostek | Przydatność live: GPS outdoor | Przydatność live: Indoor (bez GPS) | Rekomendacja live |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`bpm`** | `bpm` | `"142"` (`Int`) | Odrzucić `<= 0` (warmup czujnika zamiast spadku do 0). Wymaga statycznych pasów stref `Z0–Z5` z `maxHR` (nie `HeartRateMath.calculateZones`!). | **Krytyczna** (strefy, dryf HR, interwały) | **Krytyczna** (główny wskaźnik wysiłku) | **Domyślny (Priorytet #1)** |
| **`predkosc`** | `speedGps` | `"12.4 km/h"` | Zdjąć sufiks `km/h`; `Locale.US` + tolerancja `,`; wygładzanie MA-3 (okno ~9 s) redukuje szum GPS. | **Wysoka** (tempo/prędkość jazdy i biegu) | Brak danych (`isRecording = false`) | **Domyślny dla GPS (#2)** |
| **`wysokosc`** | `altitude` | `"215 m"` | Dopuszczalne ujemne (depresja); `useDataYRange = true` (inaczej skala `0..250 m` spłaszcza profil o 20 m!). | **Wysoka** (profil podjazdów / gór) | Niska (stała w budynku) | **Domyślny dla GPS (#3)** |
| **`kroki_min`** | `stepsMin` | `"172"` (`Int`) | Brak jednostek; wartości `0` podczas postoju dopuszczalne. Na zegarku już wygładzane 20 s oknem ([WorkoutLogger.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutLogger.kt#L68-L83)). | **Średnia–Wysoka** (bieg, chód) | **Wysoka** (bieżnia, marsz indoor) | **Domyślny dla sportów krokowych / indoor (#2 indoor)** |
| **`predkosc_kroki`** | `speedSteps` | `"8.5 km/h"` | Zdjąć `km/h`; przy aktywnym `speedGps` redundantny w outdoor, bardzo użyteczny na bieżni. | Niska (zastąpiony przez `predkosc`) | **Średnia–Wysoka** (bieżnia) | **Domyślny w indoor gdy brak `speedGps`; opcjonalny w GPS** |
| **`kalorie_min`** | `calorieMin` | `"11.4"` | Brak sufiksu; w `SessionRepository.kt:125` wygładzane oknem 60 s — w live MA-5 (~15 s) wystarczy. Silnie skorelowane z `bpm` ([WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L771)). | Niska (wtórne wobec `bpm`) | **Średnia** (gdy brak kroków, np. siłownia) | **Opcjonalny (domyślny fallback w indoor bez kroków)** |
| **`pressure`** | `pressure` | `"1013.2 hPa"` | Wymaga `useDataYRange` (`floor-1 .. ceil+1`, jak w [ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L162-L178)); odrzucić `<= 0`. | Niska (zmiany wolne; pokrywa je `wysokosc`) | Bardzo niska (stałe w budynku) | **Opcjonalny (wyłączony domyślnie)** |
| **`avg_step_length_over_time`** | *brak bezpośredniego klucza* (pochodna z `distanceGps`/`distanceSteps` i `steps`) | `distance*` = `"%.2f km"` (skok co **10 m**!), `steps` = `"Int"` | **Pułapka:** `%.2f km` ma rozdzielczość 10 m; na krótkim oknie 15 s (jak w [SessionRepository.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/SessionRepository.kt#L136-L163)) daje gigantyczne schodkowanie i artefakty (>2.5 m). | Niska w MVP (niska dokładność ze stringów `km`) | Niska (na zegarku `distanceSteps` to liniowa funkcja stałego `healthData.stepLength`!) | **Wyłączony w MVP** (możliwy dopiero po `rawMetrics` w metrach w Fazie 2) |
| **`gps_dystans`** | `distanceGps` | `"4.12 km"` | Konwersja `km -> m` (`* 1000f`) dla spójności z `UNIT_M` lub jednostka `km` w live; monotoniczna linia. | Bardzo niska (lepiej widoczne w `StatWidget`) | Brak danych | **Wyłączony domyślnie (opcjonalny)** |
| **`odl_kroki`** | `distanceSteps` | `"1.85 km"` | Jak wyżej (kwantyzacja 10 m, monotoniczny wzrost). | Bardzo niska | Bardzo niska (lepiej w `StatWidget`) | **Wyłączony domyślnie (opcjonalny)** |
| **`przewyzszenia_gora`** | `totalAscent` | `"+120 m"` | Prefiks `+` oraz sufiks `m`; krzywa kumulatywna (schodkowa). | Niska (profil `wysokosc` jest znacznie bogatszy) | Brak / szum barometru | **Wyłączony domyślnie (opcjonalny)** |
| **`przewyzszenia_dol`** | `totalDescent` | `"-95 m"` | **Krytyczna pułapka:** prefiks `-`! Wymaga `abs(value)` — inaczej Vico obcina wykres poniżej `minY = 0f`! | Niska (jak wyżej) | Brak / szum barometru | **Wyłączony domyślnie (opcjonalny)** |
| **`kalorie_suma`** | `calorieSum` | `"340"` (`Int`) | **Brak w `DEFAULT_CHARTS`** ([ActivityDetailSettingsManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailSettingsManager.kt#L32-L46)); czysto kumulatywna. | Bardzo niska | Bardzo niska (lepiej w `StatWidget`) | **Wyłączony domyślnie (opcjonalny)** |
| **`map`** | `map` | *nie jest serią Vico* | Mapa stanowi główną zakładkę `Trening` ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L339-L476)). | N/D (ma własny widok główny) | N/D | **Wykluczony z listy wykresów live** |

#### Podsumowanie rekomendacji wyboru wykresów i źródła konfiguracji
1. **Źródło prawdy konfiguracji:** Reużywamy [ActivityDetailSettingsManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailSettingsManager.kt#L77-L96) (`getSettingsFlow(activeDefinition.name)`) do pobrania kolejności oraz flag `isEnabled` konkretnego sportu — użytkownik, który w ustawieniach aktywności „Rower” ustawił kolejność `bpm -> predkosc -> wysokosc` i wyłączył `kroki_min`, dostaje spójne zachowanie bez konfigurowania wszystkiego od zera.
2. **Filtr przydatności live (`LiveChartCatalog`):**
   - Zawsze odfiltrowujemy `"map"`, `"avg_step_length_over_time"` (w MVP) oraz wykresy, których źródłowy sensor ma `isRecording == false` w `activeDefinition` (gdy definicja jest załadowana).
   - Domyślnie aktywny tryb **„Kluczowe”** pokazuje tylko niekumulatywne wykresy trendowe (`bpm`, `predkosc`, `wysokosc`, `kroki_min`, `predkosc_kroki`, `kalorie_min` — przy czym `predkosc_kroki` tylko gdy `predkosc` nie jest nagrywana, a `kalorie_min` gdy użytkownik włączył lub brak innych sensorów poza HR).
   - Opcjonalny przełącznik/chip **„Wszystkie”** (lub ikona filtra) pozwala użytkownikowi w dowolnej chwili odsłonić również pozostałe włączone w `ActivityDetailSettings` wykresy (w tym `pressure` i kumulatywne).
3. **Rozstrzygnięcie zakresu osi X (ZATWIERDZONE — AD 3):**
   - **Wyłącznie `Całość` — cała sesja od `00:00` do bieżącej sekundy (z downsamplingiem LTTB do `200` pkt).** Brak chipów `15 min | 5 min`, co upraszcza UI nad listą wykresów, redukuje liczbę stanów ViewModel i uwalnia pionowy viewport.

---

### 2.2. Ile wykresów na jeden ekran (budżet pionowy, ergonomia i wydajność)

#### Budżet pionowy na docelowych telefonach Android (`minSdk = 30`, np. `360×780 dp` do `412×915 dp` Pixel 10)
- Status bar + `TopAppBar` (`64 dp`): **`~92 dp`**
- Pasek przełącznika `Trening | Wykresy`: **`0 dp`** (przełącznik znajduje się w `TopAppBar.actions`, **AD 4**)
- Pasek chipów zakresu czasu: **`0 dp`** (wyłącznie `Całość`, **AD 3**)
- Opcjonalny lekki pasek filtra `Kluczowe | Wszystkie` (renderowany wyłącznie, gdy dla sportu istnieją ukryte włączone wykresy kumulatywne/opcjonalne): **`0–40 dp`**
- Dolny pasek gestów systemu (`navigationBarsPadding`): **`~24 dp`**
- **Dostępny viewport listy wykresów:** **`~624–664 dp`** (mniejszy telefon `780 dp`) do **`~759–799 dp`** (Pixel 10 `915 dp`) — zysk **`+88 dp`** względem pierwotnego projektu z dwoma paskami!

#### Porównanie gęstości wykresów w viewport

| Wariant | Wysokość 1 karty | Widoczne jednocześnie | Czytelność w ruchu (50–70 cm) | Wydajność Vico co 3 s | Werdykt |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **1 wykres** | `~480–560 dp` | 1 | Dobra, ale nadmiernie rozciągnięta oś Y wyolbrzymia szum sensora; brak jednoczesnego podglądu HR + Prędkości/Wysokości. | Najniższe obciążenie (1 Canvas) | Za mało informacji na ekran |
| **2 wykresy (REKOMENDOWANY)** | **`~252 dp`** (nagłówek z bieżącą wartością + min/max `44 dp` + płótno Vico `192 dp` + padding `16 dp`) | **2 pełne karty** (`2 × 252 + 12 = 516 dp`) + delikatny „peek” 3. karty (`~60–180 dp` affordance do scrollu!) | **Optymalna** — pas strefy HR ma `~26–32 dp`, etykiety osi Y (max 5 ticków zamiast 9) i duża bieżąca wartość `titleLarge` są natychmiast czytelne w uchwycie rowerowym i na bieżni. | Niska (tylko 2–3 widoczne karty w `LazyColumn`) | **REKOMENDOWANY** |
| **3–4 wykresy** | `~135–175 dp` (płótno `< 95 dp`) | 3–4 | **Zła** — strefy HR zlewają się w paski `~12 dp`, etykiety osi Y nachodzą na siebie, brak miejsca na czytelny nagłówek z bieżącą wartością. | 2× wyższe obciążenie rysowania | Odrzucony (nieczytelny w ruchu) |

**Zachowanie przy `> 2` aktywnych wykresach:**
- Używamy pionowego `LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp))` ze stabilnym `key = { it.id }`.
- Karta 1 (`bpm`) i Karta 2 (np. `predkosc` lub `kroki_min`) mieszczą się w całości bez przewijania. Zarys 3. karty (np. `wysokosc`) na dole ekranu stanowi naturalną wizualną wskazówkę możliwości przewijania pionowego, a `LazyColumn` nie komponuje ani nie rysuje wykresów spoza viewportu.

---

### 2.3. Jak najlepiej przechodzić między ekranami (rozwiązanie konfliktu gestów)

#### Zidentyfikowany 4-stronny konflikt gestów w [LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt)
1. **`GoogleMap`** ([L341](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L341), 75% wysokości ekranu): przechwytuje pan w każdym kierunku (w tym poziomy swipe w lewo/prawo).
2. **Dolny `HorizontalPager` widgetów** ([L514](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L514), 25% wysokości ekranu gdy `showMap = true`): przechwytuje poziomy swipe do zmiany stron siatki `2×2` (gdy `pages.size > 1`).
3. **Przejście `Trening <-> Wykresy`** (oczekiwanie użytkownika i [TODO.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TODO.md#L174): swipe w lewo).
4. **Systemowy gest Back** (`enableOnBackInvokedCallback="true"`, [AndroidManifest.xml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/AndroidManifest.xml#L60)): krawędziowy swipe od lewej i prawej krawędzi ekranu.

#### Porównanie opcji nawigacji

| Opcja | Ergonomia z mapą (`showMap = true`) | Ergonomia indoor (`showMap = false`) | Koszt wysokości | Ryzyko konfliktu gestów | Ocena |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **A. Sam `HorizontalPager` z włączonym swipe wszędzie** | **Krytycznie zła** — mapa blokuje swipe w górnych 75%, a dolny pager widgetów walczy z zewnętrznym pagerem w dolnych 25%. | Bardzo dobra | `0 dp` | **Krytyczne** | Odrzucona |
| **B. Przełącznik `SingleChoiceSegmentedButtonRow` pod `TopAppBar` + warunkowy swipe** | Bardzo dobra | Doskonała | `~44 dp` | Zerowe | Odrzucona przez użytkownika (preferencja `0 dp` nad mapą) |
| **C. Ikona wyłącznie w `TopAppBar.actions` (z `formattedDuration` jako podtytułem pod nazwą sportu) + opcjonalny warunkowy swipe** | **Bardzo dobra** — `0 dp` straty nad mapą; `Icons.Default.ShowChart` (na `Trening`) / `Icons.Default.Map` lub `Icons.Default.Dashboard` (na `Wykresy`) po lewej stronie od `Play/Pause`, z dala od czerwonego `Stop`; przeniesienie `formattedDuration` do `TopAppBar.title` zwalnia `~76 dp` i daje 4 pełne przyciski `48 dp` na `360 dp`! | **Bardzo dobra** — tap w `TopAppBar` + płynny swipe w lewo/prawo (brak `GoogleMap` i dolnego pagera) | **`0 dp`** | **Zerowe** (Vico ma `isScrollEnabled = false`) | **ZATWIERDZONA (AD 4)** |
| **D. Dolny `NavigationBar` (`80 dp`)** | Zła — zabiera 80 dp ze strefy statystyk (zostawiając za mało miejsca na 2×2 kafelki!) i przeszkadza przy dolnym pagerze. | Średnia | `80 dp` | Średnie | Odrzucona |

#### Jednoznaczna specyfikacja zachowania nawigacji w każdym stanie ekranu

| Stan `LiveTrackingScreen` | Widoczność ikony `Wykresy/Trening` w `TopAppBar.actions` | `outerPager.userScrollEnabled` | Zachowanie i szczególne reguły |
| :--- | :--- | :--- | :--- |
| **Sport z mapą (`showMap = true`, aktywny)** | **Widoczna** (pierwsza od lewej w `actions`, z `contentDescription = LIVE_TAB_CHARTS / LIVE_TAB_TRACKING`) | `pagerState.currentPage == 1` (`false` na Mapie, `true` na Wykresach) | Na zakładce `Trening` gesty w 100% należą do `GoogleMap` i dolnego pagera widgetów; przejście na `Wykresy` odbywa się 1 tapem w ikonę `TopAppBar`. Na `Wykresach` Vico ma `isScrollEnabled = false, isZoomEnabled = false`, więc swipe w prawo (poza strefą krawędziową systemowego Back) płynnie wraca na `Trening`. |
| **Sport indoor bez mapy (`showMap = false`, aktywny)** | **Widoczna** | **`true` na obu stronach** | Na `Trening` istnieje wyłącznie pionowy `verticalScroll` ([L568](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L568)), więc zarówno tap w ikonę `TopAppBar`, jak i poziomy swipe w lewo/prawo płynnie przełączają widok. |
| **Blokada ekranu (`isLocked = true`)** | Widoczna pod przezroczystą nakładką, **nieklikalna** | N/D (przechwytywane przez nakładkę) | `Lock Overlay` ([L619-678](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L619-L678)) leży ponad `Scaffold`. **Ważne wzmocnienie:** dodać pochłanianie wszystkich zdarzeń wskaźnika (poziomych dragów i tapów) na `Lock Overlay` oprócz `detectVerticalDragGestures`, aby zablokowany ekran wykresów na kierownicy/bieżni nie reagował na krople potu czy przypadkowe muśnięcia. Użytkownik może zablokować ekran zarówno na `Trening`, jak i na `Wykresy`! |
| **Pełny ekran mapy po zakończeniu (`isFullScreenMap = true`)** | **Ukryta** | **`false`** (wymuszona strona `0`) | Tak jak dziś ukrywane są akcje `TopAppBar` ([L260](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L260)) i sekcja statystyk ([L479](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L479)). Wybór „Zobacz mapę” w dialogu zakończenia ([L179](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L179)) przełącza na stronę `0` i ukrywa ikonę. |
| **Pauza (`isPaused = true`)** | **Widoczna i aktywna** | Wg reguł `showMap` | Przełączanie na `Wykresy` w pauzie **musi działać** — postój to najbezpieczniejszy moment na analizę dotychczasowego treningu. Na zakładce `Wykresy` zamiast zasłaniać wykresy pełnoekranowym napisem `PAUZA` ([L593-612](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L593-L612)), pokazujemy kompaktowy baner statusowy `PAUZA` na górze (wykresy pozostają w pełni czytelne!). |
| **Wyłączona flaga (`!featureFlags.isLiveChartsEnabled`)** | **Ukryta** | Brak pagera zewnętrznego | Renderowany jest dokładnie obecny layout bez `HorizontalPager` i z obecnym `TopAppBar` (zero narzutu, pełna wsteczna zgodność). |

---

## 3. Projekt Docelowy (Architektura, Kontrakty i Cykl Życia)

### 3.1. Struktura modułów, pakietów i dotknięte pliki

#### MVP (Faza 1 — wyłącznie `:mobile`, zero zmian w `:wear`)
- **Konfiguracja i lokalizacja:**
  - `M` [feature-flags.properties](file:///c:/Users/konra/AndroidStudioProjects/SportApp/feature-flags.properties) — dodanie `feature.live_charts.enabled=true`.
  - `M` [mobile/build.gradle.kts](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/build.gradle.kts) — `FEATURE_LIVE_CHARTS_ENABLED`.
  - `M` [FeatureFlags.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/config/FeatureFlags.kt) — `isLiveChartsEnabled`.
  - `M` [MobileTexts.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/MobileTexts.kt) + 7 implementacji `TextsMobile{PL,EN,DE,ES,FR,IT,PT}.kt`.
- **Domena / czysta logika (zero zależności od Android `Context`/UI):**
  - `N` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveMetricParser.kt` — deterministyczny parser 13 kluczy ze stringów `/live_metrics` i `/workout_data` + mapowanie na znormalizowane jednostki liczbowe.
  - `N` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveChartCatalog.kt` — definicje 13 wykresów (ID, klucz źródłowy, sensor definicji, priorytet live `CORE/SECONDARY/CUMULATIVE/UNSUPPORTED`, reguły `useDataYRange`, wygładzania i jednostek) oraz selektor aktywnych wykresów na bazie `WorkoutDefinition` + `ActivityDetailSettings`.
  - `N` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveChartSeriesBuilder.kt` — budowanie serii Vico z `List<LiveMetricSampleEntity>` (pełna sesja `Całość`): lekkie wygładzanie (MA-3 dla prędkości/wysokości, MA-5 dla `kalorie_min`), downsampling [LttbDownsampler.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/LttbDownsampler.kt) (`LIVE_MAX_POINTS = 200`), obliczenie `latest`, `min`, `max`, `hasTimeGaps`.
  - `M` [HeartRateMath.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/HeartRateMath.kt) — dodanie czystej funkcji `buildStaticZoneBands(maxHr: Int): List<ZoneStat>` oraz `resolveZoneForBpm(bpm: Int, maxHr: Int): HeartRateZone?` (bez naruszania istniejącego `calculateZones`).
- **Warstwa danych (Room v26 -> v27):**
  - `N` `mobile/src/main/java/com/example/sportapp/data/db/LiveMetricSampleEntity.kt` — encja `live_metric_samples` + `LiveMetricSampleDao`.
  - `M` [AppDatabase.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt) — `version = 27`, rejestracja `LiveMetricSampleEntity`, `MIGRATION_26_27`.
  - `M` [DatabaseModule.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/di/DatabaseModule.kt) — `addMigrations(AppDatabase.MIGRATION_26_27)` + `@Provides fun provideLiveMetricSampleDao(...)`.
- **Warstwa prezentacji (`:mobile`):**
  - `M` [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt) — przyjęcie `LiveMetricSampleDao`, `SavedStateHandle`, opcjonalnego `ActivityDetailSettingsManager` (przez DI) i wstrzykiwalnych `CoroutineDispatcher` / `clock`; stan `liveChartsUiState`, `liveChartProducers`, `selectedTab`, `showAllLiveCharts`, obsługa `stale` i resetów sesji.
  - `N` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveChartsSection.kt` — `LiveChartsTabContent`, `LiveChartCard` (reużywający `ZoneBackgroundDecoration` i `ThresholdLineDecoration` z [ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L83-L128)), opcjonalny filtr `Kluczowe | Wszystkie`, stany puste / 1-punktowe / pauzy / braku połączenia.
  - `M` [LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt) — ikona przełącznika `Wykresy/Trening` w `TopAppBar.actions` (z `formattedDuration` przeniesionym jako podtytuł do `TopAppBar.title`), warunkowy `HorizontalPager`, wzmocnienie `Lock Overlay`, synchronizacja z `isFullScreenMap`.

#### Opcjonalna Faza 2 (`:wear` + `:mobile`, po decyzji w Pytaniu #1)
- `M` [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt) — `PATH_LIVE_METRICS_BACKFILL`, `LiveMetricsBackfillPayload` (kolumnowy, max `300` próbek), `buildMetricsBackfill(...)`, opcjonalne `rawMetrics` w `LiveMetricsPayload`.
- `M` [WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L931-L968) — dołączenie wysyłki `/live_metrics_backfill` w `serveLiveBackfillRequests()` (wspólny odczyt `workoutDao.getPointsForWorkout(currentWorkoutId)` już obecny w L938!).
- `M` [LiveSessionProtocol.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveSessionProtocol.kt) + [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L349-L396) — odbiór `/live_metrics_backfill` i scalenie przez `INSERT OR IGNORE` do `live_metric_samples`.

---

### 3.2. Przepływ danych i stanów (UDF)

```mermaid
flowchart LR
    Watch["Wear: WorkoutService\n/live_metrics (3s) + /workout_data\n(+ opcj. Faza 2: /live_metrics_backfill)"]
    Parser["LiveMetricParser\n(normalizacja jednostek, abs(descent), walidacja)"]
    Room["Room DB v27\nlive_metric_samples\nPK: (sessionStartTime, elapsedBucket)"]
    Settings["ActivityDetailSettingsManager\n+ Active WorkoutDefinition\n+ MobileSettings (maxHR)"]
    VM["LiveTrackingViewModel\nselectedTab (SavedStateHandle)\nGate: przeliczaj Vico TYLKO gdy tab == CHARTS"]
    Pipeline["LiveChartSeriesBuilder\n(Dispatchers.Default)\nCałość -> MA -> LTTB (<=200 pkt)"]
    Producers["Map<String, ChartEntryModelProducer>\n(stałe instancje w VM)"]
    UI["LiveTrackingScreen\nTopAppBar icon + warunkowy HorizontalPager\nLazyColumn -> 2 widoczne LiveChartCard"]

    Watch --> Parser
    Parser -->|"INSERT OR REPLACE (IO)"| Room
    Room -->|"Flow<List<LiveMetricSampleEntity>>"| VM
    Settings --> VM
    VM -->|"tylko gdy tab == CHARTS"| Pipeline
    Pipeline -->|"Main: setEntries()"| Producers
    VM -->|"StateFlow<LiveChartsUiState>"| UI
    Producers --> UI
```

---

### 3.3. Kontrakty danych, schemat Room v27 i strategia parsowania

#### A. Encja Room `live_metric_samples` (`AppDatabase` v26 -> v27)
Dlaczego Room zamiast wyłącznie RAM w `LiveTrackingViewModel`?
- [MainActivity.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/MainActivity.kt#L163-L173) tworzy `LiveTrackingViewModel` w zasięgu `NavBackStackEntry("live_tracking")`. Wyjście z ekranu przyciskiem Back (lub ubicie procesu przez system podczas chwilowego przełączenia do aparatu) niszczy `ViewModel` i jego RAM — dokładnie dlatego mapa ma już własną tabelę [LiveLocationEntity.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/LiveLocationEntity.kt).
- Lekka tabela `live_metric_samples` o **złożonym kluczu głównym `(sessionStartTime, elapsedBucket)`** daje naturalną **idempotentność** (ponowny pakiet lub backfill dla tej samej sekundy nie tworzy duplikatów!) i przeżywa `Back` oraz `process death`.

```kotlin
@Entity(
    tableName = "live_metric_samples",
    primaryKeys = ["sessionStartTime", "elapsedBucket"]
)
data class LiveMetricSampleEntity(
    val sessionStartTime: Long,
    /** Kubełek czasu aktywnego: elapsedSeconds / 3 (gwarantuje xGcd = 1 w Vico 1.14.0). */
    val elapsedBucket: Int,
    val elapsedSeconds: Long,
    val recordedAtMillis: Long,
    val bpm: Float? = null,
    val speedGps: Float? = null,
    val speedSteps: Float? = null,
    val altitude: Float? = null,
    val stepsMin: Float? = null,
    val calorieMin: Float? = null,
    val calorieSum: Float? = null,
    val distanceGpsMeters: Float? = null,
    val distanceStepsMeters: Float? = null,
    val totalAscentMeters: Float? = null,
    val totalDescentMeters: Float? = null,
    val pressureHpa: Float? = null
)
```

- **Migracja `MIGRATION_26_27`** (w [AppDatabase.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt#L192-L201) + rejestracja w [DatabaseModule.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/di/DatabaseModule.kt#L29-L41)):
  ```sql
  CREATE TABLE IF NOT EXISTS `live_metric_samples` (
      `sessionStartTime` INTEGER NOT NULL,
      `elapsedBucket` INTEGER NOT NULL,
      `elapsedSeconds` INTEGER NOT NULL,
      `recordedAtMillis` INTEGER NOT NULL,
      `bpm` REAL, `speedGps` REAL, `speedSteps` REAL,
      `altitude` REAL, `stepsMin` REAL,
      `calorieMin` REAL, `calorieSum` REAL,
      `distanceGpsMeters` REAL, `distanceStepsMeters` REAL,
      `totalAscentMeters` REAL, `totalDescentMeters` REAL,
      `pressureHpa` REAL,
      PRIMARY KEY(`sessionStartTime`, `elapsedBucket`)
  )
  ```
- **Operacje `LiveMetricSampleDao`:**
  - `@Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(sample: LiveMetricSampleEntity)`
  - `@Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertBackfill(samples: List<LiveMetricSampleEntity>)` *(Faza 2 — nie nadpisuje lokalnie zebranych próbek, tylko wypełnia luki!)*
  - `@Query("SELECT * FROM live_metric_samples WHERE sessionStartTime = :sessionStartTime ORDER BY elapsedBucket ASC") fun observeSessionSamples(sessionStartTime: Long): Flow<List<LiveMetricSampleEntity>>`
  - `@Query("DELETE FROM live_metric_samples WHERE sessionStartTime != :sessionStartTime") suspend fun deleteOtherSessions(sessionStartTime: Long)`
  - `@Query("DELETE FROM live_metric_samples") suspend fun clear()`
- **Koszt dyskowy / I/O:** ~100 B na wiersz; 2-godzinna sesja przy 1 próbce co 3 s = `2 400` wierszy (`~240 KB`), czyszczona natychmiast przy `clearLiveTrackingData()` i starcie nowej sesji. Zapis pojedynczego wiersza raz na 3 s na `Dispatchers.IO` ma pomijalny wpływ na baterię telefonu (znacznie mniejszy niż istniejący zapis `LiveLocationPoint` co 1–2 s).

#### B. Kontrakt parsowania (`LiveMetricParser`) — odporność na format i locale
Na podstawie zweryfikowanego [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L160-L177):
- Wyłuskanie liczby: regex `^\s*([+-]?\d+(?:[.,]\d+)?)\s*(.*)$`, normalizacja `,` -> `.`, konwersja `toFloatOrNull()` + `isFinite()`.
- Specyficzne reguły bezpieczeństwa:
  1. `totalDescent`: zawsze `abs(parsed)` (obsługuje `"-45 m"` z [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L172) oraz ewentualne `"45 m"`).
  2. `distanceGps` i `distanceSteps`: jeśli sufiks to `"km"` (case-insensitive) -> `parsed * 1000f` (metry spójne z `getUnitForWidget` w [ActivityDetailScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt#L1388)); jeśli `"m"` lub brak -> `parsed`.
  3. Odrzucanie wartości niefizycznych jako `null` (nie rysujemy fałszywego zera):
     - `bpm`: wyłącznie `in 20f..250f` (eliminuje `0 bpm` podczas rozgrzewania czujnika optycznego).
     - `pressure`: wyłącznie `in 300f..1200f` hPa.
     - `speedGps`, `speedSteps`, `stepsMin`, `calorieMin`, `calorieSum`, `distance*`, `totalAscent`, `totalDescent`: wyłącznie `>= 0f`.
     - `altitude`: `in -500f..9000f` m (dopuszcza depresje).
  4. Czas próbki `elapsedSeconds`: priorytetowo `LiveSessionProtocol.parseDurationToSeconds(payload.duration)` ([LiveSessionProtocol.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveSessionProtocol.kt#L57-L69)); jeśli brak `duration`, fallback na `_currentDurationSeconds.value`. `elapsedBucket = (elapsedSeconds / 3L).toInt().coerceAtLeast(0)`.
  5. **Wsteczna kompatybilność dla Fazy 2:** jeśli `LiveMetricsPayload` w przyszłości zawiera `rawMetrics: Map<String, Double>?`, parser w pierwszej kolejności czyta `rawMetrics`, a dopiero przy `null` parsuje stringi z `metrics`.

#### C. Opcjonalny kontrakt Fazy 2 (`/live_metrics_backfill`, wstecznie kompatybilny z B6)
- Nowa ścieżka `PATH_LIVE_METRICS_BACKFILL = "/live_metrics_backfill"` (nie zmienia istniejącego `/live_trace_backfill`, więc starszy `:mobile` ją bezpiecznie ignoruje, a nowy `:mobile` ze starszym `:wear` po prostu działa w trybie MVP).
- **Kompaktowy format kolumnowy** (eliminuje powtarzanie nazw kluczy JSON na każdy punkt!):
  ```kotlin
  @Keep
  data class LiveMetricsBackfillPayload(
      val version: Int = 1,
      val startTime: Long = 0L,
      val currentElapsedSeconds: Long = 0L,
      /** Kolejność kolumn w każdym wierszu `rows`, np. ["t","bpm","speedGps","altitude","stepsMin"] */
      val columns: List<String> = emptyList(),
      /** Max 300 zdecymowanych wierszy; indeks 0 = elapsedSeconds, kolejne wg `columns` (null gdy brak). */
      val rows: List<List<Double?>> = emptyList()
  )
  ```
- **Budżet bajtów:** `300` wierszy × `~6` liczb (`~45 B` / wiersz w JSON) = **`~13.5 KB`** — **> 7× poniżej praktycznego limitu `100 KB` `MessageClient`**, wysyłane **wyłącznie jednorazowo** w `serveLiveBackfillRequests()` przy otwarciu/odblokowaniu ekranu (zero zmian w pętli 3 s, zero wybudzeń BT przy zgaszonym ekranie).

---

### 3.4. Wydajność Vico `1.14.0` bez thrashingu i precyzja osi X

1. **Dlaczego `elapsedBucket = elapsedSeconds / 3` rozwiązuje pułapkę `xGcd` w Vico 1.14.0:**
   - Vico `1.14.0` wyznacza krok osi X jako `GCD` różnic sąsiednich wartości `entry.x`. Gdyby użyć surowych sekund z drobnym jitterem (`0, 3, 6, 10`), `xGcd` skakałoby między `3` a `1`, destabilizując szerokość wykresu.
   - Zastosowanie `x = elapsedBucket.toFloat()` (1 jednostka = 3 s) gwarantuje:
     - ścisłą monotoniczność (`bucket` z `PK` nie ma duplikatów),
     - pełną zgodność z [LttbDownsampler.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/LttbDownsampler.kt#L10-L29) (`IndexedPoint(index = sample.elapsedBucket, value = v)` bez modyfikacji algorytmu!),
     - uczciwą proporcjonalność czasu na osi X nawet przy lukach `ON_STOP`,
     - bezpieczne dopasowanie do pełnej szerokości: `span = (maxBucket - minBucket).coerceAtLeast(1)`, `calculatedSpacing = (chartWidthDp - 24.dp) / span` w połączeniu z `autoScaleUp = AutoScaleUp.Full` i `HorizontalLayout.fullWidth(...)` (`contentWidth = (span / xGcd) * (availWidth / span) = availWidth / xGcd <= availWidth` -> Vico zawsze skaluje w górę do dokładnie 100% szerokości, nigdy nie ucina wykresu!).
2. **Brak thrashingu rekompozycji w `LiveChartCard`:**
   - Stałe referencje `remember(chartId, primaryColor)` dla `lines` (`Brush`/`DynamicShaders`), `remember(hrZoneBands)` dla dekoracji `ZoneBackgroundDecoration` + `ThresholdLineDecoration` (obliczane raz na zmianę `maxHR`, nie co 3 s!), `remember` bez `detailTimes` dla `bottomAxis` (formatter liczy wprost `formatElapsedSeconds(value.toLong() * 3L)`).
   - **Wyłączony marker/scroll/zoom w trybie live:** `marker = null`, `isScrollEnabled = false`, `isZoomEnabled = false` — zero alokacji `MarkerComponent` co 3 s, zero konfliktu z `HorizontalPager` i pionowym `LazyColumn`.
   - **Gate widoczności w `LiveTrackingViewModel`:** `combine(samplesFlow, activeChartConfigFlow, isChartsTabVisible)` uruchamia `LiveChartSeriesBuilder` (na `Dispatchers.Default`, z `conflate()`) i wywołuje `ChartEntryModelProducer.setEntries(...)` **wyłącznie gdy `isChartsTabVisible == true`**. Gdy użytkownik korzysta z mapy, koszt wykresów w UI wynosi **0 FPS / 0 alokacji Vico**.

---

### 3.5. Obsługa stanów brzegowych, offline, uprawnień i cyklu życia

| Stan brzegowy | Oczekiwane zachowanie |
| :--- | :--- |
| **`0` punktów** (oczekiwanie na pierwszą paczkę lub sensor jeszcze nie raportuje) | Ekran wykresów pokazuje komunikat `LIVE_CHARTS_WAITING_FOR_DATA`; karta pojedynczego wykresu bez danych w sesji (np. `bpm` podczas rozgrzewki czujnika) pokazuje bieżącą wartość `--` i opis `LIVE_CHARTS_COLLECTING` zamiast pustego płótna Vico. |
| **`1` punkt** | `LiveChartCard` wyświetla nagłówek z bieżącą wartością, a na płótnie pojedynczą kropkę (`pointSize = 6.dp`, `AxisValuesOverrider` poszerza X o `±0.5f`, analogicznie do [ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L182-L183)) + dyskretny podpis `LIVE_CHARTS_COLLECTING`. |
| **`2` punkty** | Rysowana pierwsza linia z co najmniej dwoma podpisami czasu (`start` i `teraz`) na osi X i poprawnym zakresem osi Y (dla płaskiej linii `minY == maxY` dodajemy margines `±1f`, żeby uniknąć dzielenia przez zero w `ZoneBackgroundDecoration` / `ThresholdLineDecoration`, por. [ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L91-L92)). |
| **Pauza i wznowienie (`PAUSED` <-> `ACTIVE`)** | W `PAUSED` nie dopisujemy nowych próbek (na zegarku `WorkoutService.kt:760` wstrzymuje logowanie, a w `:mobile` ignorujemy zapis metryk gdy `status == "PAUSED"` po zapisaniu ostatniego stanu). Na zakładce `Wykresy` widoczny kompaktowy baner `PAUZA`, wykresy w pełni czytelne. Po wznowieniu oś X (czas aktywny) kontynuuje bez luki pauzy. |
| **Zakończenie (`FINISHED`)** | Subskrypcja i timer stopują ([LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L287-L295)). Dialog zakończenia ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L164-L185)) pojawia się niezależnie od aktywnej zakładki. Kliknięcie `Zakończ` woła `clearLiveTrackingData()`, które czyści `live_metric_samples`, `_sensorData` oraz wywołuje `setEntries(emptyList())` na wszystkich producentach. |
| **Start 2. sesji bez wychodzenia z ekranu** | Wykrycie `isNewSession` w `processDataMap` ([LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L451)) oraz zmiana `_sessionStartTime` natychmiast wywołuje `liveMetricSampleDao.deleteOtherSessions(newStartTime)` i resetuje wszystkich producentów Vico — zero danych ze starej sesji. |
| **Wyjście (`Back`) i powrót / `process death`** | `live_metric_samples` w Room zachowuje punkty dla aktywnego `sessionStartTime`; ponowne otwarcie `LiveTrackingScreen` odczytuje `startTime` z `DataClient /workout_data` ([LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L150-L171)) i natychmiast odtwarza wykresy. `SavedStateHandle` odtwarza `selectedTab` po `process death`. |
| **Utrata połączenia BT z zegarkiem** | Gdy `status == ACTIVE` i od ostatniej otrzymanej próbki minęło `> 15_000L` ms (5× interwał `3 s`), wyświetlamy nienachalny baner ostrzegawczy `LIVE_CHARTS_STALE_SIGNAL` z czasem od ostatniej próbki (np. `Brak nowych danych z zegarka od 0:24`), zachowując dotychczasowe krzywe. Po powrocie BT baner znika automatycznie. |
| **Luka czasowa po `ON_STOP` (MVP)** | Wykrywamy największy odstęp między kolejnymi `elapsedSeconds` (`delta > 30 s` w stanie `ACTIVE`). Wtedy na dole listy (lub pod chipami zakresu) pokazujemy dyskretną notkę `LIVE_CHARTS_GAP_HINT` („Wykres zawiera wyłącznie okresy z aktywnym ekranem telefonu”). W Fazie 2 po otrzymaniu `/live_metrics_backfill` luka i notka znikają. |
| **Brak uprawnień lokalizacji** | Wykresy live **nie wymagają uprawnień lokalizacji telefonu** (dane przychodzą z zegarka przez Wear Data Layer). Gdy użytkownik kliknie „Kontynuuj bez mapy” ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L330-L332)), `showMap` przechodzi w `false`, a zakładka `Wykresy` działa bez ograniczeń (włącznie ze swipem!). |

---

### 3.6. Nowe klucze `MobileTexts` (PL bazowy + 7 języków)

Wszystkie poniższe klucze trafiają na koniec [MobileTexts.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/MobileTexts.kt) i wszystkich 7 plików `TextsMobile{PL,EN,DE,ES,FR,IT,PT}.kt` (z weryfikacją w [MobileLocalizationConsistencyTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/MobileLocalizationConsistencyTest.kt)):

| Klucz `MobileTexts` | Wartość bazowa PL | Limit długości (UX na `360 dp`) | Przeznaczenie |
| :--- | :--- | :--- | :--- |
| `LIVE_TAB_TRACKING` | `"Trening"` | `<= 12` znaków | `contentDescription` ikony powrotu do widoku głównego w `TopAppBar.actions` |
| `LIVE_TAB_CHARTS` | `"Wykresy"` | `<= 12` znaków | `contentDescription` ikony przejścia na wykresy w `TopAppBar.actions` |
| `LIVE_CHARTS_FILTER_KEY` | `"Kluczowe"` | `<= 12` znaków | Chip filtra — domyślne wykresy trendowe |
| `LIVE_CHARTS_FILTER_ALL` | `"Wszystkie"` | `<= 12` znaków | Chip filtra — wszystkie aktywne wykresy sportu |
| `LIVE_CHARTS_WAITING_DATA` | `"Oczekiwanie na dane wykresów z zegarka..."` | — | Pusty stan zakładki Wykresy (`0` próbek) |
| `LIVE_CHARTS_COLLECTING` | `"Zbieranie danych..."` | — | Podpis w karcie przy `0–1` punkcie |
| `LIVE_CHARTS_STALE_SIGNAL` | `"Brak nowych danych z zegarka"` | — | Ostrzeżenie przy przerwie BT `> 15 s` |
| `LIVE_CHARTS_GAP_HINT` | `"Wykres obejmuje okresy z aktywnym ekranem telefonu"` | — | Informacja przy wykrytej luce `> 30 s` w MVP |
| `LIVE_CHARTS_NO_ENABLED` | `"Brak włączonych wykresów dla tej aktywności"` | — | Stan gdy użytkownik wyłączył wszystkie wykresy sportu |

---

## 4. Decyzje Architektoniczne, Kompromisy, Ryzyka i Lens Pass

### 4.1. Tabela decyzji architektonicznych z warunkami zmiany decyzji

| Decyzja | Rozważane opcje | Wybór i uzasadnienie | Koszt / Ryzyko i mitygacja | Warunek zmiany decyzji |
| :--- | :--- | :--- | :--- | :--- |
| **1. Zakres wdrożenia (`:mobile` vs `:wear`)** | (A) MVP tylko `:mobile`, Faza 2 `:wear` backfill później; (B) Od razu `:mobile` + `:wear` | **(A) MVP tylko `:mobile` + zaplanowana Faza 2** — zgodne z [TODO.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TODO.md#L174), 0 ryzyka regresji na zegarku, 0 dodatkowego ruchu BT, natychmiastowa wartość dla uchwytu rowerowego/bieżni. | Ryzyko: luki po `ON_STOP` i brak historii przed otwarciem ekranu. Mitygacja: Room w `:mobile`, uczciwa oś X, notka UI, gotowy kontrakt Fazy 2. | Jeśli użytkownik wskaże w **Pytaniu #1**, że głównym przypadkiem użycia jest bieganie z telefonem w kieszeni (wyjmowanie w połowie treningu) -> realizujemy Krok 7 od razu na tym branchu. |
| **2. Persystencja próbek live na telefonie** | (A) Tylko RAM w `LiveTrackingViewModel`; (B) Lekka tabela Room `live_metric_samples` (DB v26 -> v27) | **(B) Room `live_metric_samples`** — `LiveTrackingViewModel` ginie przy wyjściu `Back` ([MainActivity.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/MainActivity.kt#L163-L173)) i `process death`; spójne z istniejącym [LiveLocationEntity.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/LiveLocationEntity.kt); złożony PK gwarantuje idempotentność dla Fazy 2. | Koszt: migracja `MIGRATION_26_27` i 1 mały `upsert` co 3 s. Mitygacja: automatyczny test migracji `DatabaseMigration26To27Test` + automatyczne czyszczenie przy nowej sesji. | Przełączyć na (A) tylko jeśli w przyszłości `LiveTrackingViewModel` zostanie wyniesiony na poziom `Activity`/Singleton **i** zaakceptujemy utratę danych przy `process death` (niezalecane). |
| **3. Nawigacja między widokiem głównym a Wykresami (`AD 4`)** | (A) `SingleChoiceSegmentedButtonRow`; (B) Sam swipe; (C) **Ikona w `TopAppBar.actions`**; (D) Dolny `NavigationBar` | **(C) Ikona wyłącznie w `TopAppBar.actions` (ZATWIERDZONE)** — `0 dp` straty nad mapą; `formattedDuration` przeniesiony do `TopAppBar.title` jako podtytuł pod nazwą sportu zwalnia `~76 dp`, mieszcząc 4 przyciski `48 dp` na `360 dp` (`Wykresy/Trening`, `Pauza/Wznów`, `Stop`, `Lock`). Warunkowy `HorizontalPager` zachowuje bezpieczny swipe powrotny i dwukierunkowy w indoor. | Ryzyko: przypadkowy tap w `Stop` obok. Mitygacja: ikona wykresu umieszczona skrajnie z lewej w `actions` (oddzielona przez `Play/Pause` od czerwonego `Stop`). | Jeśli w testach na `360 dp` `TopAppBar` okaże się zbyt ciasny — ukryć ikonę `Lock` lub dodać osobny pasek. |
| **4. Liczba wykresów na jednym ekranie** | (A) 1 pełnoekranowy; (B) **2 widoczne karty (~252 dp) w `LazyColumn`**; (C) 3–4 kompaktowe karty | **(B) 2 widoczne karty w `LazyColumn`** — mieści 2 kluczowe metryki (`bpm` + `predkosc`/`kroki_min`) bez przewijania na `360×780 dp` i `412×915 dp`, zachowuje czytelne pasy stref HR (`~28 dp`) i ogranicza rysowanie Vico do 2–3 widocznych kart. | Koszt: 3. i kolejne wykresy wymagają pionowego scrollu. Mitygacja: widoczny fragment 3. karty u dołu ekranu (affordance) + priorytetyzacja kolejności. | Zmienić wysokość kart na tryb 1 wykres/ekran wyłącznie w orientacji poziomej (`landscape`), jeśli aplikacja kiedykolwiek odblokuje dedykowany layout poziomy na uchwyt rowerowy. |
| **5. Oś X i zakres czasowy (`AD 3`)** | (A) Indeks tablicy; (B) Kubełki czasu + chipy `Całość \| 15m \| 5m`; (C) **Kubełki czasu `elapsedSeconds / 3` + LTTB (`200` pkt) — wyłącznie `Całość`** | **(C) Wyłącznie `Całość` (ZATWIERDZONE)** — uczciwa skala czasu przy lukach `ON_STOP`, deterministyczne `xGcd = 1` w Vico `1.14.0`, prostszy UI bez chipów zakresu, pełny obraz sesji jak w [TODO.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TODO.md#L174). | Koszt: na >2 h trasach ostatni odcinek jest skompresowany; pojedyncza seria w Vico `1.14.0` łączy lukę `ON_STOP` prostym odcinkiem. Mitygacja: jawna notka UI o lukach + pełne domknięcie luki w Fazie 2. | Jeśli projekt zaktualizuje Vico do `2.x` lub użytkownik zgłosi potrzebę zbliżenia interwałów — dodać chipy `15 min | 5 min` na tym samym buforze Room. |
| **6. Konfiguracja widocznych wykresów (`AD 2`)** | (A) **Współdzielenie `ActivityDetailSettingsManager` + filtr live (`Kluczowe \| Wszystkie`)**; (B) Osobny DataStore i ekran ustawień live | **(A) Współdzielenie + filtr live (ZATWIERDZONE)** — brak duplikacji UX konfiguracji per sport, natychmiastowa spójność kolejności wykresów ze szczegółami treningu, a domyślny filtr `Kluczowe` chroni przed zaśmieceniem wykresami kumulatywnymi. | Ryzyko: użytkownik wyłączył wykres w szczegółach, więc zniknie też z live. Mitygacja: komunikat `LIVE_CHARTS_NO_ENABLED` oraz opcja włączenia w ustawieniach aktywności. | Wydzielić osobny klucz `live_visible_charts_$typeName` tylko jeśli w przyszłości wymagane będą różne zestawy wykresów live vs post-workout. |
| **7. Feature Flag** | (A) **Nowa flaga `feature.live_charts.enabled`** (zależna od `isLiveTrackingEnabled`); (B) Wspólna `feature.live_tracking.enabled` | **(A) Dedykowana flaga `feature.live_charts.enabled`** — spójna z granulacją w [feature-flags.properties](file:///c:/Users/konra/AndroidStudioProjects/SportApp/feature-flags.properties) (`activity_trim`, `activity_compare`, `maps`), daje bezpieczny kill-switch bez wyłączania całej mapy live. | Koszt: ~15 linii w `FeatureFlags.kt`/`build.gradle.kts` + 1 test w `FeatureFlagGatingTest.kt`. | Brak — bardzo niski koszt i wysoka korzyść operacyjna; można usunąć po stabilizacji wersji `1.0.0`. |

---

### 4.2. Lens Pass dla najbardziej doniosłej decyzji: Strategia danych live (MVP `:mobile` Room vs Faza 2 `:wear` backfill)

| Lens | Werdykt | Dowód (anchor) | Co zmienić / dopilnować w planie |
| :--- | :--- | :--- | :--- |
| **Security & privacy** (`android-security.md`) | **OK** | Dane metryk (HR/prędkość/wysokość) pozostają wyłącznie w lokalnym Room (`sportapp_db`) i są usuwane w `clearLiveTrackingData()`; zero logowania surowych wartości HR/GPS w `Log.d` (checklist §1 PII & Log Hygiene); klasy payloadu oznaczone `@Keep` pod R8 ([LiveSessionProtocol.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveSessionProtocol.kt#L9-L25)). | W `LiveTrackingViewModel` logować wyłącznie liczbę próbek (nigdy wartości `bpm`/współrzędnych); dodać `@Keep` na `LiveMetricsBackfillPayload` w Fazie 2. |
| **Concurrency & lifecycle** (`compose-coroutines-checklist.md`) | **Ryzyko** | `LiveTrackingViewModel` dziś uruchamia coroutines bez wstrzykiwanego dispatchera ([LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L39-L44), [L359](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt#L359)) i zbiera stany w Compose przez `collectAsState()` zamiast `collectAsStateWithLifecycle()` ([LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt#L67-L79)). | Nowe stany wykresów zbierać przez `collectAsStateWithLifecycle()`, używać `SharingStarted.WhileSubscribed(5_000)` oraz wstrzykiwać `CoroutineDispatcher` (z domyślnym `Dispatchers.Default`/`IO`) dla deterministycznych testów; w blokach `try/catch` zawsze przepuszczać `CancellationException`. |
| **Battery / performance / Wear UX** (`wear-ux-battery-sync.md`) | **OK (MVP) / Ryzyko (Faza 2)** | MVP nie dotyka `:wear`, w 100% respektuje **B6** (subskrypcja wygasa po `ON_STOP`, TTL `60 s`, [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L122)). W Fazie 2 wysyłka bez limitu próbek przekroczyłaby `100 KB` `MessageClient`. | W Fazie 2 narzucić twardy limit `MAX_METRICS_BACKFILL_ROWS = 300` (format kolumnowy `< 20 KB`), współdzielić pojedynczy odczyt Room w `serveLiveBackfillRequests()` ([WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L938)) i uruchamiać wyłącznie na jawne żądanie `"1"`. |
| **Maintainability & testability** (`protocol-architecture` §2.5) | **Ryzyko** | `CommonChartSection` ([ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L131-L345)) obsługuje już 3 różne ekrany (`Detail`, `Overall`, `Compare`) flagami `overallRawData`/`detailTimes`/`isTimestampX` — dopisanie 4. trybu w tej samej funkcji mocno zwiększy kruchość. | Wydzielić dedykowany `LiveChartCard` w `LiveChartsSection.kt`, współdzielący wyłącznie czyste, bezstanowe dekoracje (`ZoneBackgroundDecoration`, `ThresholdLineDecoration`) i `LttbDownsampler` — zero zmian w ścieżkach `ActivityDetail` / `OverallStats` / `ActivityCompare`. |
| **Release & compatibility** (`wear-release-readiness.md`, `minSdk = 30`) | **OK** | `minSdk = 30`, `compileSdk = 36`, `targetSdk = 35` ([mobile/build.gradle.kts](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/build.gradle.kts#L14-L29)); migracja Room `26 -> 27` jest w pełni addytywna (nowa tabela); nowy path `/live_metrics_backfill` (Faza 2) nie łamie starszych par telefon-zegarek. | Dodać `MIGRATION_26_27` zarówno w `AppDatabase`, jak i `DatabaseModule` oraz zweryfikować wersje w `DatabaseMigration26To27Test`. |

- **Gdzie perspektywy są zgodne:** Wszystkie soczewki potwierdzają słuszność użycia lokalnego Room (`live_metric_samples`), separacji `LiveChartCard` od `CommonChartSection`, wyłączenia aktualizacji Vico gdy zakładka `Wykresy` jest schowana oraz wstrzyknięcia dispatcherów dla testowalności.
- **Konflikt do rozstrzygnięcia przez użytkownika:** **Kompletność danych po `ON_STOP` (UX biegacza z telefonem w kieszeni) vs zero zmian w `:wear` i maksymalna prostota pierwszego wdrożenia (bateria/ryzyko sync)** — rozstrzygane w **Pytaniu #1** (sekcja 1.6).

---

## 5. Wpływ Międzyfunkcyjny i Adaptacyjna Strategia Testowania

### 5.1. Analiza wpływu międzyfunkcyjnego (regresja)

| Dotknięty obszar / plik | Potencjalna regresja | Ochrona / test regresyjny |
| :--- | :--- | :--- |
| [LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt) | Złamanie proporcji `weight(3f)` / `weight(1f)`, przejmowanie gestów `GoogleMap` lub dolnego `HorizontalPager` widgetów, przysłanianie dialogu zakończenia albo działanie przycisków pod `Lock Overlay`. | Testy Compose/Robolectric (`LiveTrackingChartsUiTest`) weryfikujące wszystkie 5 stanów (`showMap=true/false`, `isLocked`, `isFullScreenMap`, `isPaused`, `isLiveChartsEnabled=false`) + test manualny na Pixel 10. |
| [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt) | Przypadkowe uruchomienie `LiveTrackingService` (GPS telefonu) dla sportów indoor, rozjechanie licznika czasu lub brak anulowania subskrypcji na `FINISHED`. | Wszystkie 12 istniejących testów w [LiveTrackingViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModelTest.kt) muszą przechodzić bez modyfikacji asercji biznesowych + nowe testy dla ścieżki wykresów. |
| [AppDatabase.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt) i [DatabaseModule.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/di/DatabaseModule.kt) | Utrata danych treningów lub crash przy aktualizacji z v26 do v27 (brak rejestracji migracji w `DatabaseModule`). | `DatabaseMigration26To27Test` (wzorowany na [DatabaseIndexMigrationTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/db/DatabaseIndexMigrationTest.kt)) + ponowne uruchomienie `DatabaseIndexMigrationTest`. |
| [ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt), [ActivityDetailScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailScreen.kt), [HeartRateMath.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/HeartRateMath.kt) | Zepsucie wyświetlania wykresów po treningu, stref HR w `ActivityDetailScreen` lub porównywania aktywności. | Zero modyfikacji sygnatury/logiki `CommonChartSection` i `HeartRateMath.calculateZones`; wyłącznie dodanie `buildStaticZoneBands`; regresja `HeartRateMathTest`, `ActivityDetailViewModelTest`, `DownsamplingLttbTest`. |
| [FeatureFlags.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/config/FeatureFlags.kt) i [MobileTexts.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/MobileTexts.kt) | Puste tłumaczenie w jednym z 7 języków lub za długa etykieta chipa filtra `Kluczowe / Wszystkie` w DE/FR/PL. | [MobileLocalizationConsistencyTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/MobileLocalizationConsistencyTest.kt) (rozszerzony o asercje długości `LIVE_TAB_*` i `LIVE_CHARTS_FILTER_*`) + [FeatureFlagGatingTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/config/FeatureFlagGatingTest.kt). |
| [WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt) | W MVP **brak wpływu** (0 zmian w `:wear`). W Fazie 2 ryzyko spowolnienia pętli timera lub błędu serializacji backfillu. | W Fazie 2: testy `WearPhoneSyncProtocolTest` + asercja rozmiaru payloadu `< 32 KB` + cała suita `:wear:testDebugUnitTest`. |

---

### 5.2. Adaptacyjny plan testów

#### 1. Testy jednostkowe — 3-Value BVA, Tablice Decyzyjne i Parsowanie
- **`LiveMetricParserTest`** (pure JUnit):
  - **3-value BVA zakresów fizycznych:** `bpm` (`19` -> `null`, `20` -> `20f`, `250` -> `250f`, `251` -> `null`, `0` -> `null`); `pressure` (`299.9` -> `null`, `300.0` -> `300f`, `1200.0` -> `1200f`, `1200.1` -> `null`); `altitude` (`-501` -> `null`, `-500` -> `-500f`, `0` -> `0f`, `9000` -> `9000f`, `9001` -> `null`).
  - **Formatowanie i znaki:** `totalDescent = "-0 m", "-1 m", "-1500 m", "45 m"` -> zawsze nieujemne `0f, 1f, 1500f, 45f`; `totalAscent = "+120 m"` -> `120f`; `distanceGps = "0.00 km", "0.01 km", "42.20 km"` -> `0f, 10f, 42200f`; przecinki dziesiętne `"12,5 km/h"`, `"1013,2 hPa"`; śmieci `"--"`, `"---"`, `""`, `"NaN"`, `"Infinity"` -> `null`.
  - **Kubełkowanie czasu (3-value BVA):** `elapsedSeconds = 0, 2, 3, 5, 6` -> `bucket = 0, 0, 1, 1, 2`.
  - **Round-trip kontraktu:** dane z przykładowych stringów identycznych z `LiveMetricsCodec.buildMetricsMap` ([LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L160-L177)) mapują się 1:1 na wszystkie 12 pól liczbowych encji.
- **`LiveChartCatalogAndSeriesBuilderTest`** (pure JUnit):
  - **Tablica decyzyjna widoczności wykresów:** kombinacje `(GPS outdoor vs Indoor)` × `(sensor.isRecording true/false)` × `(ActivityDetailSettings.isEnabled true/false)` × `(filter = KEY vs ALL)` -> zawsze wyklucza `"map"` i `"avg_step_length_over_time"`, respektuje kolejność użytkownika, aktywuje fallback `predkosc_kroki`/`kalorie_min` dla indoor.
  - **3-value BVA liczności próbek:** `0`, `1`, `2`, `199`, `200`, `201`, `2400` próbek -> `0` daje stan `EMPTY`, `1` daje `SINGLE_POINT`, `<= 200` bez utraty punktów, `> 200` deterministycznie zredukowane przez LTTB do dokładnie `200` punktów z zachowaniem `globalMin` i `globalMax`.
  - **Wykrywanie luki czasowej:** odstęp `29 s` -> `hasTimeGaps = false`; `30 s` -> `false`; `31 s` -> `true`.
  - **`HeartRateMath.buildStaticZoneBands`:** `maxHr = -1, 0, 1` -> `emptyList()` dla `<= 0`, 6 niepustych pasów `Z0..Z5` dla `maxHr = 180` niezależnie od liczby próbek.

#### 2. Testy integracyjne (Room, ViewModel Lifecycle, Bidirectional Transitions)
- **`DatabaseMigration26To27Test`** (Robolectric + Room):
  - Tworzy schemat v26 z przykładowymi wierszami w `workouts`, `workout_points`, `workout_definitions`, `live_location_points`, uruchamia `MIGRATION_26_27`, sprawdza integralność starych tabel oraz zapis/odczyt/idempotentność `(sessionStartTime, elapsedBucket)` w `live_metric_samples`.
- **Rozszerzenie [LiveTrackingViewModelTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModelTest.kt)**:
  - **Bidirectional state transitions:** `Trening -> Wykresy -> Trening` (weryfikacja, że na `Trening` aktualizacje `ChartEntryModelProducer` nie są wywoływane, a po przełączeniu na `Wykresy` natychmiast uzupełniają pełną historię!).
  - **Cykl sesji:** `ACTIVE -> PAUSED -> ACTIVE -> FINISHED` (brak duplikatów w `PAUSED`, zamrożenie w `FINISHED`, wyczyszczenie tabeli i producentów w `clearLiveTrackingData()`).
  - **Session 1 -> Session 2 bez opuszczania ekranu:** nowy `startTime` w `processDataMap` czyści stare próbki i nie miesza serii z dwóch treningów.
  - **Process death / powrót na ekran:** nowy `LiveTrackingViewModel` z `SavedStateHandle` (zapisany `selectedTab = CHARTS`) i wstępnie zasilonym `LiveMetricSampleDao` odtwarza stan bez czekania na nowy pakiet.
  - **Stale connection BVA:** `14 s` od ostatniej próbki -> `isSignalStale = false`; `15 s` -> `false`; `16 s` -> `true`; nadejście kolejnej próbki resetuje na `false`.

#### 3. Testy UI Compose (Robolectric `createComposeRule`) i Lokalizacji
- **`LiveTrackingChartsUiTest`** (wzorowany na [SettingsAndDetailFeatureFlagsUiTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/config/SettingsAndDetailFeatureFlagsUiTest.kt)):
  - Gdy `isLiveChartsEnabled = false`: ikona `Wykresy` nie istnieje w `TopAppBar.actions`.
  - Gdy `isLiveChartsEnabled = true`: kliknięcie ikony `Wykresy` w `TopAppBar` pokazuje karty wykresów lub stan oczekiwania (`0` pkt); kliknięcie ikony powrotu `Trening` wraca do widoku głównego.
  - Gdy `isFullScreenMap = true`: ikona `Wykresy` znika.
  - Gdy `isPaused = true` na zakładce `Wykresy`: widoczny baner `PAUZA` ORAZ nadal widoczne karty wykresów.
  - Gdy `isLocked = true`: `Lock Overlay` blokuje przełączanie widoku.
  - Przełączanie filtra `Kluczowe / Wszystkie` aktualizuje wywołania w VM.
- **Rozszerzenie [MobileLocalizationConsistencyTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/MobileLocalizationConsistencyTest.kt) i [FeatureFlagGatingTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/config/FeatureFlagGatingTest.kt):**
  - Niepustość i limity długości nowych kluczy we wszystkich 7 językach (`PL, EN, DE, ES, FR, IT, PT`).

#### 4. Checklista weryfikacji manualnej / sprzętowej (Pixel 10 + Pixel Watch 4)
> **Izolacja danych testowych (obowiązkowa wg `AGENTS.md`):** testy wykonujemy **wyłącznie** na dedykowanej testowej aktywności (np. `TEST_LIVE_GPS` i `TEST_LIVE_INDOOR`); po zakończeniu usuwamy oba treningi testowe, pozostawiając prawdziwe treningi użytkownika nietknięte.

- [x] **Scenariusz GPS outdoor (z mapą):** Przesuwanie `GoogleMap` -> brak przypadkowego przełączenia na `Wykresy` (`MAP_PAN_CHECK=PASS`). Tap `Wykresy` -> widoczne jednocześnie 2 pełne karty (`Tętno` w strefach Z0–Z5 + `Kadencja`) i fragment 3. karty (`Prędkość`), chipy `Kluczowe | Wszystkie` przełączają poprawnie (`ALL_CHIP_PRESENT=True`); płynny swipe w prawo wraca na mapę (`SWIPE_RIGHT_TO_MAP_OK=True`). *(Zweryfikowano 29.12.2026 na Pixel 10 + Pixel Watch 4, `TEST_LIVE_GPS`, `live_charts_gps.png`.)*
- [x] **Scenariusz indoor bez GPS:** Wykresy otwierają się zarówno tapem, jak i swipem w lewo (`SWIPE_LEFT_TO_CHARTS_OK=True`, `SWIPE_RIGHT_TO_WIDGETS_OK=True`, `TAP_TO_CHARTS_OK=True`, `TAP_TO_TRACKING_OK=True`); `LiveTrackingService` NIE działa (`dumpsys activity services` pusty); brak mapy, ikona `Dashboard` w `TopAppBar`. *(Zweryfikowano 29.12.2026, `TEST_LIVE_INDOOR`, `live_charts_indoor.png`.)*
- [x] **Scenariusz pauzy i blokady:** Pauza na ekranie `Wykresy` pokazuje baner `Pauza` bez zasłaniania wykresów (`PAUSED_BANNER=True`, `CHARTS_VISIBLE_WHILE_PAUSED=True`); `Lock` blokuje tapy (`BLOCKED_BY_LOCK=True`), odblokowanie gestem pionowym w górę działa (`UNLOCKED_OK=True`). *(Zweryfikowano 29.12.2026, `live_charts_paused.png`.)*
- [x] **Scenariusz `Back` -> powrót (Room persistence):** Wyjście `Back` na ekran główny i ponowne wejście przez baner aktywnej sesji natychmiast odtwarza pełną historię `0:00 -> 1:39` z tabeli `live_metric_samples` w Room. *(Zweryfikowano 29.12.2026, `live_charts_reenter.png`. Pełny test 2-min `ON_STOP` wygaszenia ekranu z notką `LIVE_CHARTS_GAP_HINT` nie był uruchamiany w tej krótkiej sesji.)*
- [x] **Scenariusz 2 sesji pod rząd:** Zakończenie sesji 1 (`TEST_LIVE_GPS`) -> `Zakończ` -> start sesji 2 (`TEST_LIVE_INDOOR`) -> zakładka `Wykresy` zaczyna od czystego stanu `0:00` bez śladów sesji 1 (`live_charts_indoor_s2.png`, `live_charts_indoor.png`). *(Zweryfikowano 29.12.2026.)*
- [ ] **Wydajność:** 10 min ciągłego podglądu na zakładce `Wykresy` w profilu GPU rendering / Logcat -> *(niesprawdzone przez pełne 10 min; w trakcie ~3-min sesji zero crashy i zero logowania PII/BPM/współrzędnych w `LiveTrackingVM`.)*

---

## 6. Backward Planning (DoD -> Krok 1) i Atomowy Plan Implementacji

### 6.1. Łańcuch zależności wstecz od Definition of Done
```text
DoD (wszystkie testy + brak regresji + weryfikacja sprzętowa)
  <- Krok 6: Testy UI Compose/Robolectric + pełna regresja + checklista sprzętowa
    <- Krok 5: LiveChartsSection (LiveChartCard) + integracja w LiveTrackingScreen
      <- Krok 4: LiveChartSeriesBuilder + integracja w LiveTrackingViewModel (gate, SavedStateHandle, stale, resety)
        <- Krok 3: Room LiveMetricSampleEntity + DAO + AppDatabase v27 (MIGRATION_26_27)
        <- Krok 2: LiveMetricParser + LiveChartCatalog + HeartRateMath.buildStaticZoneBands
          <- Krok 1: Feature flag feature.live_charts.enabled + MobileTexts (7 języków)
            <- Stan bieżący repo (branch feat/live-tracking-charts, DB v26, LttbDownsampler, ChartComponents)

[Opcjonalnie po zatwierdzeniu Pytania #1:]
DoD Fazy 2 (brak luk po ON_STOP + pełna historia przy późnym wejściu)
  <- Krok 7: /live_metrics_backfill + opcjonalne rawMetrics (:wear + :mobile)
    <- Krok 4 (DAO insertBackfill + parser gotowe w :mobile)
```

---

### 6.2. Atomowa lista kroków implementacyjnych (Faza 1 — MVP `:mobile`)

- [x] **Krok 1: Feature flag `feature.live_charts.enabled` i klucze lokalizacji `MobileTexts` (7 języków)**
  - **Warunek wstępny:** Spełniony w repo: [feature-flags.properties](file:///c:/Users/konra/AndroidStudioProjects/SportApp/feature-flags.properties), [FeatureFlags.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/config/FeatureFlags.kt#L8-L62), [MobileTexts.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/MobileTexts.kt#L492-L545), [MobileLocalizationConsistencyTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/MobileLocalizationConsistencyTest.kt).
  - **Pliki do modyfikacji:** `feature-flags.properties`, `mobile/build.gradle.kts`, `FeatureFlags.kt`, `MobileTexts.kt`, `TextsMobile{PL,EN,DE,ES,FR,IT,PT}.kt`, `FeatureFlagGatingTest.kt`, `MobileLocalizationConsistencyTest.kt`.
  - **Zakres techniczny:** Dodanie flagi `feature.live_charts.enabled=true` -> `AppFeatureFlags.isLiveChartsEnabled` (z domyślną wartością `true` i gatingiem `isLiveTrackingEnabled && isLiveChartsEnabled`); dopisanie **9** nowych kluczy tekstowych na końcu interfejsu i 7 obiektów językowych + asercje niepustości i limitów długości.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest --tests "*FeatureFlagGatingTest" --tests "*MobileLocalizationConsistencyTest"`.

- [x] **Krok 2: Czysta warstwa domenowa — `LiveMetricParser`, `LiveChartCatalog` i `HeartRateMath.buildStaticZoneBands`**
  - **Warunek wstępny:** Spełniony w repo: [WorkoutDefinition.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/model/WorkoutDefinition.kt#L9-L23), [HeartRateMath.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/HeartRateMath.kt#L9-L65), [ActivityDetailSettingsManager.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ActivityDetailSettingsManager.kt#L32-L46), [LiveSessionProtocol.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveSessionProtocol.kt#L57-L69).
  - **Pliki do utworzenia / modyfikacji:**
    - `N` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveMetricParser.kt`
    - `N` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveChartCatalog.kt`
    - `M` `mobile/src/main/java/com/example/sportapp/presentation/stats/HeartRateMath.kt`
    - `N` `mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveMetricParserTest.kt`
    - `N` `mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveChartCatalogTest.kt`
    - `M` `mobile/src/test/java/com/example/sportapp/presentation/stats/HeartRateMathTest.kt`
  - **Zakres techniczny:** Implementacja `LiveMetricParser` (12 pól liczbowych, `abs()` dla `totalDescent`, konwersja `km -> m`, normalizacja `,` -> `.`, walidacja BVA, kubełkowanie `elapsedSeconds / 3`); `LiveChartCatalog` (metadane 13 wykresów, selektor `resolveVisibleChartSpecs(definition, detailSettings, showAll)`); dodanie na końcu `HeartRateMath` statycznego `buildStaticZoneBands(maxHr)` bez zmian w `calculateZones`.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest --tests "*LiveMetricParserTest" --tests "*LiveChartCatalogTest" --tests "*HeartRateMathTest"`.

- [x] **Krok 3: Warstwa persystencji Room — `LiveMetricSampleEntity`, `LiveMetricSampleDao` i `MIGRATION_26_27`**
  - **Warunek wstępny:** Spełniony w repo: [AppDatabase.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt#L12-L202) (`version = 26`), [DatabaseModule.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/di/DatabaseModule.kt#L23-L61), wzorzec [DatabaseIndexMigrationTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/data/db/DatabaseIndexMigrationTest.kt).
  - **Pliki do utworzenia / modyfikacji:**
    - `N` `mobile/src/main/java/com/example/sportapp/data/db/LiveMetricSampleEntity.kt`
    - `M` `mobile/src/main/java/com/example/sportapp/data/db/AppDatabase.kt` (`version = 27`, `MIGRATION_26_27`)
    - `M` `mobile/src/main/java/com/example/sportapp/di/DatabaseModule.kt`
    - `N` `mobile/src/test/java/com/example/sportapp/data/db/DatabaseMigration26To27Test.kt`
  - **Zakres techniczny:** Encja `live_metric_samples` ze złożonym PK `(sessionStartTime, elapsedBucket)`, DAO (`upsert`, `insertBackfill`, `observeSessionSamples`, `deleteOtherSessions`, `clear`), rejestracja migracji `26 -> 27` i test weryfikujący brak utraty danych w istniejących tabelach.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest --tests "*DatabaseMigration26To27Test" --tests "*DatabaseIndexMigrationTest"`.

- [x] **Krok 4: Pipeline `LiveChartSeriesBuilder` i integracja z `LiveTrackingViewModel`**
  - **Warunek wstępny:** Dostarczone przez Krok 2 (`LiveMetricParser`, `LiveChartCatalog`, `buildStaticZoneBands`) i Krok 3 (`LiveMetricSampleDao`); w repo: [LttbDownsampler.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/LttbDownsampler.kt), [LiveTrackingViewModel.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt).
  - **Pliki do utworzenia / modyfikacji:**
    - `N` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveChartSeriesBuilder.kt`
    - `M` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModel.kt`
    - `N` `mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveChartSeriesBuilderTest.kt`
    - `M` `mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveTrackingViewModelTest.kt`
  - **Zakres techniczny:** `LiveChartSeriesBuilder` (pełna sesja `Całość`, wygładzanie, LTTB max `200` pkt, `min/max/latest`, `hasTimeGaps`); w `LiveTrackingViewModel`: zapis parsowanych próbek z `processLiveMetrics` i `processDataMap` (gdy status != `PAUSED` lub pierwszy punkt sesji), `SavedStateHandle` dla `selectedTab`, `liveChartProducers`, gate widoczności (`setSelectedTab`), `isSignalStale` (`> 15 s`), atomowe czyszczenie w `clearLiveTrackingData()` i przy `isNewSession`, odczyt konfiguracji z `ActivityDetailSettingsManager`. Zachowanie pełnej wstecznej zgodności konstruktora / istniejących testów `LiveTrackingViewModelTest`.
  - **Weryfikacja (DoD):** `./gradlew :mobile:testDebugUnitTest --tests "*LiveChartSeriesBuilderTest" --tests "*LiveTrackingViewModelTest"`.

- [x] **Krok 5: Komponenty UI `LiveChartsSection` (`LiveChartCard`) i integracja w `LiveTrackingScreen`**
  - **Warunek wstępny:** Dostarczone przez Krok 1 (flaga i `MobileTexts`) i Krok 4 (`LiveTrackingViewModel` z `liveChartsUiState` i `liveChartProducers`); w repo: [ChartComponents.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/stats/ChartComponents.kt#L83-L128), [LiveTrackingScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt).
  - **Pliki do utworzenia / modyfikacji:**
    - `N` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveChartsSection.kt`
    - `M` `mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingScreen.kt`
  - **Zakres techniczny:** `LiveChartsTabContent` (opcjonalny chip filtra `Kluczowe | Wszystkie`, banery `PAUZA` / `STALE` / `GAP_HINT`, `LazyColumn` z kartami `LiveChartCard` o wysokości dopasowanej do 2 kart na ekran — płótno `192 dp`, nagłówek z bieżącą wartością i strefą HR, statyczne pasy `ZoneBackgroundDecoration`/`ThresholdLineDecoration`, `isScrollEnabled = false`, `isZoomEnabled = false`, `AutoScaleUp.Full`, stabilne `remember`); integracja w `LiveTrackingScreen` przez ikonę przełącznika `Wykresy/Trening` wyłącznie w `TopAppBar.actions` (z `formattedDuration` przeniesionym jako podtytuł do `TopAppBar.title`) i warunkowy `HorizontalPager` (gating flagą `isLiveChartsEnabled`, ukrywanie w `isFullScreenMap`, pochłanianie wszystkich gestów na `Lock Overlay`, `collectAsStateWithLifecycle()`).
  - **Weryfikacja (DoD):** `./gradlew :mobile:assembleDebug`.

- [x] **Krok 6: Testy UI Compose/Robolectric (`LiveTrackingChartsUiTest`), pełna regresja i weryfikacja sprzętowa** *(testy automatyczne, `:mobile:assembleDebug` i `:mobile:lintDebug` ukończone; checklista manualna/sprzętowa na Pixel 10 + Pixel Watch 4 pozostaje `[ ]` w §5.2 do uruchomienia na żądanie użytkownika)*
  - **Warunek wstępny:** Dostarczony przez Krok 5; w repo wzorzec: [SettingsAndDetailFeatureFlagsUiTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/test/java/com/example/sportapp/config/SettingsAndDetailFeatureFlagsUiTest.kt).
  - **Pliki do utworzenia / modyfikacji:**
    - `N` `mobile/src/test/java/com/example/sportapp/presentation/livetracking/LiveTrackingChartsUiTest.kt`
  - **Zakres techniczny:** Testy UI Compose w Robolectric dla przełączania ikoną w `TopAppBar`, gatingu `isLiveChartsEnabled`, stanów `0 / 1 / 2+` punktów, `isPaused`, `isLocked`, `isFullScreenMap`, przełączania filtra `Kluczowe / Wszystkie`; uruchomienie pełnej suity testów `:mobile` oraz wykonanie checklisty sprzętowej z sekcji 5.2 na Pixel 10 + Pixel Watch 4 (z izolacją danych testowych).
  - **Weryfikacja (DoD):** `./gradlew :mobile:assembleDebug :mobile:testDebugUnitTest :mobile:lintDebug` — 0 błędów, 0 regresji.

---

### 6.3. Opcjonalna Faza 2 (realizowana wyłącznie po akceptacji Pytania #1)

- [x] **Krok 7 (Opcjonalny): Rozszerzony backfill metryk `/live_metrics_backfill` i opcjonalne `rawMetrics` (`:wear` + `:mobile`)**
  - **Warunek wstępny:** Zatwierdzenie Opcji 1B przez użytkownika oraz ukończony Krok 4 (`LiveMetricSampleDao.insertBackfill`, `LiveMetricParser`); w repo: [LiveStreaming.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/LiveStreaming.kt#L126-L207), [WorkoutService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/WorkoutService.kt#L931-L968), [LiveSessionProtocol.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveSessionProtocol.kt).
  - **Pliki do modyfikacji:** `wear/.../LiveStreaming.kt`, `wear/.../WorkoutService.kt`, `mobile/.../LiveSessionProtocol.kt`, `mobile/.../LiveTrackingViewModel.kt`, `mobile/.../LiveMetricParser.kt`, `mobile/src/test/.../WearPhoneSyncProtocolTest.kt`, `wear/src/test/.../WorkoutSensorActivationTest.kt` (lub nowy `LiveMetricsBackfillTest.kt`).
  - **Zakres techniczny:** Implementacja kolumnowego `LiveMetricsBackfillPayload` (max `300` zdecymowanych wierszy, `< 20 KB`), wysyłka w `serveLiveBackfillRequests()` bez dodatkowego zapytania do Room (ponowne użycie `points` z L938), odbiór w `LiveTrackingViewModel.onMessageReceived` i scalanie `INSERT OR IGNORE` do `live_metric_samples`; opcjonalne pole `rawMetrics: Map<String, Double>?` w `LiveMetricsPayload` (wstecznie kompatybilne).
  - **Weryfikacja (DoD):** `./gradlew test assembleDebug` (oba moduły `:mobile` i `:wear`), w tym test asercji rozmiaru `encodeMetricsBackfill(14_400 punktów).size < 32_768` oraz test sprzętowy luki `ON_STOP` 2 min -> pełne domknięcie wykresu po wybudzeniu.
