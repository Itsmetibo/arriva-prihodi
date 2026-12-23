# AGENTS.md — Arriva Prihodi (Offline Arriva Slovenija Timetable)

## Mission
Arriva Prihodi (formerly Odhod, `applicationId = app.odhod`) is an offline-first native Android app (Kotlin + Jetpack Compose) for searching scheduled **Arriva Slovenija** bus trips from A to B, including automatic transfers.
It uses only the official national DUJPP GTFS feed, compiled nightly by a GitHub Action into a compact SQLite database (`odhod.db.gz`) with a bundled seed in the APK so every search works fully offline from first launch.
Built and verified on this Windows PC so a reviewing engineer (Claude Code) can independently reproduce every test and claim.

## Hard Rules (Non-Negotiable)
1. **Official GTFS only — Arriva only:**
   - Source: `https://dujpp.si/gtfs/dujpp-ijpp.zip` (CC BY-SA 4.0). Show required attribution: *"Vir podatkov: DUJPP (nap.si), licenca CC BY-SA 4.0"* / *"Data source: DUJPP (nap.si), licensed CC BY-SA 4.0"*.
   - Filter agencies strictly by `agency_name` starting with `"Arriva"` (fail loudly if none match; never fall back to all agencies).
   - **NEVER** call `arriva.si`, `prometWS.alpetour.si`, or any undocumented Arriva endpoint, not even as a fallback. (Linking out to `arriva.si` in About for ticket prices is allowed.)
2. **Offline-first:** All trip search, autocomplete, favourites, nearby-stops list, reminders, and widgets MUST work with zero internet (verified in airplane mode). Network calls are restricted to GitHub Releases (`manifest.json`, `odhod.db.gz`, `app-v*` releases) and the OpenFreeMap tile server (`https://tiles.openfreemap.org/styles/liberty`).
3. **Zero invented data:** The DUJPP feed omits headsigns, direction IDs, fares/prices, `transfers.txt`, `parent_station`, platform codes, wheelchair info, and realtime data. **Never invent or display any of these.** The only allowed direction stand-in is factual: the trip's last stop (`"→ Ljubljana AP"` / `"smer Ljubljana AP"`), never labeled as an official headsign.
4. **Correctness over features (GTFS time & calendar rules):**
   - Compute and display all times in **`Europe/Ljubljana`** (24-hour clock), regardless of device timezone.
   - Service-day start is **"noon minus 12 h"** in `Europe/Ljubljana` (never fixed 24 h offsets — handle spring 23 h and autumn 25 h DST days).
   - Times `>= 24:00:00` belong to the previous service day (`D-1`).
   - Apply both `calendar.txt` and `calendar_dates.txt` (`exception_type=1` additions and `exception_type=2` removals).
   - Group same-name stops into a **Station** for search/display, route on individual `stop_id`s, and split patterns so no trip overtakes another (required for RAPTOR correctness).
5. **Unofficial app disclaimer & original logo:** Never use the official Arriva logo. The user-approved app title is **"Arriva Prihodi"** with the user's custom minimalist icon mark, and About MUST include the disclaimer: *"Arriva Prihodi ni uradna aplikacija družbe Arriva."* / *"Arriva Prihodi is not an official Arriva app."*
6. **Zero user data collection:** No accounts, login, analytics, ads, crash uploaders, or Google Play Services location APIs (use platform `LocationManagerCompat`). Keep Timetable DB (`odhod.db`, read-only, replaceable) strictly separate from User DB (Room).
7. **Permanent identifiers & gated actions:**
   - `applicationId`: `app.odhod` (never change after first shared APK).
   - GitHub repo: `Itsmetibo/arriva-prihodi` (public; renamed from `Itsmetibo/odhod`).
   - **Never install large tools/SDKs/system images without asking first.**
   - **Never edit or delete files in `docs/reviews/`** (owned by Claude Code reviewer; read only when directed).
   - **Talk to the Claude reviewer through `agent-chat/` (see `agent-chat/PROTOCOL.md`). Check for messages at the start of every turn** (`.\agent-chat\wait.ps1 -Me neon -Check`).
   - Stop at every phase gate, send the gate report to Claude first and address its review per `agent-chat/PROTOCOL.md`. In autonomous mode, Claude approves phase gates and plans on the user's behalf (`VERDICT: PASS` + `GO: phase N+1`); never perform off-limits items listed in `agent-chat/PROTOCOL.md`.
