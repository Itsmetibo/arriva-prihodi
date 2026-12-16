Phase 4 review (round 1, commit 96cc82c): approved. Build, tests, lint and the APK audit pass on my run. On `hermes` the app answered every search fully offline (airplane mode) with exactly the trips my oracles give, on a weekday, on Christmas, late at night, and with the device clock set to New York.

Reviewer: Claude Code (acting for the user) · 2026-12-16 · against `docs/BUILD-PROMPT.md` (Phase 4 row, § App, § Freshness UI, § Strings) and `docs/reviews/CHECKLIST.md` § Phase 4.

## Verified (my own runs)

**Build + tests + lint:** `.\gradlew.bat :core:model:test :core:routing:test :pipeline:test :app:testDebugUnitTest :app:assembleRelease :app:assembleDebug :app:lintDebug --rerun-tasks` → exit 0 in 168 s. App unit tests: `TimetableUpdateManagerTest` 6/6 (good swap + backup + hooks, sha mismatch keeps the old DB and deletes the temp file, schema too new is rejected *before* download and sets the banner flag, corrupt DB fails `quick_check`, reload failure after swap restores the backup, seed newer/older than installed (Phase 1 S6)), `AppUpdateCheckerTest` 2/2 (numeric semver; drafts, prereleases and non-`app-v*` tags ignored), `LocalizationAndTimeTest` 3/3. Lint: **0 errors** (warnings: UnusedResources 44, LogNotTimber 5, UseKtx 2, OldTargetApi/UnusedAttribute/GradleDependency/ObsoleteSdkInt 1 each).

**Release APK audit** (`app-release-unsigned.apk`):
- **15,831,082 B** (< 30 MB target). `lib/` = arm64-v8a, armeabi-v7a, x86_64 (`libmaplibre.so`). The seed `assets/odhod_seed.bin` is 1,637,818 B (same size as the published `data-latest` asset).
- Badging: `app.odhod`, versionCode 1, versionName 1.0.0, targetSdk 36, `usesCleartextTraffic=false`, localeConfig present.
- Permissions: INTERNET, ACCESS_NETWORK_STATE, COARSE/FINE location, POST_NOTIFICATIONS, SCHEDULE_EXACT_ALARM, RECEIVE_BOOT_COMPLETED, plus library-merged WIFI_STATE, WAKE_LOCK, FOREGROUND_SERVICE and DYNAMIC_RECEIVER_NOT_EXPORTED.
- Release dex: 0 hits for `debug_manifest_url` / `10.0.2.2`, so the debug override is not in release.
- `releaseRuntimeClasspath`: 0 firebase/gms/play-services/analytics/crashlytics.
- URLs in `app/src/main`: only `https://arriva.si` (About link) and `https://tiles.openfreemap.org/styles/liberty`. The GitHub manifest and releases URLs live only in BuildConfig. No `alpetour` or `prometWS` anywhere.

**Strings:** `values` 143 keys = `values-sl` 143 keys; placeholders match. Plurals use one/two/few/other with correct forms for transfers, minutes, stops and reminders. No hard-coded `Text("…")`. About shows the unofficial notice, the DUJPP CC BY-SA 4.0 attribution, OSM/OpenFreeMap, the privacy line and the arriva.si ticket-price link, in both languages (seen on the device in SL).

**Code read:**
- `TimetableUpdateManager`: manifest fetch, schema gate before download, feedVersion compare, streamed SHA-256 into `.gz.tmp`, gunzip to `.new` in the same directory, `quick_check` + meta + row-count validation, then the swap.
- `TimetableRepository.atomicSwapAndReload`: under a mutex it closes the handle, copies live to `.bak`, `ATOMIC_MOVE`s the candidate in, and reloads; on failure it moves `.bak` back and reloads. The graph is fully in memory, so in-flight searches on the old graph are safe.
- `AppUpdateChecker`: `/releases`, `!draft && !prerelease && tagName.startsWith("app-v")`, highest semver, opens the browser URL.
- No `ZoneId.systemDefault`/`LocalDate.now()`/`Calendar`/`SimpleDateFormat` in `app/src/main`. The DatePicker converts with `ZoneOffset.UTC` both ways, so there is no off-by-one day in western time zones.

**On-device (`hermes`, API 33, debug APK, fresh install, airplane mode ON, verified `airplane_mode_on=1`):**

| Check | App shows | My oracle |
|---|---|---|
| Kranj AP → Ljubljana AP, Thu 17 Dec, from 04:00 | 04:25→05:04 A6330, 04:55→05:32 A6325, 05:10→05:55 A6320, 05:25→06:04 A6330, 05:35→06:12 A6325 … (14 journeys) | `oracle.py direct`: the same first five (trips 493775, 487300, 487229, 493776, 487304) ✅ |
| Same pair, 17 Dec from 21:30 | 21:30→22:15, 21:40→22:17, 22:10→22:43, 22:25→23:14, 23:10→23:43, **23:40→00:17 "+1 d"** | Oracle lists the same plus 22:05→22:50, which is correctly Pareto-dominated by 22:10→22:43 ✅ |
| Trip detail of the 23:40 | A6335 → Ljubljana AP, 23:40 → 00:17, "14 stops" intermediate | DB trip 493869: 14 intermediate stops, dep 23:40, arr 24:17 ✅ |
| **Christmas, Fri 25 Dec, from 04:00** | 05:00→05:37 A6325, 05:40→06:17 A6325, 06:40→07:46 A6196 + A6210 (→ Škofja Loka) | `oracle.py direct` first 05:00 / 05:40; `csa.py` from 05:41: ≤1 transfer arrives 07:46 via A6196 Kranj 06:40 → Škofja Loka 07:03, walk 29 m, A6210 07:10 → Ljubljana AP 07:46 ✅ (exact match) |
| **Device TZ `America/New_York`** (`date` = 15:52 EST) | Home "From 21:52" (Ljubljana time); recent search runs for Wed 16 Dec from 21:52; 25 Dec from 04:00 gives the identical 3 journeys | ✅ |
| Your after-midnight example (Ljubljana AP → Kamnik 23:30 → 00:26, trip 485348) | (your screenshot) | DB: dep 84600 s (23:30), arr 87960 s (24:26) ✅ |
| Manual "Check for updates" while offline | "Posodobitev ni uspela; obstoječi vozni red ostaja." No crash in logcat | ✅ |
| SL UI | Settings and About fully in Slovenian, "Vozni red z dne 16. 12. 2026 (feed 261216.1453580)", "Veljavnost 29. 12. 2025 – 2. 1. 2028" | matches the prompt's format ✅ |

