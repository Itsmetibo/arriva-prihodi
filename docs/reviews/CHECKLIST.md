# Odhod: reviewer checklist (Claude Code)

The reviewer works from this file at every gate. Neon builds; Claude verifies. **Every tick needs evidence I produced myself** (a command plus its output, or file:line). Neon's report is a claim, not evidence.

Findings go to `docs/reviews/phase-<N>.md`, ranked **blocking / should-fix / nit**, and end with a "Message for Neon" block.

**Before anything heavy** (Gradle, emulator, the 39 MB feed download), ask the user whether Neon is idle.

## Reviewer toolbox (this PC)

| Need | How |
|---|---|
| SQL against `odhod.db` | No `sqlite3` CLI. Use `python -I -c "import sqlite3; ..."` (SQLite 3.49.1), or reviewer scripts in `docs/reviews/tools/`. |
| Timezone maths | Windows Python has no tzdata, so use **jshell** (JDK 21) for Europe/Ljubljana. |
| adb | `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe` (not on PATH) |
| APK tools | `%LOCALAPPDATA%\Android\Sdk\build-tools\36.0.0\{apksigner,aapt2}` (35.0.0, 36.0.0, 36.1.0 and 37.0.0 are installed) |
| Raw feed | Reuse Neon's cached zip (`/data-cache/`) if it's there. Otherwise ask before downloading 39 MB. Extract it into its own empty folder in the scratchpad. |
| Independent oracle | `docs/reviews/tools/oracle.py` (stdlib only, written at Phase 2). It reads the **raw GTFS zip**, not Neon's DB, and computes Arriva counts, active trips per date, direct trips between two station names on a date, and a Connection Scan earliest-arrival. It's for differential testing against the pipeline and the engine. |

**Original prompt sha256** (before the Phase 0 move):
`511047e300dc9312cc86491d4ba7bff7812525e6a8745d7b0262471ff819810b` (`arriva-app-build-prompt.md`, 304 lines).

### Reference instants (computed with jshell, Europe/Ljubljana, "noon minus 12 h")
| Service day | Service-day start (UTC) | Note |
|---|---|---|
| 2027-03-27 (Sat) | 2027-03-26T23:00Z | `25:30` → 2027-03-28 **01:30+01:00**; `26:30` → **03:30+02:00** |
| 2027-03-28 (Sun, spring) | 2027-03-27T22:00Z (= 23:00 local on the 27th) | gap from the previous start is **23 h**; `01:00:00` → 2027-03-28 **00:00+01:00**; `08:00` → 08:00+02:00 |
| 2027-10-30 (Sat) | 2027-10-29T22:00Z | `24:30` → 2027-10-31 **00:30+02:00** |
| 2027-10-31 (Sun, autumn) | 2027-10-30T23:00Z (= 01:00+02:00) | gap is **25 h**; `06:00` → **06:00+01:00**. A naive "previous start + 24 h" gives **05:00**, which is wrong. |

Holidays: 2026-12-25 and 2027-01-01 are both **Fridays**, so reduced service must come from calendar_dates, not from the weekday.

---

## Phase 0: environment + skeleton

