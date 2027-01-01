# Lista Funkcjonalności do Zakodowania - SportApp

## 1. Integracja z sensorami (Wear OS)
- [x] **Odczytywanie wartości z czytników**:
    - [x] Tętno (Heart Rate) w czasie rzeczywistym.
    - [x] Licznik kroków (Step Counter).
    - [x] Obliczanie odległości na podstawie kroków i GPS.
    - [x] Wyliczanie spalonych kalorii (Modele: Keytel, MET, HRR).
    - [x] Śledzenie trasy (GPS Location tracking).
- [ ] **Sensory i Precyzja**:
    - [x] **Wprowadzenie Foreground Service**: Przeniesienie logiki sesji z UI do usługi w tle (zapobieganie ubijaniu treningu).
    - [x] **Centralny PermissionManager**: Ujednolicona obsługa uprawnień przed startem aktywności (`WorkoutPermissionManager` + ekran braku uprawnień na Wear i baner lokalizacji na Mobile).
    - [x] **Filtracja sygnałów**: Implementacja filtrów (np. Moving Average) dla danych tętna.
    - [x] **Przegląd sensorów**: Sprawdzono i dodano obsługę SpO2 oraz ciśnienia atmosferycznego (barometru).
    - [x] **Hybrydowa kalibracja wysokości**: GPS offset dla barometru w celu stabilizacji wysokości startowej.
    - [x] **Niejednoznaczne zapisywanie zmian wysokości (zawyżone przewyższenia)**: Wdrożono Etap 1 z [ELEVATION_AND_PHONE_WORKOUT_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/ELEVATION_AND_PHONE_WORKOUT_PLAN.md) (deterministyczny `ElevationProcessor`, przebudowany `AltitudeManager` z MSL/WGS84 i fallbackiem GPS, ujednolicenie wszystkich 4 ścieżek obliczeń oraz automatyczna jednorazowa migracja historycznych treningów z kopią zapasową, weryfikacją spójności i rollbackiem w `:mobile` i `:wear`; otwarty pozostał wyłącznie checkpoint empiryczny po 4 tygodniach ~`2027-01-27`).
- [x] **Własne dyscypliny**: 
    - [x] Możliwość dodawania własnych rodzajów sportu z wyborem aktywnych czujników, ich widoczności i zapisu.
    - [x] Zarządzanie kolejnością dyscyplin na liście (Mobile & Wear).

## 2. Zarządzanie danymi i plikami
- [x] **Zapis konfiguracji aplikacji**:
    - [x] Automatyczne zapisywanie i wczytywanie ustawień (mapa, zegar, dane zdrowotne).
- [x] **Konfiguracja aktywności (XML)**:
    - [x] Stworzenie parsera XML dla układu sensorów.
- [ ] **Optymalizacja i Architektura danych**:
    - [x] **Refaktoryzacja IWorkoutRepository**: Ujednolicona obsługa uprawnień przed startem aktywności.
    - [x] **Przechowywanie danych**: Pełna migracja na bazę danych Room.
    - [x] **Asynchroniczny zapis (IO)**: Przeniesienie operacji dyskowych w `WorkoutLogger` na `Dispatchers.IO`.
    - [x] **Migracja na bazę danych (Room)**: Wdrożenie bazy danych Room (`AppDatabase`, `WorkoutDao`) dla efektywnego zarządzania danymi sesji.
    - [x] **Refaktoring Tętna**: Usunięcie kolumny `avgBpm` z tabeli `workouts` i zastąpienie jej dynamicznym obliczaniem średniej z `workout_points`.
    - [x] **Zarządzanie aktywnościami**: Dodanie opcji trwałego usuwania aktywności z historii.
    - [x] **Zaokrąglanie danych**: Upewnienie się, że wszystkie pola liczbowe w tabeli `workouts` mają zaokrąglenie do 2 miejsc po przecinku.
- [x] **Globalne Stałe**: Dodano plik `AppConstants.kt` ze zmiennymi, gdzie are definie z całej aplikacji (np. czułość kółka).
- [x] **Logowanie treningów**: Rejestracja parametrów co sekundę do bazy danych (metry, zaokrąglone) zgodnie z flagami zapisu.
- [x] **Podsumowanie zbiorcze**: Dopisywanie wyników do bazy danych po zakończeniu treningu.

## 3. Komunikacja międzyurządzeniowa
- [x] **Aplikacja na telefon (Mobile App)**:
    - [x] Stworzenie szkieletu interfejsu (Material 3).
    - [x] Synchronizacja `Wearable Data Layer API` (treningi, definicje sportów, ustawienia statystyk).
    - [x] Wyświetlanie statystyk i listy aktywności.
