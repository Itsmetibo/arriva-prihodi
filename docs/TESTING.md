# Odhod — Testing & Verification Record

Exact test pairs, commands, raw-feed verifications, on-device performance measurements, and screenshot evidence verified on this PC.

## Verified Real-Data Test Pairs (`feed 261216.1453580`)

| Check | Route / Query | Date & Time (`Europe/Ljubljana`) | Observed Result | Raw Feed / DB Fact |
|---|---|---|---|---|
| **1. Direct offline (airplane mode)** | `Kranj AP → Ljubljana AP` | Thu `2026-12-17`, `04:00` (+3 h) | First 3 trips: `04:25 → 05:04` (`A6330`, 39 min), `04:55 → 05:32` (`A6325`, 37 min), `05:10 → 05:55` (`A6320`, 45 min); 14 Pareto journeys in 3 h window | 90 total direct trips across full day on `2026-12-17` |
| **2. Real 1-transfer (0 direct patterns)** | `Kranj AP → Maribor AP` | Thu `2026-12-17`, `05:00` (+3 h) | `07:10 → 09:50` (`A6345` `07:10 → 07:47` to `Ljubljana AP`, 13 min transfer, `A2527` `08:00 → 09:50` to `Maribor AP`; 2 h 40 min, 1 transfer) | Zero direct patterns serve both `Kranj AP` and `Maribor AP` in `odhod.db`; all legs are Arriva |
| **3. Late-evening / after-midnight** | `Ljubljana AP → Kamnik` | Thu `2026-12-17`, `23:00` (+3 h) | `23:00 → 23:54` (`A5120`, direct), `23:30 → 00:26 +1 d` (`A5210`, trip `485348`, 56 min, direct) | `stop_time` ends at `arr_s = 87960` (`24:26:00` on service day `2026-12-17`, `2026-12-18T00:26:00+01:00`) |
| **4. Public holiday reduced service** | `Kranj AP → Ljubljana AP` | Fri `2026-12-25` (Christmas), `04:00` (+3 h) | First trip `05:00 → 05:37` (`A6325`), `05:40 → 06:17` (`A6325`), `06:40 → 07:46` (`A6196`/`A6210`, 1 transfer); weekday `04:25` (`A6330`) absent; only 3 journeys in 3 h window vs 14 on normal weekday | Raw feed active trips: `4,080` on normal Fri `2026-12-18` vs `623` on holiday Fri `2026-12-25` (and `625` on `2027-01-01`) |
| **Timezone invariance** | `Kranj AP → Ljubljana AP` | Thu `2026-12-17`, `04:00` with device TZ `America/New_York` | Status bar shows EST (`3:34`), results show identical `Europe/Ljubljana` times `04:25 → 05:04` (`A6330`), `04:55 → 05:32` (`A6325`) | All service-day and display formatting anchored strictly to `ZoneId.of("Europe/Ljubljana")` |
| **Diacritics autocomplete** | Query `"sentvid"` | Offline (airplane mode) | Returns `Šentvid pri Lukovici` and `Ljubljana Šentvid` in `0.82 ms` | Pre-folded ASCII `name_folded` index in memory |

## Check 8 — Debug-Only Local Timetable Update Verification

Debug builds (`app/src/debug/kotlin/app/odhod/config/VariantManifestUrlProvider.kt`) read an optional manifest URL override from `<filesDir>/debug_manifest_url.txt` (absent from `release` builds; localhost/`10.0.2.2` cleartext allowed only in `app/src/debug/res/xml/network_security_config.xml`).

Verified end-to-end on `hermes` against a local Python HTTP server on `127.0.0.1:18080` (`http://10.0.2.2:18080/manifest.json`):
1. **Valid update (`schemaVersion=1`, `feedVersion=261299.9999999`, matching SHA-256):** Downloaded, verified SHA-256 before gunzip, validated via `PRAGMA quick_check` + sanity query, atomically swapped `odhod.db`, rebuilt index in `596.3 ms`, UI updated to `Timetable from 17 Dec 2026 (feed 261299.9999999)` and confirmed via `run-as app.odhod cat files/timetable/odhod.db` (`meta.feed_version == '261299.9999999'`).
2. **Corrupt checksum (`sha256 = "0"*64`, `feedVersion=261299.badsha`):** Rejected before gunzip; UI reported `Could not complete update; existing timetable kept.` and `odhod.db` remained intact at `261299.9999999`.
3. **Newer schema (`schemaVersion=2`):** Rejected before download; `odhod.db` remained intact at `261299.9999999`, and Home displayed the banner `A new app version is required for the latest timetable.` while User Room DB (`Recent searches`) survived untouched.

## On-Device Performance (`hermes` AVD, API 33, `OdhodPerf` logcat)

