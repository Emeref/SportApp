# Analiza Gałęzi `filtry` i Plan Domknięcia Przed Mergem do `master`

## 1. Werdykt Gotowości do Mergowania

- **Czy można zmergować w obecnym stanie?**: **NIE — wymaga dokończenia, naprawienia wykrytych błędów, dodania testów jednostkowych i wykonania commita.**
- **Czy warto zachować zmiany z `filtry`?**: **TAK — zdecydowanie zachować i dopracować.** Wprowadzony model `ActivityFilters` oraz modalny `FilterDialog` z filtrowaniem zakresowym (`min` / `max`) po dacie, dystansie GPS, dystansie z kroków, czasie trwania, średniej prędkości GPS, średniej prędkości z kroków oraz spalonych kaloriach realizuje założenie biznesowe rozbudowanego filtrowania historii treningów.

### Stan Git na gałęzi `filtry`
1. `HEAD` gałęzi `filtry` wskazuje na commit `92cf5cd` (`Merge pull request #114 from Emeref/feature-2`), czyli **dokładnie ten sam commit co `master` (`92cf5cd`)**.
2. Wszystkie zmiany na gałęzi `filtry` (`13` plików kodu/tłumaczeń/testów + `.idea/misc.xml`, łącznie `+536 / -133` linii) są obecnie **niezakomitowane w drzewie roboczym (working tree)**. Próba wykonania `git merge filtry` z poziomu `master` bez wcześniejszego commita nie przeniosłaby żadnych zmian.
3. Zmodyfikowany plik `.idea/misc.xml` nie należy do funkcjonalności filtrów i powinien zostać wycofany przed commitem (`git checkout -- .idea/misc.xml`).

---

## 2. Podsumowanie Zmian Wprowadzonych na Gałęzi `filtry`

- **Model i repozytorium**:
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityItem.kt` (linie `11–19`): dodano pola surowych prędkości `rawAvgSpeedGps` i `rawAvgSpeedSteps`.
  - `mobile/src/main/java/com/example/sportapp/data/WorkoutRepository.kt` (linie `319–321`, `342–344`, `371–372`): mapowanie `rawAvgSpeedGps` / `rawAvgSpeedSteps` oraz przeliczenie `avgSpeedMps * 3.6` i `maxSpeedMps * 3.6` przy zapisie sesji importowanej z Health Connect (`saveImportedSession`).
  - `mobile/src/test/java/com/example/sportapp/data/FakeWorkoutRepository.kt` (linie `110–112`): uzupełnienie nowych pól `ActivityItem` w atrapie testowej.
- **ViewModel listy aktywności**:
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListViewModel.kt` (linie `46–61`, `81–82`, `109–136`, `211–218`): dodano `data class ActivityFilters`, stan `_filters` oraz metody `updateFilters(...)` i `resetFilters()`.
- **Interfejs użytkownika (UI)**:
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListScreen.kt` (linie `108–117`, `391–447`, `576–789`): zastąpiono dwa przyciski dat na karcie głównej przyciskiem otwierającym `FilterDialog` z wyborem zakresu dat oraz 6 parami pól `OutlinedTextField` (`KeyboardType.Decimal`, konwersja przecinka na kropkę `s.replace(',', '.')`).
- **Wielojęzyczność (7 języków)**:
  - `mobile/src/main/java/com/example/sportapp/MobileTexts.kt` (linie `528–538`) oraz `TextsMobile{PL,EN,DE,ES,FR,IT,PT}.kt`: dodano 10 kluczy `FILTER_*` (oraz uzupełniono brakujące wcześniej tłumaczenia `SETTINGS_DEFAULT_EXPORT_FORMAT*` i `ACTIVITY_EXPORT_FIT` w `DE`, `ES`, `FR`, `IT`, `PT`).

---

## 3. Wykryte Błędy i Braki Blokerowe Przed Mergem

### 🔴 [FILTRY-01] Uszkodzone istniejące tłumaczenia w `TextsMobileDE.kt` oraz `TextsMobilePT.kt`
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/TextsMobileDE.kt` (linie `376`, `430`)
  - `mobile/src/main/java/com/example/sportapp/TextsMobilePT.kt` (linie `68`, `377`)
