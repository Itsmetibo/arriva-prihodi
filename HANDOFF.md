# Arriva Prihodi — Engineering Handoff

Offline-first native Android app (formerly Odhod; `applicationId = app.odhod`, Kotlin + Jetpack Compose) for searching scheduled **Arriva Slovenija** bus trips from A to B (including automatic transfers) using only the official national DUJPP GTFS feed (`https://dujpp.si/gtfs/dujpp-ijpp.zip`, CC BY-SA 4.0).

---

## 1. Architecture, Module Map & Data Flow

### Module Map
| Module / Path | Responsibility | Android Deps |
|---|---|---|
| [`:core:model`](core/model/) | Pure Kotlin data types (`StationInfo`, `RouteInfo`, `Journey`, `JourneyLeg`, `RoutingOptions`, `TimetableManifest`), `LjubljanaTime` ("noon minus 12 h" DST-safe service-day math), `ServiceCalendarBitset` (LSB-first bitset), `StationNameFolding` (diacritic-insensitive ASCII folding), `GeoDistance` (haversine × 1.3 walk distance & 4.5 km/h duration). | None |
| [`:core:routing`](core/routing/) | Pure Kotlin `TimetableGraph` (flat primitive arrays, zero per-stop-time objects), `RaptorEngine` (Range-RAPTOR with immutable `LabelArena`, Pareto pruning + S1 outside-window dominance filter, round-0 origin footpaths, 1 km `"My location"` seeding), offline autocomplete & nearby departures. Separate `cli` source set isolates `sqlite-jdbc` so `:app` never bundles JDBC. | None |
| [`:pipeline`](pipeline/) | Pure Kotlin/JVM CLI converting `dujpp-ijpp.zip` into Arriva-only `odhod.db` (`schema_version = 1`, `page_size = 4096`), `odhod.db.gz`, `manifest.json`, and `last-run.json`. Enforces all 6 safety gates (Arriva-only filter, minimum entity counts, `feed_end >= today + 30d`, `<= 15 MB` gzipped, `PRAGMA integrity_check = ok`, busiest-day `Kranj AP -> Ljubljana AP >= 30` direct trips) before atomic output move. | None |
| [`:app`](app/) | Native Android app (Kotlin, Jetpack Compose, Material 3, Hilt, Room, DataStore, WorkManager, Glance, OkHttp, MapLibre OpenGL ES). Strict separation between read-only replaceable timetable DB (`filesDir/timetable/odhod.db`) and Room user DB (`odhod_user.db`, schema v2). `android:allowBackup="false"`, `usesCleartextTraffic="false"` (debug-only manifest URL override & localhost cleartext live exclusively under `app/src/debug/`). | Android SDK 26–36 |
| [`.github/workflows/nightly-data.yml`](.github/workflows/nightly-data.yml) | SHA-pinned nightly cron (`30 2 * * *` UTC) + manual `workflow_dispatch`: runs `:pipeline:run`, uploads `odhod.db.gz` before `manifest.json` to `data-latest` prerelease, commits `data/last-run.json` keep-alive to `main`, opens/updates a `data-pipeline` GitHub issue on failure, and auto-closes it on recovery. | GitHub Actions |
| [`scripts/`](scripts/) | `create-release-keystore.ps1` (interactive human-only RSA-4096 keystore + gitignored `keystore.properties` generator) and `fetch-published-seed.ps1` (downloads and SHA-256-verifies `data-latest` into gitignored `data-cache/published-seed/`). | Windows PowerShell |
| [`docs/`](docs/) | `BUILD-PROMPT.md`, `PLAN.md`, `DATA.md`, `DECISIONS.md`, `TESTING.md`, `screenshots/` (41 PNGs), `reviews/` (owned by Claude Code reviewer). | Docs |

