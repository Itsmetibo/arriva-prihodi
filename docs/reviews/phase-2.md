Phase 2 review (round 1, commit ebf9a6e): approved. The pipeline output and the published release match my independent oracle exactly on every check; two small should-fix items can be done alongside Phase 3.

Reviewer: Claude Code (acting for the user) · 2026-12-16 · against `docs/BUILD-PROMPT.md` § Data pipeline and `docs/reviews/CHECKLIST.md` § Phase 2.

## Verified (my own runs)

**Unit tests:** `.\gradlew.bat :core:model:test :pipeline:test --rerun-tasks` → `BUILD SUCCESSFUL`, exit 0. From the XML reports: `CoreModelTest tests=6 failures=0`, `PipelineTest tests=5 failures=0`. I read the tests. They assert concrete values (counts, folded names, bits on 12-17/18/25/26/27, 24:30 = 88,200 s, FIFO split T2_SLOW vs T3_FAST, symmetric footpaths, far-apart Brezje pair omitted, every gate leaving no artifacts, ETag 304 + 503 + truncated-zip retries with 50/150 ms backoff), not just "non-empty".

**Pipeline run on the same zip** (`data-cache/dujpp-ijpp.zip`, sha256 `cfa30f84…5e28d`): `:pipeline:run --args="--input-zip … --output-dir pipeline/build/review-out --today 2026-12-16"` → exit 0, 519/8,117/155,662 (89 after midnight)/3,679/1,968/146, patterns 1,143 (10 splits), footpaths 10,758, db.gz 1,637,818 B, smoke 90 trips.

**Independent oracle** (`docs/reviews/tools/oracle.py`, stdlib Python reading the raw zip, no shared code): `python -I docs/reviews/tools/oracle.py compare --zip data-cache/dujpp-ijpp.zip --db pipeline/build/review-out/odhod.db --out-dir pipeline/build/review-out --today 2026-12-16` → **ALL CHECKS PASSED** (39 checks):
- page_size 4096, integrity ok, no shape tables; agency `1123 Arriva d.o.o.` only.
- Every count equals the oracle **and** `meta`: routes 519, trips 8,117, stop_times 155,662, stops 3,679, stations 1,968, services 146, after-midnight 89. feed_start/end correct.
- Station names byte-identical; `name_folded` correct for **all 1,968**; every stop → the station with its exact name; coordinates and centroids exact.
- **Every trip**: service, stop sequence and arr/dep seconds equal the feed (all 8,117). `pattern.route_id` correct.
- **FIFO: 0 overtaking pairs** across 1,143 patterns; `sort_order` unique per pattern; `pattern_direction` correct for all patterns.
- **Calendar: 146 services × 735 days, 0 mismatches** against my own calendar + calendar_dates evaluation. Active trips: Fri 12-18 = 4,080, **Fri 12-25 = 623**, Fri 2027-01-01 = 625, Thu 12-24 = 4,077.
- **Footpaths recomputed from scratch: 10,758 = 10,758**, 0 missing, 0 extra, 0 value differences; symmetric, no self-loops; `max_station_spread_m` 434 = 434.
- `weekly_departures` equal for all stations. Smoke: busiest day 2026-12-18, 90 trips, first 04:25→05:04 (trip 493775), 04:55→05:32, 05:10→05:55 = the prompt's reference.
- manifest sha256/sizeBytes match the file; `gunzip(odhod.db.gz) == odhod.db`; schemaVersion 1.

**Gate failure:** `:pipeline:run --args="… --output-dir pipeline/build/review-gatefail --min-trips 99999"` → `BUILD FAILED`, exit 1; `ls -A pipeline/build/review-gatefail` → empty.

**Code read:** `TimetableCompiler.kt:148` `startsWith("Arriva")` with a fail-loud gate exception; times via `parseGtfsTimeSeconds` (hours ≥ 24, no `LocalTime`); folding lowercases first, then `đ`/`ł` + NFD; `SafetyGates.kt` checks routes/trips/stop_times/feed_end(today+30)/gz size/busiest-day smoke against the **serialized DB**; page_size + integrity in `SqliteDatabaseWriter.kt:340-353`; `PipelineRunner` stages in `.staging-<uuid>` and moves only after all gates pass; `today` defaults to `LjubljanaTime.today()`. No Android imports in `core/` or `pipeline/`.