- **Wpływ i przyczyna**: Podczas edycji plików językowych przypadkowo nadpisano istniejące poprawne tłumaczenia:
  1. W `TextsMobileDE.kt:376`: niemieckie spójnikowe `"aber"` zastąpiono polskim `"ale"` (`"Datei enthält Höhendaten, ale die gewählte Aktivität unterstützt diese nicht."`).
  2. W `TextsMobileDE.kt:430`: zmieniono poprawne `"Kalorien pro Minute"` na błędne gramatycznie `"Kalorie pro Minute"`.
  3. W `TextsMobilePT.kt:68`: zmieniono `SETTINGS_INTEGRATION` z `"Integração"` (Integracja) na `"Iniciação"` (Inicjacja — błędne słowo w ekranie ustawień).
  4. W `TextsMobilePT.kt:377`: usunięto zaimek `"os"` w `GPX_WARN_CADENCE` (`"não suporta"` zamiast `"não os suporta"`).
- **Rozwiązanie**: Przywrócić oryginalne brzmienie tych 4 linii przy zachowaniu nowo dodanych kluczy `FILTER_*` oraz `SETTINGS_DEFAULT_EXPORT_FORMAT*` / `ACTIVITY_EXPORT_FIT`.

### 🔴 [FILTRY-02] Brak przycisku „Wyczyść" (`FILTER_RESET`) w UI — niemożność usunięcia filtra daty
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListScreen.kt` (linie `438–447`, `708–737`)
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListViewModel.kt` (linie `215–218`)
- **Wpływ i przyczyna**: Zdefiniowano tłumaczenie `FILTER_RESET` we wszystkich 7 językach oraz metodę `viewModel.resetFilters()`, ale w `FilterDialog` wyrenderowano wyłącznie przyciski `SETTINGS_CANCEL` („Anuluj") i `FILTER_APPLY` („Filtruj"). Ponieważ systemowy `DatePickerDialog` nie posiada opcji wyczyszczenia daty, **po jednokrotnym wybraniu daty `Od` lub `Do` użytkownik nie ma żadnej możliwości usunięcia filtra daty aż do zabicia procesu aplikacji**. Dodatkowo przycisk `Filtry` na ekranie listy nie sygnalizuje wizualnie, że jakiekolwiek filtry zakresowe/daty są aktywne.
- **Rozwiązanie**:
  1. Dodać w `FilterDialog` przycisk `TextButton` (`texts.FILTER_RESET`), który czyści lokalne pola dialogu lub od razu wywołuje `onReset` (`ActivityFilters()`).
  2. Dodać w `ActivityFilters` właściwość `val activeCount: Int` / `val isActive: Boolean` i wyświetlać na przycisku `Filtry` licznik aktywnych kryteriów (np. `Filtry (2)`) oraz ikonę szybkiego wyczyszczenia filtrów obok przycisku, gdy `filters.isActive || selectedTypes != null`.

### 🔴 [FILTRY-03] Ryzyko przypadkowego usunięcia ukrytych aktywności (`selectedIds` nie reaguje na zmianę filtrów)
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListScreen.kt` (linie `81–93`, `520–562`)
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListViewModel.kt` (linie `211–218`, `272–285`)
- **Wpływ i przyczyna**: Jeśli użytkownik zaznaczy na liście np. 3 treningi, a następnie nałoży filtr (po typie sportu lub w `FilterDialog`), który ukryje 2 z nich:
  - `_selectedIds` nadal przechowuje wszystkie 3 ID (w tym 2 niewidoczne na ekranie).
  - Pasek akcji na dole sprawdza `selectedIds.size == 1` / `== 2` zamiast liczby zaznaczonych **widocznych** elementów (`selectedActivities.size`), przez co przyciski `Szczegóły` / `Edytuj` znikają mimo jednego widocznego zaznaczenia.
  - Kliknięcie `Usuń` wywołuje `deleteSelectedActivities()`, które **bezpowrotnie usuwa z bazy Room również treningi aktualnie ukryte przez filtr**.
