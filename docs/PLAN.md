# Implementation Plan — Odhod (Offline Arriva Slovenija Timetable)

Prepared against [BUILD-PROMPT.md](BUILD-PROMPT.md) and [CHECKLIST.md](reviews/CHECKLIST.md). All library versions below were verified directly against Google Maven (`dl.google.com/dl/android/maven2`) and Maven Central (`repo1.maven.org/maven2`) on 2026-12-16.

---

## 1. Verified Tooling & Dependency Matrix (`gradle/libs.versions.toml`)

### Build Toolchain (Pinned)
| Component | Planned Version | Verification / Notes |
|---|---|---|
| JDK | `21` (`21.0.12.1+1-LTS` installed) | Used locally and on GitHub Actions Ubuntu runner |
| Gradle Wrapper | `9.6.0` | Required minimum/default for AGP 9.5.x; pinned with `distributionSha256Sum=bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01` (Phase 0 S1) + validated in CI via SHA-pinned `gradle/actions/setup-gradle` (`v6.5.0`) |
| AGP (`com.android.application`) | `9.5.3` | Latest stable AGP 9.5.x. Uses AGP 9 built-in Kotlin (do **not** apply legacy `org.jetbrains.kotlin.android` in `:app`) |
| Kotlin (`jvm`, `plugin.compose`, `plugin.serialization`) | `2.4.21` | Latest stable Kotlin 2.4 patch; officially within KSP 2.3.15's supported range (`2.2.10`–`2.4.x`) |
| KSP (`com.google.devtools.ksp`) | `2.3.15` | Latest stable KSP2; mandatory under AGP 9 (replaces `kapt`) |
| `minSdk` / `targetSdk` / `compileSdk` | `26` / `36` / **`36`** | Approved at Phase 1 gate (`android-36` / `36.1` already installed; newer Compose 1.13.1 requires `minCompileSdk=37, minCompileMinorSdk=1`, i.e., `37.1`) |
| `applicationId` | `app.odhod` | Permanent; never changed after first shared APK |
| `abiFilters` | `arm64-v8a`, `armeabi-v7a`, `x86_64` | Single universal sideload APK; target **< 30 MB** (measured in Phase 4; `packaging.jniLibs.useLegacyPackaging = true` ready if uncompressed `.so` approaches limit) |

