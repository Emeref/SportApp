# Raport Testów Fizycznych (Pixel 10 + Pixel Watch 4) — SportApp

**Data**: 2026-12-25  
**Commit / Branch**: `96424e5` (`master`, merge `poprawki-audyt`)  
**Wersja aplikacji**: `1.0.0` (`:mobile` `versionCode=10001`, `:wear` `versionCode=20001`, `minSdk=30`, `targetSdk=35`, build `debug`)

## 1. Środowisko i ochrona danych

| Urządzenie | Serial ADB (Wi-Fi) | System / API | Ekran | Bateria przed → po |
| :--- | :--- | :--- | :--- | :--- |
| **Pixel 10** (`frankel`) | `adb-56201FDCR00DHS-j7FE9t._adb-tls-connect._tcp` | Android 17 (API 37) | `1080×2424`, 420 dpi | `30%` (ładowanie bezprzewodowe) → `43%+` |
| **Pixel Watch 4** (`kenari_btwifi`) | `adb-5C041WRBNW40YW-bTZrQo._adb-tls-connect._tcp` | Wear OS / API 37 | `480×480`, 320 dpi | `52%` (rozładowywanie) → `45%` (po `battery reset`) |

### Stan baz danych (kopie zapasowe + weryfikacja przed/po)
- Kopie zapasowe wykonane przed instalacją i testami (poza repozytorium, zawierają dane użytkownika):
  - `backup_phone.tar` (`70 480 384 B`) — [katalog dowodów](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/)
  - `backup_watch.tar` (`72 679 936 B`)
- **Stan początkowy (baseline)**:
  - Telefon: `155` treningów (`max startTime = 1798193857981`, `0` niedokończonych, `65` z `isSynced = 0`)
  - Zegarek: `339` treningów (`max startTime = 1798193857981`, `0` niedokończonych, `0` z `isSynced = 0`)
- **Stan przed usunięciem testów (pre-X5)** — utworzono dokładnie 5 krótkich treningów halowych (`Rozciąganie `, bez GPS), wszystkie `isFinished = 1` i `isSynced = 1` na obu urządzeniach:
  - `490` (`startTime=1798212565796`, `113 s`) — X1–X3
  - `491` (`startTime=1798212750439`, `607 s`) — X4, R5, R6
  - `492` (`startTime=1798213512579`, `29 s`) — R1
  - `493` (`startTime=1798213620452`, `24 s`) — R2
  - `494` (`startTime=1798213759705`, `13 s`) — R3
- **Stan końcowy (po rundzie 1 i rundzie 2 / Blokach A–D)**:
  - Telefon: **`155`** treningów (`max startTime = 1798193857981`), **`10`** oryginalnych definicji sportów (`0` wierszy testowych, `0` `Tmp*`)
  - Zegarek: **`339`** treningów (`max startTime = 1798193857981`), **`10`** oryginalnych definicji sportów (`0` wierszy testowych, `0` `Tmp*`)
- **Zasady bezpieczeństwa**: użyto wyłącznie `adb -s <serial> install -r` (bez `uninstall`, `pm clear`, `installDebug`, `connectedAndroidTest`). Uprawnienia lokalizacji na obu urządzeniach przywrócone (`ACCESS_FINE_LOCATION` i `ACCESS_COARSE_LOCATION` = `granted=true` dla `user 0`). Zegarek: `Ekran = Zawsze włączony`, język `Polski`, bateria zresetowana (`status: 3`, `level: 38`). Telefon: język `Polski`.

---

## 2. Podsumowanie wyników

- **Runda 1 (M1–M2, W1–W2, X1–X5, R1–R6, I1)**: **14 PASS**, **1 FAIL** (`I1` — `espresso-core:3.6.1` na API 37).
- **Runda 2 (Bloki A–D z `TEST_STRATEGY.md` §4)**:
  - **A1 (`T3.4` + `T3.1 GPS`)**: **PASS**
  - **A2 (`T4.1` telefon)**: **FAIL** — krytyczny błąd **`BUG-6`** (pętla crashy `LiveTrackingService.kt:69` `SecurityException`)
  - **A3 (`T3.6` zegarek, 3 min pauzy GPS)**: **PASS (częściowo)** — wyłączenie GPS po 3 min potwierdzone w logach; dokładność fixu w terenie do sprawdzenia ręcznego
  - **B (`T4.2` Ambient + korona)**: **PASS** (wyjaśnia wcześniejsze `OBS-1`)
  - **C (`T4.3` `EN`/`DE`)**: **PASS (częściowo)** — UI telefonu i zegarka OK; aktywne powiadomienie EN, kafelek/komplikacja i pozostałe języki do pełnego audytu L10N
  - **D (`T2.4` zmiana nazwy sportu)**: **PASS** z uwagą **`BUG-7`** (reset `sortOrder`/`displayOrder`/`isDefault` przy edycji)
- **Plan napraw i audytu L10N**: [FIX_AND_L10N_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/FIX_AND_L10N_PLAN.md)
- **Stan istniejących testów fizycznych przed sesją**: w repozytorium był tylko jeden nieaktualny (niekompilujący się) test instrumentalny [OverallStatsScreenTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/androidTest/java/com/example/sportapp/presentation/stats/OverallStatsScreenTest.kt) oraz brak katalogu `wear/src/androidTest/`. Checklista `T1–T4` w [TEST_STRATEGY.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/TEST_STRATEGY.md) była w całości niezaznaczona.

---

## 3. Szczegółowa tabela testów

