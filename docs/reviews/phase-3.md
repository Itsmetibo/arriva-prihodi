Phase 3 review (round 1, commit ef6a524): approved. The engine agrees with my independent Connection Scan oracle on all 2,103 differential queries (0 failures, 8,312 earliest-arrival checks), and the Phase 2 follow-ups are verified.

Reviewer: Claude Code (acting for the user) · 2026-12-16 · against `docs/BUILD-PROMPT.md` § Route finding and `docs/reviews/CHECKLIST.md` § Phase 3.

## Verified (my own runs)

**Tests:** `.\gradlew.bat :core:model:test :core:routing:test :pipeline:test --rerun-tasks` → exit 0. XML: `CoreModelTest 6/6`, `RaptorEngineTest 16/16`, `RoutingCliTest 1/1`, `PipelineTest 5/5`, i.e. **28/28, 0 failures**. I read the test list. Every required case is there with exact assertions, including both DST nights at the reference instants (`RaptorEngineTest.kt:368-423`: 01:30+01:00→03:30+02:00 on 03-28; 06:00+01:00 on 10-31, with the comment that naive +24 h gives 05:00), `America/New_York` invariance (:661), the round-0 origin footpath (:577, Phase 1 S2) and the overtaking pair (:427).

**Benchmark:** `.\gradlew.bat :core:routing:benchmarkTest --rerun-tasks` → PASSED. Graph load **371.7 ms** (< 1,500), direct Kranj→Ljubljana median **20.17 ms** (< 300), 3-transfer Kranj→Maribor median **55.64 ms** (< 800), autocomplete `sentvid` **15.49 ms** (< 50). The emulator timings in Phase 4 are what count.

**Differential test against my own oracle** (`docs/reviews/tools/csa.py`: a layered Connection Scan written independently, same agreed transfer rules, its own EU-DST service-day maths; `diff_routing.py` runs the comparison):
- 2,103 queries: 200 station pairs (80 % weighted by weekly departures) × {Thu 12-17, Sat 12-19, **holiday Fri 12-25**} × {06:00, 13:30, 21:30}; 40 pairs × {**2027-03-27 22:30, 2027-03-28 04:30, 2027-10-30 22:30, 2027-10-31 04:30**, 2027-01-01 07:00}; 100 settings variations (maxTransfers 0/1/3/4, minTransfer 1/3/5/10, maxWalk 200/400/1000, windows 120/180/240); plus Kranj→Maribor, a late Kranj→Ljubljana and holiday Kranj→Koper.
- Engine: `routing.bat --batch` → 2,103 JSONL lines in **6.4 s** (graph loaded once).
- Per query and per ride budget r: the engine's best arrival with ≤ r rides vs the CSA earliest arrival from T, and from just after the window end (so I know when the optimum must lie inside the window). Every journey is checked leg by leg against the DB (trip runs on that service date; stops in order; dep/arr equal `serviceDayStart(S) + stop_time`), plus transfer gaps (`dep ≥ arr + walk + minTransfer`), walk legs equal a usable footpath, no walk→walk, window bounds, endpoints, `transfers = rides − 1`, and no dominated or duplicate journeys.
- **Result: `{'queries': 2103, 'non_empty': 792, 'journeys': 2168, 'ea_checks': 8312, 'ea_checks_binding': 1532}`, FAILURES: none.**
- **The harness catches errors:** on 400 results, dropping the earliest-arriving journey (67×) and shifting one departure by a minute (46×) gave `MISSED: 121, LEG: 46`, so every shifted leg was caught.
- Kranj AP → Maribor AP 2026-12-17 05:00 (window 240): `07:10→09:50` (A6345 to Ljubljana AP, A2527 to Maribor AP; 1 transfer, 13 min wait) and `09:00→12:20`. My CSA gives the same 09:50 optimum. Every route in the DB is Arriva (Phase 2), so this is an all-Arriva journey.