- [ ] **Analiza danych (Mobile)**:
    - [ ] **Szczegóły aktywności (Ekran ActivityDetailScreen)**:
        - [x] Wykresy (bpm, kroki, prędkość, wysokość itd.) z markerami.
        - [x] Interaktywna mapa trasy z odcinkami (Laps).
        - [x] Personalizacja widoku (wybór i kolejność wykresów/mapy).
        - [x] Wybór koloru śladu na mapie.
        - [x] **Wykresy per aktywność**: Rozszerzenie opcji aktywności o możliwość definiowania widocznych wykresów dla konkretnego sportu.
        - [x] **Widgety per aktywność**: Możliwość wyboru i ustawienia kolejności kafelków podsumowania niezależnie dla każdego sportu.
        - [x] **Rozbudowa metryk sesji**: Dodanie Max HR, Max Speed, średniego tempa, przewyższeń i kadencji.
        - [x] **Pełna synchronizacja wykresów**: Wszystkie kolumny z `workout_points` are teraz poprawnie mapowane i wyświetlane na wykresach.
        - [x] **Najlepsze tempo na km (Best Split)**: Automatyczne wykrywanie najszybszego odcinka 1km.
        - [x] **Wykres 'Średnia długość kroku w czasie'**: Nowa wizualizacja techniki biegu (z logiką fail-safe, wygładzaniem i ograniczeniem osi Y).
        - [x] **Optymalizacja wykresów**: Implementacja próbkowania (LTTB z zachowaniem ekstremów) do max 500 punktów oraz decymacji polilinii GPS.
        - [x] **Przerób wykres 'kroki na min'**: Optymalizacja i czytelność wykresu kadencji (wdrożono wygładzanie).
        - [x] **Weryfikacja obliczeń**: Sprawdzenie poprawności wyliczania `avgPace` oraz `avgStepLength`.
        - [x] **Opcja przycinania treningu**: Możliwanie usunięcia niechcianych fragmentów na początku lub końcu sesji.
        - [x] **Aktualizacja statystyk po przycięciu**: Nowe wartości are przeliczane i odświeżane w czasie rzeczywistym na liście.
        - [x] **Wygładzanie wykresów z zachowaniem surowej wartości w tooltipie**: Wdrożono `ChartSeriesProcessor` + `RawValueChartEntry` (trailing SMA-5 dla metryk chwilowych, brak podwójnego wygładzania w `SessionRepository`, zachowanie surowego pomiaru przez LTTB i animacje Vico, zawsze obie wartości w kolorach serii na ekranie porównania) — szczegóły w [ELEVATION_AND_PHONE_WORKOUT_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/ELEVATION_AND_PHONE_WORKOUT_PLAN.md).
        - [x] **Blokada poziomego przesuwania wykresów w widoku domyślnym**: Wdrożono w `CommonChartSection` na wszystkich 3 ekranach (`ActivityDetailScreen`, `ActivityCompareScreen`, `OverallStatsScreen`) wraz z uwzględnieniem `fontScale`, obsługą `pinch-to-zoom > 1x` oraz poprawnym renderowaniem i resetem po obrocie ekranu Portrait/Landscape — szczegóły w [ELEVATION_AND_PHONE_WORKOUT_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/ELEVATION_AND_PHONE_WORKOUT_PLAN.md).
        - [x] **Zakotwiczenie ikonki mety (flagi) na mapie dokładnie pod nóżką masztu (`:mobile`)**: Wdrożono wspólny `MapMarkerHelper` na wszystkich 5 mapach (`ActivityDetailScreen.kt`: `MapCard`, `FullScreenMap`; `ActivityCompareScreen.kt`: `CompareMap`, `FullScreenCompareMap`, `MapSmall`) — proporcjonalne skalowanie `459:621` w `dp` (`38.dp` / `30.dp`) z `raw.recycle()`, subtelny jasny obrys kontrastowy na ciemną mapę (bez dolnego odstępu), dokładny `anchor` pod środkiem podstawy nóżki (`u = (pad + scaledW * 33.5/459) / totalW`, `v = 1.0f`) oraz `rememberSyncedMarkerState` aktualizujący markery po przycięciu trasy.
    - [x] **Analiza stref tętna**: Podział treningu na strefy (Z1-Z5), wizualizacja kołowa i tabela na ekranie szczegółów.
    - [x] **Naprawa danych w widgetach**: Statystyki na ekranie głównym i ogólnych statystykach are teraz poprawnie wyliczane i wyświetlane.
    - [x] Filtrowanie statystyk ogólnych (Ekran OverallStatsScreen).
    - [x] **Naprawa filtrów**: Poprawa działania filtrów na liście aktywności (ActivityList) - zaimplementowano reaktywne filtrowanie po typie i dacie.
    - [x] **Zaawansowane filtry zakresowe (`FilterDialog`)**: Filtrowanie listy aktywności po zakresach dat, dystansu (GPS/kroki), czasu trwania, średniej prędkości (GPS/kroki) i spalonych kalorii wraz z walidacją, przyciskiem resetu i obsługą treningów indoor.