| # | Check | How |
|---|---|---|
| 0.1 | Tool table is real | Re-run `java -version`, `git --version`, `gh auth status`, `android --version`, `adb version`, `emulator -list-avds` (hermes is there), and `ls` the SDK `platforms/` and `build-tools/`. Diff against Neon's table. Today the SDK has platforms 33/36/36.1 and build-tools 35.0.0/36.0.0/36.1.0/37.0.0. |
| 0.2 | Prompt moved, **unchanged** | `sha256sum docs/BUILD-PROMPT.md` equals the hash above, and `arriva-app-build-prompt.md` is gone from the root. |
| 0.3 | git initialised, nothing secret or large tracked | `git status`, `git log --stat`, `git ls-files`. No `local.properties`, `*.jks`, `*.keystore`, `keystore.properties`, `*.zip`, `*.db`, `*.db.gz` or build dirs. |
| 0.4 | `.gitignore` covers the rules | It has `local.properties`, `keystore.properties`, `*.jks`, `*.keystore`, `*.zip`, `/data-cache/`, `build/`, `.gradle/`, `.idea/` (or a sensible subset) and the pipeline outputs (`odhod.db*`, `manifest.json` outside test resources). Prove it with `git check-ignore -v` on sample paths. |
| 0.5 | Skeleton builds from a path with a space | `.\gradlew.bat help` and `.\gradlew.bat projects`: modules `:core:model`, `:core:routing`, `:pipeline`, `:app`. The wrapper jar and properties are committed. Gradle version and distribution checksum noted. |
| 0.6 | Versions pinned, not guessed | `gradle/libs.versions.toml` exists. Spot-check AGP, Kotlin and Compose BOM against the current stable releases (web). Note compileSdk and whether it would need 37 (that requires asking the user). |
| 0.7 | Module boundaries | `:core:model`, `:core:routing` and `:pipeline` apply only `kotlin("jvm")`: no Android plugin, no Android dependencies. |
| 0.8 | `local.properties` | It has `sdk.dir` with escaped backslashes and is **git-ignored**. |
| 0.9 | AGENTS.md content and size | Under 8 KB (`wc -c`). It contains: a 3-line mission; the hard rules (official GTFS only, Arriva only, **never arriva.si / prometWS.alpetour.si**, offline-first, no invented prices/platforms/headsigns, no Arriva branding, no data collection); the module map; build/test/run commands; "never claim done without test output"; string-resource and Slovenian plural rules (one/two/few/other); commit and secret rules; and the CC BY-SA attribution. |
| 0.10 | Nothing beyond Phase 0 | No GitHub repo created (`gh repo view <login>/odhod` fails or the user approved it), no large downloads, no emulator system images installed without asking. |

## Phase 1: plan review (read-only)

Read the plan against the prompt. **Blocking** if it skips or gets wrong any of these:
- [ ] Service-day handling: the D and D-1 sets, the "noon minus 12 h" start per day via `ZonedDateTime`, no fixed 24 h shift, all output in Europe/Ljubljana regardless of `ZoneId.systemDefault()`.
- [ ] Calendar semantics exactly as the prompt states (weekday AND range AND no type-2) OR type-1. Bitset index = days since feed_start. Bit order is documented.
- [ ] Pattern FIFO split (comparing at **every** stop, arrival and departure) plus a split-count log and a test.
- [ ] RAPTOR/range-RAPTOR (not a custom Dijkstra). Pareto on (dep, arr, transfers). Footpath relaxation after each round. Same-trip continuity. Where the min transfer time applies (same stop? within a station? on top of walking?) is defined and written in DECISIONS.md.
- [ ] Same-station footpaths always kept and exempt from the walk limit.
- [ ] Pipeline safety gates, the busiest-day smoke query, failing hard on no agency, publishing **only after** the gates pass.
- [ ] Workflow: keep-alive commit (on change, or ≥ 7 days), the `data-pipeline` issue opened/commented/closed, `data-latest` as a **prerelease**, `--clobber`, and `concurrency:` so two runs can't race.
- [ ] Update manager steps in order: sha256 → gunzip temp → quick_check + sanity → atomic swap + backup → index rebuild → widgets + reminders. The old file is kept on any failure.
- [ ] The app-update check uses `/releases`, filters `app-v*` non-prereleases and compares versions semantically.
- [ ] A test hook for the reviewer: **ask Neon for a JVM CLI** (e.g. `.\gradlew.bat :core:routing:run --args="--db odhod.db --from 'Kranj AP' --to 'Maribor AP' --date 2026-12-17 --time 06:00 --json"`). It lets me diff the engine against `oracle.py` on random OD pairs. If the plan doesn't offer one, request it now.
- [ ] Places where the plan deviates or guesses (library versions, compileSdk 37?) are flagged as questions, not decided silently.

## Phase 2: data pipeline + GitHub publishing (highest risk #1)