| ID | Mapowanie | Scenariusz / kluczowe komendy | Oczekiwany wynik | Faktyczny wynik | Status | Dowody |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **M1** | Smoke | Launch `:mobile` (`am start -n com.example.sportapp/.MainActivity`), przejście: `HomeScreen` → `ActivityListScreen` → `ActivityDetailScreen` (`Spacer 2026-12-25`, scroll do mapy i wykresu HR) → `OverallStatsScreen` → `Settings` (`Język`, `Health Connect`, `Dane zdrowotne`) → powrót | Wszystkie ekrany ładują się bez crasha/ANR; mapa satelitarna i wykresy HR działają | Wszystkie ekrany wyrenderowane poprawnie; mapa Google Satellite z trasą, wykres stref HR i 7 języków OK; **0 crashy, 0 błędów `sportapp`**. Znaleziono drobne błędy UI/L10N (BUG-3, BUG-4) | **PASS** | [m1_home.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_home.png), [m1_list.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_list.png), [m1_activity_detail.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_activity_detail.png), [m1_activity_detail_scroll2.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_activity_detail_scroll2.png), [m1_overall_stats.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_overall_stats.png), [m1_settings.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_settings.png), [m1_settings_hc.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_settings_hc.png), [m1_settings_health.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_settings_health.png), [m1_settings_lang.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_settings_lang.png), [s2_phone_crash.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/s2_phone_crash.txt) |
| **M2** | B3 | Otwarcie dialogu `Filtry` na `ActivityListScreen` i zamknięcie (`keyevent 4`) | Dialog otwiera się i zamyka czysto bez zmiany danych | Dialog otwarty i zamknięty czysto bez błędu; **błąd layoutu** — dolne przyciski ucięte w połowie i zdublowane `Wyczyść` (BUG-2) | **PASS** *(defekt wizualny BUG-2)* | [m2_filter_dialog.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m2_filter_dialog.png) |
| **W1** | T4.2 (część) | Launch `:wear`, `Sport` → `ChooseSportScreen`, test przewijania swipe i koroną (`input rotaryencoder scroll --axis SCROLL,-5`) | Listy przewijają się gestem i koroną fizyczną | Korona przewinęła `MainMenu` (`y=240→26` przy `-6` i z powrotem przy `+6`) oraz `ChooseSportScreen` (z `Bieżnia/Rower/Siłownia` na `koszenie trawnika/piłka nożna/Kajak/Standardowa aktywność`); swipe działa | **PASS** | [w1_main_menu.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/w1_main_menu.png), [w_after_tap.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/w_after_tap.png), [w1_choose_rotary.json](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/w1_choose_rotary.json) |
| **W2** | UX / Nawigacja | Otwarcie `Statystyki` i `Ustawienia`, powrót gestem swipe-w-prawo (`input swipe 20 240 460 240 300`) | Ekrany otwierają się bez błędu, swipe wraca do `MainMenuScreen` bez czarnego ekranu | `Statystyki` spójne z telefonem (`2`, `1171 kcal`, `4.85 km`); `Ustawienia` pokazują `Dane zdrowotne`, `Ekran: Zawsze włączony`, `Kolor zegara: Biały`; swipe-w-prawo działa czysto; **0 crashy** | **PASS** | [w2_stats_ok.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/w2_stats_ok.png), [w2_settings_ok.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/w2_settings_ok.png), [s3b_watch_crash.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/s3b_watch_crash.txt) |
| **X1** | T3.1 / T3.2-lite | Start halowego `Rozciąganie ` na zegarku → sprawdzenie banera na telefonie po ~15 s → otwarcie `LiveTrackingScreen` → dwa odczyty w odstępie ~7 s | Baner pojawia się na `HomeScreen`, metryki rosną na żywo, brak pustej mapy dla sportu halowego | Baner `Rozciąganie  00:26`, FAB zmienił się na `Śledź aktywność`; `LiveTrackingScreen`: `00:47 / 71 bpm / 2 kcal` → `00:57 / 69 bpm / 3 kcal`; brak pustej mapy | **PASS** | [x1_w_ready.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x1_w_ready.png), [x1_w_running.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x1_w_running.png), [x1_p_home_banner.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x1_p_home_banner.png), [x1_p_live_t0.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x1_p_live_t0.png) |
| **X2** | T3.5 | Zdalna pauza (`Wstrzymaj`) i wznowienie (`Wznów`) z `LiveTrackingScreen` na telefonie | Zegarek przechodzi w `PAUZA` i wznawia w ciągu ~5 s | Pauza: telefon `Pauza` + `01:18`, zegarek `PAUZA` + `01:18`. Wznowienie: telefon `01:28`, zegarek `01:24` / `5 kcal` | **PASS** | [x2_w_paused.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x2_w_paused.png), [x2_p_paused.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x2_p_paused.png) |
| **X3** | T3.5 / B5 | Zdalne zakończenie (`Zakończ trening` → dialog `Zakończ`) z telefonu | Zegarek pokazuje `PODSUMOWANIE`, trening zapisuje się na telefonie i oznacza `isSynced=1` dopiero po `/workout_sync_ack` | Logi dowodzą dwufazowego ACK: `Uploaded workout ID 490... awaiting ACK` → `WearWorkoutSyncWorker: Synced workout 'Rozciąganie ' (localId=490, wearId=490)` → `Confirmed ACK and marked synced: wearId=490` (zarówno MessageClient `/workout_sync_ack`, jak i DataItem `/workout_sync_ack/490`). Uwaga: BUG-5 | **PASS** | [x3_w_stopped.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x3_w_stopped.png), [x3_p_after_stop.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x3_p_after_stop.png), [x1_x3_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x1_x3_watch_log.txt), [x1_x3_phone_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x1_x3_phone_log.txt) |
| **X4** | T3.1 / B1 / B6 | Start halowego `Rozciąganie ` z menu `+` na telefonie → stop z panelu `WorkoutControls` na zegarku (podczas zablokowanego telefonu po R5) | Zegarek startuje zdalnie; po stopie na zegarku trening synchronizuje się w tle i otrzymuje ACK | Start z `+` natychmiast uruchomił zegarek (`00:06`, `68 bpm`). Stop `id=491` (`10:07`, `67 BPM`) zsynchronizował się mimo zablokowanego Pixel 10 (`localId=491`) i dostał podwójny ACK. Uwaga: BUG-5 | **PASS** | [x4_w_controls.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x4_w_controls.png), [x4_w_stopped.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x4_w_stopped.png), [x4b_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x4b_watch_log.txt), [x4b_phone_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x4b_phone_log.txt) |
| **X5** | T2.3 | Usunięcie dokładnie 5 treningów testowych (`490–494`) w UI telefonu (`ActivityListScreen` → zaznaczenie 5 checkboxów → `Usuń` → potwierdzenie) | Treningi znikają z obu baz (`phone=155`, `watch=339`, `max startTime=1798193857981`) | Dialog potwierdził `(5)`; telefon wysłał `/delete_workout` + tombstone DataLayer; zegarek usunął wszystkie 5 wpisów. Bazy końcowe: **telefon `155|1798193857981`**, **zegarek `339|1798193857981`** | **PASS** | [x5_p_selected.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x5_p_selected.png), [x5_p_confirm.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x5_p_confirm.png), [x5_p_after_delete.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x5_p_after_delete.png), [x5_phone_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x5_phone_log.txt), [x5_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x5_watch_log.txt) |
| **R1** | T1.1 | Trening halowy `492`, 38 s pracy (checkpointy co 15 s) → `am force-stop` → ponowne uruchomienie | `OrphanedWorkoutRecoveryManager` finalizuje i synchronizuje trening | 2 checkpointy (`16:45:27`, `16:45:42`); po restarcie: `OrphanedRecovery: Finalized orphaned workout id=492, points=29, duration=29s`, wysłany i podwójnie ACKed (`isSynced=1`), UI otworzył czysto `MainMenuScreen` | **PASS** | [r1_w_recovered.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r1_w_recovered.png), [r1_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r1_watch_log.txt) |
| **R2** | T1.2 | Trening `493`, 20 s → Pauza (`00:24`) → `am force-stop` → restart → sprawdzenie dialogu → swipe-w-prawo → restart i `Zakończ` | Dialog *Wstrzymany trening* (`Wznów`/`Zakończ`), swipe zamyka bez czarnego ekranu, `Zakończ` finalizuje i synchronizuje | Dialog wyświetlony poprawnie; swipe-w-prawo wrócił czysto do `MainMenuScreen`; ponowne `Zakończ`: `Finalized orphaned workout id=493, points=24, duration=24s` + podwójny ACK | **PASS** | [r2_w_dialog.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r2_w_dialog.png), [r2_w_after_swipe.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r2_w_after_swipe.png), [r2_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r2_watch_log.txt) |
| **R3** | T1.3 | Trening `494`: `dumpsys battery unplug; set status 3; set level 5` → `set level 3` → `dumpsys battery reset` | Checkpoint przy `5%`, bezpieczny stop i sync przy `3%`, bateria przywrócona | `5%`: `Low battery checkpoint save triggered at 5% battery` (`isFinal=false`). `3%`: `Critical battery (3%) without charger — stopping workout safely` (`isFinal=true`), `PODSUMOWANIE 00:13 / 70 BPM`, podwójny ACK. Reset baterii potwierdzony (`level=47, status=3`) | **PASS** | [r3_w_stopped.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r3_w_stopped.png), [r3_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r3_watch_log.txt) |
| **R4** | T4.1 | `pm revoke` `ACCESS_FINE_LOCATION` i `ACCESS_COARSE_LOCATION` na zegarku → GPS `Rower` + **Start** → halowa `Bieżnia` → `pm grant` obu | GPS pokazuje `PermissionDeniedScreen` z 3 akcjami; sport halowy działa bez bloku; uprawnienia przywrócone | Po kliknięciu **Start** na `Rower`: `Brak uprawnień` / `Wymagane dla czujników: GPS` + `Nadaj uprawnienia`, `Ustawienia`, `Kontynuuj bez`. `Bieżnia` otworzyła `WorkoutReadyScreen` bez błędu. Oba uprawnienia przywrócone (`granted=true`) | **PASS** | [r4b_w_denied_top.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r4b_w_denied_top.png), [r4b_w_denied_bot.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r4b_w_denied_bot.png), [r4_w_indoor_ok.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r4_w_indoor_ok.png) |
| **R5** | T3.3 | Wyłączenie ekranu telefonu (`keyevent 26`) podczas `LiveTrackingScreen`, oczekiwanie `70 s` | Zegarek przestaje wysyłać `/live_metrics` (`<= 60 s`) | Telefon wysłał `/unsubscribe_live` natychmiast (odebrane `16:33:40.164`); **0** pakietów `/live_metrics` przez 70 s; checkpointy `session 491 saved (isFinal=false)` dokładnie co 15 s (`16:33:46`, `16:34:01`, `16:34:16`, `16:34:31`, `16:34:46`) | **PASS** | [r5_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r5_watch_log.txt) |
| **R6** | T4.2 (część) | `KEYCODE_SLEEP` na zegarku w trakcie treningu `491` → 10 s → screenshot w `Dozing` → `KEYCODE_WAKEUP` | Trening działa nieprzerwanie; ekran przechodzi w Ambient Mode | Trening nieprzerwany (`00:41/70 bpm/2 kcal` → `00:45/71 bpm/3 kcal`). **Obserwacja**: screenshot w `Dozing` zachował jasny czerwony/biały styl zamiast przyciemnionego Ambient UI (OBS-1) | **PASS** *(OBS-1)* | [r6_w_ambient.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/r6_w_ambient.png) |
| **I1** | `androidTest` | Aktualizacja `OverallStatsScreenTest.kt` → `:mobile:assembleDebugAndroidTest` → `am instrument` na Pixel 10 → `uninstall com.example.sportapp.test` | Kompilacja i `OK (4 tests)` | Kompilacja i build **PASS** (`BUILD SUCCESSFUL`). Na **Pixel 10 (API 37)** wszystkie 4 testy padły w inicjalizacji **Espresso 3.6.1**: `NoSuchMethodException: android.hardware.input.InputManager.getInstance []` (BUG-1). Pakiet testowy usunięty | **FAIL** *(BUG-1, API 37)* | [s6_instrument.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/s6_instrument.txt) |
| **A1** | T3.4 / T3.1 GPS | Start GPS `Rower` z menu `+` na telefonie → weryfikacja `LiveTrackingService` i proporcji mapy + swipe `HorizontalPager` | FGS `LOCATION` aktywny, mapa ~75%, paginacja >4 widgetów | `LiveTrackingService` aktywny (`id=1001`, `types=0x8` `LOCATION`), mapa ~76%, strona 1: 4 widgety (`Spalone kalorie`, `Prędkość`, `Wysokość`, `Dystans`), strona 2: 3 widgety (`Kalorie na minutę`, `Suma podejść`, `Suma zejść`) + kropki stron. Uwaga: `OBS-3` | **PASS** *(OBS-3)* | [t34_p_map_page1.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t34_p_map_page1.png), [t34_p_map_page2.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t34_p_map_page2.png), [t31_p_gps_service.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t31_p_gps_service.txt) |
| **A2** | T4.1 (telefon) | `pm revoke` lokalizacji na Pixel 10 w trakcie aktywnego `Rower` → ponowne otwarcie aplikacji → `pm grant` w `finally` | Czytelny baner braku lokalizacji bez crasha | **Pętla crashy** (`Aplikacja SportApp wciąż przestaje działać`): `SecurityException` w `LiveTrackingService.kt:69` + `START_STICKY` (`:100`) — **`BUG-6`**. Uprawnienia przywrócone (`granted=true`) | **FAIL** *(BUG-6, KRYTYCZNY)* | [t41_p_perm_denied.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t41_p_perm_denied.png) |
| **A3** | T3.6 (zegarek) | Pauza `Rower` na zegarku o `17:19:04` → oczekiwanie `190 s` → wznowienie `5 s` → stop i sync | Wyłączenie aktualizacji GPS po `3 min` i czyste wznowienie | O `17:22:03.303` zalogowano `Long pause — removing location updates to save battery`; wznowienie i stop `id=495` + podwójny ACK OK. Dokładność fixu w terenie: ręcznie | **PASS** *(część indoor)* | [t36_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t36_watch_log.txt) |
| **B** | T4.2 (Ambient + Rotary) | Korona w `Ustawienia` i `PODSUMOWANIE`; zmiana `Ekran` → `Ambient` → trening halowy → `KEYCODE_SLEEP` → przywrócenie `Zawsze włączony` | Monochromatyczne `AmbientWorkoutUI` i przewijanie koroną | Korona działa na `Ustawienia` i `PODSUMOWANIE`; `AmbientWorkoutUI` renderuje czysty biało-czarny widok AMOLED (aktualizuje się po `KEYCODE_SLEEP`: `00:06→00:14`); `Ekran` przywrócony na `Zawsze włączony` | **PASS** | [t42_w_ambient_ui.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t42_w_ambient_ui.png), [t42_w_ambient_sleep.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t42_w_ambient_sleep.png), [t42_w_restored.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t42_w_restored.png) |
| **C** | T4.3 (`EN`/`DE`) | Zmiana języka na `English` i `Deutsch` na telefonie i niezależnie na zegarku (`SettingsScreen.kt:88–91`), powrót do `Polski` | Poprawne etykiety na obu urządzeniach | Telefon: `PL→EN→DE→PL` OK (`Language`/`Sprache`/`Język`). Zegarek: `PL→EN` (`Sport/Statistics/Settings`) `→DE` (`Sport/Statistiken/Einstellungen`) `→PL` OK. Aktywne powiadomienie EN nie zostało złapane w `dumpsys` | **PASS** *(częściowo)* | [t43_cw_en_menu.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t43_cw_en_menu.png), [t43_cw_de_menu.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t43_cw_de_menu.png), [plfix_verify.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/plfix_verify.png) |
| **D** | T2.4 | Utworzenie `TmpTestSport` → trening 12 s na zegarku → zmiana nazwy na `TmpSportRenamed` → weryfikacja listy, filtra i zegarka → pełny cleanup (`4` treningi + definicja) | Spójna migracja nazwy i powrót do baseline | Historia i filtr na telefonie pokazują `TmpSportRenamed`, zegarek zsynchronizował `TmpSportRenamed`; po cleanup bazy równe baseline (`155/10`, `339/10`). Wykryto reset kolejności sportu (`BUG-7`) | **PASS** *(BUG-7)* | [t24_p_before_rename.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t24_p_before_rename.png), [t24_p_after_rename.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t24_p_after_rename.png), [t24_p_filter_renamed.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t24_p_filter_renamed.png), [t24_w_renamed.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t24_w_renamed.png) |