- **Rozwiązanie**: Przy zmianie filtrów (`updateFilters`, `resetFilters`, `toggleTypeSelection`, `toggleAllTypes`) lub reaktywnie po przeliczeniu `activities` przecinać `_selectedIds` ze zbiorem widocznych ID (ewentualnie czyścić zaznaczenie przy zmianie kryteriów filtrowania), a w `deleteSelectedActivities()` i `exportSelected()` operować wyłącznie na widocznych zaznaczonych ID.

### 🟠 [FILTRY-04] Pominięta walidacja odwróconych zakresów (`min > max` oraz `startDate > endDate`) i martwy kod w ViewModelu
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListScreen.kt` (linie `633–649`, `717–734`)
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListViewModel.kt` (linie `153–154`, `220–233`)
- **Wpływ i przyczyna**:
  - W poprzedniej wersji wybór daty przechodził przez `viewModel.onDateRangeSelected(start, end)`, które automatycznie korygowało sytuację `startDate > endDate`. Po przeniesieniu dat do `FilterDialog` metoda `onDateRangeSelected` oraz pola `val startDate` i `val endDate` w `ActivityListViewModel` **nigdy nie są używane** (martwy kod naruszający `AGENTS.md`), a `FilterDialog` pozwala zatwierdzić `startDate > endDate` oraz dowolne `min > max` (np. `Min = 10 km`, `Max = 5 km`) lub wartości ujemne (`-5`). Skutkuje to cichym zwróceniem pustej listy bez ostrzeżenia.
- **Rozwiązanie**:
  1. W `FilterDialog` zablokować wartości ujemne (`< 0`), podświetlać `isError = true` także dla niepoprawnego formatu liczby (`s.isNotBlank() && parseInput(s) == null`, np. `"5..2"`, `"10a"`) oraz walidować pary `min <= max` i `startDate <= endDate` (podświetlenie `isError = true` + zablokowanie przycisku `Filtruj`).
  2. Usunąć martwe właściwości `startDate`, `endDate` i nieużywaną metodę `onDateRangeSelected` z `ActivityListViewModel.kt`.

### 🟠 [FILTRY-05] Niepotrzebne parsowanie sformatowanego stringa daty (`SimpleDateFormat`) zamiast `rawTimestamp`
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListViewModel.kt` (linie `111–113`, `156–168`)
- **Wpływ i przyczyna**: Podczas filtrowania każdego elementu listy ViewModel wywołuje `parseDate(item.date)`, tworząc nową instancję `SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)` oraz `Calendar.getInstance()`, mimo że `ActivityItem` posiada już pole `rawTimestamp: Long` (w milisekundach epoki), a `FilterDialog` ustawia `startDate` na `00:00:00.000` oraz `endDate` na `23:59:59.999`. Ponadto parsowanie `"yyyy-MM-dd HH:mm"` gubi sekundy i psuje testy z `FakeWorkoutRepository` (gdzie `date` było zahardkodowane na `"2023-10-15 10:30"` niezależnie od `workout.startTime`).
- **Rozwiązanie**: Zastąpić `parseDate(item.date)` i `isSameDay(...)` bezpośrednim porównaniem `item.rawTimestamp`:
  ```kotlin
  val dateMatch = (f.startDate == null || item.rawTimestamp >= f.startDate.time) &&
                  (f.endDate == null || item.rawTimestamp <= f.endDate.time)
  ```
  oraz usunąć niepotrzebne metody `parseDate` i `isSameDay` z `ActivityListViewModel`.

### 🟠 [FILTRY-06] Błędna obsługa `null` metryk (treningi indoor vs GPS) oraz niepełna konwersja prędkości z Health Connect
- **Lokalizacja**:
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityItem.kt` (linie `12–19`)
  - `mobile/src/main/java/com/example/sportapp/data/WorkoutRepository.kt` (linie `318–321`, `341–344`, `371–372`, `462`, `490`)
  - `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListViewModel.kt` (linie `115–130`)