**Tests and code**
- [ ] `.\gradlew.bat :pipeline:test --rerun-tasks`: count the tests and read every fixture under `pipeline/src/test/resources/`. Required: no-Arriva → failure; station grouping; folding (`Šentvid`→`sentvid`, `đ`→`d`, `ć`→`c`); footpaths; weekday rules; a type-2 holiday removal; a type-1 addition; times ≥ 24:00; each safety gate tripping. Tests must assert values, not just "non-empty".
- [ ] Agency filter: `agency_name.startsWith("Arriva")`, and it throws when there's no match. No "all agencies" fallback anywhere (`grep -rn "agency" pipeline/src/main`).
- [ ] Times are parsed as **seconds** with hours > 24 allowed (no `LocalTime.parse`).
- [ ] Download: ETag/Last-Modified honoured, 3 retries with backoff, `shapes.txt` streamed past (not loaded).
- [ ] Hard rules: `grep -rniE "arriva\.si|alpetour|prometWS" --include=*.kt --include=*.kts --include=*.yml .` finds hits only in the About link and docs.

**The built DB** (run the live pipeline after asking the user; SQL via Python):
- [ ] `PRAGMA page_size` = 4096, `PRAGMA integrity_check` = ok, no `shape` tables (or simplified only, ≤ 2 MB, P2).
- [ ] `meta`: schema_version, feed_version, feed_start/end, built_at_utc, source_url, source_sha256, agency_name, stats.
- [ ] Counts are in range against `oracle.py` on the **same** zip: routes ≈ 519, trips ≈ 8,117, stop_times ≈ 155,662, stops ≈ 3,679, services ≈ 146, and **`SELECT count(*) FROM stop_time WHERE arr_s>=86400 OR dep_s>=86400` ≈ 89**. Exact equality with the oracle is required, not just "in range".
- [ ] Stations: `count(DISTINCT name)` = the oracle's station count (≈ 1,968). Every stop maps to exactly one station. Names are byte-identical to the feed (č/š/ž preserved). `name_folded` is correct on a sample of 50.
- [ ] **Calendar bitsets**: decode the bits in Python for **every service on 2026-12-24, 12-25, 12-26, 2027-01-01, a normal Tue, a Sat, a Sun, feed_start and feed_end**, and compare with the oracle's raw calendar + calendar_dates evaluation. **Zero mismatches** required. Check bit order and off-by-one at both ends.
- [ ] Active trips on 2026-12-25 vs 2026-12-18 (both Fridays): the holiday must be clearly lower, and must equal the oracle.
- [ ] **Patterns FIFO**: for every pattern, sort its trips by the first departure; at every seq, arr and dep must be non-decreasing. One SQL/Python query, **0 violations**. Also: every trip in a pattern has exactly that pattern's stop sequence. The split count is logged and plausible.
- [ ] `pattern_direction` = the station of the pattern's last stop (sample 20 against the raw stop_times).
- [ ] Footpaths: all same-station pairs present in **both directions** with `same_station=1`. Every other pair has `meters ≤ 1000`, `meters ≈ haversine × 1.3` (sample check), and `seconds = ceil(meters / 1.25 / 60) × 60`. No self-loops.
- [ ] Smoke query reproduced independently: Kranj AP → Ljubljana AP on the busiest day of the next 7 days, ≥ 30 direct trips, equal to the oracle. Also Thu 2026-12-17: 90 trips, first A6330 04:25→05:04 (it will drift; only the same-zip equality counts).
- [ ] `odhod.db.gz` ≤ 5 MB. The `manifest.json` sha256 and sizeBytes match the file (`sha256sum`). Dates are ISO. `schemaVersion` = 1.

**Safety gates actually stop publishing**
- [ ] Read `nightly-data.yml`: the upload/commit steps run only after the pipeline exits 0 (`set -euo pipefail`, no `continue-on-error`, no `|| true`). Gate thresholds: routes < 300, trips < 4,000, stop_times < 80,000, feed_end < today + 30, db.gz > 15 MB, smoke < 30. Busiest day = the most active trips over the next 7 days, in **Ljubljana dates**.
- [ ] Run a gate failure locally (e.g. a fixture or flag that forces trips < 4,000) and confirm a non-zero exit and that no output is written where the uploader would pick it up.

