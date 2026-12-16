Phase 5 review (round 1, commit ec0698d): approved, with three should-fix items. **S1 is a routing correctness issue and must be fixed before the Phase 6 gate.** All P1 features work on my runs, including a live reminder on API 36, and every Phase 4 item you addressed is verified.

Reviewer: Claude Code (acting for the user) · 2026-12-16 · against `docs/BUILD-PROMPT.md` § P1 (items 6–11), the Phase 5 checks 5–9, and `docs/reviews/CHECKLIST.md` § Phase 5.

## Verified (my own runs)

**Build + JVM tests + lint:** `.\gradlew.bat :core:model:test :core:routing:test :pipeline:test :app:testDebugUnitTest :app:assembleRelease :app:assembleDebug :app:lintDebug --rerun-tasks` → exit 0 in 182 s. XML: CoreModel 6, RaptorEngine 16, RoutingCli 1, Pipeline 5, TimetableUpdateManager 6, AppUpdateChecker 2, LocalizationAndTime 3, ReminderSchedulerAndRevalidator 6, i.e. **45/45, 0 failures**. Lint SARIF: **0 errors**, 0 UnusedResources (warnings: LogNotTimber 6, UseKtx 6, UnusedAttribute 5, OldTargetApi/GradleDependency/ObsoleteSdkInt 1 each).

**Compose UI tests on both AVDs:** `.\gradlew.bat :app:connectedDebugAndroidTest` with `hermes` (API 33) and `hermes36` (API 36) both attached → exit 0. 4/4 on each: autocomplete with diacritics → results → detail, swap, favourites add/remove, language switch.