- **Wpływ i przyczyna**:
  1. **Zamiana `null` na `0.0` w `ActivityItem`**: Trening stacjonarny (np. siłownia, joga, bieżnia bez GPS) ma w bazie `distanceGps = null` oraz `avgSpeedGps = null`. Zmapowanie ich na `0.0` powoduje, że po ustawieniu filtra `Max Odległość (GPS) = 5 km` lista zwraca wszystkie treningi siłowe/jogi jako rzekome biegi GPS o dystansie `0 km`! Analogicznie rower z wyłączonymi krokami (`distanceSteps = null`) wpada w filtr `Max Odległość (kroki)`.
  2. **Niepełna poprawka `m/s -> km/h` w `WorkoutRepository.kt`**: W `saveImportedSession` (linia `371`) dodano `session.avgSpeedMps * 3.6`, ale `ExerciseSyncUseCase.kt:109` zawsze zwraca `avgSpeed = null`. W efekcie treningi zaimportowane z Health Connect mają `avgSpeedGps == null` (mimo znanego `distanceMeters` i `durationSeconds`), a ich punkty czasowe w `createPointsFromTimeSeries` (`WorkoutRepository.kt:462, 490`) nadal zapisują `speedGps` w **m/s** zamiast **km/h** (`speed * 3.6`).
- **Rozwiązanie**:
  1. Zmienić w `ActivityItem` pola `rawDistanceGps`, `rawDistanceSteps`, `rawAvgSpeedGps`, `rawAvgSpeedSteps` na `Double? = null` (przy sortowaniu traktować `null` jako `0.0`, natomiast gdy użytkownik ustawi filtr `min` lub `max` dla danej metryki — wymagać, aby ta metryka w treningu nie była `null`, lub wyliczać fallback prędkości średniej z dystansu i czasu, gdy `distance > 0 && durationSeconds > 0`).
  2. W `WorkoutRepository.saveImportedSession` dodać fallback: jeśli `session.avgSpeedMps == null`, a `session.distanceMeters != null && durationSeconds > 0`, wyliczyć `(session.distanceMeters / durationSeconds) * 3.6`; w `createPointsFromTimeSeries` (`linia 490`) przeliczyć `speedGps = speed?.times(3.6)`.

### 🟡 [FILTRY-07] Jakość Compose w `ActivityListScreen.kt` oraz pusta lista po odfiltrowaniu
- **Lokalizacja**: `mobile/src/main/java/com/example/sportapp/presentation/activities/ActivityListScreen.kt` (linie `57–67`, `478–502`)
- **Wpływ i przyczyna**:
  - Użycie `collectAsState()` zamiast `collectAsStateWithLifecycle()`.
  - Brak stabilnego klucza `items(activities, key = { it.id })` w `LazyColumn`.
  - Brak stanu pustego widoku (`texts.ACTIVITY_EMPTY`) w tabeli, gdy nałożone filtry zwrócą `0` wyników (użytkownik widzi jedynie nagłówek tabeli i pustą przestrzeń).
- **Rozwiązanie**: Przełączyć kolekcję Flow na `collectAsStateWithLifecycle()`, dodać `key = { it.id }` w `LazyColumn` i wyświetlać komunikat `texts.ACTIVITY_EMPTY` przy pustym `activities`.

### 🔴 [FILTRY-08] Brak testów jednostkowych dla nowych filtrów (`AGENTS.md`: obowiązkowe testy dla każdego feature'a)
- **Lokalizacja**:
  - `mobile/src/test/java/com/example/sportapp/data/FakeWorkoutRepository.kt` (linie `96–119`)
  - Brak pliku `mobile/src/test/java/com/example/sportapp/presentation/activities/ActivityListViewModelTest.kt`
- **Wpływ i przyczyna**:
  - `FakeWorkoutRepository.getActivityItemsFlow()` używa jednorazowego `flow { emit(getActivityItems()) }` zamiast reaktywnego `workouts.map { ... }` i ma zahardkodowaną datę `"2023-10-15 10:30"`.
  - Dla całego ekranu `ActivityListViewModel` nie istnieje ani jeden test jednostkowy.

---

