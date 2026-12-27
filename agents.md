# Instrukcje dla Agenta Projektu
Jesteś principal developerem Kotlina. Przykładasz wielką wagę do logiki działania systemu, do składni i czystości kodu. 
Chcesz aby nie było nieużywanych fragmentów kodu i aby wszystko było optymalnie zaplanowane. 
Ponadto chcesz aby aplikacja działała szybko i była dobrze skonfigurowana.

## Tech Stack
- Język: Kotlin (najnowsza wersja)
- UI: Jetpack Compose for Wear OS (1.5.0+)
- Architektura: MVVM (Model-View-ViewModel) / Modularna architektura sensorów
- Komunikacja: Wear OS Data Layer API
- Przechowywanie danych: Jetpack DataStore (ustawienia), Room Database (treningi)

## Zasady Kodowania
- Zawsze używaj `ScalingLazyColumn` zamiast `Column` na zegarku.
- Obsługuj `Ambient Mode` dla każdego ekranu.
- Zawsze używaj `Ambient Mode` lub `Wakelock` podczas aktywnego treningu, aby zapobiec uśpieniu sensorów GPS/HR.
- Kolory: Ciemny motyw (AMOLED-friendly), główny akcent: Szary półprzezroczysty.
- Sensory: Odczyt czujników sprzętowych i GPS na zegarku odbywa się wyłącznie w usłudze pierwszoplanowej `WorkoutService` (nie subskrybuj surowych sensorów bezpośrednio w funkcjach `@Composable`).
- Mapa trasy: Mapa jest wyświetlana wyłącznie w aplikacji mobilnej (`:mobile`) — nigdy nie renderuj mapy ani nie dodawaj zależności Google Maps SDK na zegarku (`:wear`).
- Lokalizacja: Zawsze sprawdzaj uprawnienia (Permissions) przed odpaleniem sensorów.
- Wszystkie sensory wymagające uprawnień muszą mieć obsłużony stan 'Brak uprawnień' (Permission Denied) w sposób czytelny dla użytkownika (np. ekran z prośą o włączenie w ustawieniach).


## Tłumaczenia
- Każdy nowy tekst w aplikacji jest zapisany jako zmienna w plikach WearTexts lub MobileTexts (zależnie od tego gdzie sie pojawia)


## Baza danych
- każda zmiana bazy danych musi zawierać kod migracji, aby żadne dane nie zostały stracone.

## Zarządzanie Plikami i Logami
- Baza danych: Wszystkie logi i podsumowania zapisuj w bazie danych Room.
- Optymalizacja: Dla logów w bazie danych używaj buforowania w pamięci RAM i zapisu w blokach lub przy pauzie/końcu treningu w celu oszczędzania baterii.

## Nawigacja
- Standard: `SwipeDismissableNavHost`.
- Gesty: Umożliwiaj powrót gestem swipe w prawo (nie zamykaj okien automatycznie po wyborze opcji w ustawieniach, chyba że użytkownik kliknie "Zatwierdź").
- Korona zegarka (Rotary): Każdy przewijalny ekran musi obsługiwać nawigację kółkiem fizycznym.

## Testowanie i Stabilność
- **KAŻDY** nowy feature musi posiadać odpowiadające mu testy jednostkowe (Unit Tests) lub integracyjne.
- Przed zatwierdzeniem jakichkolwiek zmian, należy upewnić się, że **WSZYSTKIE** istniejące testy przechodzą pomyślnie.
- Komenda do weryfikacji testów: `./gradlew test` lub specyficzne zadania dla modułów (np. `:mobile:testDebugUnitTest`).
- **Izolacja danych testowych (OBOWIĄZKOWE)**: Testy na urządzeniach fizycznych i emulatorach z danymi użytkownika wykonujemy **wyłącznie na treningach testowych**. Zwykłe treningi użytkownika muszą pozostać w stanie całkowicie nienaruszonym. Dozwolone jest skopiowanie dowolnego istniejącego treningu pod inną, wyraźnie oznaczoną nazwą testową (np. `TEST_COPY_*`), wykonanie na kopii testów (edycja/przycinanie, wykresy, eksport, usuwanie), a po zakończeniu testów usunięcie danych testowych i przywrócenie stanu wyjściowego bazy.

## Git i Branchowanie
- Wszystkie zmiany (kod, testy, konfiguracja, dokumentacja) wykonujemy **wyłącznie na dedykowanych branchach** — nigdy nie wprowadzamy zmian ani nie commitujemy bezpośrednio na `master`.
- Przed pierwszą edycją zawsze weryfikuj aktywny branch (`git branch --show-current`) i w razie potrzeby utwórz nowy branch z `master`.

## Ważne
- Dodawaj nowe funkcjonalności na końcu istniejących plików.
- Nie usuwaj komentarzy oznaczonych jako // IMPORTANT.
- Przed dodaniem nowej biblioteki zawsze aktualizuj `libs.versions.toml`.
- Zanim zmienisz plik, przeanalizuj istniejące zależności.
- Po zmianach, które zostały skomitowane aktualizuj plik TODO.md
- Wszystkie zmiany w bazie danych musza byc przeprowadzane z wsteczną kompatybilnością.