### End-to-End Data Flow
```text
DUJPP GTFS (https://dujpp.si/gtfs/dujpp-ijpp.zip, CC BY-SA 4.0)
   │  ETag / Last-Modified cached download + strict agency_name.startsWith("Arriva")
   ▼
:pipeline (local or nightly GitHub Action)
   │  Station grouping, diacritic folding, FIFO overtaking pattern splits,
   │  calendar + calendar_dates bitsets, footpaths (<=1000m cross, <=1500m same-station),
   │  VACUUM + integrity_check + 6 safety gates
   ▼
GitHub Releases `data-latest` (odhod.db.gz uploaded first, then manifest.json)
   ├──► Bundled seed in APK (assets/odhod_seed.bin + odhod_seed_manifest.json)
   │      via scripts/fetch-published-seed.ps1 -> :app:copyBundledSeed (SHA-256 verified)
   └──► Runtime updater (TimetableUpdateManager + weekly WorkManager + manual Settings check)
          1. Fetch manifest.json -> check schemaVersion <= 1 -> check feedVersion/sha256
          2. Stream odhod.db.gz -> verify SHA-256 BEFORE gunzip -> gunzip to temp file
          3. Validate SQLite (PRAGMA quick_check + schema_version + sanity counts)
          4. Mutex-guarded atomic swap into filesDir/timetable/odhod.db (+ .bak rollback)
          5. Rebuild in-memory TimetableGraph & RaptorEngine
          6. PostSwapHooks: ReminderRevalidator (cancel removed / reschedule moved trips + notify)
             + WidgetRefreshWorker.refreshAllNow()
   ▼
Offline UI & Services (zero internet required; Europe/Ljubljana 24h clock everywhere)
   ├── Search / StationPicker / Results / TripDetail (Compose Material 3)
   ├── Room `odhod_user.db` (favourites, recents, reminders, widget configs) + DataStore (settings)
   ├── Departure Reminders (AlarmManager exact or 10-min early `setWindow`, BootCompletedReceiver)
   ├── Nearby List (offline, LocationManagerCompat) + MapLibre OpenFreeMap Liberty (online only)
   └── Glance Home Screen Widget (next 3 offline departures + `+1 d` badge, 15-min WorkManager only while >= 1 widget exists)
```

---

## 2. Published `data-latest` Seed Bundled in Release APK

Fetched via `.\scripts\fetch-published-seed.ps1` from `https://github.com/Itsmetibo/arriva-prihodi/releases/download/data-latest/` and verified byte-for-byte inside `app/build/outputs/apk/release/app-release-unsigned.apk` (`assets/odhod_seed.bin`):
- **Feed version:** `261216.1453580`
- **Built at (UTC):** `2026-12-16T19:47:31Z`
- **Validity window:** `2025-12-29` .. `2028-01-02`
- **Compressed size (`odhod.db.gz`):** `1,637,818` bytes (`1.56 MB`)
- **SHA-256:** `58876b07e5266f41eeb0e957205e2ddea9ea50e2bc234432d1dc252ccc979a38`
- **Stats:** `519` Arriva routes, `8,117` trips, `3,679` stops, `1,968` stations

---

## 3. Exact Commands (Windows PowerShell)

All commands assume the workspace root `C:\Users\Tibos\Documents\Projects\arriva app` with JDK 21 (`C:\Program Files\Microsoft\jdk-21.0.12.101-hotspot`) and `local.properties` pointing to `%LOCALAPPDATA%\Android\Sdk`.

### Fetch Published Timetable Seed & Build
```powershell
# 1. Fetch & SHA-256-verify published data-latest seed (recommended before release builds)
.\scripts\fetch-published-seed.ps1

# 2. Verify Gradle skeleton / tasks
.\gradlew.bat help

# 3. Build debug APK + R8-minified release APK + run Android Lint
.\gradlew.bat :app:assembleDebug :app:assembleRelease :app:lintDebug
```

### Run Tests & Benchmarks
```powershell
# All JVM unit tests (52 tests across :core:model, :pipeline, :core:routing, :app)
.\gradlew.bat :core:model:test :pipeline:test :core:routing:test :app:testDebugUnitTest --rerun-tasks

# Routing JVM benchmark against pipeline/build/out/odhod.db
.\gradlew.bat :core:routing:benchmarkTest --rerun-tasks --info

# Live DUJPP pipeline smoke test (downloads/reuses data-cache/dujpp-ijpp.zip)
.\gradlew.bat :pipeline:liveSmokeTest --rerun-tasks --info

# Instrumented Compose UI tests (boot hermes or hermes36 first)
.\gradlew.bat :app:connectedDebugAndroidTest --rerun-tasks
```