- [x] **Ustawienia i Personalizacja (Mobile)**:
    - [x] Konfiguracja widgetów na ekranie głównym (wybór, kolejność).
    - [x] Wybór okresu raportowania (dziś, tydzień, m-c, rok).
    - [x] **Zdalna konfiguracja zegarka**: Możliwość ustawienia pól statystyk i okresu dla zegarka z poziomu aplikacji mobilnej.
    - [x] **Poprawa Layoutu**: Przesunięcie tytułów ekranów opcji w dół (aby nie chowały się za kamerką).
    - [x] **Nawigacja**: Dodanie przycisku powrotu w TopAppBar na ekranach opcji i definie aktywności.
    - [x] **Odświeżenie UI**: Zmiana wyglądu tabel/list (dodano paski przewijania) oraz wdrożenie sliderów do regulacji parametrów.
    - [x] **Branding**: Dodanie oficjalnego logo aplikacji (wewnątrz apki oraz ikony systemowe Adaptive Icons).
    - [x] **System Wsparcia (Support Tiers)**: Implementacja 6 poziomów wsparcia z integracją Google Play Billing API.
    - [x] **Personalizacja Ikon**: Możliwość zmiany ikony aplikacji (IconManager) odblokowywana przez progi wsparcia.
    - [x] **Wielojęzyczność**: Pełne wsparcie dla języków: Polski, Angielski, Niemiecki, Francuski, Hiszpański, Włoski i Portugalski.
    - [x] **Polityka konfliktów Health Connect**: Dodanie ustawienia `ConflictResolutionPolicy` dla synchronizacji danych.
    - [ ] **Więcej widgetów**: Dodanie dodatkowych typów widgetów do wyboru w ustawieniach strony głównej.

## 4. Funkcje Wear OS (Zegarek)
- [x] **Statystyki na zegarku**:
    - [x] Dynamiczne wyświetlanie widgetów (dystans, kcal, kroki, przewyższenia itp.) zgodnie z ustawieniami z telefonu.
    - [x] Obsługa różnych okresów raportowania synchronizowanych z Mobile.
- [ ] **Optymalizacja UI**:
    - [x] **Responsywność korony zegarka**: Zwiększenie czułości kółka przy przewijaniu długich list treningowych.
    - [x] **Dynamiczny układ treningu**: Mapa wyświetlana na końcu listy czujników (płynne przewijanie).
    - [x] **Obsługa Ambient Mode**: Implementacja trybu oszczędzania energii dla ekranów treningowych.
    - [x] **Centrowanie mapy**: Automatyczne odświeżanie mapy tak, aby kropka pozycji była zawsze w centrum.

## 5. Chmura i Bezpieczeństwo
- [ ] **Integracja z Google**:
    - [ ] Dodanie logowania przez konto Google.
    - [ ] **Integracja z Google Drive**: Zapis historii aktywności i podsumowań w chmurze (backup/sync).
    - [x] **Health Connect**: Synchronizacja danych treningowych z Google Health Connect.
    - [x] **Integracja ze Strava**: Automatyczny i ręczny eksport aktywności do serwisu Strava.

### Ustawienia i Personalizacja (Mobile)
- [x] Implementacja dynamicznego Dark Mode (Material 3)
    - [x] Zarządzanie motywem in `MobileSettingsManager` (DataStore)
    - [x] Definicja palet `lightColorScheme` i `darkColorScheme` (AMOLED-friendly)
    - [x] Reaktywność UI na zmianę motywu (`collectAsStateWithLifecycle`)
    - [x] Dostosowanie wykresów trendów i szczegółów aktywności (Vico Charts)
    - [x] Dodanie opcji wyboru motywu in `SettingsScreen`
- [x] Implementacja Google Maps Dark Mode (MapStyleOptions)
- [ ] Widgety na ekranie głównym (Glance)
- [ ] Personalizacja jednostek (Metric/Imperial)
- [x] Ikonki partnerów (mrf, emeref) dostosowane do Dark Mode

## 6. Jakość i Testy
- [x] **Unit testy**:
    - [x] Testy logiki biznesowej (Kalkulatory, Repozytoria, ViewModele).
    - [x] **Testy edycji treningu**: Weryfikacja logiki przycinania i przeliczania statystyk in `ActivityTrimViewModel`.
    - [x] **Testy filtrowania i sortowania aktywności**: Testy brzegowe BVA, tablicy decyzyjnej i ochrony zaznaczeń w `ActivityListViewModelTest` oraz konwersji jednostek HC w `WorkoutRepositoryTest`.
- [ ] **Testy komponentów UI**:
    - [x] Weryfikacja wyświetlania wykresów i filtrowania (OverallStats).
    - [ ] **Testy ekranu szczegółów**: Weryfikacja interakcji z wykresami i mapą.
- [x] **Testy stabilności**:
    - [x] **Sprawdź działanie aplikacji na 'pauzie'**: Weryfikacja poprawnego wstrzymywania i wznawiania zliczania danych (kroki, dystans, czas, kadencja, kalorie) w `WorkoutSensorActivationTest`.