| Operation | Measured on `hermes` | Budget | Status |
|---|---|---|---|
| Cold in-memory index load (`1,968` stations, `3,679` stops, `8,117` trips) | `397.2 ms` (post-swap rebuild: `596.3 ms`) | `< 1,500 ms` | PASS |
| Autocomplete (`"sentvid"`, `"kranj ap"`, `"maribor ap"`, `"kamnik"`) | `0.24 – 1.36 ms` (`< 18 ms` single-char) | `< 50 ms` | PASS |
| Direct search (`Kranj AP → Ljubljana AP`, 3 h window, `maxXfer=3`) | `79.80 ms` cold / `44.63 ms` warm | `< 300 ms` | PASS |
| Holiday search (`Kranj AP → Ljubljana AP`, `2026-12-25`) | `14.39 ms` | `< 300 ms` | PASS |
| 3-transfer search (`Kranj AP → Maribor AP`, `maxXfer=3`) | `96.35 ms` | `< 800 ms` | PASS |
| Late-evening search (`Ljubljana AP → Kamnik`, `23:00`) | `7.74 ms` | `< 300 ms` | PASS |

## Phase 4 Screenshots (`docs/screenshots/`)

- `phase4-home-airplane.png` — Fresh install in airplane mode (offline timetable ready).
- `phase4-autocomplete-sentvid.png` — Offline diacritics autocomplete (`sentvid` → `Ljubljana Šentvid`).
- `phase4-results-kranj-ljubljana.png` — Airplane-mode direct results (`Kranj AP → Ljubljana AP`, Thu 17 Dec, `04:25 → 05:04`).
- `phase4-detail-kranj-ljubljana.png` — Trip detail with expanded 12 intermediate stops and times.
- `phase4-results-holiday-2026-12-25.png` — Christmas holiday (`Fri, 25 Dec`) reduced service (`05:00` first bus; weekday `04:25` absent).
- `phase4-results-1transfer-kranj-maribor.png` — Real 1-transfer all-Arriva results (`Kranj AP → Maribor AP`, `07:10 → 09:50`).
- `phase4-detail-1transfer-kranj-maribor.png` — 1-transfer detail showing `A6345` (`07:10–07:47`), `Transfer: 13 min`, `A2527` (`08:00–09:50`).
- `phase4-results-after-midnight.png` — Late-evening search showing `23:30 → 00:26 +1 d` (`A5210`).
- `phase4-results-tz-newyork.png` — Device set to `America/New_York` (`3:34` status clock) showing identical `04:25 → 05:04` Ljubljana times.
- `phase4-settings-about.png` — Settings + About screen with unofficial disclaimer, DUJPP CC BY-SA 4.0 attribution, OpenFreeMap attribution, privacy note, and `arriva.si` ticket prices link.
- `phase4-update-swapped.png` — Check 8a: swapped to `feed 261299.9999999`.
- `phase4-update-bad-sha.png` — Check 8b: bad SHA-256 rejected, `261299.9999999` retained.
- `phase4-update-schema-too-new.png` — Check 8c: `schemaVersion=2` Home banner + Room recent searches preserved.

## Phase 5 Verification (`hermes` API 33 + `hermes36` API 36)

### Compose UI Instrumented Tests (`connectedDebugAndroidTest` on `hermes` API 33)
Command: `.\gradlew.bat :app:connectedDebugAndroidTest`
- **`app.odhod.OdhodUiTest`: 4/4 PASSED (`11.219 s`, 0 failures, 0 errors):**
  1. `autocompleteWithDiacriticsAndSearchResultsDetailFlow` (`sentvid` → `Ljubljana Šentvid`, `Kranj AP → Ljubljana AP` search → results → trip detail)
  2. `swapButtonSwapsDepartureAndDestination`
  3. `favouritesAddAndRemovePersistsOnHome`
  4. `languageSwitchChangesUiToSlovenianAndBack` (`Slovenščina` → `Nastavitve`/`V bližini` → `English`)

### `maxWalkMeters` Setting Verification on Real Data
- Query: `Ljubljana AP → Kamnik` on `2026-12-17` from `23:00` (+180 m):
  - `--max-walk 200`: **2 Pareto journeys** (`383 m` footpath to `Ljubljana Friškovec` filtered out).
  - `--max-walk 400`: **3 Pareto journeys** (`383 m` footpath to `Ljubljana Friškovec` included).

### Check 5 — Location, Offline Nearby List, Online MapLibre Map & "My Location" (`hermes` API 33)
- Injected `adb emu geo fix 14.3556 46.2389` (Kranj; longitude first) via pure platform `LocationManagerCompat` (zero Play Services).
- Zero permission dialogs on app startup; clear rationale card (`Location access`) shown only on first Nearby visit (`phase5-nearby-rationale.png`).
- **Offline Nearby List (airplane mode ON):** displays `Kranj Novi dom` (`344 m · 5 min walk`, `22:32 A6329 → Ljubljana AP`, `22:52 A6330 → Kranj AP`), `Kranj Globus` (`461 m · 7 min walk`, `22:26 A6329 → Ljubljana AP`, `22:32 A6196 → Kranj AP`, `22:41 A6196 → Škofja Loka`, `22:46 A6325 → Kranj AP`) (`phase5-nearby-list-offline.png`).
- **Offline Map fallback (airplane mode ON):** displays `"Map tiles need an internet connection. The nearby list works fully offline."` (`phase5-nearby-map-offline.png`).
- **Online MapLibre OpenGL ES (`tiles.openfreemap.org/styles/liberty`):** renders Kranj OpenFreeMap vector tiles, clustered/unclustered Arriva station markers, user location dot, center-on-location FAB, and `"© OpenStreetMap contributors, OpenFreeMap"` attribution (`phase5-nearby-map-online.png`).
- **"My location" origin search:** `My location → Ljubljana AP` (Thu 17 Dec `05:00`) returns `Walk 7 min (461 m) · My location → Kranj Globus` + `A6320 05:11 → 05:55` (`phase5-mylocation-results.png`, `phase5-mylocation-detail.png`).

