# Build prompt: "Odhod", an offline Arriva Slovenija timetable app

Written for **Gemini 4 Neon in Google Antigravity**. Afterwards, **Claude Code reviews and tests** the result.

---

## Part A: Before you paste (for you, not for Neon)

Do these once, in order:

1. **Install Android Studio** (latest stable). The `C:\Program Files\Android` folder on this PC is empty. Open it once so it finishes SDK setup, and confirm the **hermes** emulator appears in Device Manager.
2. **Install the Android add-on in Antigravity:** Settings → Customizations → *Build With Google Plugins* → Android bundle. It includes Google's `android` command-line tool, which lets Neon start the emulator, install the app, tap through screens and take screenshots.
   If the bundle isn't offered, run this in a terminal instead:
   ```powershell
   winget install -e --id Google.AndroidCLI
   ```
3. **Sign in to GitHub on the command line.** The nightly timetable file is published from a GitHub repository:
   ```powershell
   gh auth status
   ```
   If it says you're not logged in, run `gh auth login`.
4. **Open this folder** (`Documents\Projects\arriva app`, the one holding this file) in Antigravity. It becomes the project root: Neon creates the code, `AGENTS.md` and the git repository right here.
5. In Antigravity: choose **Gemini 4 Neon**, thinking level **High** (switch to **Extra** for Phase 3, the route finding). Paste everything in **Part B** as a normal message (no `/plan` yet). Neon does Phase 0 (setup) and stops.
   When Phase 0 is reported, send `/plan Phase 1` to get the implementation plan, review it, then click **Proceed**. After that, reply "go" at each gate.
6. Leave the permission preset on **Request Review**. Neon will ask before it runs sensitive commands, creates the GitHub repository or downloads large files.

The app is called **Odhod** ("departure") for now. To rename it, replace every "Odhod" in Part B before pasting. The name shown on phones can change any time later, but the internal app ID (`app.odhod`) and the GitHub repository name can't change once friends have installed it.

---

## Part B: The prompt (paste everything below this line)

# Mission

Build **Odhod**: an Android app that lets a small group of friends in Slovenia search **scheduled Arriva Slovenija bus trips from A to B**, including trips that need **automatic transfers**. It must work **fully offline**.

Why it exists: Arriva's website is very slow. The open-source apps people used are dead. They called an undocumented Arriva server (`prometWS.alpetour.si`, authenticated with a hard-coded MD5 token), and broke when Arriva changed it. The official Arriva app hasn't been updated since March 2024. **This app must not die the same way.** It uses only the official, openly licensed national timetable feed, and it keeps working with no internet.

You (Neon) build, test and document everything on this Windows PC. When you're done, **Claude Code will review your code and re-run your tests on the same emulator**, so leave the project in a state where a different engineer can verify every claim you make.

# How we work: phases and gates

Work in the phases below. **At the end of each phase, stop and report** (format under *Reporting*), then wait for my "go". Don't start the next phase on your own.

If reality contradicts this prompt (for example, the feed's columns changed, a tool doesn't exist, or a number is way off), **stop and tell me**. Don't guess or work around it silently.

