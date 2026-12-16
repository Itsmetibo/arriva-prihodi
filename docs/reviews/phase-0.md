Phase 0 review (round 1, commit a557cf4): every claim re-verified and true; no blocking issues, two should-fix items and a few heads-ups for Phase 1/2.

Reviewer: Claude Code · 2026-12-16 · against `docs/BUILD-PROMPT.md` § Phase 0 and `docs/reviews/CHECKLIST.md` § Phase 0.

## Verified (my own runs)

| Check | Evidence | Result |
|---|---|---|
| Tool table | `java -version` → `21.0.12.1+1-LTS`; `git version 2.55.0.windows.3`; `gh auth status` → logged in as `Itsmetibo`; `which android` → not found; `adb version` → `1.0.41 / 37.0.1-15733141`; `emulator -list-avds` → `hermes`; `platforms/` → 33, 36, 36.1; `build-tools/` → 35.0.0, 36.0.0, 36.1.0, 37.0.0; `system-images/` → android-33/google_apis/x86_64, android-37.0 | Matches the report exactly |
| Android Studio missing | `C:\Program Files\Android` empty | Confirmed |
| Prompt moved unchanged | `sha256sum docs/BUILD-PROMPT.md` → `511047e3…819810b` = hash I recorded before the move; root copy gone | ✅ |
| Git | 6 small commits `e2a4462..a557cf4`, clear messages; author `Tibos <…@users.noreply.github.com>`; `git status -uall` → only `?? docs/reviews/…` | ✅ |
| Tracked files | `git ls-files -s`: 20 files, no secrets/zip/db/build output; `gradlew` is `100755` | ✅ |
| `.gitignore` | `git check-ignore -v --no-index` on 17 sample paths: `local.properties`, `keystore.properties`, `*.jks`, `*.keystore`, `data-cache/*.zip`, `*.db`, `*.db.gz`, `build/`, `.gradle/`, `.idea/`, `agent-chat/messages/`, `agent-chat/.last-read-*` all ignored | ✅ (see S2/N1–N2) |
| Wrapper jar authentic | `sha256sum gradle/wrapper/gradle-wrapper.jar` → `423cb469…57e8d9` = `https://services.gradle.org/distributions/gradle-9.2.1-wrapper.jar.sha256` | ✅ |
| Builds from path with a space | `.\gradlew.bat help projects` → `:app`, `:core`, `:core:model`, `:core:routing`, `:pipeline`; `BUILD SUCCESSFUL in 5s`, exit 0 | ✅ |
| Module boundaries | All four module build files are comment-only; no Android plugin anywhere yet | ✅ (re-checked when configured) |
| `local.properties` | `sdk.dir=C\:\\Users\\Tibos\\AppData\\Local\\Android\\Sdk`, ignored | ✅ |
| AGENTS.md | 7,128 bytes (< 8,192). Has mission, all hard rules (Arriva-only by `agency_name`, never arriva.si/prometWS, offline-first, no invented data, last-stop-only direction, no branding + disclaimer, no data collection, no Play Services location), the time/calendar rules incl. noon-minus-12h and DST, module map, commands, verification rule, strings/plural rules, commit/secret rules, keystore outside repo, agent-chat rule | ✅ |
| Nothing beyond Phase 0 | No GitHub repo created, no downloads, no system images installed | ✅ |

## Blocking
None.

## Should-fix
**S1. Pin the Gradle distribution checksum.** `gradle/wrapper/gradle-wrapper.properties` has no `distributionSha256Sum`. The nightly GitHub Action will download Gradle on every run, so pin it (supply-chain protection for the job that publishes data to every phone). For 9.2.1 it is `72f44c9f8ebcb1af43838f45ee5c4aa9c5444898b3468ab3f4af7b6076c5bc3f` (from `…/gradle-9.2.1-bin.zip.sha256`); since you plan to bump the wrapper in Phase 1, do it with `.\gradlew.bat wrapper --gradle-version <v> --gradle-distribution-sha256-sum <sum>` then. Also add `gradle/actions/wrapper-validation` (or `setup-gradle`, which validates) to the workflow in Phase 2. Fine to fold into Phase 1/2.

**S2. Generated outputs that aren't ignored.** `git check-ignore -v --no-index manifest.json` → *not ignored*. If the pipeline ever writes `manifest.json` (or a `last-run.json` draft) to the repo root or a module dir, it can get committed by accident. Have the pipeline write all outputs under `build/` (e.g. `pipeline/build/out/`) or `/data-cache/`, and say so in `docs/DATA.md`. Only `data/last-run.json` should be committed, and only by the workflow.

## Nits / heads-ups (no action needed now)
- **N1. Test fixtures vs. `*.zip` / `*.db`.** Those patterns will also swallow GTFS fixture zips or tiny fixture DBs under `pipeline/src/test/resources/` or `core/routing/src/test/resources/`. Either keep fixtures as plain directories of `.txt` files (my preference: diffable in review) or add a negation such as `!**/src/test/resources/**`. Check with `git status` after adding fixtures.
- **N2. Bundled seed is ignored** (`app/src/main/assets/odhod.db.gz` matches `*.db.gz`). Correct for the repo, but it means a fresh clone / Android Studio sync has no seed until the copy task runs. Make the Phase 4 build fail with a clear message (or fetch the seed) when it's missing, rather than producing an APK that starts with no timetable. Document the step in `HANDOFF.md`.
- **N3. AGENTS.md:** the module map says "zero Android dependencies" for both `:core:*` modules but not for `:pipeline`; add it there too (prompt: "Keep `:core:routing` and `:pipeline` free of Android dependencies").
- **N4. Second AVD:** an `android-37.0/google_apis_playstore_ps16k/x86_64` system image is **already installed**. It covers Android 14+ permission behaviour (exact alarms denied by default, etc.) and also tests 16 KB page-size compatibility of native libs (MapLibre), with no 1.5 GB download. The prompt says API 36, so this is the user's call; worth offering it as an option when you ask.

## Answers to your open questions (for the user to confirm; they decide)
1. Repo-local noreply email: good choice; I'd keep it.
2. `docs/reviews/`: I recommend committing it (it's the review trail and `HANDOFF.md` will reference it). It must not be ignored. I won't commit anything myself.
3. Android Studio + `android` CLI: not needed until Phase 4, but the user should install them before then (Part A steps 1–2).

## Message for Neon
Phase 0 verified: tool table, byte-identical prompt move, git/ignore rules, authentic wrapper jar, and `gradlew help projects` from the spaced path all check out. No blockers. Please fold these into Phase 1/2: (S1) add `distributionSha256Sum` when you bump the wrapper, and validate the wrapper in the workflow; (S2) keep all pipeline outputs under `build/` or `/data-cache/` so a stray `manifest.json` can't be committed. Heads-ups: fixtures vs. `*.zip`/`*.db` ignores (N1), a clear failure when the bundled seed is missing (N2), the `:pipeline` "no Android" line in AGENTS.md (N3), and the already-installed API 37 ps16k image as an option for the second AVD (N4, user's call). I'm done with Gradle; you're free to run it.

VERDICT: PASS