### Run Pipeline & Routing CLI Locally
```powershell
# Compile DUJPP GTFS -> pipeline/build/out/odhod.db + odhod.db.gz + manifest.json
.\gradlew.bat :pipeline:run --args="--output-dir pipeline/build/out --cache-dir data-cache"

# Build & run standalone routing CLI (single query or --batch JSONL)
.\gradlew.bat :core:routing:installDist
.\core\routing\build\install\routing\bin\routing.bat --db pipeline\build\out\odhod.db --from "Kranj AP" --to "Maribor AP" --date 2026-12-17 --time 05:00
```

### Run on `hermes` / `hermes36` Emulator
```powershell
# Start emulator (Pixel 5 API 33: hermes; API 36: hermes36)
& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd hermes -no-audio -no-boot-anim -gpu swiftshader_indirect

# Install & launch debug build
.\gradlew.bat :app:installDebug
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" shell am start -n app.odhod/.MainActivity

# Shut down emulator cleanly
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" emu kill
```

### Trigger & Inspect the Nightly GitHub Action
```powershell
# Trigger manual run
gh workflow run nightly-data.yml --repo Itsmetibo/arriva-prihodi

# Inspect all runs and schedule-only runs
gh run list --repo Itsmetibo/arriva-prihodi --workflow nightly-data.yml --limit 10
gh run list --repo Itsmetibo/arriva-prihodi --workflow nightly-data.yml --event schedule --limit 5
```

### Release Keystore, Signed `ArrivaPrihodi-v*.apk`, Verification & Publish
Per autonomous-mode Decision #21, **no release keystore or password has been created by the agents** — the user creates the keystore once, and the agents then build, verify on `hermes`, and publish `app-v1.0.0` (non-prerelease, `--latest`, without touching `data-latest`):
```powershell
# 1. (Human-only) Create %USERPROFILE%\.odhod\release.jks interactively (RSA 4096, 10,000 days, alias "odhod")
#    and write gitignored UTF-8 keystore.properties (password is never logged or echoed).
#    Use a plain-ASCII password: keytool rejects accented letters such as č/š/ž.
pwsh -NoProfile -File .\scripts\create-release-keystore.ps1
# (On Windows PowerShell 5.1 if execution policy blocks local scripts:
#  powershell -ExecutionPolicy Bypass -NoProfile -File .\scripts\create-release-keystore.ps1)

# 2. Ensure the latest published seed is bundled, then build & package signed ArrivaPrihodi-v1.3.0.apk:
.\scripts\fetch-published-seed.ps1
.\gradlew.bat :app:packageReleaseApk

# 3. Verify APK signature (v2 + v3):
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.1.0\apksigner.bat" verify --verbose --print-certs app\build\outputs\apk\release\ArrivaPrihodi-v1.3.0.apk

# 4. Publish app-v1.3.0 release (does not touch data-latest):
gh release create app-v1.3.0 app\build\outputs\apk\release\ArrivaPrihodi-v1.3.0.apk --repo Itsmetibo/arriva-prihodi --title "Arriva Prihodi v1.3.0" --notes "Release notes." --latest
```

**Release keystore location (once created by user):** `%USERPROFILE%\.odhod\release.jks` (outside the repository; referenced only by gitignored `keystore.properties`). Back it up securely — losing it prevents installing updates over existing copies.

---

## 4. Verification Summary & Screenshot Index

Full command transcripts, test tables, and check-by-check records live in [docs/TESTING.md](docs/TESTING.md).

### Test & Build Numbers (Final Phase 6 Run)
- **JVM unit tests:** **52 / 52 PASSED** (`0` failures, `0` errors, `0` skipped)
  - `:core:model`: `6` (`CoreModelTest`)
  - `:pipeline`: `5` (`PipelineTest`)
  - `:core:routing`: `19` (`RaptorEngineTest` 18, `RoutingCliTest` 1)
  - `:app`: `22` (`AppUpdateCheckerTest` 2, `TimetableUpdateManagerTest` 6, `AndroidAlarmBackendTest` 4, `ReminderSchedulerAndRevalidatorTest` 7, `LocalizationAndTimeTest` 3)