**Workflow and GitHub** (`gh` read-only commands only)
- [ ] `on: schedule: cron '30 2 * * *'` + `workflow_dispatch`. `permissions: contents: write, issues: write`. JDK 21 on ubuntu. A `concurrency:` group.
- [ ] Keep-alive: commits `data/last-run.json` to `main` as a bot identity, **only when changed OR ≥ 7 days since the last commit**. Check the 7-day logic for real (not "always commit", which is noisy but OK; not "never when unchanged", which is **blocking**). Push conflicts handled (pull --rebase / retry).
- [ ] Failure issue: label `data-pipeline` is created if missing; it comments on an existing open issue instead of duplicating; it auto-closes on success (`if: failure()` / `if: success()` steps).
- [ ] `gh release view data-latest --json isPrerelease,assets` → `isPrerelease: true`, assets `odhod.db.gz` + `manifest.json`. `curl -sIL https://github.com/<owner>/odhod/releases/download/data-latest/manifest.json` → 200. The downloaded sha equals the manifest.
- [ ] `gh run list --workflow nightly-data.yml` shows a green run. The log shows dujpp.si was reachable from the runner.
- [ ] Repo name `odhod`, owner = `gh api user --jq .login`, public. No secrets beyond `GITHUB_TOKEN`.
- [ ] The derived DB carries the CC BY-SA 4.0 note (release notes / README / meta).

## Phase 3: routing engine (highest risk #2)

**Tests exist and assert the right thing** (read each one; the expected journey must be in a comment and asserted exactly):
- [ ] direct · 1 transfer · 2 transfers · transfer missed by min transfer time (and caught at min − 1 min) · walking transfer between same-name stops · after-midnight trip from D-1 · **the same after-midnight trip on 2027-03-28 and 2027-10-31, asserting the instants in the reference table above** · overtaking pair (pipeline split + engine finds the faster one) · exception day with no service · Pareto (fast with 2 transfers + slow direct: both kept) · Earlier/Later windows · same-trip continuity (a loop/through trip is not counted as a transfer) · device TZ set to another zone (e.g. `America/New_York`) gives identical output.
- [ ] `.\gradlew.bat :core:routing:test --rerun-tasks`: all green, count recorded.
- [ ] No Android imports in `core/` (`grep -rn "import android" core/`).

**Code reading**
- [ ] RAPTOR structure: rounds k ≤ maxTransfers+1, marked stops, route scan with the earliest-trip lookup (binary search over FIFO-sorted trips), footpaths relaxed after each round, target pruning. Range-RAPTOR iterates departures **latest → earliest**, reusing labels.
- [ ] Min transfer time applies between different trips (as documented). Boarding the same trip again isn't a transfer. A walk leg isn't counted as a transfer by itself.
- [ ] The max-walk filter excludes `same_station=1` edges from the limit. The origin "My location" set uses walking times to stations within 1 km.
- [ ] Time conversion: one function, `serviceDayStart(date) = date.atTime(12,0).atZone(Europe/Ljubljana).minusHours(12)`. Nothing uses `ZoneId.systemDefault()`, `LocalDateTime.now()` without a zone, or `+ 86400` to move between days (`grep -rnE "systemDefault|86400|24 \* 60 \* 60" core/`).
- [ ] Data held in primitive arrays (IntArray etc.), not one object per stop_time.