### Check 6 — Departure Reminders on BOTH `hermes` (API 33) & `hermes36` (API 36)
- **`hermes` (API 33):**
  - **6a (Live exact alarm fire):** `POST_NOTIFICATIONS` requested only on first `Remind me` tap; scheduled 5-min reminder for live trip `A6201` `Podblica → Kranj AP` departing `22:38` (`trip=465614`, scheduled 6.2 min ahead); confirmed `ReminderAlarmReceiver` in `dumpsys alarm`; real notification `"Bus A6201 departs at 22:38 / Podblica → Kranj AP"` fired on time at `22:33` (`phase5-reminder-scheduled-api33.png`, `phase5-reminder-notification-api33.png`).
  - **6b (Exact alarms denied via `appops deny`):** displays `"Exact alarms disabled"` dialog offering `"Open settings"` and `"Schedule anyway (may be a few minutes late)"` (`phase5-reminder-exact-denied-api33.png`); inexact reminder appears in Settings with `"May be a few minutes late"` badge and Cancel button (`phase5-settings-reminders.png`).
  - **6c (Post-swap reminder invalidation):** served local patched DB (`feed 261299.reval01`) missing `trip 493775`; `ReminderRevalidator` automatically cancelled alarm, removed reminder from Room, and posted `"Timetable changed"` notification (verified in `dumpsys notification --noredact`).
  - **6d (Reboot rescheduling):** scheduled reminder for `04:55` (`A6325`), ran `adb reboot`, verified `BootCompletedReceiver` automatically rescheduled `tag=*walarm*:app.odhod/.reminders.ReminderAlarmReceiver` in `dumpsys alarm` after reboot.
- **`hermes36` (API 36 / Android 16):**
  - Zero permission prompts on cold start; `POST_NOTIFICATIONS` requested on first `Remind me` tap.
  - Exact alarms **denied by default** on API 36 → `"Exact alarms disabled"` dialog displayed automatically (`phase5-reminder-exact-denied-api36.png`); inexact fallback scheduled (`Reminder set for ~04:15 (may be a few minutes late).`, `phase5-reminder-inexact-api36.png`) and confirmed in `dumpsys alarm`.
  - After granting `SCHEDULE_EXACT_ALARM`, exact reminder scheduled cleanly (`Reminder set for 04:20.`, `phase5-reminder-exact-api36.png`).

### Check 7 — Glance Home Screen Widget & 15-Minute Refresh Lifecycle (`hermes`)
- Added Odhod widget via Pixel Launcher Widgets tray → `OdhodWidgetConfigActivity` listed favourite routes (`phase5-widget-config.png`).
- Selecting `Kranj AP → Ljubljana AP` rendered live offline widget showing 3 upcoming departures (`23:10 A6350 Direct`, `23:40 A6335 Direct`, `04:25 A6330 Direct`) + `updated 22:26` (`phase5-widget-homescreen.png`).
- Tapping widget deep-linked directly into `ResultsScreen` for `Kranj AP → Ljubljana AP`.
- `dumpsys jobscheduler` confirmed 15-minute `WidgetRefreshWorker` job (`JOB #u0a185/4`, `TIMING_DELAY`) was absent before adding widget, active while widget existed, and cancelled cleanly when the last widget was removed.

### Check 9 — Localization (SL & EN), Light & Dark, 200% Font Scale & Accessibility Audit
- **Automated `uiautomator` accessibility audit (Pixel 5 440 dpi, `48 dp = 132 px`):** **0 issues** (zero missing TalkBack labels, zero undersized clickable touch targets) across Home (`10` clickable), Nearby List (`8`), Settings (`8`), Results (`8`), Detail (`5`).
- **Screenshots (`docs/screenshots/`):**
  - EN Dark: `phase5-en-dark-home.png`, `phase5-en-dark-results.png`, `phase5-en-dark-detail.png`
  - SL Light: `phase5-sl-settings.png`, `phase5-sl-light-home.png`, `phase5-sl-light-results.png`, `phase5-sl-light-detail.png`
  - SL Dark + 200% font scale: `phase5-sl-dark-200-home.png`, `phase5-sl-dark-200-results.png`, `phase5-sl-dark-200-detail.png`
