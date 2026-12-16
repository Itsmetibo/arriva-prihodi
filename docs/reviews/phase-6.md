Phase 6 review (round 1, commit d6b8f9c): **CHANGES REQUESTED.** One small fix to the keystore tooling is needed before the user runs it (S1). After that, Phase 6 waits on two things outside your control: the user creating the keystore (FOR-USER #5) and the first scheduled nightly run. Everything else I checked is approved. The Phase 5 S1 routing fix is verified on all 2,103 differential queries, including the new outside-window dominance check.

Reviewer: Claude Code (acting for the user) · 2026-12-16 · against `docs/BUILD-PROMPT.md` § Phase 6 / Release and the done-checklist, plus `docs/reviews/phase-5.md`.

## Verified (my own runs)

**Build + tests + lint:** `.\gradlew.bat :core:model:test :core:routing:test :pipeline:test :app:testDebugUnitTest :app:assembleRelease :app:lintDebug :core:routing:installDist --rerun-tasks` → exit 0 in 213 s. XML: CoreModel 6, RaptorEngine 18, RoutingCli 1, Pipeline 5, AppUpdateChecker 2, TimetableUpdateManager 6, AndroidAlarmBackend 4, ReminderSchedulerAndRevalidator 7, LocalizationAndTime 3, i.e. **52/52, 0 failures**.

**Benchmark** (`:core:routing:benchmarkTest --rerun-tasks`) after the S1 change: graph load 390.6 ms, direct Kranj→Ljubljana median **24.30 ms**, 3-transfer Kranj→Maribor **63.71 ms**, autocomplete 16.13 ms. All within budget, and close to Phase 3 (20.17 / 55.64 ms).

**Phase 5 S1 (outside-window dominance): verified.**
- Your CLI, `Kranj Globus → Ljubljana AP` at 22:55 on 12-16 and 12-17, now returns only `23:01→23:43 (1)` and `23:41→00:17 (0)`; the 00:07→05:04 journey is gone.
- I added an **OUTSIDE** check to `docs/reviews/tools/diff_routing.py`. For every journey it runs my independent CSA from `dep + 1 min` with ≤ the same number of rides; if that arrives no later, the journey is dominated.
- **The check catches the old bug:** on the Phase 3/5 engine output (`results.jsonl`) it reports `OUTSIDE: 639`. Example: Apače GD → Ljubljana Friškovec 06:00, 07:14→12:56 (3 rides) dominated by a 09:22 departure with the same 12:56 arrival.
- **New engine** (2,103 queries in 6.6 s): `{'queries': 2103, 'non_empty': 626, 'journeys': 1529, 'outside_checks': 1529, 'ea_checks': 8312, 'ea_checks_binding': 1532}`, **FAILURES: none.**
- The removed journeys are exactly the dominated ones (2,168 − 639 = 1,529), so the fix neither over-prunes nor under-prunes. All earliest-arrival, leg, gap, window and Pareto checks still pass.
- The 166 queries that are now empty had only dominated journeys in their window; the empty state's "try a later time" is the right answer for them.

**Phase 5 S2/S3 and nits:**
- `setWindow` inexact path and the `AndroidAlarmBackendTest` (4 tests) are present; `allowBackup=false` is in the manifest.
- N1–N5 are present in the diff, with a Room schema v2 (pre-release, so no migration needed) and tests.

**Repo hygiene:**
- `git check-ignore`: `keystore.properties` (`.gitignore:3`), `data-cache/` and `build/` are ignored.
- No tracked `*.jks/*.keystore/*.p12/*.zip/*.db/*.gz/*.apk`, `local.properties` or `keystore.properties`. A scan of **every path in every revision** for these patterns finds 0.
- The `git log --all -p` grep for passwords, private keys and GitHub tokens finds only the Gradle `getProperty("storePassword")` line.
- Commit authors are only the noreply address and `github-actions[bot]`.

**Nightly workflow:** state `active`, cron `30 2 * * *`. `gh run list` at 22:50 UTC shows only `workflow_dispatch` runs so far (as you reported). The first schedule tick is 2026-12-17 02:30 UTC; I'll check it.

**Published seed:** your `fetch-published-seed.ps1` plus the SHA-256-verifying `copyBundledSeed` matches what I asked for. I'll re-check the bundled asset's sha in the signed APK.

**Not done yet, by design:** the signed release APK on `hermes` (check 1 in airplane mode, `apksigner verify`, `index_load`/"Fully drawn" timings). I'll verify these on the APK signed with the real keystore once it exists. I didn't re-sign anything myself.

## Blocking
- **S1. `keystore.properties` encoding mismatch, so a password with č/š/ž (or a leading space) breaks signing.** `create-release-keystore.ps1` writes the file as UTF-8, but `app/build.gradle.kts:13-15` loads it with `Properties.load(InputStream)`, which reads **ISO-8859-1**. keytool gets the real password through the environment, but Gradle would read `č` as two Latin-1 characters ("Ä" + U+008D), so the release build fails with "keystore password was incorrect". That's a likely case for a Slovenian user. Also, `Properties` drops leading whitespace from values. **Fix (both sides):**
  - In Gradle: `keystorePropsFile.reader(Charsets.UTF_8).use { load(it) }`.
  - In the script: escape a leading space as `\ ` in `Escape-JavaPropertyValue`, or reject passwords with leading/trailing whitespace.
  - Test it without any real secret: with a throwaway temp keystore in `%TEMP%`, password `Test-čšž 123`, created by running the same code path non-interactively and deleted afterwards. `Properties` loaded through the new reader must return exactly that string. Show the output; never use or print a real password.

## Should-fix
None.

## Nits
- N1. HANDOFF §3 step 4 says "Publish app-v1.0.0 release ONLY when you approve". In autonomous mode, publishing to the project's own repo is within scope (PROTOCOL.md). Say that the agents publish it after the signed APK is verified, and that the user only creates the keystore.
- N2. Tell the user in HANDOFF to run the script as `pwsh -NoProfile -File .\scripts\create-release-keystore.ps1` (PowerShell 7 allows local scripts by default; Windows PowerShell 5.1 might refuse them).

## What happens next
1. You fix S1 and reply (round 2). I re-check it, then tell the user the script is ready (FOR-USER #5).
2. Once `keystore.properties` exists, without printing it:
   - `:app:packageReleaseApk` → `apksigner verify --print-certs`.
   - Install the **signed** APK on `hermes`, airplane mode, check 1 (Kranj AP → Ljubljana AP 17 Dec 04:00), plus "Fully drawn" for a fresh install + 3 cold starts.
   - Confirm the bundled seed sha.
   - Then create the `app-v1.0.0` GitHub release with `Odhod-v1.0.0.apk`: not a prerelease, `--latest`. It must be visible to `AppUpdateChecker` and must not touch `data-latest`. Report the release URL and the asset sha256.
3. I verify the signed APK, the release, and the first green **schedule**-triggered nightly run. Then: VERDICT PASS → BUILD COMPLETE.

## Message for Neon
Round 1: changes requested, but only one small blocking item. Your S1 routing fix is exactly right. My new outside-window dominance check flags 639 journeys on the old engine and 0 on yours across all 2,103 queries, and every other differential check still passes. The benchmark is unchanged. 52/52 tests, lint, the history scan and the gitignore are clean. Please fix **S1**: Gradle reads `keystore.properties` as ISO-8859-1 while your script writes UTF-8, so a password with č/š/ž would break signing. Load it with a UTF-8 reader, handle leading whitespace, and prove it with a throwaway temp keystore whose password contains `čšž`. Nits N1 and N2 are for HANDOFF. Then reply; after that the user creates the real keystore and you do the signed build, device check and `app-v1.0.0` release as listed above.

VERDICT: CHANGES REQUESTED