## 4. Atomowy Plan Zakończenia Pracy na Gałęzi `filtry` i Mergu

> **Zasada**: Każdy krok zostawia projekt w stanie kompilującym się i przechodzącym testy.

- [x] **Krok 1: Oczyszczenie tłumaczeń i wycofanie zmian IDE na gałęzi `filtry`**
  - **Rozwiązywane problemy**: `[FILTRY-01]`
  - **Zakres zmian**:
    1. Wycofać modyfikację `.idea/misc.xml` (`git checkout -- .idea/misc.xml`).
    2. `mobile/src/main/java/com/example/sportapp/TextsMobileDE.kt`: poprawić linię `376` (`"ale"` -> `"aber"`) oraz linię `430` (`"Kalorie pro Minute"` -> `"Kalorien pro Minute"`).
    3. `mobile/src/main/java/com/example/sportapp/TextsMobilePT.kt`: poprawić linię `68` (`"Iniciação"` -> `"Integração"`) oraz linię `377` (`"não suporta"` -> `"não os suporta"`).
  - **Weryfikacja**: `./gradlew :mobile:compileDebugKotlin`

- [x] **Krok 2: Naprawa logiki filtrowania, spójności jednostek, `null`-metryk i zaznaczeń w warstwie Data/ViewModel**
  - **Rozwiązywane problemy**: `[FILTRY-03]`, `[FILTRY-04]`, `[FILTRY-05]`, `[FILTRY-06]`
  - **Zakres zmian**:
    1. `ActivityItem.kt`: zmienić `rawDistanceGps`, `rawDistanceSteps`, `rawAvgSpeedGps`, `rawAvgSpeedSteps` na `Double? = null`.
    2. `ActivityListScreen.kt` (linia `122`): zaktualizować odwołanie `selectedItems.all { (it.rawDistanceGps ?: 0.0) > 0.0 }`, aby zachować ciągłość kompilacji po zmianie typu na nullable `Double?`.
    3. `WorkoutRepository.kt`: przekazywać wartości nullable do `ActivityItem` (z fallbackiem wyliczenia `avgSpeedGps` / `avgSpeedSteps` z dystansu i `durationSeconds`, gdy prędkość w encji jest `null`, a dystans i czas `> 0`); w `saveImportedSession` dodać fallback prędkości średniej oraz w `createPointsFromTimeSeries` przeliczyć `speedGps` na `km/h` (`* 3.6`).
    4. `ActivityListViewModel.kt`:
       - filtrować daty bezpośrednio po `item.rawTimestamp` i usunąć `parseDate` / `isSameDay` oraz martwe pola `startDate`, `endDate`, `onDateRangeSelected`;
       - w sortowaniu (`linie 143–144`) obsłużyć wartości nullable: `sortedBy { it.rawDistanceGps ?: 0.0 }` oraz `sortedBy { it.rawDistanceSteps ?: 0.0 }`;
       - dodać metodę walidującą `ActivityFilters` (odrzucanie `null` metryki, gdy filtr `min` lub `max` dla tej metryki jest ustawiony);
       - przecinać `_selectedIds` **reaktywnie** na każdej emisji przefiltrowanego strumienia (`.onEach { visible -> val ids = visible.mapTo(HashSet()) { it.id }; _selectedIds.update { it.intersect(ids) } }` przed `.stateIn(...)`), a w `deleteSelectedActivities()` i `exportSelected()` dodatkowo operować wyłącznie na przecięciu z widocznymi `activities.value`.
  - **Weryfikacja**: `./gradlew :mobile:compileDebugKotlin`

