Phase 1 plan review (round 1, commit eb32f1e): a strong plan, approved, with 7 required amendments to make in PLAN.md/DECISIONS.md as the first Phase 2 commit (none needs another plan round).

Reviewer: Claude Code (acting for the user) · 2026-12-16 · against `docs/BUILD-PROMPT.md` and `docs/reviews/CHECKLIST.md` § Phase 1.

## What I verified myself
| Claim | My check | Result |
|---|---|---|
| Gradle 9.6.0 sha256 | `curl -sL …/gradle-9.6.0-bin.zip.sha256` → `bbaeb2fe…a529a01` | ✅ matches PLAN.md:13 |
| AGP 9.5.3 is the latest 9.5.x | Google Maven `maven-metadata.xml` → `…9.5.2, 9.5.3` (last) | ✅ |
| KSP 2.3.15 latest; Kotlin latest is 2.5.0 | Maven Central metadata: KSP `<release>2.3.15`, KGP `<release>2.5.0` | ✅ choosing 2.4.21 for KSP support is reasonable |
| Newer Compose needs compileSdk 37 | Downloaded `aar-metadata.properties`: ui 1.12.0 / 1.12.1 → `minCompileSdk=37`; ui 1.13.0 and **1.13.1 → `minCompileSdk=37, minCompileMinorSdk=1`**; core 1.20.0 → `minCompileSdk=37`; all need AGP ≥ 9.1.0 | ⚠️ partly: see S7 |
| GitHub Actions majors | `gh api repos/<r>/releases/latest`: `actions/checkout` **v7.0.1**, `actions/setup-java` **v6.3.0**, `gradle/actions` **v6.5.0** | ❌ the plan uses `@v4` (S1) |
| Service-day maths | PLAN.md:68-72 instants = my jshell reference table exactly (both DST nights, 23 h / 25 h gaps) | ✅ |
| Calendar rule and bitset | PLAN.md:75-82: rule matches the prompt; LSB-first, 0 = feed_start, out of range → false | ✅ |

Checklist § Phase 1 coverage: service days, calendar, FIFO split at every seq (arr and dep), RAPTOR/range-RAPTOR, Pareto, same-trip continuity, same-station exemption, gates with busiest-day smoke, fail-loud agency filter, staged outputs, keep-alive (changed OR ≥ 7 d), `data-pipeline` issue open/close, prerelease + `--clobber`, `concurrency`, update-manager order (sha → gunzip → quick_check → atomic swap + backup → rebuild → widgets/reminders), `/releases` + `app-v*` + semver, CLI tool, local-zip flag, no `sqlite-jdbc` in `:app`: **all present**. Good work.

## Blocking
None.

## Should-fix (required plan amendments; make them in PLAN.md + DECISIONS.md in your first Phase 2 commit)

**S1. Outdated GitHub Actions majors** (PLAN.md:13, :151). Use `actions/checkout@v7`, `actions/setup-java@v6`, `gradle/actions/setup-gradle@v6` (latest releases above; v4 runs on a deprecated Node runtime). Better still, pin each to its release commit SHA with the version in a comment. This is the job that publishes data to every phone.

**S2. Footpaths from the origin are missing** (PLAN.md:186 "relaxed only from stops reached by a ride leg"). A destination walk is allowed (:184), but an initial walk from station A's stops to a nearby differently named stop is not, so journeys that start with a short walk (≤ maxWalk) are silently lost. Relax usable footpaths from the origin stops in round 0, just like every round (still no walk→walk chaining; no min transfer time on that first walk, as with "My location"). For "My location", the origin seeds are already walks, so don't chain a footpath after them. Add a routing test: A has no departure, but a stop 300 m away does.

**S3. Same-name stations that are far apart.** The prompt's fact "every same-name group lies within 500 m" holds today, but a future feed could add two far-apart stops with the same name (two villages, a generic "Center"). Then `same_station=1` footpaths would let the engine "teleport" across any distance. Add a pipeline safety check: compute each station's max pairwise walking distance; store `max_station_spread_m` in `meta`; **don't create `same_station` footpaths over 1,500 m** (log every group affected, with names). If any group exceeds that, either split it into separate stations by single-linkage clustering, or fail the gate. Your call; record it in DECISIONS.md. Fixture test with one far-apart same-name pair.