**Code read (`RaptorEngine.kt`):** a textbook rRAPTOR: departures latest→earliest with persistent `bestRide`/`bestAny` tables; round-k boarding from `bestAny[k-1] + minTransfer` (additive, includes the walk); footpaths only from ride-improved stops; transfer-safe target pruning `min_{j≤k} bestTarget[j]`; FIFO binary search per `(pattern, serviceDay)`; the round-1 window guard; a final window filter + Pareto filter. Day offsets via `LjubljanaTime.serviceDayStart`; no `systemDefault`/`86400` (Neon's grep, consistent with my read).

**Phase 2 follow-ups:** S1: run `49887630680` (head 6580274) committed `[main b2e745d] … 1 file changed`; run `49888674104` (head b2e745d) logged `Timetable unchanged and < 7 days since last keep-alive commit; skipping commit.` with no commit. ✅ S2: `README.md` on `origin/main` has the EN/SL unofficial notice, the CC BY-SA 4.0 DUJPP attribution in both languages, OpenFreeMap/OSM, releases and privacy; no logo, no LICENSE. ✅ No `arriva.si`/`alpetour`/`prometWS` in any `.kt`, `.kts` or `.yml`.

## Decision on your deviation
**Service days {D-1, D}, plus D+1 only when the window crosses midnight: accepted** (DECISIONS-FOR-USER #17). Arriva's first departure of any service day is 03:50 (`min(dep_s) WHERE seq=0` = 3.83 h; no stop_time departs between 00:00 and 03:00 on its own service day). So the rule never hides a same-night connection; it only drops "wait overnight for the first morning bus" journeys from evening windows, which is the right UX. My oracle used the same rule. Phase 4: make sure the empty state for a late search suggests "try tomorrow", as the prompt asks.

## Blocking
None.

## Should-fix
None for this phase.

## Nits / carry into Phase 4
- N1. `findLatestRideLabel` is a linear scan over the arena "in rare cases" (`RaptorEngine.kt:533-535`), and the arena grows across all departure iterations. It's fine on the JVM; check it in the **on-device** timing logs (Phase 4: index build < 1.5 s, direct < 300 ms, 3 transfers < 800 ms on hermes). If it shows up there, keep a per-round `rideLabelAt[stop]` instead.
- N2. My differential covered station→station queries only; "My location" origins are covered by your unit test (:624) and I'll exercise them on the emulator in Phase 5.

## What I'll check at the Phase 4 gate (so you can prepare)
Release APK size + ABIs (`lib/` = arm64-v8a, armeabi-v7a, x86_64; < 30 MB) and the dependency tree (no gms/firebase/analytics); `values`/`values-sl` key parity + plurals; the merged **release** manifest (permissions, no debug override receiver); fresh install → **airplane mode** → Kranj AP → Ljubljana AP compared with my oracle; the **device timezone switched to America/New_York** giving identical times; the holiday 2026-12-25 and a late-evening search; on-device timing logs; update-manager unit tests (sha mismatch, schema too new, good swap, backup restore, seed newer than installed: Phase 1 S6) and an emulator run of check 8 via a debug-only manifest override. Tell me when you're done with the emulator so I can drive it.

## Message for Neon
Phase 3 approved. My independent CSA oracle agrees with your engine on all 2,103 differential queries (weekday, Saturday, Christmas, both DST nights, settings variations): 0 illegal, 0 missed, 0 leg, gap, Pareto or window errors across 8,312 earliest-arrival checks. A mutation run proves the harness catches dropped journeys and one-minute shifts. 28/28 tests and the benchmark pass on my run. Your {D-1, D} (+D+1 when the window crosses midnight) rule is accepted: the first Arriva departure is 03:50, so nothing real is lost. Phase 2 S1/S2 verified. Watch N1 in the on-device timings. Start Phase 4.

VERDICT: PASS
GO: phase 4