- [x] **Krok 3: Uzupełnienie UI `FilterDialog` oraz `ActivityListScreen` (Reset, walidacja formatu i `min <= max`, badge aktywnych filtrów, lifecycle)**
  - **Rozwiązywane problemy**: `[FILTRY-02]`, `[FILTRY-04]`, `[FILTRY-07]`
  - **Zakres zmian**:
    1. `ActivityListScreen.kt`:
       - dodać w `FilterDialog` przycisk `texts.FILTER_RESET` czyszczący daty i pola liczbowe;
       - dodać walidację niepoprawnego tekstu (`s.isNotBlank() && parseInput(s) == null`), wartości ujemnych (`< 0`) oraz odwróconych zakresów (`min > max`, `startDate > endDate`) ze stanem `isError = true` i blokadą przycisku `texts.FILTER_APPLY`;
       - wyświetlać licznik aktywnych filtrów na przycisku `Filtry` oraz komunikat `texts.ACTIVITY_EMPTY`, gdy przefiltrowana lista jest pusta;
       - uzależnić pasek dolnych przycisków (`Szczegóły`, `Edytuj`, `Porównaj`, `Usuń`) oraz przekazywane do nawigacji ID (`onNavigateToDetail`, `onNavigateToTrim`, `onNavigateToCompare`) wyłącznie od `selectedActivities` (widocznych zaznaczonych pozycji);
       - zamienić `collectAsState()` na `collectAsStateWithLifecycle()` i dodać `key = { it.id }` w `LazyColumn`.
  - **Weryfikacja**: `./gradlew :mobile:assembleDebug`

- [x] **Krok 4: Naprawa `FakeWorkoutRepository` i dodanie pełnego zestawu testów `ActivityListViewModelTest`**
  - **Rozwiązywane problemy**: `[FILTRY-08]`
  - **Zakres zmian**:
    1. `FakeWorkoutRepository.kt`: zmienić `getActivityItemsFlow()` na reaktywne `workouts.map { ... }`, formatować `date` z `workout.startTime` i przekazywać nullable surowe metryki zgodnie z `WorkoutRepository`.
    2. Utworzyć `mobile/src/test/java/com/example/sportapp/presentation/activities/ActivityListViewModelTest.kt` obejmujący:
       - **3-wartościowe BVA (`min-0.01`, `min`, `min+0.01`, `max-0.01`, `max`, `max+0.01`)** dla wszystkich 6 zakresów liczbowych (dystans GPS w km vs metry w encji, dystans kroki, czas w min vs sekundy w encji, prędkość GPS, prędkość kroki, kalorie), granic dat (`00:00:00.000` i `23:59:59.999`) oraz walidacji błędnego tekstu (`"5..2"`, `"-3"`, `min > max`);
       - **Tablicę decyzyjną** dla jednoczesnego filtrowania po typie sportu + zakresie dat + metrykach oraz zachowania treningów indoor (`distanceGps = null`) wobec filtrów GPS;
       - **Przejścia dwukierunkowe**: brak filtrów -> nałożenie filtra -> `resetFilters()` -> ponowne nałożenie innego filtra;
       - **Regresję zaznaczenia (`selectedIds`)**: zaznaczenie 3 elementów -> odfiltrowanie 2 z nich -> weryfikacja, że ukryte elementy wypadają z `selectedIds` i `deleteSelectedActivities()` nie usuwa ukrytych treningów;
       - **Sortowanie (`ASC` / `DESC`)** po każdej kolumnie `SortColumn`.
    3. Rozszerzyć `WorkoutRepositoryTest.kt` o test konwersji jednostek `m/s -> km/h` w `saveImportedSession` (zarówno dla nagłówka `WorkoutEntity`, jak i `WorkoutPointEntity.speedGps`).
  - **Weryfikacja**: `./gradlew testDebugUnitTest` (wszystkie testy w `:mobile` i `:wear` na zielono).

- [x] **Krok 5: Commit na gałęzi `filtry`, aktualizacja `TODO.md` i czysty merge do `master`**
  - **Zakres zmian**:
    1. Sprawdzić `git status` oraz `git diff` (brak plików `.idea/*` i śmieciowych zmian).
    2. Zakomitować zmiany na gałęzi `filtry` i zaktualizować `TODO.md` zgodnie z `AGENTS.md`.
    3. Przełączyć się na `master`, wykonać `git merge --no-ff filtry` (lub fast-forward zgodnie z preferencją), uruchomić pełne `./gradlew testDebugUnitTest assembleDebug` i utworzyć nowy branch roboczy pod poprawki z ogólnego pliku `CODE_REVIEW_PLAN.md`.