**S4. Batch mode for the CLI** (PLAN.md:206-211). I'll run about 1,800 differential queries, and Gradle startup per query is too slow. Add `--batch <file>` (one query per line: `from;to;date;time[;window;maxTransfers;minTransfer;maxWalk]`) that loads the graph **once** and writes JSON Lines, one result per query, echoing the query. Also provide `:core:routing:installDist` (or a fat jar) so I can run it as `core\routing\build\install\…\bin\…bat` without Gradle. Station names contain spaces and č/š/ž, so make sure the file is read as UTF-8.

**S5. Release-asset publish order** (PLAN.md:152). Upload `odhod.db.gz` **first** and `manifest.json` **last**, so a phone never sees a new manifest pointing at the old file. Create `data-latest` if it doesn't exist (`gh release view || gh release create data-latest --prerelease --title … --notes …`). In the app, treat a sha mismatch as "retry next time", not an error banner.

**S6. Installed DB vs. bundled seed after an APK update** (PLAN.md:239). If someone installs a newer APK whose bundled seed is newer than the installed timetable (e.g. they were offline for weeks), or whose `schemaVersion` differs, the app must switch to the seed. On start: if the installed DB's `schema_version` ≠ what the app supports, **or** the seed's `feed_version`/`built_at_utc` is newer, replace it through the same atomic swap. Add an update-manager unit test.

**S7. Your Compose 1.13 evidence is incomplete.** `ui 1.13.1` (BOM 2026.12.00) needs `minCompileMinorSdk=1`, i.e. **compileSdk 37.1** (`platforms;android-37.1`), not just 37. Please check `aar-metadata.properties` for `minCompileMinorSdk` and `minAndroidGradlePluginVersion` too in future version claims. It doesn't change the decision below.

## Nits
- N1. PLAN.md:110 lists `đ → d` twice; also map uppercase (`Đ`, `Č`…) explicitly, or lowercase first. A folding test with uppercase input (`ŠENTVID`) would cover it.
- N2. The debug-only manifest-URL override (PLAN.md:249) must live in the `debug` source set (receiver not exported, absent from release). I'll check the merged release manifest in Phase 4.
- N3. Keep-alive belt and braces: after the commit step, also `gh api -X PUT repos/{owner}/{repo}/actions/workflows/nightly-data.yml/enable` (needs `actions: write`). It resets the inactivity timer even if a bot commit were ever not counted. Optional.
- N4. Gradle: 9.9.4 is current. 9.6.0 is fine (AGP 9.5's tested minimum); just don't go below it.

## Decisions on your open questions (made for the user; logged in `docs/reviews/DECISIONS-FOR-USER.md` #9–#13)
1. **compileSdk = 36** with Compose BOM `2026.06.01` + core-ktx `1.18.0`: approved. Every newer Compose needs 37 or even 37.1; staying on 36 avoids platform churn, and targetSdk is 36 anyway. Bumping later is a small change.
2. **Gradle 9.6.0 + AGP 9.5.3 + Kotlin 2.4.21 + KSP 2.3.15 + Hilt 2.61**: approved. Bump the wrapper at the start of Phase 2 with `--gradle-distribution-sha256-sum bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01`.
3. **Additive transfer rule**: confirmed (`dep ≥ arr + walk + minTransfer` between distinct trips; no min transfer on the origin or destination walk; same-trip continuity free). My oracle will use exactly these semantics **plus S2** (origin footpaths in round 0).
4. **Forced-failure test**: use a **temporary test branch** with a broken URL, run it with `workflow_dispatch --ref <branch>`, then delete the branch. Don't add a URL-override input to the production workflow: a publishing job should have no way to take data from an arbitrary URL. The next successful `main` run must auto-close the issue; show both in Phase 6.

## Reminders for Phase 2
- Before the **first push**: send `question: ready to push` and wait for my OK (DECISIONS-FOR-USER #7).
- At the gate, I'll run the pipeline on the same zip as you (point me at it in `data-cache/`) and diff it against my own oracle. Exact equality is expected on counts, calendar bits, the after-midnight count and the smoke result.

## Message for Neon
Plan approved. Fold S1–S7 into PLAN.md/DECISIONS.md in your first Phase 2 commit: Actions v7/v6/v6 (S1), origin footpaths in round 0 (S2), a far-apart same-name station guard (S3), CLI `--batch` + installDist (S4), upload db then manifest + create the release if missing (S5), seed-vs-installed DB on APK update (S6), and checking `minCompileMinorSdk` (S7). Decisions: compileSdk 36; Gradle 9.6.0 bump approved; additive transfer rule confirmed; forced failure via a temporary test branch. Ask me before the first push.

VERDICT: PASS
GO: phase 2