- **Compose UI instrumented tests (`OdhodUiTest`):** **4 / 4 PASSED** on `hermes` API 33 (`22.593 s` in Phase 6; previously 4/4 on both `hermes` API 33 and `hermes36` API 36 in Phase 5).
- **Routing JVM benchmark (`:core:routing:benchmarkTest`, post-S1):**
  - Graph load: **`380.9 ms`** (`< 1,500 ms`)
  - Direct `Kranj AP → Ljubljana AP` median (10 runs): **`22.73 ms`** (`< 300 ms`, `12` Pareto journeys)
  - 3-transfer `Kranj AP → Maribor AP` median (10 runs): **`58.93 ms`** (`< 800 ms`, `1` journey: `A6345 07:10→07:47` + `A2527 08:00→09:50`)
  - Autocomplete `'sentvid'`: **`16.95 ms`** (`< 50 ms`)
- **Android Lint (`:app:lintDebug`):** **0 errors**, **0 `UnusedResources`**, **0 `PluralsCandidate`**, **0 `HardcodedText`**, **0 `MissingPermission`**.
- **Release APK (`app-release-unsigned.apk`):** **`16,199,521` bytes (`15.45 MB` < 30 MB)**; 3 ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`); `locales: '--_--' 'sl'`; `allowBackup=false`; `usesCleartextTraffic=false`; R8 `mapping.txt` generated (`55.88 MB`); 0 forbidden deps; 0 disallowed URLs; 0 forbidden files in entire git history.
- **Release APK cold-start & timetable load on `hermes` (airplane mode, `ReportDrawnWhen` / `ActivityTaskManager`, `0` `OdhodPerf` logs):**
  - Fresh install (includes 1.6 MB → 5.0 MB seed gunzip + SQLite load): `Displayed 1,391 ms` / `Fully drawn 1,553 ms` (`+162 ms` post-first-frame)
  - 3 cold starts: `Fully drawn` = **`1,118 ms`**, **`1,094 ms`**, **`1,035 ms`** (median **`1,094 ms`** < 1,500 ms budget; `+115–134 ms` post-first-frame).

### Screenshot Index (`docs/screenshots/`, 41 PNGs)
- **Phase 4 (Checks 1–4, 8, TZ, Settings/About — 13 PNGs):** `phase4-home-airplane.png`, `phase4-autocomplete-sentvid.png`, `phase4-results-kranj-ljubljana.png`, `phase4-detail-kranj-ljubljana.png`, `phase4-results-holiday-2026-12-25.png`, `phase4-results-1transfer-kranj-maribor.png`, `phase4-detail-1transfer-kranj-maribor.png`, `phase4-results-after-midnight.png`, `phase4-results-tz-newyork.png`, `phase4-settings-about.png`, `phase4-update-swapped.png`, `phase4-update-bad-sha.png`, `phase4-update-schema-too-new.png`.
- **Phase 5 (Checks 5, 6 on API 33 & API 36, 7, 9 SL/EN Light/Dark/200% — 25 PNGs):** `phase5-nearby-rationale.png`, `phase5-nearby-list-offline.png`, `phase5-nearby-map-offline.png`, `phase5-nearby-map-online.png`, `phase5-mylocation-results.png`, `phase5-mylocation-detail.png`, `phase5-reminder-scheduled-api33.png`, `phase5-reminder-notification-api33.png`, `phase5-reminder-exact-denied-api33.png`, `phase5-settings-reminders.png`, `phase5-reminder-exact-denied-api36.png`, `phase5-reminder-inexact-api36.png`, `phase5-reminder-exact-api36.png`, `phase5-widget-config.png`, `phase5-widget-homescreen.png`, `phase5-en-dark-home.png`, `phase5-en-dark-results.png`, `phase5-en-dark-detail.png`, `phase5-sl-settings.png`, `phase5-sl-light-home.png`, `phase5-sl-light-results.png`, `phase5-sl-light-detail.png`, `phase5-sl-dark-200-home.png`, `phase5-sl-dark-200-results.png`, `phase5-sl-dark-200-detail.png`.
- **Phase 6 (R8 Release APK offline checks & S1 verification — 3 PNGs):** `phase6-release-airplane-direct.png`, `phase6-release-airplane-1transfer.png`, `phase6-release-s1-no-overnight.png`.

---

## 5. Deviations & Judgment Calls

All architectural and tactical decisions are recorded with one-line rationales in [docs/DECISIONS.md](docs/DECISIONS.md). Summary of notable deviations from [docs/BUILD-PROMPT.md](docs/BUILD-PROMPT.md):

1. **Inexact reminder timing & wording (Phase 5 S2, Decision #23):** Prompt originally described inexact reminders as `"may be a few minutes late"`. Observed Android API 36 behavior with `setAndAllowWhileIdle` gave a forward window of ~75% of remaining time (`+6m17s` for an 8.5-minute alarm), risking alerts *after* departure. Switched inexact alarms to `AlarmManager.setWindow(RTC_WAKEUP, max(now, trigger - 10 min), 10 min)` and updated EN/SL strings honestly to `"may come up to 10 minutes early"` / `"lahko pride do 10 minut prej"` (noting the deep-Doze caveat).
2. **`android:allowBackup="false"` (Phase 5 S3, Decision #24):** Disabled Android Auto Backup so favourites, recents, reminders, and the ~6 MB timetable DB are never uploaded to Google Drive, honoring `"everything stays on your phone"`.
3. **Interactive release keystore script instead of agent-generated keystore (Decision #21):** Agents cannot choose or handle keystore passwords. Provided `scripts/create-release-keystore.ps1` and made release signing conditional on gitignored `keystore.properties`. On-device R8 verification used a temporary debug-signed scratch copy (deleted immediately afterward).
4. **MapLibre OpenGL ES artifact (`android-sdk-opengl:13.8.0`):** Chosen over the default Vulkan artifact so older `armeabi-v7a` phones and non-Vulkan emulators are not excluded by `<uses-feature android:name="android.hardware.vulkan.version" required="true"/>`.
5. **Library version pinning for `compileSdk = 36`:** Pinned `androidx.hilt` (`1.3.0`), `navigation-compose` (`2.9.7`), `lifecycle` (`2.10.0`), and `okhttp` (`5.3.2`) to their latest `compileSdk = 36`-compatible stable releases rather than downloading `platforms;android-37`.
6. **Legacy compressed `jniLibs` packaging (`useLegacyPackaging = true`):** Keeps the universal 3-ABI APK at `15.45 MB` (`< 30 MB` sideload budget).
7. **Bundled seed asset filename `odhod_seed.bin` (`noCompress += "bin"`):** Prevents AAPT2 from stripping `.gz` extensions on asset packaging.
8. **P2 items (journey shapes on map, "Arrive by" search) intentionally deferred:** Scoped v1 strictly to P0 + P1 correctness and verification.

---

## 6. Known Issues, Risks & Places We're Least Sure About

Being candid about every remaining gap and edge risk:

1. **Pending user-only release steps (intentional):**
   - Release keystore (`%USERPROFILE%\.odhod\release.jks`) and `keystore.properties` do not exist yet — the user creates the keystore once via `pwsh -NoProfile -File .\scripts\create-release-keystore.ps1`, after which the agents run `:app:packageReleaseApk`, `apksigner verify`, offline verification on `hermes`, and publish the `app-v1.0.0` GitHub release.
   - Android Studio open/sync/run check on `hermes` must be confirmed by the user (Gradle CLI builds cleanly with JDK 21 and AGP 9.5.3 / Gradle 9.6.0, and `local.properties` is configured, though Android Studio's IDE sync has not been launched headlessly).
2. **First `schedule`-triggered nightly GitHub Action run has not occurred yet:**
   - `gh run list --workflow nightly-data.yml --event schedule` currently returns `0` runs because the repository was created on `2026-12-16` and the first `30 2 * * *` UTC cron tick is `2026-12-17T02:30Z` (GitHub Actions can delay scheduled cron runs by 15–60+ minutes). Manual `workflow_dispatch` runs (`49888674104` etc.) and forced failure issue creation (`49885499068`) have all been verified green.
   - Minor note: `data/last-run.json` on `main` reflects run `49887630680` (`19:42:47Z`, same `feedVersion = 261216.1453580` and `sourceSha256`) while `data-latest/manifest.json` was refreshed by run `49888674104` (`19:47:31Z`), so the two `odhod.db.gz` SHA-256 values differ solely by the `built_at_utc` timestamp embedded in `meta`. On the next nightly run when DUJPP changes (or on the 7-day keep-alive), `data/last-run.json` will align automatically.
3. **Deep Doze caveat for inexact reminders (`setWindow`):**
   - When `SCHEDULE_EXACT_ALARM` is denied (the default on Android 14+ / API 34–36), `setWindow(trigger - 10 min, 10 min)` prevents alarms from firing *late* during normal device operation, **but** Android's deep Doze mode can still defer non-allowWhileIdle `setWindow` alarms until the next maintenance window (potentially late if the phone has been stationary and screen-off for > 1 hour). The UI dialog warns users and offers direct access to `ACTION_REQUEST_SCHEDULE_EXACT_ALARM`, which remains the reliable path.
4. **S1 outside-window dominance on very short custom windows:**
   - `RaptorEngine`'s post-window dominance filter drops any in-window journey dominated by a later post-window departure (true Pareto optimality over `(later departure, earlier arrival, fewer transfers)`). Near the very end of a search window, if a slower local bus departs 5 minutes before `windowEnd` and is overtaken by an express bus departing 5 minutes *after* `windowEnd`, the slower bus is intentionally omitted from the current window and the faster express bus appears immediately upon tapping **Later**. In the rare case where that overtaken bus was the *only* departure inside the window, the user sees the empty state with the **Later** button.
5. **Revalidator behaviour if DUJPP regenerates all `trip_id` values nightly:**
   - `ReminderRevalidator` identifies reminders by `(tripId, serviceDate, boardingStopId)` and now handles both removed trips (cancel + notify) and shifted departure times (reschedule + notify). However, if DUJPP ever rotates synthetic `trip_id` integers across nightly exports even when the bus schedule hasn't actually changed, existing reminders would trigger false-positive `"Timetable changed"` notifications. Worth observing after 2–3 nightly DUJPP updates; a future fallback could match by `(routeShortName, boardingStopId, departureTime)`.
6. **Room `fallbackToDestructiveMigration(dropAllTables = true)` on `odhod_user.db`:**
   - Safe for v1.0.0 (`version = 2`), because no production users exist yet. Before bumping `UserDatabase` schema version in any future v1.1+ release, replace destructive fallback with explicit `Migration` objects so users never lose saved favourites on app upgrade.
7. **External third-party dependencies outside our control:**
   - **OpenFreeMap (`https://tiles.openfreemap.org/styles/liberty`):** Free community vector tiles can experience rate limits or downtime; offline Nearby list and all trip routing remain 100% unaffected.
   - **DUJPP GTFS feed (`https://dujpp.si/gtfs/dujpp-ijpp.zip`):** If Arriva's `agency_name` stops starting with `"Arriva"` or DUJPP alters required GTFS columns, the nightly safety gate intentionally fails loudly and opens a `data-pipeline` GitHub issue while preserving the last known-good `data-latest` release.
8. **Hardware / OEM differences not testable on x86_64 emulators:**
   - MapLibre OpenGL ES was tested on SwiftShader software rendering (`hermes` API 33 & `hermes36` API 36), not on physical ARM64 Adreno/Mali GPUs.
   - Aggressive OEM battery savers (Xiaomi/Samsung/Huawei) can delay WorkManager 15-min widget refreshes or inexact alarms beyond stock AOSP behaviour.
   - Glance home-screen widget drag-and-drop and live reboot rescheduling (`BootCompletedReceiver`) were verified on `hermes` API 33 in Phase 5; after Phase 6's N1 `+1 d` badge addition, the widget code compiled cleanly under R8 and its logic is pure `LjubljanaTime.localDateOf(j.departure).isAfter(today)`, though the launcher drag step itself was not repeated on `hermes` in Phase 6.