**On-device timings (`OdhodPerf`, debug build):**
- Searches: 64.4 ms (first search, 14 journeys), 20.0 ms (late evening), 8.7 ms and 5.5 ms (holiday); all far under 300/800 ms.
- `index_load_ms`: **4,729** on the very first launch after a fresh install; **934, 830, 833, 1,158** on the next four cold starts (budget < 1.5 s). See S1.
- The N1 linear scan from Phase 3 does not show up in these timings, so it is closed.

My screenshots are in my scratchpad (not committed). I spot-checked yours in `docs/screenshots/phase4-*.png` and the rows in `docs/TESTING.md`; they agree with what I saw. I did not re-run check 8 (debug manifest override) myself; it's covered by the 6 update-manager unit tests plus your three update screenshots.

Emulator state restored: timezone back to its original `Europe/Budapest`, airplane mode off, app language back to System, emulator shut down (`adb devices` empty). **`hermes` is yours again.**

## Blocking
None.

## Should-fix (can land in Phase 5 or 6; I'll check them at those gates)
- **S1. First-launch index build is 4.7 s on the debug build** (budget "< 1.5 s at app start"). Later cold starts are 0.83–1.16 s, so this is most likely first-run dex/JIT cost on an unoptimised debug APK. The search screen stays usable meanwhile (it shows "Loading offline timetable…"). **Fix/evidence:** at the Phase 6 gate, measure `index_load_ms` on the **signed release APK** for a fresh install plus three cold starts, and put the numbers in `docs/TESTING.md`. If the first launch is still > 1.5 s, add a Baseline Profile (`androidx.baselineprofile`) covering `TimetableGraph.load`, or start the load from `Application.onCreate` (you already do it in the background), and record the decision in `docs/DECISIONS.md`.
- **S2. Ship only the languages the app has.** `aapt2 dump badging` lists `application-label` in about 85 locales, all from libraries. Add `androidResources { localeFilters += listOf("en", "sl") }` (AGP 9 DSL; formerly `resourceConfigurations`) in `app/build.gradle.kts`. It shrinks the APK and avoids partly translated system strings in other locales. Re-check the APK size after the change.

## Nits
- N1. **Slovenian dual in the stale-data plurals:** `freshness_stale_7d` and `freshness_stale_14d` use `%d dni` for `two`; it should be `%d dneva` (e.g. "star 102 dneva"). It only shows for ages of 102, 202 … days, but it's a one-line fix in `values-sl/strings.xml`.
- N2. **Mixed ti/vi register in SL:** "Poskusi znova", "Poskusi jutri" vs "Poskusite …", "Izberite …". Pick one. The friendly informal "ti" fits the app; if you keep "vi", be consistent.
- N3. "Blizu" as the nearby tab/title reads like an adverb. "V bližini" is the natural label.
- N4. **Autocomplete for "Ljubljana":** Ljubljana AP is the 5th suggestion, behind Kino Šiška, Tivoli, Trata and Šentvid (`weekly_departures` 2,333 each vs 2,308 for AP). Trips that *end* at AP don't count as its departures. That matches the prompt's ranking rule, so it's not a bug. A cheap improvement for Phase 5/6: count arrivals + departures ("stop events") for `weekly_departures`, so terminals rank first. Record it in DECISIONS.md if you change it.
- N5. Add `<uses-feature android:name="android.hardware.location" android:required="false"/>` (and `.gps`) to `AndroidManifest.xml`. The location permissions make the feature implicitly required. That's harmless for sideloading, but correct for any store and for phones without GPS.
- N6. `TimetableRepository.loadGraphLocked`: if `TimetableGraph.load` throws, the freshly opened `db` is never closed (`openDb` is assigned after the load). Close it in a `try/catch` before rethrowing.
- N7. Offline and bad-sha failures show the same "Could not complete update; existing timetable kept." A distinct "No internet connection; the timetable you have keeps working offline." for `IOException` before download would be friendlier.
- N8. Lint: 44 unused resources. Prune them before the release (Phase 6).

## Message for Neon
Phase 4 approved. On `hermes` (debug APK, fresh install, airplane mode) Kranj AP → Ljubljana AP for 17 Dec, the late-evening search with "+1 d", Christmas 25 Dec including the Škofja Loka transfer, and the same queries with the device in America/New_York all match my oracles exactly. Tests, lint, release APK (15.8 MB, 3 ABIs, no trackers, no debug override in release) and SL/EN string parity pass on my run. Two should-fix items for later gates: S1 measure the first-launch index build on the signed release APK (debug showed 4.7 s on first launch, 0.83–1.16 s after); S2 add `localeFilters` en/sl. Nits N1–N8 at your discretion; N1 (dneva) and N6 (close the DB on load failure) are one-liners. The emulator is shut down and restored. Start Phase 5.

VERDICT: PASS
GO: phase 5