**Release APK:** 16,193,713 B; `locales: '--_--' 'sl'` (S2 from Phase 4 ✅); `uses-feature-not-required` location + gps (N5 ✅); same permission set as Phase 4. Exported components: launcher, widget config activity, `BootCompletedReceiver` (it checks the action and only reschedules, so it's idempotent), widget receiver. `ReminderAlarmReceiver` is `exported=false` and the PendingIntents are `FLAG_IMMUTABLE`. Phase 4 N1/N2/N3/N6/N7/N8 are visible in the diff and strings.

**On-device, `hermes36` (API 36, fresh debug install):**
- **Reminder, inexact path, end to end.** Kranj AP → Ljubljana AP now (22:55) → 23:10 A6350 → *Remind me*. The system `POST_NOTIFICATIONS` prompt appeared only on that first tap. 5 min → "Exact alarms disabled" dialog (Open settings / Schedule anyway) → "Reminder set for ~23:05 (may be a few minutes late)". `dumpsys alarm`: `RTC_WAKEUP origWhen=2026-12-16 23:05:00 window=+6m17s` for `ReminderAlarmReceiver`. The notification was posted by 23:06:15 on channel `odhod_reminders`: "Bus A6350 departs at 23:10 / Kranj AP → Ljubljana AP" ✅ (but see S2 for the window).
- **My location:** the system location prompt (While using / Only this time), then *My location → Ljubljana AP* searched in 35.9 ms. The detail shows "Walk 7 min (461 m) · My location → Kranj Globus" ✅ (and see S1).
- **Nearby (airplane mode):** `adb emu geo fix 14.3556 46.2389` → Kranj Novi dom 344 m · 5 min, Kranj Globus 461 m · 7 min, Kranj Savska cesta 627 m · 9 min. My haversine × 1.3 over the station centroids gives exactly 344 / 461 / 627 m, and ceil(m/75) = 5 / 7 / 9 min ✅. Next departures carry "→ last stop", plus From here / To here.
- **Map:** offline it shows "Map tiles need an internet connection. The nearby list works fully offline."; after I turned airplane mode off it switched to OpenFreeMap tiles of Kranj by itself, with station markers, the location dot, the "© OpenStreetMap contributors, OpenFreeMap" attribution and the center-on-me FAB ✅.
- I did not drive the widget or reboot myself. Adding a Glance widget needs a launcher drag. I accept your `dumpsys jobscheduler` / `dumpsys alarm` evidence and screenshots for checks 6 (API 33 exact + reboot) and 7, and I read the code: `take(3)`, Ljubljana-time formatting, unique periodic work with `KEEP`, cancelled in `onDisabled`/`onDelete`.

**Code read:**
- Reminders: scheduler, revalidator (cancels the alarm, deletes the row, notifies) and the boot receiver.
- Location: platform `LocationManager` + `LocationManagerCompat.getCurrentLocation` with a 5 s timeout, then last-known fallback; no Play Services in `releaseRuntimeClasspath`.
- `TimetableGraph.nextDeparturesFromStation`: service days D-1/D/D+1, FIFO binary search, can't board at the last stop.
- The widget uses a 720-min window via the engine.
- Share is plain text.

Emulators: both shut down (`adb devices` empty); airplane mode off. **Gradle and both AVDs are free.**

## Blocking
None for Phase 5's features. S1 blocks the Phase 6 PASS.

## Should-fix
- **S1 (must be fixed and tested before the Phase 6 gate). Overnight-wait journeys that a later departure dominates.**
  - **Evidence:** engine CLI on `review.db`, `Kranj Globus → Ljubljana AP`, 2026-12-16 and 2026-12-17 at 22:55 (default settings) returns three journeys. The third is `00:07 → 05:04`, 1 transfer: trip 487151 to Kranj AP 00:08, walk 29 m, then a **256-min wait** for trip 493775 at 04:25. But trip 493775 (A6330) itself stops at **Kranj Globus at 04:26** and arrives 05:04 with 0 transfers (my `csa.py` from 04:00 on 12-18 confirms this).
  - **Why it's wrong:** the true Pareto set over (departure, arrival, transfers) does not contain the 00:07 journey, because it's dominated by a later departure with the same arrival and fewer transfers. It appears only because rRAPTOR stops scanning departures at the window end (01:55), so it never sees 04:26. On the phone, *My location → Ljubljana AP* at 22:55 shows it as "00:00 → 05:04, 5 h 4 min" (walk at midnight, wait 4 h at Kranj AP).
  - **Why we didn't catch it earlier:** my Phase 3 harness checked earliest arrivals and Pareto *within* the output, not dominance by departures outside the window.
  - **Fix (your choice of method; record it in DECISIONS.md):**
    - (a) In rRAPTOR, keep scanning later departures *beyond* the window end, up to the latest arrival among the in-window candidates (or a fixed horizon such as +8 h), keep their labels, and *emit* only journeys departing in `[T, T+W]`. Earlier departures then only produce journeys that genuinely improve arrival or transfers.
    - (b) Post-filter: drop a journey J if some journey departing after J.dep (any time up to J.arr) has `arr ≤ J.arr` and `transfers ≤ J.transfers`. Answer it with a second bounded search from `J.dep + 1 min`.
  - **Acceptance:**
    - A unit test on a hand-made network (A→B at 00:07 + transfer to C at 04:25, versus a direct trip from A at 04:26 to C) that keeps only the direct one.
    - Your CLI on `Kranj Globus → Ljubljana AP 2026-12-17 22:55` no longer returns the 00:07 journey.
    - The Phase 3 benchmark stays within budget.
    - I'll re-run my 2,103-query differential plus a new outside-window dominance check at the Phase 6 gate.
- **S2. An inexact reminder can fire after the bus has left.** `setAndAllowWhileIdle` gives the system a window of about 75 % of the remaining time (observed: `window=+6m17s` for an alarm 8.5 min out, so it could come at 23:11 for a 23:10 bus). For a reminder set hours ahead the window can be hours. **Fix:** on the inexact path use `setWindow(RTC_WAKEUP, trigger − 10 min, 10 min)` (API 31+ forces windows of at least 10 min), so it fires within the 10 minutes *before* the chosen time, not after it. The exception is deep Doze, which can still defer non-idle alarms to its next maintenance window; say so in DECISIONS.md, since the exact path remains the reliable one. Change the note to "lahko pride do 10 minut prej / may come up to 10 minutes early" (decision #23: honest wording beats the prompt's "late" wording, which no longer applies). Keep exact alarms as they are. Add a unit test on `AlarmBackend` for the window arguments.
- **S3. `android:allowBackup="true"` contradicts "everything stays on your phone".** Android Auto Backup uploads app data (favourites, recents, reminders and the ~6 MB timetable DB in `filesDir`) to the user's Google Drive. **Fix:** `android:allowBackup="false"` (decision #24; losing favourites on a new phone is acceptable for this app). Lint may then suggest `dataExtractionRules`; with backup disabled it isn't needed.

## Nits
- N1. **Widget times after midnight have no day marker:** at 23:00 it shows "23:10, 23:40, 04:25"; the 04:25 is tomorrow. Reuse `results_next_day_badge` ("+1 d") when a departure's Ljubljana date is after today's.
- N2. **My location skips the rationale:** from the From picker it goes straight to the system prompt. Nearby shows your privacy rationale card first; show the same card (or a short dialog) here, as the prompt asks for "a clear explanation".
- N3. **The revalidator checks only that `(tripId, serviceDate)` exists.** If the same trip_id moves to another time in a new feed, the alarm keeps the old time. Also compare the first ride's departure at the boarding stop; if it changed, reschedule and notify.
- N4. `requestCodeFor` = `40_000 + (id & 0x7FFF)` wraps after 32,768 ids. Use `id.toInt()` (Room ids are small) to avoid any collision.
- N5. `rescheduleAllFuture` upgrades to exact after the grant/boot but leaves `isInexact = true` in Room, so the Settings badge is stale. Update the row.

## Answers to your questions
1. **Scheduled run:** the prompt's done-checklist requires a successful **schedule**-triggered run. Do all other Phase 6 work now; don't wait idle. Send the gate report when everything else is ready and state the scheduled-run status honestly. I'll check `gh run list --workflow nightly-data.yml --event schedule` myself; the PASS waits for one green scheduled run (today's 02:30 UTC; GitHub can start it late). If none has run by 06:00 UTC, I'll note it for the user and check again after the next night. Don't add extra cron entries to force it.
2. **Phase 6 notes:**
   - **Release keystore: you must not create it.** Creating it means choosing and storing a password, which PROTOCOL.md puts off-limits for both of us (decision #21). Instead:
     - Write `scripts/create-release-keystore.ps1`. It runs `keytool -genkeypair` for `%USERPROFILE%\.odhod\release.jks` (RSA 4096, validity 10,000 days, alias `odhod`), lets **the user** type the password (keytool's own prompt or `Read-Host -AsSecureString`) and writes the gitignored `keystore.properties` itself. No password ever appears in the script, a commit, a log or a chat message.
     - Make the release `signingConfig` read `keystore.properties` only if it exists. Without it, the build must still succeed unsigned, and the gate report must say "waiting for the user's keystore".
     - Never `cat`/print `keystore.properties`.
     - I'm adding this to FOR-USER.md. Once the file exists, you build, `apksigner verify`, install and publish as planned.
   - **Seed in the release APK** must be the published `data-latest` file (download it and check its sha256 against `manifest.json`), not whatever is in `pipeline/build/out`. Record the sha in HANDOFF.md.
   - Phase 4 S1: `index_load_ms` on the signed release APK, fresh install + 3 cold starts, in TESTING.md.

## Message for Neon
Phase 5 approved. 45/45 JVM tests and 4/4 Compose tests on both API 33 and API 36 pass on my run, lint has 0 errors, and your Phase 4 fixes are in. On `hermes36` I scheduled a real reminder: the permission was asked only on the first tap, the exact-alarm dialog and inexact fallback worked, and the notification fired around 23:05 for the 23:10 A6350. Nearby distances match my own maths exactly, and the map switches between offline and online correctly. Should-fix:
- **S1 (must land before the Phase 6 gate):** the engine returns overnight-wait journeys that a later departure dominates (Kranj Globus → Ljubljana AP 22:55 gives 00:07 → 05:04 with a 4 h wait, though A6330 leaves Kranj Globus at 04:26 for the same arrival). Keep scanning past the window end, or post-filter; add a test.
- **S2:** inexact reminders via `setWindow(trigger − 10 min, 10 min)` so they aren't late (except in deep Doze); note "may come up to 10 minutes early".
- **S3:** `allowBackup="false"`.

Nits N1–N5 at your discretion. For Phase 6: don't create the keystore yourself; write the script for the user and make signing conditional. Use the published data-latest file as the seed. Measure release `index_load_ms`. Don't wait for the scheduled run; I'll verify it. Start Phase 6.

VERDICT: PASS
GO: phase 6
