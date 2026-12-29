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
- **Izolacja danych testowych (OBOWIĄZKOWE)**: Testy na urządzeniach fizycznych i emulatorach z danymi użytkownika wykonujemy **wyłącznie na danych testowych** (treningi `TEST_*`, tymczasowe definicje aktywności `TEST_*` / `Tmp*`). Zwykłe treningi, definicje aktywności i ustawienia użytkownika muszą pozostać w stanie całkowicie nienaruszonym. Dozwolone jest skopiowanie dowolnego istniejącego treningu pod inną, wyraźnie oznaczoną nazwą testową (np. `TEST_COPY_*`), wykonanie na kopii testów (edycja/przycinanie, wykresy, eksport, usuwanie), a po zakończeniu testów usunięcie **wszystkich** danych testowych (treningów, definicji aktywności, próbek `live_metric_samples`, tymczasowych zmian ustawień/uprawnień/baterii). **Obowiązkowa bramka DB (`before == after`)**: przed testami fizycznymi wykonaj `.\scripts\verify_device_baseline.ps1 -Mode Snapshot`, a po sprzątaniu uruchom `.\scripts\verify_device_baseline.ps1 -Mode Verify` (lub `-Mode CleanCheck`) i upewnij się, że kończy się kodem `0` na **obu** urządzeniach (telefon i zegarek) — nigdy nie polegaj wyłącznie na sprawdzeniu widoku UI.

## Git i Branchowanie
- Wszystkie zmiany (kod, testy, konfiguracja, dokumentacja) wykonujemy **wyłącznie na dedykowanych branchach** — nigdy nie wprowadzamy zmian ani nie commitujemy bezpośrednio na `master`.
- Przed pierwszą edycją zawsze weryfikuj aktywny branch (`git branch --show-current`) i w razie potrzeby utwórz nowy branch z `master`.

## Wersjonowanie, Changelog i Dystrybucja Instalatorów
- **Semantic Versioning (`MAJOR.MINOR.PATCH`)**: wersję aplikacji definiuje `APP_VERSION_NAME` w `gradle.properties` (wersja bazowa: `0.1.0`):
  - `PATCH` (`0.1.x`): poprawki błędów, tłumaczeń (L10N) i drobne usprawnienia bez łamania kompatybilności.
  - `MINOR` (`0.x.0`): nowe funkcje wstecznie kompatybilne.
  - `MAJOR` (`x.0.0`): zmiany łamiące kompatybilność lub pierwsze pełne wydanie `1.0.0`.
- **Monotoniczny `APP_BASE_VERSION_CODE`**: przy każdym podbiciu `APP_VERSION_NAME` zwiększ `APP_BASE_VERSION_CODE` w `gradle.properties` o `+1` (zakres `1..9999`, nigdy nie zmniejszaj; `:mobile = 10000 + base`, `:wear = 20000 + base`).
- **Obowiązkowy `CHANGELOG.md`**: każda zmiana wchodząca do wydania musi być dopisana w `CHANGELOG.md` (format *Keep a Changelog*: `Dodano` / `Zmieniono` / `Naprawiono` / `Bezpieczeństwo`) przed wygenerowaniem instalatorów.
- **Lokalny eksport instalatorów (poza Git)**: po podbiciu wersji uruchom `.\gradlew.bat exportAllInstallers` (zapisuje pliki `SportApp_<Release/Debug>_<Numer_Wersji>_<Mobile/Wear>.apk` w ignorowanym przez Git folderze `/releases/`). Klucz podpisujący `Release` (`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) przechowuj wyłącznie poza repozytorium Git i konfiguruj przez `local.properties` lub zmienne środowiskowe.
- **Archiwizacja na Dysku Google i czyszczenie `/releases/`**: po wygenerowaniu instalatorów dla nowej wersji i (jeśli fizyczne urządzenia są podłączone) ich instalacji przez `adb -s <serial> install -r` wgraj wszystkie 4 APK do folderu `SportApp_Wersje` (`https://drive.google.com/drive/u/0/folders/1HiPCWmVEVaLY5Zkw2bVAEylJ7Wdr7SHR`, ID: `1HiPCWmVEVaLY5Zkw2bVAEylJ7Wdr7SHR`) poleceniem: `gdrive mutate upload <plik> --mime-type "application/vnd.android.package-archive" --parent 1HiPCWmVEVaLY5Zkw2bVAEylJ7Wdr7SHR`. Po zweryfikowaniu obecności wszystkich 4 plików na Dysku Google poleceniem `gdrive readonly ls 1HiPCWmVEVaLY5Zkw2bVAEylJ7Wdr7SHR` **usuń lokalne pliki `.apk` z folderu `/releases/`** — kopie instalatorów przechowujemy wyłącznie na zdalnym Dysku Google.
- **Automatyczne wydanie po każdym mergu do `master` (bez pytania)**: po każdym zmergowaniu zmian (kod/funkcje/poprawki) do `master` zawsze automatycznie wypuszczaj kolejną wersję SemVer na dedykowanym branchu `release/<wersja>` + PR z zielonym CI do `master`: (1) podbij `APP_VERSION_NAME` (`PATCH` dla poprawek / `MINOR` dla nowych funkcji / `MAJOR` dla zmian łamiących) i `APP_BASE_VERSION_CODE` o `+1`, zaktualizuj `CHANGELOG.md`, uruchom testy i `.\gradlew.bat exportAllInstallers`; (2) jeśli fizyczne urządzenia są podłączone, zaktualizuj je przez `adb -s <serial> install -r`; (3) wgraj wszystkie 4 APK do `SportApp_Wersje` na Dysku Google i zweryfikuj upload (`gdrive readonly ls`); (4) usuń lokalne pliki `.apk` z `/releases/` (nie uruchamiaj kolejnego wydania rekurencyjnie po mergu brancha `release/*` ani po czysto dokumentacyjnych/planistycznych PR-ach `docs/*` bez zmian w kodzie/zasobach/konfiguracji budowania aplikacji).

## Ważne
- Dodawaj nowe funkcjonalności na końcu istniejących plików.
- Nie usuwaj komentarzy oznaczonych jako // IMPORTANT.
- Przed dodaniem nowej biblioteki zawsze aktualizuj `libs.versions.toml`.
- Zanim zmienisz plik, przeanalizuj istniejące zależności.
- Po zmianach, które zostały skomitowane aktualizuj plik TODO.md
- Wszystkie zmiany w bazie danych musza byc przeprowadzane z wsteczną kompatybilnością.
