# Odhod — Final report (2026-12-17)

**Odhod v1.0.0 is built, verified and published:** https://github.com/Itsmetibo/odhod/releases/tag/app-v1.0.0

Send that link to friends. On the phone, they open it, download `Odhod-v1.0.0.apk` and install it (Android 8.0 or newer; the phone asks once to allow installs from the browser).

## What the app does
- Searches scheduled Arriva Slovenija buses from A to B, including automatic transfers (RAPTOR), **fully offline from the first launch**. The timetable is bundled (valid 2025-12-29 to 2028-01-02) and refreshes from GitHub when online.
- Favourites and recent searches, departure reminders, nearby stops with distances and a map, a home-screen widget, Slovenian and English.
- Uses only the official DUJPP GTFS feed (CC BY-SA 4.0, attributed in About). It never calls arriva.si or any undocumented Arriva endpoint. It has no Arriva branding and says it is not official, invents no prices, platforms or headsigns, has no accounts or tracking, and turns Android backup off.

## How it was checked
Every phase gate (0–6) was re-verified independently by the reviewer. Reviews are in `docs/reviews/phase-0.md` … `phase-6.md`.
- **Routing:** compared on 2,103 random queries against an independent Python connection-scan oracle (`tools/diff_routing.py`, `tools/csa.py`). No failures on Pareto optimality, earliest arrival, time-window or outside-window dominance. Spot checks covered DST days, after-midnight trips (`+1 d`), Christmas Day, and a device set to New York time.
- **Speed (emulator):** direct search ~24 ms, 3-transfer search ~64 ms, autocomplete ~16 ms. The signed release is fully drawn in 1.44 s on a first launch and 1.32–1.42 s on cold starts (budget 1.5 s).
- **Tests:** 52 JVM unit tests plus 4 Compose UI tests on API 33 and API 36, and lint, all green.
- **Release APK:** signed (v2), 16.2 MB, SHA-256 `e6d737967da28ac6caef50ad54d451c6ce8808da9bf95c7512dffbdfd9acbac0`. Tested in airplane mode, where it gave the same Kranj AP → Ljubljana AP buses as the oracle. The public download has the same hash.
- **Nightly data job** (`.github/workflows/nightly-data.yml`, 02:30 UTC): manual runs green, the failure-alert issue was proven, and a keep-alive commit stops GitHub from disabling it.

## What you still need to do (details in `FOR-USER.md`)
1. **Back up the signing key now (#4).** Copy `%USERPROFILE%\.odhod\release.jks` somewhere safe, and put the `storePassword` from the project's `keystore.properties` into your password manager. Without both, no future update can install over v1.0.0.
2. **Tomorrow, check that the nightly job ran on its own (#6).** GitHub skipped or delayed the very first 02:30 UTC tick.
3. **Optional (#1, #3):** install Android Studio (needs admin) and open the project once to confirm it syncs. Gradle on the command line already builds everything.

## Releasing an update later
1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Run `.\scripts\fetch-published-seed.ps1`, then `.\gradlew.bat :app:packageReleaseApk`.
3. Run `gh release create app-vX.Y.Z app\build\outputs\apk\release\Odhod-vX.Y.Z.apk --repo Itsmetibo/odhod --latest`.

Installed apps notice the new `app-v*` release and offer the update. Full notes are in `HANDOFF.md`.

## Who did what
- Gemini 4 Neon built Phases 0–6.
- Claude (reviewer) verified each gate. After Neon ran out of credits on 2026-12-17, Claude finished the keystore-script fix (non-ASCII passwords are now rejected, because keytool can't use them), created the signing key with your go-ahead, and built, tested and published v1.0.0.
- Every decision taken for you is listed in `DECISIONS-FOR-USER.md` (#1–#28).