---

## 4. Znalezione błędy i obserwacje

### BUG-6 — Pętla crashy `LiveTrackingService` po cofnięciu uprawnień lokalizacji (KRYTYCZNY / P1)
- **Objaw**: Po cofnięciu `ACCESS_FINE_LOCATION` i `ACCESS_COARSE_LOCATION` na `Pixel 10` w trakcie aktywnego treningu GPS (`Rower`) aplikacja wpada w powtarzający się crash (`"Aplikacja SportApp wciąż przestaje działać"`).
- **Wyjątek**: `java.lang.SecurityException: Starting FGS with type location ... targetSDK=35 requires permissions: all of the permissions [android.permission.FOREGROUND_SERVICE_LOCATION] and any of the permissions [android.permission.ACCESS_COARSE_LOCATION, android.permission.ACCESS_FINE_LOCATION]` (`LiveTrackingService.onStartCommand`, `LiveTrackingService.kt:69`).
- **Przyczyna**: [LiveTrackingService.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/livetracking/LiveTrackingService.kt#L63-L101) bezwarunkowo wywołuje `startForeground(..., FOREGROUND_SERVICE_TYPE_LOCATION)` bez sprawdzenia uprawnień oraz zwraca `START_STICKY` (`:100`), przez co Android restartuje usługę z `intent == null` w pętli. (`LiveTrackingViewModel.kt:196` sprawdza uprawnienia tylko przy starcie.)
- **Dowód**: [t41_p_perm_denied.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t41_p_perm_denied.png).

### BUG-7 — Reset `sortOrder`, `displayOrder` i `isDefault` przy edycji definicji sportu (ŚREDNI / Logika)
- **Objaw**: Po zmianie nazwy sportu (`TmpTestSport` → `TmpSportRenamed`) sport przeskoczył z końca listy na pozycję `1` tuż pod `Bieżnia` ([t24_w_renamed.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t24_w_renamed.png)).
- **Przyczyna**: [WorkoutDefinitionEditScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/presentation/definitions/WorkoutDefinitionEditScreen.kt#L73-L80) tworzy nowy obiekt `WorkoutDefinition(...)` bez zachowania `sortOrder`, `displayOrder` i `isDefault` istniejącej definicji.

### BUG-1 — Bloker testów instrumentalnych na Android 17 (API 37) (WYSOKA / Test Infra)
- **Objaw**: Wszystkie 4 testy w [OverallStatsScreenTest.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/androidTest/java/com/example/sportapp/presentation/stats/OverallStatsScreenTest.kt) padają w `Espresso.onIdle()` podczas inicjalizacji `InputManagerEventInjectionStrategy`.
- **Wyjątek**: `java.lang.NoSuchMethodException: android.hardware.input.InputManager.getInstance []` (`androidx.test.espresso.base.InputManagerEventInjectionStrategy.initialize:60`).
- **Przyczyna**: [libs.versions.toml](file:///c:/Users/konra/AndroidStudioProjects/SportApp/gradle/libs.versions.toml#L7) przypina `espressoCore = "3.6.1"`, niekompatybilne z API 37 (Android 17).
- **Dowód**: [s6_instrument.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/s6_instrument.txt).
- **Rekomendacja**: zaktualizować `espresso-core` (i `androidx.test.*`) do wersji wspierającej API 37 lub uruchamiać testy instrumentalne na emulatorze `Medium_Phone_API_36`.

### BUG-2 — Ucięte przyciski dolne i zdublowane `Wyczyść` w dialogu `Filtry` (ŚREDNIA / UI)
- **Objaw**: W oknie `Filtry` na `ActivityListScreen` dolny pasek przycisków (`Wyczyść`, `Anuluj`, `Filtruj`) jest pionowo ucięty w połowie; przycisk `Wyczyść` pojawia się dwukrotnie (prawy górny róg oraz lewy dolny róg).
- **Dowód**: [m2_filter_dialog.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m2_filter_dialog.png).
- **Repro**: `HomeScreen` → `Szczegóły treningu` → `Filtry`.

### BUG-3 — Literówki i nieprzetłumaczone angielskie stringi w `TextsMobilePL.kt` (NISKA / L10N)
- [TextsMobilePL.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/TextsMobilePL.kt#L175): `ACTIVITY_DATE = "Date"` → powinno być `"Data"` (widoczne w nagłówku tabeli na [m1_list.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_list.png)).
- [TextsMobilePL.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/TextsMobilePL.kt#L147): `HEALTH_AGE = "Awiek"` → powinno być `"Wiek"` (widoczne na [m1_settings_health.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_settings_health.png)).
- [TextsMobilePL.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/mobile/src/main/java/com/example/sportapp/TextsMobilePL.kt#L54): `SETTINGS_WIDGETS_HOME_DESC = "Wierz i ustal kolejność"` → powinno być `"Wybierz i ustal kolejność"` (widoczne na [m1_settings.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_settings.png)).
- Dodatkowe nieprzetłumaczone klucze EN w `TextsMobilePL.kt` wykryte skanem automatycznym: `SYNC_UNSYNCED_COUNT = "Unsynced records"`, `SYNC_LAST_WORKOUT = "Last workout sync"`, `SYNC_LAST_HEALTH = "Last health sync"`, `SUPPORT_LIFETIME_BUY = "Lifetime"`, `DEF_WIDGET_IN_ACTIVITY = "Widget in activity"` (+ ocena kontekstowa `LIVE_TRACKING_TITLE` i `ACTIVITY_IMPORT_GPX`).
- Pełny plan kontekstowego audytu wszystkich 14 plików (7 języków × `:mobile` i `:wear`): [FIX_AND_L10N_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/FIX_AND_L10N_PLAN.md).

### BUG-4 — Drobne przycięcie i duplikacja etykiet na `:mobile` (NISKA / UI)
- `ActivityListScreen` ([m1_list.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_list.png)): nagłówek kolumny `"Czas trwania"` ucięty przy prawej krawędzi jako `"Czas trwani"`.
- `HealthDataScreen` ([m1_settings_health.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/m1_settings_health.png)): zduplikowany tekst pomocniczy `"Tętno maksymalne"` pod polem o tej samej etykiecie.

### BUG-5 — `/subscribe_live` wysyłane po zakończeniu treningu (NISKA / Protokół)
- **Objaw**: Zegarek odebrał wiadomość `/subscribe_live` ~12 s **po** zatrzymaniu treningu, w obu kierunkach stopu:
  - **X3** (stop z telefonu): stop `16:31:33.871`, `/subscribe_live` odebrane `16:31:45.714` ([x1_x3_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x1_x3_watch_log.txt)).
  - **X4b** (stop z zegarka, telefon zablokowany): stop `16:42:38.003`, `/subscribe_live` odebrane `16:42:50.069` ([x4b_watch_log.txt](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/x4b_watch_log.txt)).
- **Wpływ**: niewielkie zbędne wybudzenie BT/Data Layer po końcu treningu (szczególnie gdy otwarty jest dialog podsumowania na `LiveTrackingScreen`).

### Obserwacje (niebędące blokerami)
- **OBS-1 (Ambient Mode na `:wear` — WYJAŚNIONE)**: W teście **R6** `Ekran` był ustawiony na `Zawsze włączony` (`ScreenBehavior.KEEP_SCREEN_ON`), co zgodnie z [DynamicWorkoutScreen.kt](file:///c:/Users/konra/AndroidStudioProjects/SportApp/wear/src/main/java/com/example/sportapp/presentation/workout/DynamicWorkoutScreen.kt#L105-L109) celowo wyłącza `AmbientWorkoutUI`. W **Bloku B** po przełączeniu na `Ambient` potwierdzono poprawny monochromatyczny widok biało-czarny AMOLED ([t42_w_ambient_ui.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t42_w_ambient_ui.png), [t42_w_ambient_sleep.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t42_w_ambient_sleep.png)).
- **OBS-2 (Baseline `isSynced=0` na telefonie)**: Przed testami baza telefonu miała `65` starszych wierszy z `isSynced=0` (baza zegarka: `339` wierszy, `0` z `isSynced=0`). Testy nie modyfikowały tych rekordów.
- **OBS-3 (Pigułka HR na mapie w Dark Mode)**: Na [t34_p_map_page1.png](file:///C:/Users/konra/.gemini/antigravity/brain/ca2055cd-2c13-4fae-9861-26570bc70778/scratch/device-tests/t34_p_map_page1.png) pływająca pigułka tętna (`69 ♥`) ma jasne białe tło mimo ciemnego motywu.
- **OBS-4 (R4 — moment sprawdzenia uprawnień)**: `PermissionDeniedScreen` pojawia się dopiero po kliknięciu **Start** na sporcie GPS (`WorkoutReadyScreen.kt:148-153`), a nie przy wejściu na ekran gotowości.

---

## 5. Nieprzetestowane (wymagają ręcznego testu użytkownika)

- **T1.4 (Koniec baterii / wyłączenie telefonu)** — wyłączenie Pixel 10 zrywa sesję ADB.
- **T2.1 / T2.2 (Offline sync w trybie samolotowym + zachowanie okrążeń/flag eksportu)** — tryb samolotowy na zegarku zrywa ADB po Wi-Fi.
- **T3.6 (dokładność fixu GPS bez skoku dystansu po 3 min pauzy)** oraz testy GPS/HR w terenie — wyłączenie GPS po 3 min zostało potwierdzone w logach (`A3`).
- **T4.3 (aktywne powiadomienie `WorkoutService` EN, kafelek `WorkoutTileService`, komplikacja tarczy `MainComplicationService`, pozostałe 4 języki)** — UI `EN`/`DE` na telefonie i zegarku zweryfikowane (`Blok C`); pełny audyt 7 języków zaplanowany w [FIX_AND_L10N_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/FIX_AND_L10N_PLAN.md).
- **T4.4 (Smoke test podpisanego APK Release R8)** — brak skonfigurowanego `signingConfigs.release`.

## 6. Rekomendacje na kolejne kroki
Realizacja zatwierdzonego planu [FIX_AND_L10N_PLAN.md](file:///c:/Users/konra/AndroidStudioProjects/SportApp/FIX_AND_L10N_PLAN.md) (priorytet 1: krytyczny `BUG-6` w `LiveTrackingService.kt`, następnie `BUG-7`, `BUG-2`, `BUG-5`, `BUG-4`/`OBS-3`, `BUG-1` oraz pełny kontekstowy audyt 14 plików tłumaczeń).

---

## Runda 3 — Re-testy poprawek Sekcji 1 + `T2.5` (2026-12-26)

**Branch**: `fix/device-audit-and-l10n` (niezcommitowany, `master` nietknięty na `96424e5`)  
**Urządzenia**: `Pixel 10` (API 37, `adb-56201FDCR00DHS-j7FE9t._adb-tls-connect._tcp`) + `Pixel Watch 4` (API 37, `adb-5C041WRBNW40YW-bTZrQo._adb-tls-connect._tcp`)

### Testy automatyczne
- **JVM / Robolectric**: **146 / 146 PASSED** (`:mobile`: 27 zestawów / **110 testów**, 0 błędów; `:wear`: 10 zestawów / **36 testów**, 0 błędów).
  - Nowe/rozszerzone testy: `LiveTrackingServiceTest` (4/4), `WorkoutDefinitionViewModelTest` (2/2), `FilterDialogUiTest` (2/2), `LiveTrackingViewModelTest` (11/11, +regresja `BUG-5`), `WorkoutRepositoryTest` (7/7, +integracyjny `deleteWorkout`).
- **`androidTest` na API 37 (po podbiciu `espressoCore = "3.7.0"` — `BUG-1`)**:
  - `OverallStatsScreenTest` (`Pixel 10` API 37): **`OK (4 tests)`** w `3.726 s` (`com.example.sportapp.test` odinstalowany).
  - `PermissionDeniedScreenTest` (`Pixel Watch 4` API 37, z `setShowWhenLocked` / `setTurnScreenOn` / `FLAG_KEEP_SCREEN_ON`): **`OK (1 test)`** w `8.84 s` (`com.example.sportapp.test` odinstalowany).

### Re-testy fizyczne
- **`BUG-2` (`FilterDialog`) — PASS**: `retest_filter_dialog.png` potwierdza dokładnie `1` przycisk `Wyczyść`, stały nagłówek `Filtry` oraz przypiętą, nieuciętą stopkę (`Wyczyść`, `Anuluj`, `Filtruj`).
- **`BUG-4` (`ActivityList` + `HealthData`) — PASS**: `retest_activity_list_scrolled.png` mieści pełny napis `Czas trwania` (`130.dp`); `retest_health_data.png` pokazuje `Tętno maksymalne` dokładnie `1` raz (duplikat `supportingText` usunięty).
- **`OBS-3` (pigułka HR w Dark Mode) — PASS**: `retest_livetracking_hr_pill.png` pokazuje ciemną półprzezroczystą pigułkę (`0 ♥`) spójną z przyciskami mapy.
- **`BUG-6` / `T4.1` (cofnięcie lokalizacji podczas aktywnego `Rower` na telefonie) — PASS**: `pm revoke` podczas działania `LiveTrackingService` (`isForeground=true`, `id=1001`, `types=0x8`) → **0** `FATAL EXCEPTION`, **0** `SecurityException`, **0** `ForegroundServiceDidNotStartInTimeException`; uprawnienia user 0 przywrócone (`granted=true`); po ponownym uruchomieniu baner `Rower 01:05` działał poprawnie bez pętli crashy.
- **`BUG-5` (`/subscribe_live` po STOP) — PASS**: logcat zegarka:
  - `09:22:57.738` `/stop_activity`
  - `09:22:58.098` `/unsubscribe_live` (`+0.36 s`)
  - `09:23:00.145` / `09:23:00.156` podwójny ACK (`/workout_sync_ack` + `/workout_sync_ack/499`)
  - `0` wiadomości `/subscribe_live` przez `16 s` po STOP.
- **`BUG-7` (`sortOrder` przy edycji sportu) — PASS**: utworzono `TmpSortOrderCheck`, zmieniono nazwę na `TmpSortOrderRenamed` → pozostał na końcu listy (`sortOrder=10`, za `Attività standard` `sortOrder=9`, `retest_bug7_order.png`), następnie usunięty przez UI telefonu.
- **`T2.5` (przycinanie i usuwanie na wyizolowanej kopii `TEST_COPY_TRIM`) — PASS**:
  - Kopia `TEST_COPY_TRIM` (`id=500`, `startTime=1798300000000`) wygenerowana z treningu `id=265` (`Spacer`, `165 s`, `270.42 m`, `163 pkt`, `1 lap`) i zaimportowana z `/sdcard/Download/TEST_COPY_TRIM.sae`.
  - Przycięcie w `ActivityTrimScreen` (`00:00:16–00:02:29`, `retest_t25_trim.png`, `retest_t25_detail.png`) → `id=500`: `133 s`, `181.0 m`, `133 pkt`, `1 lap`.
  - Oryginalny trening użytkownika **`id=265`**: `165 s`, `270.42 m`, `163 pkt`, `1 lap` (**100% nietknięty**).
  - Kopia `TEST_COPY_TRIM` usunięta przez UI telefonu; plik `/sdcard/Download/TEST_COPY_TRIM.sae` usunięty.

### Nowe drobne obserwacje UX / L10N do uwzględnienia w Sekcji 2 / backlogu
- `OBS-5` (L10N / UI): `ActivityTrimScreen` wyświetla zdublowaną jednostkę **`Tętno (bpm) (bpm)`** (`retest_t25_trim.png`).
- `OBS-6` (L10N): ikona importu w `ActivityListScreen` ma `content-desc="Import GPX"`, mimo że obsługuje również pliki `.sae`.
- `OBS-7` (UX): na `WorkoutDefinitionListScreen` przycisk FAB `+` częściowo przysłania ikonę kosza ostatniego wiersza po przewinięciu do końca (`retest_bug7_order.png`; proste rozwiązanie: `contentPadding = PaddingValues(bottom = 88.dp)`).
- `OBS-8` (UX): na telefonach z nawigacją gestami lewy uchwyt `RangeSlider` w `ActivityTrimScreen` leży blisko strefy gestu Wstecz (szybki swipe z krawędzi potrafi zamknąć ekran; powolne `draganddrop` działa poprawnie).

### Finalna weryfikacja integralności baz danych (po sprzątaniu)
- **Telefon (`Pixel 10`)**: `workouts=155`, `maxStart=1798193857981`, `workout_definitions=10`, `tmp=0`, `tmpDefs=0`, `orig265=265|165|163|1`, uprawnienia lokalizacji user 0: `granted=true`.
- **Zegarek (`Pixel Watch 4`)**: `workouts=339`, `maxStart=1798193857981`, `workout_definitions=10`, `tmp=0`, `tmpDefs=0`.

---

## Runda 4 — Post-Review (`diff-reviewer`: `APPROVE`) + poprawki `DIFF-01`..`DIFF-08` + instalacja i weryfikacja Sekcji 2 (2026-12-26)

**Branch**: `fix/device-audit-and-l10n` (niezcommitowany, `master` nietknięty na `96424e5`)  
**Urządzenia**: `Pixel 10` (API 37, `adb-56201FDCR00DHS-j7FE9t._adb-tls-connect._tcp`) + `Pixel Watch 4` (API 37, `adb-5C041WRBNW40YW-bTZrQo._adb-tls-connect._tcp`)

### Niezależne code review (`diff-reviewer`)
- **Werdykt**: **`APPROVE`** (0 blokerów `CRITICAL`/`HIGH`).
- Wdrożono wszystkie 8 uwag nieblokujących (`DIFF-01`..`DIFF-08`):
  - **`DIFF-01`**: poszerzono kolumny `ActivityListScreen` (`ACTIVITY_CALORIES` `80→96.dp`, `ACTIVITY_DISTANCE_GPS` `120→144.dp`, `ACTIVITY_DISTANCE_STEPS` `120→156.dp`, placeholder `748→824.dp`).
  - **`DIFF-02`**: zmniejszono marginesy w `FilterDialog` (`Card` `16→8.dp`, `Column` `24→20.dp`), dodano `TextOverflow.Ellipsis` w stopce, skrócono `TextsMobileDE.FILTER_RESET` (`"Zurücksetzen"` → `"Leeren"`) + test Robolectric dla DE.
  - **`DIFF-03` / `DIFF-04`**: `isScreenVisible` w `LiveTrackingViewModel` wznawia `/subscribe_live` przy starcie nowej sesji bez opuszczania ekranu; strażnik idempotencji w `stopLiveSubscription()` i `markSessionFinished()`.
  - **`DIFF-05`**: obsługa `IllegalStateException` (`ForegroundServiceStartNotAllowedException` na API 31+) w `LiveTrackingService.startForeground` + test `ACCESS_COARSE_LOCATION`.
  - **`DIFF-06`**: deterministyczny `internal fun formatFrenchMonthResults(monthName)` w `TextsMobileFR` + testy dla `avril`, `août`, `octobre`, `janvier`, `décembre`.
  - **`DIFF-07`**: zmiana nazwy testu w `OverallStatsScreenTest` na `overallStatsContent_hidesNoDataMessage_whenStatsAreEmpty`.
  - **`DIFF-08`**: `TextsWearPT.COLOR_CUSTOM = "Personalizada"`, `TextsWearPL.PERM_CONTINUE_WITHOUT = "Kontynuuj mimo to"`, `TextsWearEN.PERM_CONTINUE_WITHOUT = "Continue anyway"`.

### Build, instalacja (`install -r`) i testy automatyczne
- **`.\gradlew.bat test :mobile:assembleDebug :mobile:assembleDebugAndroidTest :wear:assembleDebug :wear:assembleDebugAndroidTest --console=plain`**: `BUILD SUCCESSFUL in 1m 13s`.
- **Testy JVM / Robolectric**: **156 / 156 PASSED** (`:mobile`: 28 zestawów / **117 testów**, `:wear`: 11 zestawów / **39 testów**, `0` failures, `0` errors, `0` skipped).
- **Instalacja APK (`adb -s <serial> install -r`)**: `mobile-debug.apk` (`Pixel 10`) → `Success`; `wear-debug.apk` (`Pixel Watch 4`) → `Success`.
- **`androidTest` na API 37** (pakiet `com.example.sportapp.test` odinstalowany po każdym przebiegu):
  - `OverallStatsScreenTest` (`Pixel 10`): **`OK (4 tests)`** w `3,615 s` (w tym przemianowany `overallStatsContent_hidesNoDataMessage_whenStatsAreEmpty`).
  - `PermissionDeniedScreenTest` (`Pixel Watch 4`): **`OK (1 test)`** w `11,621 s` (przewinięcie do nowego `"Kontynuuj mimo to"` i kliknięcie wszystkich 3 akcji).

### Weryfikacja fizyczna UI / L10N po Sekcji 2
- **`Pixel 10` (PL)**:
  - `HomeScreen`: **`"W sumie w dół"`** (brak `"do dołu"`).
  - `ActivityListScreen` (`r4_activities_scrolled.png`): **`"Data"`**, **`"Czas trwania"`**, **`"Dystans (GPS)"`**, **`"Dystans (kroki)"`** bez ucinania (`DIFF-01`), ikona importu `content-desc="Importuj aktywność (GPX/SAE)"`.
  - `FilterDialog` PL (`r4_filter_dialog_pl.png`): pojedynczy przycisk **`"Wyczyść"`**, **`"Anuluj"`**, **`"Filtruj"`** z dużym zapasem miejsca (`DIFF-02`).
  - `SettingsScreen`: **`"Wybierz i ustal kolejność"`**, **`"Definicje aktywności"`**, **`"Wiek, waga, HR Max i strefy"`**.
  - `HealthDataScreen` (`r4_health_data_pl.png`): **`"Wiek"`** (brak `"Awiek"`) i helper **`"Np. 220 − wiek (używane do stref tętna)"`** pod `"Tętno maksymalne"`.
  - `WorkoutDefinitionListScreen`: tytuł **`"Definicje aktywności"`**.
  - `SupportScreen`: dla konta z odblokowanymi wszystkimi tierami widoczny jest hardcoded `"Activate Icon"` (przycisk zakupu `"Jednorazowo"` nie jest wtedy renderowany).
  - **`OBS-5` (`ActivityTrimScreen`, `r4_trim_obs5.png`)** na izolowanej kopii `TEST_COPY_TRIM.sae` (`id=501`): potwierdzony pojedynczy tytuł **`"Tętno (bpm)"`** (brak `"Tętno (bpm) (bpm)"`). Następnie kopia `TEST_COPY_TRIM` została usunięta przez UI (potwierdzono `1` zaznaczony checkbox i dialog `"Usuń aktywności ... (1)"`), a plik `/sdcard/Download/TEST_COPY_TRIM.sae` usunięto z urządzenia.
- **`Pixel Watch 4` (PL)**:
  - Menu główne (`"Sport"`, `"Statystyki"`, `"Ustawienia"`) oraz ekran `Statystyki` (`"Ostatnie 14 dni"`: `2` / `1171 kcal` / `4.85 km`) działają poprawnie; ekran `Dane zdrowotne` nie został otwarty automatycznie w limicie 1 próby przez przesunięcie `ScalingLazyColumn`.
- **`logcat -d -s AndroidRuntime:E`**: **`0`** crashy na `Pixel 10` i **`0`** crashy na `Pixel Watch 4`.
- **Drobna obserwacja**: po zaimportowaniu `TEST_COPY_TRIM.sae` z pickera nowy wiersz nie pojawił się na liście `ActivityListScreen` w ciągu `3 s` (był już w bazie jako `id=501` i pojawił się po ponownym wejściu na ekran).

### Końcowy stan baz danych i uprawnień (Runda 4)
| Urządzenie | `workouts` / `MAX(startTime)` | `workout_definitions` | `TEST_%` / `Tmp%` | Inne weryfikacje |
| :--- | :--- | ---: | ---: | :--- |
| **`Pixel 10` (`:mobile`)** | `155` / `1798193857981` | `10` | `0` / `0` | `orig265=265\|165\|163\|1`; User 0 `ACCESS_FINE_LOCATION` & `ACCESS_COARSE_LOCATION`: `granted=true` |
| **`Pixel Watch 4` (`:wear`)** | `339` / `1798193857981` | `10` | `0` / `0` | `0` błędów `AndroidRuntime:E` |