### Statystyki i Wykresy
- [x] Wykresy trendów in `OverallStatsScreen` (Vico)
- [x] Wykresy tętna i strefy in `ActivityDetailScreen`
- [x] **Porównywanie dwóch aktywności na jednym wykresie** (ActivityCompareScreen)
- [x] **Eksport i Import danych (GPX)**:
    - [x] Eksport aktywności do formatu GPX z danymi HR i kadencji.
    - [x] Pakowanie wielu plików do ZIP przy eksporcie zbiorczym.
    - [x] **Import plików GPX**: Pełne przeliczanie statystyk, mapowanie punktów i generowanie okrążeń.
    - [x] **Walidacja duplikatów**: System wykrywania powtarzających się sesji przy imporcie.
    - [x] **Personalizacja kalorii**: Wyliczanie spalania na podstawie tętna i profilu zdrowotnego użytkownika (HRR).


### Aktywność na komórce
Co ma się dziać:
- Na ekranie głownym jest znak plus
- klikniecie go przenosi na ekran 'Start' z lista dostepnych aktywnosci
- Odpalenie sportu bedzie pokazywać widgety (te same które sa juz zdefiniowane dla aktywnosci i pokazywane przy odpalaniu aktywnosci z poziomu wear)
- Jeśli jest na aktywnosci dostepna 'Mapa' to mapa ma się odpalać jako podstawowy ekran.
- pod mapa wyswietlac sie beda dwa pierwsze widgety, pozostałe widgety (jeśli jakies sa) to beda wyswietlac sie na kolejnej stronie
- Przy krawedzi ekranu mamy przycisk hamburger menu, ktory wysuwac bedzie boczne menu gdzie mozemy 'zakonczyc trening', 'zapauzowac trening', 'ustawic ekran komorki na niegasnacy'. 'ustawic ekran na przechodzacy w mode ambientu, gdzie pokazuja sie tylko szesc premierowych widgetow
- Jesli aplikacja jest odpalona z komorki to chhce aby tetno bylo pobierane z zegarka,
- Wszystkie pozostale dane byly pobierane z komórki (chyba ze komorka nie ma takiego czujnika, wtedy z zegarka)
- chce aby wszystko zapisywalo sie w bazie na komorce i synchronizowalo pozniej z zegarkiem
- chce aby na zegarku pokazywalo sie info, jakby zaczal sie trening i wskazywaly sie wszystkie zbierane dane.
- chce aby dalo sie wystartowac na komorce bez podpietego zegarka (i aby taka aktywnosc sie dobrze zapisala, tylko w takim wypadku bez czujnikow ktore sa tylko w zegarku)
- Dodatkowo chcę aby dało się wybrać na mapie cel, który bedzie zaznaczony na mapie na komorce razem z trasa do przebycia.
- [ ] **Główne funkcje śledzenia**:
  - [x] Przycisk "+" na ekranie głównym otwierający ekran startowy.
  - [x] Ekran "Start" z listą zdefiniowanych sportów.
  - [x] Pobieranie tętna z zegarka podczas treningu na telefonie.
  - [x] Pobieranie pozostałych danych (GPS, kroki) z telefonu (fallback na zegarek).
  - [x] Mapa jako główny ekran, jeśli sport ją obsługuje.
  - [x] Wyświetlanie dwóch pierwszych widgetów pod mapą (obecnie do 4 na nakładce mapy).
  - [x] Boczny pasek (Hamburger) z opcjami: Zakończ, Pauza, Ekran zawsze włączony, Tryb Ambient (`ModalNavigationDrawer` w `LiveTrackingScreen`, brak duplikacji Pauza/Stop w `TopAppBar`, `gesturesEnabled` bez konfliktu z mapą/wykresami/blokadą, 7 języków `MobileTexts`).
  - [x] Synchronizacja statusu treningu na zegarek (info o trwającym treningu).
  - [x] Możliwość startu bez zegarka (wykorzystanie tylko czujników telefonu). Wdrożono w Etapie 2 wg [ELEVATION_AND_PHONE_WORKOUT_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/ELEVATION_AND_PHONE_WORKOUT_PLAN.md) (przełącznik `Zegarek | Telefon`, `PhoneWorkoutService` + `PhoneWorkoutSessionController`, sensory telefonu z degradacją, wykresy i mapa live bez pigułki HR, crash recovery oraz synchronizacja podsumowań `:mobile -> :wear` z inwariantem anty-pętlowym).
  - [ ] Wybór celu na mapie i estymacja czasu dotarcia.