### Runtime & Test Dependencies (Verified Stable)
| Library | Version | Module(s) | `minCompileSdk` / Notes |
|---|---|---|---|
| `androidx.compose:compose-bom` | `2026.06.01` | `:app` | Pins `ui = 1.11.4`, `material3 = 1.4.0` (`minCompileSdk = 35`) |
| `androidx.core:core-ktx` | `1.18.0` | `:app` | `minCompileSdk = 36` (`1.19+` requires 37) |
| `androidx.activity:activity-compose` | `1.13.0` | `:app` | `minCompileSdk = 36` |
| `androidx.appcompat:appcompat` | `1.8.0` | `:app` | `minCompileSdk = 34`; required for `AppCompatDelegate.setApplicationLocales` across API 26–36 |
| `androidx.navigation:navigation-compose` | `2.10.2` | `:app` | Stable Nav2 Compose |
| `androidx.lifecycle:lifecycle-runtime-compose` / `viewmodel-compose` | `2.11.1` | `:app` | Lifecycle-aware Compose state |
| `com.google.dagger:hilt-android` (+ `hilt-compiler` via KSP) | `2.61` | `:app` | AGP 9 + Gradle 9 compatible |
| `androidx.hilt:hilt-work` / `hilt-navigation-compose` (+ `hilt-compiler` via KSP) | `1.4.0` | `:app` | `minCompileSdk = 34` |
| `androidx.room:room-runtime` / `room-ktx` (+ `room-compiler` via KSP) | `2.8.5` | `:app` | User DB only (favourites, recents, reminders, widget configs) |
| `androidx.datastore:datastore-preferences` | `1.3.0` | `:app` | Settings & update metadata |
| `androidx.work:work-runtime-ktx` | `2.12.0` | `:app` | `minCompileSdk = 35`; daily timetable check, weekly app-release check, 15-min widget refresh |
| `androidx.glance:glance-appwidget` / `glance-material3` | `1.2.0` | `:app` | `minCompileSdk = 35`; home screen widget |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core` / `android` | `1.11.0` | `:core:routing`, `:app` | Structured concurrency |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.13.0` | `:core:model`, `:pipeline`, `:core:routing`, `:app` | `manifest.json`, `last-run.json`, CLI `--json`, GitHub releases JSON |
| `com.squareup.okhttp3:okhttp` | `5.5.1` | `:pipeline`, `:app` | Downloads (`dujpp.si` in pipeline; GitHub Releases in app); binary-compatible with MapLibre |
| `org.maplibre.gl:android-sdk` | `13.8.0` | `:app` | AAR ~18.8 MB (all 4 ABIs); OpenFreeMap Liberty style URL in one constant (`MapConfig.STYLE_URL`) |
| `org.xerial:sqlite-jdbc` | `3.55.0.0` | `:pipeline`, `:core:routing` (CLI/test classpath **only**) | **Never** leaked to `:app` (`cliRuntime` / `testImplementation` in `:core:routing` so `:app` uses Android's `SQLiteDatabase`) |
| `org.junit:junit-bom` + `junit-jupiter` + `junit-platform-launcher` | `6.1.3` | `:pipeline`, `:core:routing` (tests) | JUnit 6 on JDK 21 with `useJUnitPlatform()` |
| `junit:junit` / `org.robolectric:robolectric` / `okhttp3:mockwebserver3` | `4.13.2` / `4.18.1` / `5.5.1` | `:app` unit tests | Update manager, Slovenian plurals, timezone formatting |
| `androidx.test.ext:junit` / `androidx.test:runner` / `espresso-core` | `1.3.0` / `1.7.0` / `3.7.0` | `:app` androidTest | Compose UI tests on `hermes` / `hermes36` |

**Module Dependency Boundaries (Strictly Enforced):**
- `:core:model` — `kotlin("jvm")`, `kotlin("plugin.serialization")`. **Zero Android plugins or dependencies.**
- `:core:routing` — `kotlin("jvm")`, depends on `:core:model`. **Zero Android plugins or dependencies.** `sqlite-jdbc` is isolated to `testImplementation` and a dedicated `cliRuntime` configuration used only by the `:core:routing:run` `JavaExec` task, so `:app` never receives `sqlite-jdbc`.
- `:pipeline` — `kotlin("jvm")`, `application`, depends on `:core:model`. **Zero Android plugins or dependencies.**
- `:app` — `com.android.application`, `kotlin("plugin.compose")`, `kotlin("plugin.serialization")`, `ksp`, `hilt`. Depends on `:core:model` and `:core:routing`. **Zero** Firebase, GMS, Play Services, Crashlytics, Analytics, or Ads libraries.

---

## 2. Timezone, Service-Day & Calendar Specification

### Canonical Time Functions (in `:core:model`)
All transit calculations and displays use **`Europe/Ljubljana`**, regardless of `ZoneId.systemDefault()`. Zero calls to `ZoneId.systemDefault()`, `LocalDateTime.now()` without zone, or fixed `+ 86400` day shifts anywhere in the codebase.

```kotlin
val LJUBLJANA_ZONE: ZoneId = ZoneId.of("Europe/Ljubljana")

fun serviceDayStart(serviceDate: LocalDate): Instant =
    serviceDate.atTime(12, 0).atZone(LJUBLJANA_ZONE).minusHours(12).toInstant()

fun gtfsTimeToInstant(serviceDate: LocalDate, secondsSinceServiceDayStart: Int): Instant =
    serviceDayStart(serviceDate).plusSeconds(secondsSinceServiceDayStart.toLong())
```

Verified behaviour across DST boundaries:
- `2027-03-27`: start `2027-03-26T23:00Z` → `25:30:00` = `2027-03-28 01:30+01:00`, `26:30:00` = `2027-03-28 03:30+02:00`.
- `2027-03-28` (spring, 23 h gap from `27`): start `2027-03-27T22:00Z` → `01:00:00` = `2027-03-28 00:00+01:00`, `08:00:00` = `2027-03-28 08:00+02:00`.
- `2027-10-30`: start `2027-10-29T22:00Z` → `24:30:00` = `2027-10-31 00:30+02:00`.
- `2027-10-31` (autumn, 25 h gap from `30`): start `2027-10-30T23:00Z` → `06:00:00` = `2027-10-31 06:00+01:00`.

### Calendar Expansion & Bitset Encoding
- A `service_id` is active on date $d$ iff:
  $$\big(\text{calendar}[s]\text{ exists} \land \text{weekday}(d)=1 \land \text{start\_date} \le d \le \text{end\_date} \land \neg\text{exception}_2(s,d)\big) \;\lor\; \text{exception}_1(s,d)$$
- Range: `feed_start` to `feed_end` inclusive (from `feed_info.txt`), `numDays = ChronoUnit.DAYS.between(feedStart, feedEnd) + 1`.
- **Bit layout (documented identically in `docs/DATA.md`):**
  - `dayIndex = ChronoUnit.DAYS.between(startDate, date).toInt()` (`0` = `start_date`; outside `0 until numDays` → `false`).
  - `byteIndex = dayIndex ushr 3`, `bitOffset = dayIndex and 7` (**LSB-first**: mask `1 shl bitOffset`).
  - Active iff `(bits[byteIndex].toInt() and (1 shl bitOffset)) != 0`.
  - Byte array size: `(numDays + 7) / 8` bytes (~92 bytes for ~735 days).

---

## 3. Phase 2 — Data Pipeline (`:pipeline`) & Nightly GitHub Publishing

### Pipeline Steps
1. **CLI interface:**
   - `--output-dir <path>` (default `pipeline/build/out`, never repo root — Phase 0 S2)
   - `--cache-dir <path>` (default `data-cache`, gitignored)
   - `--input-zip <path>` (optional: bypass HTTP download and compile an already-downloaded GTFS zip — requested by Claude)
   - `--url <url>` (default `https://dujpp.si/gtfs/dujpp-ijpp.zip`)
   - `--today <YYYY-MM-DD>` (optional override for deterministic gate tests; default `LocalDate.now(LJUBLJANA_ZONE)`)
   - `--min-routes`, `--min-trips`, `--min-stop-times`, `--min-smoke-trips` (default `300`, `4000`, `80000`, `30`; overridable only in tests for gate-failure verification)
2. **Download (`GtfsDownloader`):**
   - HTTP GET via OkHttp with persisted `ETag` and `Last-Modified` metadata in `--cache-dir`, sending `If-None-Match` / `If-Modified-Since`.
   - Up to 3 retries with exponential backoff (e.g. 2 s, 6 s, 18 s) on network errors or 5xx.
   - Computes `source_sha256` of the zip.
3. **Streaming GTFS Reader (`GtfsParser`):**
   - Reads entries directly from `ZipFile` / `ZipInputStream` and **skips `shapes.txt` completely** (zero memory spent on 128 MB shapes).
   - Strict CSV parsing handling UTF-8 BOM, quoted commas, and exact header names from `docs/BUILD-PROMPT.md`.
   - **Times parsed as `Int` seconds** (`H * 3600 + M * 60 + S`, allowing `H >= 24`; never `LocalTime.parse`).
4. **Arriva-Only Agency Filter (Fail-Loud):**
   - Select agencies where `agency_name.trim().startsWith("Arriva")` (case-sensitive prefix `"Arriva"`).
   - **Throw fatal error and exit non-zero if zero agencies match.** Never fall back to all agencies.
   - Cascade filter: `routes` → `trips` → `stop_times` → `stops` (only stops referenced by Arriva `stop_times`) → `services` (only services referenced by Arriva trips) → `route_networks`/`networks`.
5. **Precomputation:**
   - **Stations:** Group Arriva stops by exact `stop_name` (preserving č/š/ž byte-for-byte). Position = arithmetic centroid `(avg lat, avg lon)`.
     - `name_folded`: lowercase (`Locale.ROOT`) first, map `đ → d`, `č → c`, `š → s`, `ž → z`, `ć → c`, then `Normalizer.Form.NFD` and strip `\p{InCombiningDiacriticalMarks}` so any remaining accented Latin characters (including uppercase inputs like `ŠENTVID`) fold cleanly.
     - **Far-apart same-name station guard (Phase 1 S3):** Compute each station's max pairwise walking distance across its stops; store `max_station_spread_m` in `meta`. Never create `same_station = 1` footpaths exceeding `1,500 m` walking distance (log every affected station name and stop pair) so future feeds with distant same-name stops can never "teleport" passengers.
     - `weekly_departures`: count of Arriva stop departures across the 7 days starting on `today` (in `Europe/Ljubljana`), summed across all stops of the station, for autocomplete ranking.
   - **Patterns & FIFO Split:**
     - Group trips by `(route_id, exact ordered list of stop_ids)`.
     - Sort trips in each base group by `(dep_s[0], arr_s[last], trip_id)`.
     - Greedily assign each trip to the first existing FIFO sub-pattern whose last trip `prev` satisfies `prev.arr_s[seq] <= trip.arr_s[seq]` **and** `prev.dep_s[seq] <= trip.dep_s[seq]` for **every** `seq` in `0 until stopCount`. Otherwise open a new sub-pattern.
     - Verify 0 overtaking violations after splitting; log base pattern count, final pattern count, and `pattern_splits` count (and persist in `meta`).
     - Record `pattern_direction(pattern_id, last_station_id)` using the station of the pattern's last stop (`seq = stopCount - 1`).
   - **Service Bitsets:** Expand `calendar.txt` + `calendar_dates.txt` per Section 2.
   - **Footpaths:**
     - Compute pairwise haversine distances ($R = 6{,}371{,}000\text{ m}$) using a spatial grid index (no slow $O(N^2)$ surprises, exact for all pairs $\le 1{,}000\text{ m}$ + all same-station pairs).
     - `meters = Math.round(haversineMeters * 1.3).toInt()`.
     - `seconds = if (meters == 0) 0 else ceil(meters / (1.25 * 60.0)).toInt() * 60` (4.5 km/h = 1.25 m/s, rounded up to whole minutes).
     - Store **both directions** `(u, v)` and `(v, u)`, no self-loops (`u != v`), whenever (`u.station_id == v.station_id` AND `meters <= 1500`, `same_station = 1` — exempt from user `maxWalkMeters` at query time, guarded against > 1,500 m teleportation per S3) OR `meters <= 1000` (`same_station = 0`).
6. **SQLite Schema (`odhod.db`, `PRAGMA page_size=4096`, `VACUUM`, `PRAGMA integrity_check`):**
   - `meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)` — `schema_version` (`"1"`), `feed_version`, `feed_start`, `feed_end`, `built_at_utc`, `source_url`, `source_sha256`, `agency_name`, `attribution` (`"Vir podatkov: DUJPP (nap.si), licenca CC BY-SA 4.0"`), `routes`, `trips`, `stops`, `stations`, `stop_times`, `services`, `patterns`, `pattern_splits`, `footpaths`, `max_station_spread_m`.
   - `station(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE, name_folded TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, weekly_departures INTEGER NOT NULL)` + index on `name_folded`.
   - `stop(id TEXT PRIMARY KEY, idx INTEGER NOT NULL UNIQUE, station_id INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL)` (dense integer `idx` `0..N-1` enables O(1) array indexing in RAPTOR!).
   - `route(id TEXT PRIMARY KEY, idx INTEGER NOT NULL UNIQUE, short_name TEXT NOT NULL, long_name TEXT NOT NULL, color TEXT, text_color TEXT, network TEXT)`.
   - `pattern(id INTEGER PRIMARY KEY, route_id TEXT NOT NULL)`.
   - `pattern_stop(pattern_id INTEGER NOT NULL, seq INTEGER NOT NULL, stop_id TEXT NOT NULL, PRIMARY KEY (pattern_id, seq)) WITHOUT ROWID`.
   - `pattern_direction(pattern_id INTEGER PRIMARY KEY, last_station_id INTEGER NOT NULL)`.
   - `trip(id TEXT PRIMARY KEY, pattern_id INTEGER NOT NULL, service_id TEXT NOT NULL, sort_order INTEGER NOT NULL)` (`sort_order` preserves exact FIFO ordering within `pattern_id`!).
   - `stop_time(trip_id TEXT NOT NULL, seq INTEGER NOT NULL, arr_s INTEGER NOT NULL, dep_s INTEGER NOT NULL, PRIMARY KEY (trip_id, seq)) WITHOUT ROWID`.
   - `service(id TEXT PRIMARY KEY, start_date TEXT NOT NULL, bits BLOB NOT NULL)`.
   - `footpath(from_stop TEXT NOT NULL, to_stop TEXT NOT NULL, meters INTEGER NOT NULL, seconds INTEGER NOT NULL, same_station INTEGER NOT NULL, PRIMARY KEY (from_stop, to_stop)) WITHOUT ROWID`.
   - Document final schema and bitset format in `docs/DATA.md`.
7. **Safety Gates (Atomic Staging — Never Leave Bad Files in `--output-dir`):**
   - Build in a temp staging directory first. Verify ALL gates before moving outputs into `--output-dir`:
     1. At least 1 matching Arriva agency.
     2. `routes >= 300`, `trips >= 4000`, `stop_times >= 80000`.
     3. `feed_end >= todayLjubljana.plusDays(30)`.
     4. `odhod.db.gz` size `<= 15 MB` (target `<= 5 MB`; log actual size).
     5. `PRAGMA integrity_check` returns `"ok"`.
     6. **Busiest-day smoke query:** across `[today, today + 6]` in `Europe/Ljubljana`, pick the date with the most active Arriva trips; query direct Arriva trips `"Kranj AP"` → `"Ljubljana AP"` on that date; require `>= 30` direct trips.
   - Only after all gates pass: move `odhod.db`, `odhod.db.gz`, `manifest.json`, and `last-run.json` into `--output-dir`.
8. **GitHub Repository & Nightly Workflow (`.github/workflows/nightly-data.yml`):**
   - Repo: `Itsmetibo/odhod` (public; created after `GO: phase 2`; send `question: ready to push` to Claude before the first push).
   - Workflow triggers: `schedule: - cron: '30 2 * * *'` + `workflow_dispatch:`.
   - `permissions: contents: write, issues: write, actions: write`.
   - `concurrency: { group: nightly-data, cancel-in-progress: false }`.
   - Steps: SHA-pinned `actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1` (`v7.0.1`, `fetch-depth: 0`), `actions/setup-java@d1374f8ac74474200d16ef8ecee22c7ae7a51880` (`v6.3.0`, JDK 21), `gradle/actions/setup-gradle@e8fca55a592a1b6a1217db26eec54c8faaf5aceb` (`v6.5.0`, wrapper validation enabled), run `./gradlew :pipeline:run --args="--output-dir pipeline/build/out --cache-dir data-cache"` (`set -euo pipefail`, no `continue-on-error`). No URL-override workflow input in production; forced failure is tested on a temporary branch and deleted afterwards.
   - Upload (asset order enforced per S5): create `data-latest` prerelease if missing (`gh release view data-latest || gh release create data-latest --prerelease --title "Latest Arriva Timetable Data" --notes "Nightly Arriva Slovenija timetable compiled from DUJPP GTFS (nap.si), licensed under CC BY-SA 4.0."`), upload `odhod.db.gz` **first**, then `manifest.json` **last** (`--clobber`), and keep `--prerelease` set.
   - Keep-alive commit to `main` (`data/last-run.json`, bot identity `github-actions[bot]`): commit when `feedVersion`/`sha256`/`stats` changed OR `>= 7` days since the last commit to `data/last-run.json` (checked via `git log -1 --format=%ct -- data/last-run.json`, updating `lastCheckedAtUtc` so the 7-day commit has a clean diff), with a 3-attempt `git pull --rebase && git push` retry loop, followed by belt-and-braces `gh api -X PUT repos/${{ github.repository }}/actions/workflows/nightly-data.yml/enable` (Phase 1 N3).
   - Failure/recovery issues: on `failure()`, ensure `data-pipeline` label exists and comment on existing open issue (or create one); on `success()`, comment and close any open `data-pipeline` issue.
9. **Phase 2 Tests:**
   - Plain-text diffable GTFS fixtures under `pipeline/src/test/resources/` (no committed `.zip`/`.db` — Phase 0 N1): Arriva filter + no-Arriva failure, station grouping, diacritic folding (`Šentvid`/`đ`/`ć`/`č`/`ž`), footpaths (same-station > 1000 m kept, cross-station ≤ 1000 m kept, > 1000 m dropped, ceil-minute rounding, no self-loops), calendar expansion (weekdays, type-2 removal, type-1 addition, calendar_dates-only service), times `>= 24:00:00`, FIFO overtaking pattern split, and every safety gate tripping cleanly.
   - Tagged `@Tag("live")` smoke test running on the real DUJPP zip and printing stats + Kranj AP → Ljubljana AP next-weekday departures.

---

## 4. Phase 3 — Route-Finding Engine (`:core:routing`, Pure Kotlin)

### Data Structures (Compact Primitive Arrays)
`TimetableGraph` loaded once from `TimetableSource` (Android `SQLiteDatabase` in `:app`, `sqlite-jdbc` in JVM CLI/tests):
- Stops indexed `0 until stopCount`: `stopStationIdx: IntArray`, `stopLat: DoubleArray`, `stopLon: DoubleArray`, `stopIds: Array<String>`.
- Stations indexed `0 until stationCount`: `stationNames: Array<String>`, `stationNamesFolded: Array<String>`, `stationWeeklyDepartures: IntArray`, CSR `stationStopOffsets: IntArray` + `stationStops: IntArray`.
- Patterns indexed `0 until patternCount`: `patternRouteIdx: IntArray`, `patternLastStationIdx: IntArray`, CSR `patternStopOffsets: IntArray` + `patternStops: IntArray`, CSR `stopPatternOffsets: IntArray` + `stopPatterns: IntArray` + `stopPatternSeqs: IntArray` (which patterns serve each stop and at what `seq`).
- Trips & StopTimes (zero per-stop-time objects):
  - CSR `patternTripOffsets: IntArray` (FIFO-sorted trips per pattern).
  - `tripServiceIdx: IntArray`, `tripIds: Array<String>`, `tripTimeOffsets: IntArray`.
  - Flat `arrSeconds: IntArray` and `depSeconds: IntArray` (for trip `t` at stop `seq`: index `tripTimeOffsets[t] + seq`).
  - `patternMinDep: IntArray`, `patternMaxArr: IntArray` for fast pruning across service days.
- Services: `serviceStartEpochDay: IntArray`, `serviceNumDays: IntArray`, `serviceBits: Array<ByteArray>`.
- Footpaths: CSR `footpathOffsets: IntArray`, `footpathToStop: IntArray`, `footpathMeters: IntArray`, `footpathSeconds: IntArray`, `footpathSameStation: BooleanArray`.

### Transfer & Footpath Rules (Exact — Also Logged in `docs/DECISIONS.md`)
1. **Usable footpaths:** `(u, v)` is usable iff `sameStation == true` OR `meters <= maxWalkMeters` (default `400`, range `200..1000`). Self-loops do not exist.
2. **Minimum transfer time (`minTransferSeconds = minTransferMinutes * 60`, default `180 s`, range `60..600 s`):**
   - Applies to **every transfer between two distinct trips** (additive model):
     - Same-stop transfer ($u = v$): next trip boardable iff `dep >= arr + minTransferSeconds`.
     - Walking transfer ($u \neq v$, footpath walk duration $w$): passenger arrives at $v$ at `arr + w`; next trip boardable iff `dep >= arr + w + minTransferSeconds`.
   - Does **not** apply to:
     - Initial origin walk (e.g., "My location" walk from GPS to origin stops: boardable iff `dep >= queryStart + originWalkSeconds`).
     - Final destination walk (alighting at $u$ and walking to target stop $v \in B$: arrival at target is `arr + w`).
     - Staying on the same trip through intermediate stops (same-trip continuity — never a transfer).
3. **Round 0 origin footpaths & no consecutive walks (Phase 1 S2):**
   - For a station search (`A → B`), round 0 seeds all `stop_id`s of Station A (`originWalkSeconds = 0`) **and** relaxes usable footpaths (`sameStation || meters <= maxWalkMeters`) from those origin stops to nearby stops (still zero `minTransferSeconds` on that initial walk; if a stop is reached by both 0-walk and walk, keep the shorter 0-walk).
   - For a `"My location"` search, origin stops are already reached by an initial walk from the user's GPS coordinate, so round 0 does **not** chain another footpath after them.
   - In rounds `k >= 1`, footpaths are relaxed only from stops reached by a ride leg in round `k` — never chaining walk → walk.
4. **Same-trip continuity:** Never count remaining on the same trip as a transfer, and never board the exact same `(tripIdx, serviceDate)` instance twice.
5. **Origin & destination stops:**
   - Station search (`A → B`): origin set = all `stop_id`s of Station A (`originWalkSeconds = 0`); target set = all `stop_id`s of Station B.
   - `"My location"` search: origin set = all stops of every station whose walking distance `round(haversine(userPos, stationCentroid) * 1.3) <= 1000 m`, each seeded with its walking leg `(meters, ceil(meters / 75.0) * 60)`.

### Algorithm: Range-RAPTOR Across Service Days $\{D-1, D, D+1\}$
- Anchor query epoch `baseEpochSec = serviceDayStart(queryDate).epochSecond`.
- For each candidate service day $S \in \{D-1, D, D+1\}$, compute exact `dayOffsetSec = (serviceDayStart(S).epochSecond - baseEpochSec).toInt()` (automatically 23 h / 25 h on DST days) and precompute `BooleanArray` of active `serviceIdx` on $S$.
- Because trips within each `(pattern, S)` slice are strictly FIFO-ordered and share the exact same `dayOffsetSec`, binary search over active trips of `(pattern, S)` is $O(\log T)$ and 100% immune to cross-day overtaking!
- **Range-RAPTOR loop:**
  - Collect all distinct effective origin departure instants (`stopDepSec - originWalkSec`) within `[windowStart, windowEnd]` across all origin stops and active `(pattern, S)` slices.
  - Iterate unique departure times **latest → earliest**, maintaining round-by-round best arrival tables (`bestRide[k][stop]` and `bestAny[k][stop]`) with full journey backpointers per `(round, stop)`.
  - For each round $k = 1 .. (\text{maxTransfers} + 1)$:
    1. Mark patterns serving stops improved in round $k-1$ (keeping earliest marked `seq` per pattern).
    2. Scan each marked `(pattern, S)` slice: maintain active boarded trip; at each `seq`, relax `bestRide[k][stop]` if `arr < bestRide[k][stop]` and `arr < targetBest`; attempt to catch an earlier trip via binary search when `bestAny[k-1][stop] + (if (k == 1) 0 else minTransferSeconds)` allows an earlier departure.
    3. Relax usable footpaths from stops improved by riding in round $k$ into `bestAny[k][toStop]`.
    4. Stop early if no stops were marked.
  - Extract journeys reaching any target stop, convert all offsets back to `Instant` (`Instant.ofEpochSecond(baseEpochSec + offset)`), apply exact **Pareto pruning** on `(departure >=, arrival <=, transfers <=)` (tie-break: shorter total walk metres, then deterministic trip ID order), and sort ascending by `(departure, arrival, transfers)`.

### JVM CLI Search Tool (`:core:routing:run` & `:core:routing:installDist`, Phase 1 S4)
Requested by Claude for differential testing against `oracle.py`:
- Single query:
  ```powershell
  .\gradlew.bat :core:routing:run --args="--db <path>\odhod.db --from 'Kranj AP' --to 'Maribor AP' --date 2026-12-17 --time 06:00 [--window 180] [--max-transfers 3] [--min-transfer 3] [--max-walk 400] [--json]"
  ```
- Batch mode (loads `TimetableGraph` **once**, reads UTF-8 lines `from;to;date;time[;window;maxTransfers;minTransfer;maxWalk]`, writes one JSON Lines record per query echoing the query parameters):
  ```powershell
  core\routing\build\install\routing\bin\routing.bat --db <path>\odhod.db --batch queries.txt
  ```
- Provided via `:core:routing:installDist` (isolating `sqlite-jdbc` strictly to the distribution/CLI/test classpath so `:app` never receives `sqlite-jdbc`).
Outputs Pareto-optimal journeys (human-readable or structured `--json` / JSONL) with route short name, `tripId`, `serviceDate`, from/to `stopId` & station name, ISO-8601 instants in `Europe/Ljubljana` (`+01:00` / `+02:00`), and walk legs with `meters` and `seconds`.

### Phase 3 Tests & Benchmarks
- Hand-made pure-Kotlin fixtures with expected journeys documented in comments:
  1. Direct trip
  2. 1 transfer
  3. 2 transfers
  4. Transfer missed by `minTransferTime` (and caught at `minTransferTime - 1 min`)
  5. Walking transfer between same-name stops (including > `maxWalkMeters`, verifying exemption)
  6. Walking transfer between different stations (respecting `maxWalkMeters` and additive `minTransferTime`)
  7. After-midnight trip from `D-1`
  8. **Spring DST (`2027-03-28`) & Autumn DST (`2027-10-31`) after-midnight trips** asserting exact reference UTC & `Europe/Ljubljana` instants
  9. Overtaking pair (pipeline FIFO split + engine finds the faster trip)
  10. Exception day with no service (holiday removal)
  11. Pareto pruning (faster 2-transfer journey + slower direct journey: both kept; dominated journey removed)
  12. Earlier / Later windows (including cross-midnight)
  13. Same-trip continuity (loop/through trip never counted as a transfer)
  14. Device default TZ set to `America/New_York` produces byte-identical results
  15. `"My location"` multi-station origin set with walking times
  16. Origin footpath in round 0 (Phase 1 S2: station A has no departure, but a stop 300 m away does)
- JVM benchmark test on the real `odhod.db`: verify graph load `< 1.5 s`, direct search `< 300 ms`, 3-transfer search (including Kranj AP → Maribor AP) `< 800 ms`.

---

## 5. Phase 4 — Android App Core (`:app`)

### Data Layer (Strictly Separated Databases)
- **Timetable DB (`<filesDir>/timetable/odhod.db`):**
  - Read-only (`SQLiteDatabase.openDatabase(..., OPEN_READONLY)`), wrapped in `TimetableDatabaseHolder` with a coroutine `Mutex` for safe swaps.
  - **Bundled seed & APK-update upgrade check (Phase 0 N2, Phase 1 S6):** Gradle task `:app:copyBundledSeed` copies `pipeline/build/out/odhod.db.gz` → `app/src/main/assets/odhod.db.gz` and **fails with an actionable error** if missing. On app startup, check the installed DB against the bundled seed: if the installed DB is missing, fails `PRAGMA quick_check`, has `schema_version != SUPPORTED_SCHEMA_VERSION`, **or** the bundled seed's `feed_version`/`built_at_utc` is newer than the installed DB, unpack and replace via the same atomic swap (covered by an update-manager unit test).
  - Background index loader warms `TimetableGraph` at app startup (`Dispatchers.Default`) while UI renders immediately, logging load & query timings in `BuildConfig.DEBUG` only.
- **User DB (Room `odhod_user.db`):**
  - Completely separate SQLite file; never modified by timetable swaps.
  - Entities: `FavouriteRouteEntity`, `FavouriteStationEntity`, `RecentSearchEntity`, `DepartureReminderEntity`, `WidgetConfigEntity`.
- **Settings (DataStore Preferences):**
  - Theme, max transfers (`0..4`, default `3`), min transfer min (`1..10`, default `3`), max walk metres (`200..1000`, default `400`), update timestamps, `schemaTooNew`, dismissed `app-v*` tag, debug-only manifest URL override.

### Timetable & App Update Managers
- **`TimetableUpdateManager`:**
  - Single `BuildConfig.DATA_MANIFEST_URL = "https://github.com/Itsmetibo/odhod/releases/download/data-latest/manifest.json"`. Any debug-only manifest URL override for Emulator Check 8 lives strictly in `app/src/debug/` (non-exported, completely absent from `release` manifest/APK per Phase 1 N2).
  - Exact order: fetch `manifest.json` → check `schemaVersion <= 1` (if newer: keep old DB + set banner flag) → compare `feedVersion` → download `.gz.tmp` → **verify SHA-256 before gunzip** (on mismatch: delete temp, keep old DB, treat as silent "retry next time" without an error banner per Phase 1 S5) → gunzip to `odhod.db.new` (same dir) → `OPEN_READONLY` + `PRAGMA quick_check` + sanity query → acquire mutex, close DB, backup `odhod.db` → `odhod.db.bak`, atomic `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)` → reopen + rebuild `TimetableGraph` (restore `.bak` on any failure) → refresh widgets + revalidate reminders.
  - Scheduled daily via WorkManager (`NetworkType.CONNECTED`, `requiresBatteryNotLow = true`), plus on app foreground if `> 6 h` since last check, plus manual button in Settings.
- **`AppUpdateChecker`:**
  - Weekly check against `GET https://api.github.com/repos/Itsmetibo/odhod/releases`.
  - Filter `!draft && !prerelease && tag_name.startsWith("app-v")`; semantic version compare (`1.10.0 > 1.9.0`). Dismissible banner opening the release APK URL via `ACTION_VIEW`. Never auto-installs.

### Core UI (P0 Screens, Material 3, Non-Arriva Branding)
- **Visual identity:** Clean transit slate-indigo + warm amber accent palette (dynamic colour on Android 12+; zero Arriva turquoise or logos). App name: `"Odhod"`.
- **Home / Search:** From & To station fields + swap button, Today / Tomorrow / Date picker chips, Time picker (defaults to now in `Europe/Ljubljana`), Search button, Freshness indicator (`> 7 d` subtle line, `> 14 d` banner, `> feedEnd` hard warning), App-update banner.
- **Station Autocomplete:** In-memory diacritic-folded index over ~1,968 stations (`< 50 ms`, offline). Matches prefix and word-interior tokens; ranks by recent/favourite first, then exact prefix, then `weekly_departures`.
- **Results:** Journey cards showing `HH:MM → HH:MM`, duration, transfer badge with Slovenian plurals, line chips, walk icon, Earlier / Later buttons, empty state with suggestions.
- **Trip Detail:** Leg timeline with line badge, factual `"→ <last station>"` / `"smer <last station>"` direction stand-in (never labeled headsign), expandable intermediate stops + times, transfer wait (`"Prestop: X min"`), walk legs (`"Peš X min (Y m)"`), Share (plain text), Save route, Remind me.
- **About:** Version, DUJPP CC BY-SA 4.0 attribution (exact required wording in SL & EN), `"© OpenStreetMap contributors, OpenFreeMap"`, privacy note, unofficial disclaimer (`"Odhod ni uradna aplikacija družbe Arriva."` / `"Odhod is not an official Arriva app."`), and `ACTION_VIEW` link to `https://arriva.si` for ticket prices.
- **APK Size Check in Phase 4:** Build `:app:assembleRelease` (or unsigned release if keystore is Phase 6 — we'll measure release minified APK in Phase 4!), inspect `aapt2` / `unzip -l` ABIs and sizes, verify `< 30 MB` and zero unwanted transitive dependencies.

---

## 6. Phase 5 — Extras (P1), Localization & Accessibility

1. **Favourites & Recents:** Star routes (`A → B`) and stations; Home lists favourites with live offline next departure computed via `:core:routing`, followed by last 10 recents; swipe-to-delete; survives timetable swaps.
2. **Departure Reminders:** 5 / 10 / 15 / 30 min before first departure (computed from `Europe/Ljubljana` instant). Request `POST_NOTIFICATIONS` on Android 13+ only on first reminder. Check `canScheduleExactAlarms()`: exact alarm when permitted, else dialog offering `ACTION_REQUEST_SCHEDULE_EXACT_ALARM` or inexact fallback with `"lahko zamudi nekaj minut / may be a few minutes late"`. Reschedule on `RECEIVE_BOOT_COMPLETED`. Revalidate after timetable swaps and notify if trip removed. List and cancel from Settings/Reminders. Tested on both `hermes` (API 33) and `hermes36` (API 36).
3. **Nearby Stops + Map:**
   - Platform `LocationManagerCompat` only (no Google Play Services location!). Request `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` while-in-use only on first use, with clear rationale.
   - **Nearby list (offline):** nearest stations with distance, walk time, and next departures (line + `"→ last stop"`).
   - **Map (MapLibre 13.8.0 + `MapConfig.STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"`):** offline friendly fallback message; online shows GeoJSON clustered station markers, user location dot, `"© OpenStreetMap contributors, OpenFreeMap"` attribution, tap-to-open bottom sheet with next departures + `"Od tu / From here"` & `"Do tu / To here"`.
   - `"Moja lokacija / My location"` option in Search From field seeding all stations within 1 km with walking times.
4. **Glance Home Screen Widget:** Pick favourite route during configuration (graceful `"no favourites yet"` state), show next 3 offline departures + `"posodobljeno HH:MM"`, tap deep-links to Results, provide preview layout/image, schedule 15-min `WorkManager` periodic refresh **only while ≥ 1 widget exists** (cancelled when last widget is removed), also refresh on timetable swap.
5. **Settings & Per-App Language:** Language (`system` / `sl` / `en`) via `AppCompatDelegate.setApplicationLocales` + `locales_config.xml`; theme (`system` / `light` / `dark`); max transfers (`0–4`); min transfer (`1–10 min`); max walk (`200–1,000 m`, default `400`, feeding the engine with same-station exempt); timetable freshness & manual check; active reminders; About.
6. **Localization & Accessibility:**
   - Zero hard-coded UI strings (`:app:lintDebug` `HardcodedText`/`SetTextI18n` = 0, key parity between `values/strings.xml` and `values-sl/strings.xml`).
   - Natural Slovenian copy with complete `one`/`two`/`few`/`other` plurals (`1 prestop, 2 prestopa, 3 prestopi, 5 prestopov`; `1 minuta, 2 minuti, 3 minute, 5 minut`) and locale dates (`"čet, 17. 12."` / `"Thu, 17 Dec"`).
   - TalkBack `contentDescription` on every interactive control, touch targets `>= 48 dp`, 200% font scale resilience, contrast `>= 4.5:1`, light & dark verified with screenshots.
7. **P2 Stretch (Only After All P0 + P1 Verified):** Simplified Douglas–Peucker shapes (≤ 2 MB) on map + "Arrive by" search — deferred until all P0/P1 tests and screenshots are green.

---

## 7. Phase 6 — Full Verification, Signed Release APK & `HANDOFF.md`

- Generate release keystore outside repo at `%USERPROFILE%\.odhod\release.jks` (referenced via gitignored `keystore.properties`; never committed; location documented in `HANDOFF.md` without passwords).
- Build `.\gradlew.bat :app:assembleRelease` with R8/minify enabled and verified ProGuard rules (MapLibre, Room, Hilt, Glance, kotlinx.serialization). Output `Odhod-v1.0.0.apk`, verify `< 30 MB` and `apksigner verify --verbose --print-certs`.
- Install release APK fresh on `hermes` in airplane mode and verify Kranj AP → Ljubljana AP, real 1-transfer journey, and Kranj AP → Maribor AP (all Arriva).
- Verify scheduled `nightly-data.yml` run (`--event schedule`), `data/last-run.json` bot commit, and forced-failure `data-pipeline` issue open + auto-close cycle.
- Complete all scripted checks (1–9) and screenshots in `docs/screenshots/`, record test cases in `docs/TESTING.md`, write honest `HANDOFF.md`, and await Claude's Phase 6 `VERDICT: PASS` + release approval before publishing `app-v1.0.0`.

---

## 8. Phase 1 Gate Decisions (Resolved by Claude on User's Behalf)

1. **`compileSdk = 36` approved** with Compose BOM `2026.06.01` + `core-ktx 1.18.0` (avoiding `platforms;android-37` / `37.1` platform churn; future AAR checks will inspect `minCompileMinorSdk` and `minAndroidGradlePluginVersion` as well).
2. **Gradle `9.6.0` (pinned SHA-256) + AGP `9.5.3` + Kotlin `2.4.21` + KSP `2.3.15` + Hilt `2.61` approved.**
3. **Additive transfer-time rule (`dep >= arr + walkSeconds + minTransferSeconds`) + round-0 origin footpaths confirmed** identically for `:core:routing` and Claude's `oracle.py`.
4. **Forced-failure workflow test:** temporary test branch with a broken URL run via `workflow_dispatch --ref <branch>`, then branch deleted (no URL override input in production workflow).