| Phase | What | Gate: show me |
|---|---|---|
| 0 | Environment check and project setup. Write `AGENTS.md`. | Tool check table, AGENTS.md created |
| 1 | Implementation plan (I'll send `/plan Phase 1`) | The plan; wait for approval |
| 2 | Data pipeline + nightly GitHub publishing | Pipeline output stats, first published release |
| 3 | Route-finding engine (pure Kotlin) | All routing tests green + benchmark numbers |
| 4 | App core: search, results, trip detail, offline data, updates | Emulator screenshots, airplane-mode test |
| 5 | Extras: favourites/recents, reminders, nearby + map, widget, settings, two languages | Screenshots of each, permission flows tested |
| 6 | Full verification, signed release APK, `HANDOFF.md` | Acceptance checklist with evidence |

# Decisions already made (do not revisit)

| Decision | Chosen | Rejected and why |
|---|---|---|
| Data source | Official national GTFS feed from DUJPP (details below) | Scraping arriva.si or calling `prometWS.alpetour.si`: undocumented and brittle, which is exactly why the old apps died. **Never call them, not even as a fallback.** |
| Operators | **Arriva only** (filter by agency) | All operators: possible later as a settings toggle, not in v1 |
| How data reaches phones | A **GitHub Action builds a small Arriva-only database every night** and publishes it as a GitHub Release asset. The app downloads it when it changes and **stores it locally; all searching happens on the phone, offline.** A copy is bundled in the APK so the app works offline from the first launch. | Phone downloads the 39 MB national zip itself: too heavy. Bundled-only: goes stale, and friends would have to reinstall. Own server or cloud database: more cost and more failure points, not needed. |
| Multi-stop meaning | **Automatic transfers:** the user enters A and B, and the app finds connections that change buses | User-built multi-leg itineraries: not in v1 |
| Platform | Native Android: Kotlin + Jetpack Compose | Cross-platform: users are on Android, and the APK is shared directly |
| Distribution | Signed release **APK shared directly** with friends | Play Store: not in v1 |
| Languages | **Slovenian + English**, following the phone's language, with an in-app override | — |
| Accounts / backend | **None.** No login, no analytics, no ads, no tracking | — |

# Verified facts about the data (inspected 2026-12-16)

These were measured on the real feed. Build against them, and re-check them in Phase 2.

**Source**
- URL: `https://dujpp.si/gtfs/dujpp-ijpp.zip`. No login or key. About **38.7 MB** zipped.
- Publisher: DUJPP (Družba za upravljanje javnega potniškega prometa), listed on the national access point nap.si.
- Licence: **CC BY-SA 4.0**. The app must show attribution: *"Vir podatkov: DUJPP (nap.si), licenca CC BY-SA 4.0"* / *"Data source: DUJPP (nap.si), licensed CC BY-SA 4.0"*. The published database file is a derived dataset, so it's also CC BY-SA 4.0.
- **Updated about daily**, even though the nap.si listing says "yearly". The HTTP `Last-Modified` was the same day, and `feed_info.feed_version` looked like `261216.1453580` (YYMMDD.HHMMSSx).
- `feed_info`: `feed_start_date=20251229`, `feed_end_date=20280102`, `feed_lang=sl`.

**Files and exact headers**
```
agency.txt          agency_id,agency_name,agency_url,agency_timezone,agency_email
routes.txt          route_id,agency_id,route_short_name,route_long_name,route_type,route_color,route_text_color
trips.txt           trip_id,route_id,service_id,shape_id
stop_times.txt      trip_id,arrival_time,departure_time,stop_sequence,stop_id
stops.txt           stop_id,stop_name,stop_lat,stop_lon
calendar.txt        service_id,monday,...,sunday,start_date,end_date
calendar_dates.txt  service_id,date,exception_type
networks.txt        network_id,network_name
route_networks.txt  network_id,route_id
shapes.txt          shape_id,shape_pt_sequence,shape_pt_lat,shape_pt_lon   (128 MB unzipped)
feed_info.txt       feed_publisher_name,...,feed_start_date,feed_end_date,feed_version,feed_contact_url
```
**Not in the feed:** trip_headsign, direction_id, fares (so **no ticket prices**), transfers.txt, parent_station, platform codes, wheelchair info and realtime data. **Never show or invent any of these.** The one allowed stand-in for direction is factual: a trip's **last stop**, shown as "→ Ljubljana AP" / "smer Ljubljana AP". Never label it as an official headsign.

**Operators in the feed:** `1123 Arriva d.o.o.`, `1119 Nomago d.o.o.`, `1161 SŽ - Potniški promet` (trains), `1118 LPP`, `1121 APMS`. Select Arriva by **agency_name starting with "Arriva"** (agency_id 1123 today). **Fail the pipeline loudly if no agency matches.** Never fall back to "all agencies".

**Arriva subset** (today's numbers; use them as sanity ranges, not exact values):
- 519 routes (route_type 3, bus); **8,117 trips; 155,662 stop_times rows; 3,679 stops used**; 146 service_ids; 983 shapes (1.45 M shape points).
- Regions (from route_networks): Gorenjska 183 routes, Podravska 180, Obalno-kraška 114, Osrednjeslovenska 42.
- Stops per trip: min 2, median 18, max 54.
- **89 stop_times are at or after 24:00:00.** After-midnight times belong to the *previous* service day.
- Calendar: 146 calendar.txt entries plus **14,242 calendar_dates exceptions** (13,951 removals and 291 additions). Both must be applied. They cover holidays and school days.
- **Stops come in same-name pairs** (both sides of a road). 1,637 names are shared by more than one stop_id, and **every group lies within 500 m**. So: group stops by exact `stop_name` into a **Station** for searching and display, but route on individual stop_ids.
- Name examples: `Kranj AP`, `Ljubljana AP`, `Maribor AP`, `Ptuj AP`, `Nova Gorica AP`, `Ljubljana Šentvid`, `Kranj Zlato polje P+R`, `Zbilje K`. "AP" means bus station, but **not every big town has one**: Koper's main stop is just `Koper`. So never rely on the "AP" suffix. Keep names exactly as given, with correct č/š/ž.
- **The Arriva network is fully connected:** all **1,968 Arriva station names** link up through shared trips. So, for example, Kranj AP → Maribor AP must be findable with transfers, using only Arriva buses.
- **Prototype result:** an Arriva-only SQLite without shapes came to **6.8 MB** uncompressed. A query for **Kranj AP → Ljubljana AP on Thursday 2026-12-17** returned **90 direct trips**, the first ones being `A6330 04:25→05:04`, `A6325 04:55→05:32` and `A6320 05:10→05:55`. Use this as a live smoke check; the exact values will drift as the feed updates.

**GTFS time rules you must respect**
- Times are relative to "noon minus 12 h" of the service date, in `Europe/Ljubljana`. Compute and display **all times in Europe/Ljubljana**, whatever the phone's timezone. Handle DST change days correctly.
- A service is active on date D if (calendar says weekday D is on AND start ≤ D ≤ end AND there's no `exception_type=2` for D) OR there's an `exception_type=1` for D.

# Architecture

One Gradle multi-module repository, on GitHub, public (needed so phones can download the data without a token). **Ask me before you create the repository.**

```
<project root = the folder open in Antigravity>/
├─ AGENTS.md                      # persistent rules for you (Phase 0)
├─ HANDOFF.md                     # for Claude's review (Phase 6)
├─ docs/  BUILD-PROMPT.md  DECISIONS.md  TESTING.md  DATA.md  screenshots/
├─ data/last-run.json             # committed by the nightly job (keep-alive)
├─ core/model/                    # pure Kotlin data types (no Android)
├─ core/routing/                  # pure Kotlin route-finding engine (no Android) + JVM tests
├─ pipeline/                      # Kotlin/JVM CLI: GTFS zip -> odhod.db + manifest.json
├─ app/                           # Android app (Compose)
└─ .github/workflows/nightly-data.yml
```

## Data pipeline (`:pipeline`, Kotlin/JVM, runs on GitHub Actions)

1. Download the zip (respect `ETag`/`Last-Modified`; retry 3× with backoff). Stream entries and **skip shapes.txt unless building simplified shapes** (see P2).
2. Filter to Arriva: routes → trips → stop_times → stops → services.
3. Precompute so the phone does little work and has fewer places for bugs:
   - **Stations**: group stops by exact name, with the centroid as position. Also store `name_folded` (lowercased, č→c, š→s, ž→z, ć→c, đ→d, other diacritics stripped), and `weekly_departures` for ranking search results.
   - **Patterns**: group trips with an identical stop sequence into patterns. Route-finding needs patterns, not GTFS routes, because a GTFS route can contain several stop sequences. **Then split each pattern further so no trip overtakes another**: sorted by departure at the first stop, every trip must also be in the same order (≤) at every later stop. RAPTOR silently gives wrong answers otherwise. Log how many splits happened.
   - **Direction**: store each pattern's last stop's station name, for "→ last stop" labels.
   - **Service-day bitsets**: expand calendar + calendar_dates into one bitset per service, covering feed_start..feed_end (about 735 days, about 92 bytes each). The app then only tests a bit.
   - **Footpaths**: walking links between stops whose **walking distance** (haversine × 1.3 detour factor) is **≤ 1,000 m**, at 4.5 km/h, rounded up to the minute. Store both `meters` (walking distance) and `seconds`. **Pairs inside the same-name station are always stored and always usable**, whatever their distance and whatever the user's walking setting.
4. Write **`odhod.db`** (SQLite, `PRAGMA page_size=4096`, `VACUUM`). Proposed schema (you may refine it, and document it in `docs/DATA.md`):
   - `meta(key TEXT PRIMARY KEY, value TEXT)` holding schema_version, feed_version, feed_start, feed_end, built_at_utc, source_url, source_sha256, agency_name and stats.
   - `station(id, name, name_folded, lat, lon, weekly_departures)`
   - `stop(id, station_id, lat, lon)`
   - `route(id, short_name, long_name, color, text_color, network)`
   - `pattern(id, route_id)`, `pattern_stop(pattern_id, seq, stop_id)`
   - `trip(id, pattern_id, service_id)`, `stop_time(trip_id, seq, arr_s, dep_s)`. Times are seconds since service-day start and may exceed 86,400. Use a `WITHOUT ROWID` table or packed blobs.
   - `service(id, start_date, bits BLOB)`
   - `pattern_direction(pattern_id, last_station_id)` (or a column on `pattern`)
   - `footpath(from_stop, to_stop, meters, seconds, same_station INTEGER)`
5. Gzip it to `odhod.db.gz` (target **≤ 5 MB**). Write **`manifest.json`**:
   ```json
   { "schemaVersion": 1, "feedVersion": "261216.1453580", "builtAtUtc": "2026-12-17T02:41:00Z",
     "feedStart": "2025-12-29", "feedEnd": "2028-01-02",
     "dbFile": "odhod.db.gz", "sha256": "…", "sizeBytes": 0,
     "stats": { "routes": 519, "trips": 8117, "stops": 3679, "stations": 0 } }
   ```
6. **Safety gates. Never publish a bad file.** Exit non-zero, leaving the previous release untouched, if any of these hold: no Arriva agency, routes < 300, trips < 4,000, stop_times < 80,000, feed_end < today + 30 days, db.gz > 15 MB, or the smoke query fails. **Smoke query:** Kranj AP → Ljubljana AP on the **busiest day of the next 7 days** (the day with the most active Arriva trips), so Christmas and New Year don't trip the gate. It must return at least 30 direct trips.
7. **GitHub Action** `nightly-data.yml`: cron `30 2 * * *` (UTC) plus `workflow_dispatch`, running on Ubuntu with JDK 21, with `permissions: contents: write, issues: write`. Run the pipeline, then upload `odhod.db.gz` + `manifest.json` to a release with the fixed tag **`data-latest`**, **marked as a prerelease** (`gh release upload data-latest … --clobber`). The stable download URL is `https://github.com/<owner>/<repo>/releases/download/data-latest/manifest.json`. In the first run, confirm the GitHub runner can reach dujpp.si. If it's blocked, stop and tell me.
   - **Keep-alive (critical):** GitHub **disables scheduled workflows in public repos after 60 days without repository activity**, and uploading release assets doesn't count. So every successful run must **commit** a small `data/last-run.json` (feed_version, built_at, stats) to `main` with a bot identity. That keeps the schedule alive forever and gives a readable history. Commit only when the content changed; still commit at least once every 7 days even if the feed didn't change.
   - **Failure alert:** on any failure (download, safety gate, upload), open an issue labelled `data-pipeline`, or comment on the existing open one, with the error. Close it automatically on the next success. GitHub then emails the owner.
   - **Repository identity is permanent:** owner = the account from `gh api user --jq .login`, repo name **`odhod`**. The manifest URL is compiled into every APK, so **never rename or transfer the repo** after the first APK is shared. Put the URL in one `BuildConfig` field.
8. A Gradle task copies a fresh `odhod.db.gz` into `app/src/main/assets/` before each release build (the **bundled seed**).

## Route finding (`:core:routing`, pure Kotlin, no Android)

- Algorithm: **RAPTOR** (Delling, Pajor, Werneck 2012), with **range-RAPTOR** to produce a list of journeys over a departure window. Don't invent a custom algorithm.
- Inputs: set of origin stops (all stops of station A, or several stations near the user's location, each with a walking time), set of target stops (station B), date, earliest departure time, window (default 3 h; "Later"/"Earlier" shift it), max transfers (default 3, settings 0–4), minimum transfer time (default 3 min, settings 1–10), max walk per footpath (default 400 m walking distance, settings 200–1,000; same-station footpaths always allowed).
- Service days: for date D, include trips whose service runs on D (times as-is) **and** trips whose service ran on D-1 with times past the end of D-1. Convert every time through its own service day's start ("noon minus 12 h" in Europe/Ljubljana) to a real instant. **Don't shift by a fixed 24 h**: on DST change days the gap between service-day starts is 23 h (spring, e.g. 2027-03-28) or 25 h (autumn, e.g. 2027-10-31).
- Output: **Pareto-optimal journeys** on (later departure, earlier arrival, fewer transfers), sorted by departure. Each journey is a list of legs: `Ride(route, trip, fromStop, toStop, dep, arr, intermediateStops)` or `Walk(from, to, seconds)`. Remove dominated duplicates.
- Same-trip continuity: staying on the same trip is never a transfer.
- Performance budget on the hermes emulator: building the in-memory index < 1.5 s at app start (it may run in the background while the UI shows). **Each search < 300 ms** for direct trips and < 800 ms with 3 transfers. Measure with a JVM benchmark test and log on-device timings in debug builds.
- The engine is loaded from `odhod.db` into compact primitive arrays (IntArray/ShortArray). Avoid one object per stop_time.

## Android app (`:app`)

**Stack** (use the latest *stable* versions; check them, don't guess, and pin them in `gradle/libs.versions.toml`): Kotlin 2.x, Jetpack Compose + Material 3 (dynamic colour on Android 12+), Navigation for Compose, Hilt, Room (**user data only**), DataStore (settings), WorkManager, Jetpack Glance (widget), kotlinx.serialization, OkHttp, MapLibre Android with the **OpenFreeMap** "liberty" style (free, no API key; show "© OpenStreetMap contributors, OpenFreeMap"). For location use platform `LocationManager` via `LocationManagerCompat`, **not** Google Play services, because friends may have phones without them.
- `minSdk 26`, `targetSdk 36`. `compileSdk`: whatever the chosen stable libraries require. 36 and 36.1 are installed; if they need 37, **ask me before installing** that platform.
- Map style URL (`https://tiles.openfreemap.org/styles/liberty`) lives in **one config constant**. OpenFreeMap is free and keyless but provided as-is, so it must be easy to swap.
- **APK size:** one universal APK for sideloading, with `abiFilters` `arm64-v8a`, `armeabi-v7a` (older friends' phones) and `x86_64` (the hermes emulator). **Measure the release APK size in Phase 4**, not just at the end. Target **< 30 MB**. If it's over, report the breakdown and options (e.g. compressed native libs via `packaging.jniLibs.useLegacyPackaging = true`) instead of silently dropping an ABI. JDK 21 is installed at `C:\Program Files\Microsoft\jdk-21.0.12.101-hotspot`. The SDK is at `%LOCALAPPDATA%\Android\Sdk`; `ANDROID_HOME` isn't set, so write `sdk.dir` in `local.properties` (gitignored).
- applicationId `app.odhod`. **It never changes after the first APK is shared**, or friends can't update.

**Two databases, kept apart**
- **Timetable DB** (`odhod.db`): read-only, replaceable. Opened with `SQLiteDatabase.openDatabase(…, OPEN_READONLY)` behind a small repository. On first launch, unpack the bundled seed from assets.
- **User DB** (Room): favourites, recents, reminders, widget configs. A timetable swap never touches it.

**Updating the timetable**
- WorkManager periodic job **daily** (network connected, battery not low), plus a check on app open if the last check was over 6 h ago, plus a manual "Preveri posodobitve / Check for updates" button in Settings.
- Fetch `manifest.json` (small). If `feedVersion` differs from the local copy and `schemaVersion` ≤ what the app supports: download → **verify sha256** → gunzip to a temp file → open it → `PRAGMA quick_check` + a sanity query → **atomically swap** the file, keeping the previous one as a backup → rebuild the routing index → refresh widgets and re-validate reminders.
- If `schemaVersion` is newer than the app supports: keep the current data and show "Na voljo je nova različica aplikacije / A new app version is required".
- Any failure leaves the current data in place. **Never leave the user without a working timetable.**
- **Freshness UI:** Settings shows "Vozni red z dne 16. 12. 2026 (feed 261216…)". On home, a subtle line appears if the data is more than 7 days old, a banner if it's more than 14 days old, and a hard warning if today is past `feedEnd`.

**App updates for friends:** weekly, the app **lists the repo's releases** (`GET /repos/<owner>/odhod/releases`, unauthenticated) and takes the newest **non-prerelease** whose tag matches `app-v*`. Don't use GitHub's single "latest release" endpoint, because it may point at `data-latest`. If that release is newer than the installed version, show a dismissible banner linking to its APK. Never auto-install.

# Features and screens

All UI text lives in `strings.xml`, in `values/` (English) and `values-sl/` (Slovenian). **No hard-coded strings.** Use proper **Slovenian plurals** (`one` / `two` / `few` / `other`): *1 prestop, 2 prestopa, 3 prestopi, 5 prestopov*; *1 minuta, 2 minuti, 3 minute, 5 minut*. Show 24-hour times. Format dates as "čet, 17. 12." / "Thu, 17 Dec". Have the Slovenian text read naturally: short and friendly, no machine-translation tone.

**P0: core (must work perfectly)**
1. **Home / Search:** fields **Od / From** and **Do / To** with a swap button. Date chips: **Danes / Today**, **Jutri / Tomorrow**, and a date picker. Time defaults to **now**, with a time picker. A big **Išči / Search** button. Below it: favourites and recent searches (P1).
2. **Station autocomplete:** matching ignores diacritics ("sentvid" finds "Šentvid") and matches prefixes and words inside names. Rank by: recent/favourite first, then exact prefix, then `weekly_departures`. It must respond instantly (< 50 ms) and work offline.
3. **Results:** a list of journeys showing departure → arrival, duration, number of transfers, line numbers as chips, and a walk icon when there's walking. Buttons **Prej / Earlier** and **Kasneje / Later**. Empty state: "Ni povezav v tem časovnem oknu / No connections in this time window", with a suggestion to try later or another day.
4. **Trip detail:** a timeline of legs. Each ride leg shows line, from and to stations with times, and an expandable list of intermediate stops with times. Transfers show the wait ("Prestop: 7 min") and walking legs show "Peš 3 min (210 m)". Actions: **Opomni me / Remind me** (P1), **Deli / Share** as plain text, and **Shrani pot / Save route** (P1).
5. **About:** app version, data attribution (CC BY-SA 4.0 text above), "© OpenStreetMap contributors" for the map, privacy note ("everything stays on your phone"), and a clear line: **"Odhod ni uradna aplikacija družbe Arriva. / Odhod is not an official Arriva app."** Add a link to arriva.si for ticket prices.

**P1: the extras the user asked for (all required for v1)**
6. **Favourites + recents:** star a route (A→B) or a station. The home screen shows favourites, each with its **next departure computed live**, then the last 10 searches. Swipe to delete.
7. **Departure reminders:** from trip detail, choose 5 / 10 / 15 / 30 minutes before the first departure. Ask for `POST_NOTIFICATIONS` (Android 13+) only when the user first uses a reminder. Use exact alarms when `canScheduleExactAlarms()` allows; otherwise explain, and offer the settings screen (`ACTION_REQUEST_SCHEDULE_EXACT_ALARM`) or fall back to inexact alarms with the note "lahko zamudi nekaj minut / may be a few minutes late". Reschedule after reboot (`RECEIVE_BOOT_COMPLETED`). After a timetable swap, re-check each reminder's trip and notify the user if it no longer exists. Reminders can be listed and cancelled.
8. **Nearby stops + map:**
   - **Nearby list** (works offline): asks for location only while in use, on first use, with a clear explanation. Shows the closest stations with distance, walking time and their next departures, each with line and **"→ last stop"**.
   - **Map** (needs internet; offline shows a friendly message and the nearby list still works): station markers with clustering, a "my location" dot, and tapping a station opens a sheet with next departures plus **"Od tu / From here"** and **"Do tu / To here"**.
   - In the search From field, offer **"Moja lokacija / My location"**. This uses every station within 1 km as an origin, each with its walking time.
9. **Home screen widget (Glance):** the user picks a favourite route when adding it. Shows the **next 3 departures** (time, line, transfers) and "posodobljeno HH:MM", all computed offline from the local DB. Tapping it opens the results for that route. Refresh it with a 15-minute WorkManager job while a widget exists, plus after timetable swaps. Provide a sensible preview image and handle the "no favourites yet" state.
10. **Settings:** language (system / slovenščina / English) via the per-app language API, theme (system / light / dark), max transfers, minimum transfer time, **max walking distance per transfer (200–1,000 m, default 400 m, measured as walking distance)**. Same-station transfers are never filtered by it. Also: timetable info + "Check for updates", and the about screen.
11. **Accessibility:** TalkBack labels on every control, touch targets ≥ 48 dp, layouts that survive 200 % font scale, colour contrast ≥ 4.5:1, and it must work in both light and dark mode.

**P2: only if everything above is done and verified**
12. Journey drawn on the map, using simplified shapes (Douglas–Peucker at about 10 m, stored per pattern, adding ≤ 2 MB to the DB).
13. "Prihod do / Arrive by" search.

**Non-goals for v1:** ticket prices or purchase, live delays (the national SIRI feed exists, so that's a later version), other operators, iOS, accounts or sync, Play Store release, user-built multi-leg trips, buses inside cities run by other companies.

**Anti-goals (failures even if everything "works"):**
- Any dependency on an undocumented Arriva endpoint.
- Searching needs internet.
- **Wrong times shown confidently**, for example the wrong service day, an ignored holiday exception or a mishandled after-midnight trip. Correctness beats features.
- Looking like an official Arriva product: no Arriva logo, name in the app title, or their turquoise branding.
- Collecting or sending any user data. The app only ever contacts GitHub (manifest, DB, app releases) and the map tile server.

# Testing on this PC (mandatory)

Tests are part of each phase, not an afterthought. **Never say something works without showing the command and its output.**

**Unit tests (JVM, fast)**
- *Pipeline:* small hand-made GTFS fixtures under `pipeline/src/test/resources/` covering: the Arriva filter (including the case with no Arriva, which must fail), station grouping, diacritic folding, footpaths, calendar expansion (weekday rules, a type-2 removal on a holiday, a type-1 addition), times ≥ 24:00, and the safety gates.
- *Routing:* hand-made networks testing: a direct trip, 1 transfer, 2 transfers, a transfer missed because of minimum transfer time, a walking transfer between same-name stops, a trip after midnight from the previous service day, **the same after-midnight trip on both DST change nights (2027-03-28 and 2027-10-31)**, **two trips with the same stops where one overtakes the other** (the pipeline must split them, and the engine must find the faster one), an exception day with no service, Pareto pruning (a faster trip with more transfers vs. a slower direct one: both kept), and Earlier/Later windows. Each test documents the expected journey in a comment.
- *App logic:* the update manager (sha mismatch → keep old; schema too new → keep old + banner; good file → swap; backup restore), Slovenian plural selection, and time formatting in Europe/Ljubljana when the device is set to another timezone.
- Run them with:
  ```powershell
  .\gradlew.bat :pipeline:test :core:routing:test :app:testDebugUnitTest
  ```

**Live smoke test** (`:pipeline`, tagged so it doesn't run in CI unit tests): run the pipeline on the real feed and assert the ranges from the safety gates. Print the stats and the Kranj AP → Ljubljana AP result for the next weekday.

**Emulator tests:** use the existing AVD **`hermes`** (Pixel 5, Android 13 / API 33, x86_64, Google APIs). Also create a second AVD on **API 36** to test Android 14+ permission behaviour. Its system image may need downloading (about 1.5 GB), so **ask me first**.
- Drive the emulator with the Android CLI (`android emulator start hermes`, `android run :app`, `android screen capture --annotate --output=…`, `android layout --pretty`, `android input …`) or `adb` from `%LOCALAPPDATA%\Android\Sdk\platform-tools`.
- Compose UI tests (`connectedDebugAndroidTest`) for: search → results → detail, autocomplete with diacritics, swap button, favourites add/remove, and the language switch.
- **Scripted manual checks, each with a screenshot in `docs/screenshots/`:**
  1. Fresh install → search Kranj AP → Ljubljana AP works **in airplane mode** (`adb shell cmd connectivity airplane-mode enable`).
  2. A trip that needs at least one transfer. Find a real pair in the data where no direct trip exists but a 1-transfer trip does, and record it in `docs/TESTING.md`.
  3. A late-evening search that returns after-midnight trips.
  4. A public-holiday date (for example 2026-12-25 or 2027-01-01) shows the reduced service. Check it against the raw feed.
  5. Location: `adb emu geo fix 14.3556 46.2389` (Kranj; longitude first) → nearby list and map.
  6. Reminder: schedule one for a departure about 6 minutes ahead and confirm the notification fires. Test it on both AVDs, with exact alarms allowed and denied.
  7. Widget: add it to the home screen, pick a favourite, and confirm 3 departures show.
  8. Timetable update: point a debug build at a local or test manifest and verify the swap, then a bad sha256 (old data kept), then a newer schemaVersion (banner).
  9. Slovenian and English, light and dark, 200 % font scale: screenshots of home, results and detail.
- **Android Studio:** the project must open and sync cleanly in Android Studio, with no red errors and the run configuration working on hermes. I'll check this myself; tell me when it's ready.

**Release build**
- Generate a release keystore **outside the repository** (for example `%USERPROFILE%\.odhod\release.jks`) and reference it through a gitignored `keystore.properties`. **Never commit keystores or passwords.** Tell me where the keystore is, because losing it means friends can't update the app.
- R8/minify on, with ProGuard rules verified. `.\gradlew.bat :app:assembleRelease`, then `apksigner verify`, then install the release APK on hermes and repeat check 1. Target APK size **< 30 MB** (see Stack).
- Name the output `Odhod-v1.0.0.apk`. Publish it as a GitHub release `app-v1.0.0` **only after I approve**.

# Engineering rules

- Before you write code that depends on a library, check its current stable version and API. Don't rely on memory.
- Commit in small steps with clear messages (one logical change per commit). Never commit `local.properties`, `keystore.properties`, keystores, or downloaded GTFS zips (add `*.zip` and `/data-cache/` to `.gitignore`).
- Code and comments in English. User-facing text only through string resources.
- Keep `:core:routing` and `:pipeline` free of Android dependencies so they test on the JVM in seconds.
- Log route-finding timings and data-load timings in debug builds only.
- When in doubt about anything that would change what gets built, **ask me**. Make small calls yourself and record each in `docs/DECISIONS.md` with one line of reasoning.

# Reporting (at every gate)

1. What you built in this phase (short bullets).
2. **Evidence:** the exact commands you ran and the relevant output (test counts, pass/fail, timings, pipeline stats), plus screenshot paths.
3. Anything that differs from this prompt, and why.
4. Open questions for me, most important first.

# Phase 0 details

1. Check and report in a table: `java -version`, `git --version`, `gh auth status`, the `android` CLI version, `adb version`, the emulator list (`hermes` must be there), and installed SDK platforms (expect 33, 36, 36.1) and build-tools (expect 35–37). Report anything missing; don't install large things without asking.
2. The project root is the **folder Antigravity has open** (it contains `arriva-app-build-prompt.md`). Move that file to `docs/BUILD-PROMPT.md` so the reviewer can compare against it. Then `git init`, `.gitignore`, a Gradle wrapper and an empty multi-module skeleton. It must build with `.\gradlew.bat help`. The path contains a space (`arriva app`): if any tool breaks because of it, stop and tell me instead of moving the project.
3. Create **`AGENTS.md`** in the project root (Antigravity loads it every turn; keep it under 8 KB) with: the mission in 3 lines; the hard rules (Arriva-only official GTFS, never call arriva.si or prometWS endpoints; offline-first; no invented data such as prices or platforms; no Arriva branding; no user data collection); the module map; the build/test/run commands; "never claim done without showing test output"; string-resource and Slovenian-plural rules; and the commit and secret rules.

# Phase 6: definition of done (all must be checked, with evidence)

- [ ] All unit tests green (paste counts). Routing benchmark within budget.
- [ ] The nightly GitHub Action has run successfully at least once from a **schedule** trigger (not only a manual run), committed `data/last-run.json`, and `manifest.json` is downloadable from the stable URL. A forced failure (e.g. a broken URL on a test branch) opened a `data-pipeline` issue.
- [ ] A Kranj AP → Maribor AP search finds an all-Arriva journey with transfers.
- [ ] A fresh install of the **release** APK on hermes, in airplane mode, finds Kranj AP → Ljubljana AP and a real 1-transfer journey.
- [ ] Holiday, after-midnight and timezone checks pass and are documented.
- [ ] Favourites, recents, reminders (both alarm modes), nearby list, map, widget and settings are all demonstrated with screenshots in both languages.
- [ ] Timetable update, bad-file and schema-too-new paths are demonstrated.
- [ ] Opens and runs in Android Studio (I confirm).
- [ ] `HANDOFF.md` written for **Claude Code's review**, containing:
  - what was built and how it's structured (module map + data flow);
  - exact commands to build, test, run on hermes, run the pipeline locally and trigger the GitHub Action;
  - test results with numbers, and where the screenshots are;
  - every deviation from this prompt and every judgment call, with reasons;
  - **known issues, risks and the places you're least sure about**: be honest, because the reviewer will look there first;
  - the keystore location (not its password).