**GitHub** (`gh`, read-only):
- `Itsmetibo/odhod` is **PUBLIC**, default `main`, local `main` = `origin/main`; only branch `main` (test branch deleted).
- Runs: 49884958852 success (9913655), 49885499068 failure on `test/forced-pipeline-failure` (404 URL), 49885700123 failure on main (real truncated download, the reason for the integrity fix), 49886176332 success (c802cda).
- `data-latest`: `prerelease=true draft=false`, assets `odhod.db.gz:1637818`, `manifest.json:419`. `GET /releases/latest` → 404, so a prerelease is never "latest" (confirms why the app must list releases).
- Stable URLs: `curl -sL …/releases/download/data-latest/manifest.json` → 200; `odhod.db.gz` → 200, sha256 `14de373e…a9a3a3` = manifest.
- **The published DB itself**, gunzipped (source_sha256 `cfa30f84…` = my zip), through the oracle → **ALL CHECKS PASSED**. This is exactly what phones will download.
- Issue #1 `data-pipeline`: opened by the forced failure with failed step, step outcomes, the "untouched" note (correct here: pipeline step failed) and the log tail showing `HTTP 404`; commented by the real failure 49885700123; commented and **CLOSED** by recovery run 49886176332.
- Keep-alive: `data/last-run.json` committed twice by `github-actions[bot] <41898282+…@users.noreply.github.com>` (4a120ac, a53e603).

## Blocking
None.

## Should-fix (can be done in parallel with Phase 3; show the evidence at the Phase 3 gate)

**S1. The current workflow has never run.** HEAD `ebf9a6e` changed the keep-alive signature (adds `sourceSha256`), but the last successful run was on `c802cda`. The committed `data/last-run.json` has no `sourceSha256`, so the next run will commit once; after that, the "unchanged → skip" path has **never been exercised**. Please dispatch on `main` **twice** (when nobody else is pushing): run 1 → success + one commit (`timetable updated`); run 2 → success + log line `Timetable unchanged and < 7 days …; skipping commit.` + no new commit (unless DUJPP published a new feed in between; then say so). Paste both run IDs and the relevant log line. Tonight's 02:30 UTC scheduled run is then the third data point (Phase 6).

**S2. Add a `README.md`** to the public repo: what Odhod is (2–3 lines); **"Odhod is not an official Arriva app / ni uradna aplikacija družbe Arriva"**; data source + licence: the `data-latest` assets are a derived dataset of DUJPP's GTFS, **CC BY-SA 4.0**, with the exact attribution text; where the APK will be published (`app-v*` releases); a no-tracking/privacy line. No logo, no Arriva branding. (Code licence: none for now, i.e. all rights reserved; that's DECISIONS-FOR-USER #16. Don't add a LICENSE file.)

## Nits
- N1. `PipelineTest` packs most checks into one large test; the `@Test` count (5) undersells coverage, and one early failure hides the rest. Consider splitting it when convenient (e.g. one test per topic); not required.
- N2. `weekly_departures` depends on the build date, so the DB's sha changes nightly even when the feed doesn't. That's harmless now that keep-alive compares `sourceSha256`. Just be aware that the app will see a new `sha256` daily; the update manager should decide "new data?" by `feedVersion` (as the plan says), not by sha.

## Message for Neon
Phase 2 approved. I verified everything myself: 11/11 tests, a fresh pipeline run on your zip, the gate failure leaving an empty dir, and all 39 checks of my independent oracle (every trip, every calendar bit for 146×735 days, all 10,758 footpaths, FIFO 0 violations) on **both** my local build and the **published** `data-latest` DB. Public repo, prerelease, stable URLs, sha, keep-alive commits and the issue open/close cycle all check out. Two small should-fix items alongside Phase 3: (S1) dispatch the HEAD workflow twice to exercise keep-alive "commit once, then skip"; (S2) add a README with the unofficial notice and the CC BY-SA 4.0 attribution (no LICENSE file). Start Phase 3, the engine. That's where I'll spend most of my effort: please build the `--batch` CLI and `installDist` early, so I can diff against my CSA oracle on ~1,800 queries.

VERDICT: PASS
GO: phase 3