- [ ] po wybtraniu aktywnosci powinien odpalic sie ekran z mapa i widgetami, ale nie wystartowac aktywnosci.
  - Na tym ekranie powinny byc przeniesione przyciski: na poczatku widoczny zielony 'start' jak sie go kliknie to wyswietla sie duzy 'stop' na srodku i mniejsze 'pauza' i 'zablokuj' po bokacz
  - Przyciski powinny byc widoczne na dole jesli jest mapa to miedzy mapa a widgetami, jesli sa same widgety to pod widgetami
  - Przycisk stop przenosi na ekran podsumowania aktywnosci z wynikami stworzonymi na logice takiej samej jak mamy na zegarku w podsumowaniu tam
  - [x] Przycisk 'zablokuj' blokuje dotyk na ekranie, aby nie kliknelo sie przypadkiem.
  - [x] po kliknieciu 'zablokuj' pojawia sie przycisk 'odblokuj' w jego miejscu, pozostale przyciski sa wyszarzone.
  - [x] klikniecie 'odblokuj' odblokowuje pozostale przyciski i aplikacje.
  - [x] Podczas zablokowania ciagle widac zmiany na mapie i w widgetach.
- [x] Ekran mapy sie ma generowac tylko tam gdzie mapa wystepuje, a nie w kazdym.
- [x] Przycisk '+/-' na mapie pozwala przyblizac i oddalac, nie ma automatycznego powrotu. Zostawiamy zblizenie wybrane przez uzytkownika.
- [x] Jak sie przesunie mape w jakikolwiek sposob to pojawia sie przycisk aktualizacji lokalizacji na lokalna.
- [x] Po kliknieciu w aktualizacje lokalizacji wracamy do wyswietlania obecnej lokalizacji i wracamy do automatycznego odswiezanai lokalizacji aby zawsze byc w centrum mapy (do momentu fizycznego przesuniecia oczywiscie).
- [x] Jak wejdziemy w tryb ambient to wyswietlamy w tym trybie do momentu odznaczenia w opcjach.
- [x] tryb ambient ma w opcjach miec checkbox pokazujacy czy jest wlaczony czy nie.
- [x] Dane ze sportu maja sie zapisywac w bazie.
- [x] Upewnic se ze puls jest sczytywany.
- [ ] Wybór celu na mapie z pokazywaniem czasu dojazdu.
- [x] **Wykresy na żywo podczas aktywności (tylko `:mobile`)**: MVP Opcja 1A wdrożona i zweryfikowana na Pixel 10 + Pixel Watch 4 (przełącznik w `TopAppBar.actions` + warunkowy `HorizontalPager`, tabela Room v27 `live_metric_samples`, `LttbDownsampler` max 200 pkt, statyczne strefy HR Z0–Z5, filtr `Kluczowe | Wszystkie`, 7 języków `MobileTexts`, flaga `feature.live_charts.enabled`; opcjonalny backfill `/live_metrics_backfill` z `:wear` pozostaje jako Faza 2 w `ARCHITECTURE_PLAN.md`).


## PRIORYTETY
1. ~~**Aktywność na komórce**~~ - ZREALIZOWANE w Etapie 2 wg [ELEVATION_AND_PHONE_WORKOUT_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/ELEVATION_AND_PHONE_WORKOUT_PLAN.md) (przełącznik `Zegarek | Telefon`, `PhoneWorkoutService`, sensory telefonu, synchronizacja podsumowań `:mobile -> :wear` oraz wykresy na żywo).
2. **Sprawdź działanie aplikacji na 'pauzie'** - PRIORYTET: WYSOKI - Dokładna weryfikacja zliczania danych (kroki/dystans) podczas wstrzymania treningu.
3. **Integracja z Google Drive** - PRIORYTET: ŚREDNI - Backup danych w chmurze (historyczne treningi i ustawienia).
4. ~~**Optymalizacja wykresów (LTTB)**~~ - ZREALIZOWANE w Sekcji 5 audytu (LTTB do 500 pkt + iteracyjny Douglas-Peucker + `O(N)` Best 1km).
5. **Widgety na ekranie głównym (Glance)** - PRIORYTET: NISKI - Dodanie wsparcia dla widgetów systemowych Androida.
6. ~~**Poprawa zliczania przewyższeń (zmiany wysokości)**~~ - ZREALIZOWANE w Etapie 1 wg [ELEVATION_AND_PHONE_WORKOUT_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/ELEVATION_AND_PHONE_WORKOUT_PLAN.md) (do empirycznego przeglądu po 4 tygodniach ~`2027-01-27`).
7. ~~**Przesunięcie ikonki mety (flagi) na mapie dokładnie pod nóżkę masztu (`:mobile`)**~~ - ZREALIZOWANE (`MapMarkerHelper` na wszystkich 5 mapach w `ActivityDetailScreen` i `ActivityCompareScreen`).