**Differential test against the oracle** (my own, on the real DB):
- [ ] 200 random station pairs × 3 dates (a weekday, Saturday, 2026-12-25) × 3 start times. For each one, the engine's earliest arrival at the first departure ≥ t must equal `oracle.py` CSA's earliest arrival under the same rules (min transfer time, footpaths, walk limit). **Any mismatch is blocking** until explained.
- [ ] Pareto property on engine output: no journey is dominated by another in the same result. Sorted by departure. No duplicates.
- [ ] Every leg is checked against the DB: the trip runs on that service day, the stop order is right, the times match `stop_time`.
- [ ] **Kranj AP → Maribor AP** finds an all-Arriva journey with transfers (agency check on every leg's route).
- [ ] Performance: the JVM benchmark meets the budget (index < 1.5 s, direct < 300 ms, 3 transfers < 800 ms). The JVM is faster than the emulator, so the on-device timings from Phase 4 logcat are what count.

## Phase 4: app core (highest risk #3)

**Build and size** (ask first)
- [ ] `.\gradlew.bat :app:testDebugUnitTest --rerun-tasks` green. Required: update manager (sha mismatch → old kept; schema too new → old kept + banner; good → swap; backup restore), Slovenian plural selection, Europe/Ljubljana formatting with a different default TZ.
- [ ] `:app:assembleRelease` (or debug if signing isn't ready yet). APK size **< 30 MB**. `aapt2 dump badging` / `unzip -l`: `lib/` has exactly `arm64-v8a`, `armeabi-v7a`, `x86_64`. The breakdown is reported if it's over.
- [ ] Dependency tree (`:app:dependencies --configuration releaseRuntimeClasspath`) has **no** firebase, crashlytics, play-services, gms, analytics, ads or tracking libraries.
- [ ] Manifest: `applicationId app.odhod`, minSdk 26, targetSdk 36. Permissions minimal: INTERNET, ACCESS_NETWORK_STATE, location (coarse/fine), POST_NOTIFICATIONS, SCHEDULE_EXACT_ALARM (not `USE_EXACT_ALARM`, which Play reserves for alarm apps; acceptable for sideloading but question it), RECEIVE_BOOT_COMPLETED. `android:localeConfig` is present.

**Network and branding**
- [ ] Every URL in the app source is grep'd. Only `github.com` / `api.github.com` / `objects.githubusercontent.com` and the OpenFreeMap tile host, plus the About link to arriva.si (an `ACTION_VIEW` intent, never fetched). Manifest URL = **one** BuildConfig field. Map style = one constant.
- [ ] No Arriva logo or turquoise; the app name is "Odhod". The About screen has the unofficial notice and the CC BY-SA 4.0 DUJPP attribution in both languages.

**Data handling** (code reading + emulator)
- [ ] Timetable DB opened `OPEN_READONLY`; the seed unpacked from assets on first launch (and on a corrupt file). The Room user DB is a **separate file**.
- [ ] Update manager: sha256 verified **before** gunzip. Temp file in the same directory. Open + `quick_check` + sanity query. Open handles closed or the engine paused during the swap. Atomic rename (`Files.move(ATOMIC_MOVE)` or `renameTo` on the same filesystem). Backup kept; restored on failure. Then index rebuild → widget refresh → reminder re-validation.
- [ ] Emulator check 8: point a debug build at a local manifest (Neon must provide the mechanism). Good file → swap (feed_version in Settings changes). Bad sha → old data. schemaVersion 2 → banner + old data. Verify each by reading `meta` from the device file (`adb exec-out run-as app.odhod cat databases/…`).
- [ ] App-update check: `GET /repos/<owner>/odhod/releases`, filter `!prerelease && tag startsWith app-v`, semantic compare (1.10.0 > 1.9.0), weekly, dismissible, never auto-installs.
- [ ] Freshness UI thresholds: 7 d subtle line, 14 d banner, past feedEnd hard warning.

**Correctness on the emulator** (compare every screenshot with the DB/oracle)
- [ ] Fresh install → **airplane mode** (`adb shell cmd connectivity airplane-mode enable`) → Kranj AP → Ljubljana AP. The first rows equal the DB/oracle for that date.
- [ ] 1-transfer pair from `docs/TESTING.md`: confirm with the oracle that there's really no direct trip.
- [ ] Late evening (≈ 23:00) returns after-midnight trips with the right date.
- [ ] 2026-12-25 and 2027-01-01 show the reduced service, with counts equal to the oracle.
- [ ] **Device timezone switched** (`adb shell service call alarm 3 s16 America/New_York` or set it in Settings): the same search shows identical Ljubljana times.
- [ ] Autocomplete: "sentvid" → Ljubljana Šentvid, "kranj" ranks Kranj AP high, a word inside a name matches, < 50 ms.
- [ ] On-device timing logs (logcat, debug): index build < 1.5 s, searches < 300 / 800 ms.
- [ ] The "→ last stop" label is the only direction shown. No prices, platforms or headsigns anywhere.
- [ ] Hard-coded strings: `:app:lintDebug` HardcodedText/SetTextI18n = 0, plus `grep -rnE 'Text\("[^"]' app/src/main`. Every `values/strings.xml` key exists in `values-sl/` (script diff). Plurals in `values-sl` have `one`/`two`/`few`/`other` for transfers and minutes.

## Phase 5: extras

- [ ] **Favourites/recents**: add/remove/swipe; "next departure" is live and correct against the DB; at most 10 recents; they survive a timetable swap (separate DB).
- [ ] **Reminders**: POST_NOTIFICATIONS asked only on first use (API 33 and API 36). Exact allowed → fires on time (≈ 6 min test, timestamped). Exact denied (`adb shell appops set app.odhod SCHEDULE_EXACT_ALARM deny` on 33; the default on 36) → explanation + settings intent or inexact fallback with the "may be a few minutes late" note. After `adb reboot`, `adb shell dumpsys alarm | grep app.odhod` shows it rescheduled. After a swap that removes the trip, the user is notified. Listable and cancellable. Alarms are computed from Ljubljana instants.
- [ ] **Nearby + map**: `adb emu geo fix 14.3556 46.2389`. The list (offline) shows distances, walking times, next departures with line + "→ last stop", checked against the DB. The location permission is "while in use" only, with a rationale. The map offline shows a friendly message. Online: markers clustered, sheet with From here / To here. "© OpenStreetMap contributors, OpenFreeMap" visible. Uses `LocationManagerCompat`, no play-services-location. "My location" origin = stations within 1 km with walk times.
- [ ] **Widget**: config picks a favourite; 3 departures + "posodobljeno HH:MM"; tap opens results; "no favourites" state; preview image; a 15-min worker exists **only while a widget exists** (`adb shell dumpsys jobscheduler | grep app.odhod`); refreshes after a swap.
- [ ] **Settings**: language via the per-app locale API (`AppCompatDelegate.setApplicationLocales` + `locales_config.xml`); theme; max transfers 0–4; min transfer 1–10; walk 200–1,000 m (default 400) actually feeds the engine (test: same query, different walk setting, different results). Check for updates works.
- [ ] **Accessibility**: `adb shell settings put system font_scale 2.0` → home/results/detail screenshots without clipping. `uiautomator dump`: every clickable node ≥ 132 px (48 dp × 2.75 on the Pixel 5) and has a content-desc or text. Light + dark. Contrast spot-checked.
- [ ] **Slovenian quality**: read every `values-sl` string. Natural, short, correct plurals and date formats ("čet, 17. 12."); no machine-translation tone.
- [ ] Compose UI tests (`connectedDebugAndroidTest`, ask first): search→results→detail, diacritics autocomplete, swap, favourites, language switch.

## Phase 6: release + definition of done

- [ ] All unit tests green (I re-run them and paste the counts). Benchmark within budget.
- [ ] `gh run list --workflow nightly-data.yml --event schedule` → at least one **schedule** success. `git log --oneline -- data/last-run.json` shows bot commits. `gh issue list --label data-pipeline --state all` shows the forced-failure issue, opened and then closed.
- [ ] Keystore **outside the repo** (`%USERPROFILE%\.odhod\release.jks`). `git log --all --name-only` contains no `*.jks`, `keystore.properties` or passwords (`git grep -niE "storePassword|keyPassword" $(git rev-list --all)`). `keystore.properties` is git-ignored.
- [ ] `apksigner verify --verbose --print-certs Odhod-v1.0.0.apk`: v2/v3 scheme, not the debug cert. R8 on (`mapping.txt` exists), size < 30 MB.
- [ ] Fresh install of the **release** APK on hermes, airplane mode: Kranj AP → Ljubljana AP + a real 1-transfer journey + Kranj AP → Maribor AP (Arriva only).
- [ ] Screenshots for every feature in both languages exist in `docs/screenshots/` and match what I see myself.
- [ ] `HANDOFF.md` has the module map + data flow, exact commands, test numbers, deviations, **honest known issues** (I review those first), and the keystore location without the password.
- [ ] `app-v1.0.0` not published without the user's approval. Android Studio sync is confirmed by the user, not by Neon.

## Standing checks at every gate

- `git status` clean or explained; `git log` has small commits with clear messages; no secrets or large files (`git ls-files | xargs ls -la | sort -k5 -n | tail`).
- `grep -rniE "arriva\.si|alpetour|prometWS"` in the code: only the About link.
- `docs/DECISIONS.md` updated for every judgment call. Prompt contradictions were raised, not silently worked around.
- Every claim in Neon's gate report was re-verified or marked "not verified" in my review.