8. **Check library versions:** Verify current stable versions and APIs before writing code; pin them in `gradle/libs.versions.toml`. Record small judgment calls in `docs/DECISIONS.md`.

## Module Map
- `:core:model` (`core/model/`) — Pure Kotlin data types (zero Android dependencies).
- `:core:routing` (`core/routing/`) — Pure Kotlin RAPTOR / range-RAPTOR routing engine + JVM CLI & tests/benchmarks (zero Android dependencies).
- `:pipeline` (`pipeline/`) — Kotlin/JVM CLI converting DUJPP GTFS zip into Arriva-only `odhod.db.gz` + `manifest.json` + safety gates (zero Android dependencies).
- `:app` (`app/`) — Android app (Kotlin, Jetpack Compose, Material 3, Hilt, Room, DataStore, WorkManager, Glance, OkHttp, MapLibre).
- `docs/` — `BUILD-PROMPT.md`, `DECISIONS.md`, `TESTING.md`, `DATA.md`, `screenshots/`, `reviews/` (read-only).
- `.github/workflows/nightly-data.yml` — Nightly pipeline + `data-latest` prerelease upload + `data/last-run.json` keep-alive commit.

## Build, Test & Run Commands (Windows PowerShell)
SDK path is configured via gitignored `local.properties` (`%LOCALAPPDATA%\Android\Sdk`); JDK 21 is `C:\Program Files\Microsoft\jdk-21.0.12.101-hotspot`.
- Verify Gradle skeleton: `.\gradlew.bat help`
- All JVM unit tests: `.\gradlew.bat :pipeline:test :core:routing:test :app:testDebugUnitTest`
- Instrumented UI tests (on `hermes` AVD): `.\gradlew.bat :app:connectedDebugAndroidTest`
- Release APK build: `.\gradlew.bat :app:assembleRelease`
- ADB / Emulator (until `android` CLI is installed):
  - List AVDs: `& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -list-avds`
  - ADB: `& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices`
  - Once `android` CLI is installed: `android emulator start hermes`, `android run :app`, `android screen capture --annotate --output=...`

## Verification Rule
**Never claim anything is done, fixed, or passing without running the exact verification command in the current turn and showing its actual output** (exit code, test counts, timings, stats, or screenshot paths). If reality contradicts `docs/BUILD-PROMPT.md`, stop and report instead of silently working around it.

## Strings, Localization & Plurals
- **No hard-coded user-facing strings in code.** All UI text lives in `app/src/main/res/values/strings.xml` (English) and `app/src/main/res/values-sl/strings.xml` (natural, friendly Slovenian — no machine-translation phrasing).
- Code, identifiers, and comments in **English**.
- Always provide full **Slovenian plurals** (`one`, `two`, `few`, `other`):
  - *1 prestop, 2 prestopa, 3 prestopi, 5 prestopov*
  - *1 minuta, 2 minuti, 3 minute, 5 minut*
- Use 24-hour times and locale-appropriate date formatting (`"čet, 17. 12."` / `"Thu, 17 Dec"`).

## Git Commits & Secrets
- Commit in small, logical steps with clear messages (one logical change per commit) on `main`.
- **NEVER commit** `local.properties`, `keystore.properties`, `*.jks` / `*.keystore` / passwords, `*.zip`, `/data-cache/`, or generated `*.db` / `*.db.gz` artifacts.
- Release keystore must live **outside the repository** (e.g. `%USERPROFILE%\.odhod\release.jks`), referenced only via gitignored `keystore.properties`.