### ZREALIZOWANE PRIORYTETY
- [x] **Najlepsze tempo na km (Best Split)** - Automatyczne wykrywanie najszybszego odcinka 1km w sesji.
- [x] **Integracja z Health Connect / Strava** - Synchronizacja danych z ekosystemem Google i serwisem Strava.
- [x] **Bezpieczeństwo P0, higiena sekretów i czyszczenie repozytorium (Sekcja 1 audytu)** - Usunięcie sekretów z kodu źródłowego, wyłączenie logowania `BODY` w Release, szyfrowanie AES-GCM `StravaStorage`, walidacja OAuth CSRF `state`, zawężenie `FileProvider` z sanityzacją nazw plików, limity i transakcyjność importu `.SAE`/`.GPX`, naprawa wygasania subskrypcji Play Billing, rozdzielenie `versionCode` (`10001`/`20001`) oraz usunięcie martwych plików i zależności Maps z `:wear`.
- [x] **System 12 Feature Flag i wygaszenie Strava API (Sekcja 2 audytu)** - Plik konfiguracyjny `feature-flags.properties` z obsługą lokalnych nadpisań w `local.properties`, pełne wygaszenie Stravy (`feature.strava.enabled=false`) we wszystkich 8 punktach styku, podpięcie pozostałych 11 flag w `:mobile` i `:wear` (w tym bezpieczny powrót do `.DefaultAlias` i flaga `billing_test_unlock`) oraz testy jednostkowe i UI Compose.
- [x] **Niezawodność danych, indeksy Room, odporność na koniec baterii i protokół synchronizacji z ACK (Sekcja 3 audytu)** - Dodano indeksy `@Index` z migracjami Room (`wear 24 -> 25`, `mobile 25 -> 26`), skrócono checkpoint treningu do `15 s`, poprawiono `batteryReceiver` (`5%` checkpoint, `<= 3%` kontrolowany zapis końcowy), wdrożono `OrphanedWorkoutRecoveryManager` z 30-minutowym oknem wznowienia pauzy, strumieniowanie JSON (`JsonWriter`/`JsonReader` + `Asset.createFromFd`), dwufazowy protokół `/workout_sync_ack`, nie-kaskadowy upsert zachowujący `workout_laps` oraz wykrywanie węzłów przez `CapabilityClient`.
- [x] **Poprawność logiki treningowej, importów, eksportów i stanu startowego (Sekcja 4 audytu)** - Pełne przeliczanie prędkości, tempa, `bestPace1km`, kadencji, długości kroku i `workout_laps` w `trimWorkout`, obsługa czasu `>= 24h` w `LapManager`, wielowątkowy `DateTimeFormatter`, atomowa migracja historii i ustawień przy zmianie nazwy sportu, oficjalne API `exerciseRouteResult` + `ExerciseRouteRequestContract` dla tras GPS z Health Connect, spersonalizowane kalorie w `GpxImporter`, rzeczywisty profil `HealthData` w `FitExporter`, udostępnienie sportów bez GPS w `+` na `HomeScreen`, przycisk resetu dat w `OverallStatsScreen` oraz testy wielokrotnej pauzy `ACTIVE -> PAUSED -> ACTIVE`.
- [x] **Wydajność, bateria zegarka, Live Tracking na żądanie, LTTB i wirtualizacja UI (Sekcja 5 audytu)** - Selektywna aktywacja sensorów HR/kroków/barometru/GPS (z kalibracją barometru wyłączającą GPS po pierwszym fixie i trybem `PAUSED_KEEP_WARM` 15 s / off po 3 min), wyłączenie ciągłego 1 Hz `DataClient` na rzecz przejść stanu + subskrypcji `MessageClient` (`/subscribe_live`, `/live_metrics` co 3 s, jednorazowy `/live_trace_backfill`, zdalne `Pauza/Wznów` i `Zakończ`), `HorizontalPager` (4 widgety/strona pod mapą 75%), `LttbDownsampler` (max 500 pkt z zachowaniem ekstremów + iteracyjny Douglas-Peucker), okno przesuwne `O(N)` dla Best 1km, odpięcie `workout_laps` od `combine`, generowanie tylko włączonych wykresów, `MarkerVisibilityChangeListener` Vico, `LazyColumn` w `OverallStatsScreen` i `HomeScreen` oraz zapytanie agregujące SQL `PeriodStatsAggregate` w `WorkoutDao`.
- [x] **Obsługa uprawnień, ergonomia Wear OS i minifikacja R8 Release (Sekcja 6 audytu)** - `WorkoutPermissionManager` + `PermissionDeniedScreen` na Wear OS i nieblokujący baner lokalizacji na Mobile (z przekierowaniem do ustawień i opcją kontynuacji bez sensora), `ScalingLazyColumn` na `WorkoutReadyScreen`, spójne `wearRotaryScroll` (`AppConstants.ROTARY_SENSITIVITY`) i `LocalIsAmbient` na ekranach zegarka, opis `MAP` wyłącznie dla telefonu w `WorkoutDefinitionEditScreen`, pełna lokalizacja `WorkoutService`, `WorkoutTileService` i `StatisticsScreen`, rzeczywisty licznik treningów z 7 dni w `MainComplicationService`, adnotacje `@Keep`/`@SerializedName`, kompletne `proguard-rules.pro` oraz `isMinifyEnabled = true` + `isShrinkResources = true` w `release` obu modułów (`GsonSerializationRoundTripTest`, `WearPermissionDeniedUiTest`).
- [x] **Strategia testów i końcowa regresja Release (Sekcja 7 audytu)** - Publikacja `TEST_STRATEGY.md` z macierzą pokrycia `B1–B7`, wynikami finalnego przebiegu (**132 / 132** testów zielonych: `98` `:mobile`, `34` `:wear`), potwierdzeniem `assembleDebug` + `assembleRelease` (R8: `mobile` `11,51 MB`, `wear` `8,87 MB`) i checklistą sprzętową `T1–T4`.
- [x] **Naprawa eksportu `FileProvider` (`[BUG-09]`, Krok 7.2)** - Zmiana błędnej nazwy metadanych `android.support.FILE_PATHS` na `android.support.FILE_PROVIDER_PATHS` w `mobile/src/main/AndroidManifest.xml`, dodanie `ClipData.newRawUri` w `Intent.ACTION_SEND` (`ActivityListScreen`, `ActivityDetailScreen`) oraz test regresyjny Robolectric `FileProviderExportTest`.
- [x] **Dwukierunkowa synchronizacja cyklu życia treningu (Plan A)** - Emisja `isFinished = true` i `finishedAvgBpm` w `WorkoutData`, jednorazowe przejście do `WorkoutSummaryScreen` w `WorkoutSession` (także po zdalnym STOP z telefonu lub 3% baterii), idempotentne `ACTION_PAUSE`/`ACTION_RESUME` z jawnym payloadem `"PAUSE"`/`"RESUME"`, `await` na publikacji `/workout_data` + `MessageClient` `status = "FINISHED"`, wskaźnik pauzy na `DynamicWorkoutScreen` i `ActiveWorkoutCard`, pauzowanie/wznawianie GPS w `LiveTrackingService` oraz wybór najświeższego `/workout_data` (**136 / 136** testów zielonych: `100` `:mobile`, `36` `:wear`).
- [x] **Wykresy na żywo podczas aktywności — MVP Opcja 1A (`:mobile`)** - Zrealizowano na branchu `feat/live-tracking-charts` (`1f2ee94`): tabela Room v27 `live_metric_samples` (`MIGRATION_26_27`, złożony klucz `(sessionStartTime, elapsedBucket)`), flaga `feature.live_charts.enabled`, `LiveMetricParser`, `LiveChartCatalog`, `LiveChartSeriesBuilder` (3 s kubełki + SMA + LTTB max 200 pkt), `LiveChartsSection` (2 widoczne karty, statyczne pasy HR Z0–Z5, `diffAnimationSpec = null`, `minNonZeroMax = 4f`), ikona w `TopAppBar.actions` z `formattedDuration` w podtytule i warunkowym `HorizontalPager`, 7 języków `MobileTexts`, poprawki po `diff-reviewer` (`DIFF-01`–`DIFF-11`), **190 / 190** testów zielonych (`151` `:mobile`, `39` `:wear`), `lint` `errors=0` oraz weryfikacja sprzętowa na Pixel 10 + Pixel Watch 4 (w tym upgrade zegarka do `0.1.0` / `20001`).
- [x] **Naprawa zawyżonych przewyższeń (Etap 1, `fix/elevation-accuracy` + `feat/auto-elevation-migration`)** - Deterministyczny `ElevationProcessor` w `:wear` i `:mobile` (Median(5) + warmup 3 próbek + clamp prędkości pionowej + czasowa EMA + kierunkowa histereza `3.0 m`/`5.0 m` + bramkowanie postoju z 10 s re-anchorem), przebudowany `AltitudeManager` (kalibracja z 3 fixów GPS `<= 15 m`, spójność MSL/WGS84, fallback 5 fixów, kompensacja dryftu `<= 0.02 m`, mediana(5) ciśnienia, tryb GPS-only), ujednolicenie `WorkoutService`, `WorkoutLogger`, `WorkoutMath`, `OrphanedWorkoutRecoveryManager`, `SessionRepository`, `GpxImporter` i `WorkoutRepository.trimWorkout`, oraz automatyczna jednorazowa migracja historycznych treningów (`ElevationMigrationManager` + `WearElevationMigrationManager` z kopią zapasową, weryfikacją spójności po zapisie, rollbackiem i raportem nieprzeliczonych aktywności w 7 językach `MobileTexts`). Oczekuje na empiryczny przegląd po 4 tygodniach (~`2027-01-27`).
- [x] **Trening bezpośrednio z telefonu bez zegarka + synchronizacja podsumowań `:mobile -> :wear` (Etap 2, `feat/phone-only-workout`)** - Flaga `feature.phone_workout.enabled`, uprawnienia Android 14/15 (`ACTIVITY_RECOGNITION`, `FOREGROUND_SERVICE_HEALTH`, `WAKE_LOCK`) z dynamiczną maską FGS (`resolveForegroundServiceType`), `PhoneSensorCapabilityResolver`, współdzielony `PhoneCalorieEstimator` (MET z korektą prędkości i 20 s okna kadencji na postoju), `PhoneWorkoutLogger` (1 Hz + `ElevationProcessor` + 3 s kubełki `live_metric_samples`), `PhoneWorkoutService` + `PhoneWorkoutSessionController` (pauza/wznowienie z wyrejestrowaniem sensorów, atomowa finalizacja Room + `LapManager`, crash recovery), dedykowana kolejka synchronizacji podsumowań `:mobile -> :wear` (`MobileWorkoutSummarySyncManager` -> `/mobile_workout_summaries/<startTime>` -> `WearSyncService` + `upsertMobileSummaryWorkout` z inwariantem anty-pętlowym `isSynced=true, isFinished=true`), przełącznik `Zegarek | Telefon` w `HomeScreen`, ukrycie HR na mapie i wykresach live w trybie telefonu oraz pełne tłumaczenia w 7 językach `MobileTexts` (**247 / 247** testów zielonych: `181` `:mobile`, `66` `:wear`).
- [x] **Usprawnienia wykresów `:mobile` (`feat/chart-smoothing-scroll-lock`)** - Wspólny `ChartSeriesProcessor` + `RawValueChartEntry` (trailing SMA-5 dla metryk chwilowych, usunięcie podwójnego wygładzania z `SessionRepository`, zachowanie surowej wartości w tooltipie także po downsamplingu LTTB i w animacjach Vico), wyrównana wspólna siatka X + dwukolorowy tooltip zawsze prezentujący obie porównywane wartości (`--` dla brakującej próbki) w `ActivityCompareScreen`, blokada przesuwania prawo-lewo w widoku domyślnym `1x` z odblokowaniem po `pinch-to-zoom` na wszystkich 3 ekranach (`ActivityDetailScreen`, `ActivityCompareScreen`, `OverallStatsScreen`, odporna na `fontScale` i `addExtremeLabelPadding`), obsługa obrotu ekranu Portrait/Landscape (`key(orientation, maxWidth, effectiveSteps)` + responsywna wysokość + `rememberSaveable`), testy jednostkowe i Compose UI oraz weryfikacja na Pixel 10.
- [x] **Tryb „Sport halowy”, fallback barometru bez GPS i jednorazowa migracja historyczna v2 (`feat/indoor-elevation-barometer-fallback`)** - Dodano flagę `isIndoor` w `WorkoutDefinition` i snapshot w `WorkoutEntity` (`:mobile` Room `27 -> 28`, `:wear` Room `25 -> 26`, synchronizacja Wear ↔ Mobile odporna na rolling upgrade `0.6.0 <-> 0.7.0`, `.SAE`, `PhoneActiveSessionStore`), checkbox `Sport halowy` w `WorkoutDefinitionEditScreen` z auto-podpowiedzią wg `BaseType` oraz odpięciem automatycznego wymuszania `map` w 7 językach `MobileTexts`, dedykowany profil halowy barometru w `ElevationProcessor` (`Median(3)`, `EMA τ = 1.0 s`, histereza `1.5 m`, `+3.0 / -6.0 m/s`, `stationaryGating = false`, naprawa `inferSourceFromPoints` przy braku kolumny `pressure` bez dotykania outdoor `3.0 m` ani GPS-only `5.0 m`), tryb względnego barometru bez fixu GPS w `AltitudeManager` (start od `0.0 m`, early-return blokujący skoki i dryft GPS, brak wymogu `ACCESS_FINE_LOCATION`, ochrona `-0 m` oraz blokada wycieku wysokości GPS przy `isIndoor && !hasBarometer`) i jednorazową bezpieczną migrację historycznych treningów halowych v2 (`ElevationMigrationManager` + `WearElevationMigrationManager` z filtrem `onlyIndoor` przed backupem i rollbackiem 1:1) — szczegóły w [INDOOR_ELEVATION_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/INDOOR_ELEVATION_PLAN.md) (`284 / 284` testy jednostkowe: `207` `:mobile`, `77` `:wear`).
- [x] **Poprawka markera mety na mapach oraz boczny pasek Hamburger z trybem Ambient w `LiveTrackingScreen` (`feat/map-finish-flag-and-live-drawer`)** - Wspólny `MapMarkerHelper` (proporcjonalne skalowanie `finish_flag.png` w `dp`, jasny obrys kontrastowy, dokładny `anchor` pod środkiem podstawy nóżki oraz `rememberSyncedMarkerState` na wszystkich 5 mapach `ActivityDetailScreen` i `ActivityCompareScreen`), `ModalNavigationDrawer` w `LiveTrackingScreen` z akcjami `Pauza/Wznów`, `Zakończ`, checkboxami `Ekran zawsze włączony` (`FLAG_KEEP_SCREEN_ON`) i `Tryb Ambient` (AMOLED czarny ekran z maks. 6 głównymi widgetami, bez duplikacji Pauza/Stop w `TopAppBar`, 7 języków `MobileTexts`) oraz usunięcie nieaktualnego celu 60-sekundowego śladu z `TODO.md`.
