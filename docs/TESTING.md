# Odhod — Testing & Verification Record

Exact test pairs, commands, raw-feed verifications, on-device performance measurements, and screenshot evidence verified on this PC.

## Verified Real-Data Test Pairs (`feed 261216.1453580`)

| Check | Route / Query | Date & Time (`Europe/Ljubljana`) | Observed Result | Raw Feed / DB Fact |
|---|---|---|---|---|
| **1. Direct offline (airplane mode)** | `Kranj AP → Ljubljana AP` | Thu `2026-12-17`, `04:00` (+3 h) | First 3 trips: `04:25 → 05:04` (`A6330`, 39 min), `04:55 → 05:32` (`A6325`, 37 min), `05:10 → 05:55` (`A6320`, 45 min); 14 Pareto journeys in 3 h window | 90 total direct trips across full day on `2026-12-17` |
| **2. Real 1-transfer (0 direct patterns)** | `Kranj AP → Maribor AP` | Thu `2026-12-17`, `05:00` (+3 h) | `07:10 → 09:50` (`A6345` `07:10 → 07:47` to `Ljubljana AP`, 13 min transfer, `A2527` `08:00 → 09:50` to `Maribor AP`; 2 h 40 min, 1 transfer) | Zero direct patterns serve both `Kranj AP` and `Maribor AP` in `odhod.db`; all legs are Arriva |
| **3. Late-evening / after-midnight** | `Ljubljana AP → Kamnik` | Thu `2026-12-17`, `23:00` (+3 h) | `23:00 → 23:54` (`A5120`, direct), `23:30 → 00:26 +1 d` (`A5210`, trip `485348`, 56 min, direct) | `stop_time` ends at `arr_s = 87960` (`24:26:00` on service day `2026-12-17`, `2026-12-18T00:26:00+01:00`) |
| **4. Public holiday reduced service** | `Kranj AP → Ljubljana AP` | Fri `2026-12-25` (Christmas), `04:00` (+3 h) | First trip `05:00 → 05:37` (`A6325`), `05:40 → 06:17` (`A6325`), `06:40 → 07:46` (`A6196`/`A6210`, 1 transfer); weekday `04:25` (`A6330`) absent; only 3 journeys in 3 h window vs 14 on normal weekday | Raw feed active trips: `4,080` on normal Fri `2026-12-18` vs `623` on holiday Fri `2026-12-25` (and `625` on `2027-01-01`) |
| **Timezone invariance** | `Kranj AP → Ljubljana AP` | Thu `2026-12-17`, `04:00` with device TZ `America/New_York` | Status bar shows EST (`3:34`), results show identical `Europe/Ljubljana` times `04:25 → 05:04` (`A6330`), `04:55 → 05:32` (`A6325`) | All service-day and display formatting anchored strictly to `ZoneId.of("Europe/Ljubljana")` |
| **Diacritics autocomplete** | Query `"sentvid"` | Offline (airplane mode) | Returns `Šentvid pri Lukovici` and `Ljubljana Šentvid` in `0.82 ms` | Pre-folded ASCII `name_folded` index in memory |

## Check 8 — Debug-Only Local Timetable Update Verification

Debug builds (`app/src/debug/kotlin/app/odhod/config/VariantManifestUrlProvider.kt`) read an optional manifest URL override from `<filesDir>/debug_manifest_url.txt` (absent from `release` builds; localhost/`10.0.2.2` cleartext allowed only in `app/src/debug/res/xml/network_security_config.xml`).

Verified end-to-end on `hermes` against a local Python HTTP server on `127.0.0.1:18080` (`http://10.0.2.2:18080/manifest.json`):
1. **Valid update (`schemaVersion=1`, `feedVersion=261299.9999999`, matching SHA-256):** Downloaded, verified SHA-256 before gunzip, validated via `PRAGMA quick_check` + sanity query, atomically swapped `odhod.db`, rebuilt index in `596.3 ms`, UI updated to `Timetable from 17 Dec 2026 (feed 261299.9999999)` and confirmed via `run-as app.odhod cat files/timetable/odhod.db` (`meta.feed_version == '261299.9999999'`).
2. **Corrupt checksum (`sha256 = "0"*64`, `feedVersion=261299.badsha`):** Rejected before gunzip; UI reported `Could not complete update; existing timetable kept.` and `odhod.db` remained intact at `261299.9999999`.
3. **Newer schema (`schemaVersion=2`):** Rejected before download; `odhod.db` remained intact at `261299.9999999`, and Home displayed the banner `A new app version is required for the latest timetable.` while User Room DB (`Recent searches`) survived untouched.

## On-Device Performance (`hermes` AVD, API 33, `OdhodPerf` logcat)

| Operation | Measured on `hermes` | Budget | Status |
|---|---|---|---|
| Cold in-memory index load (`1,968` stations, `3,679` stops, `8,117` trips) | `397.2 ms` (post-swap rebuild: `596.3 ms`) | `< 1,500 ms` | PASS |
| Autocomplete (`"sentvid"`, `"kranj ap"`, `"maribor ap"`, `"kamnik"`) | `0.24 – 1.36 ms` (`< 18 ms` single-char) | `< 50 ms` | PASS |
| Direct search (`Kranj AP → Ljubljana AP`, 3 h window, `maxXfer=3`) | `79.80 ms` cold / `44.63 ms` warm | `< 300 ms` | PASS |
| Holiday search (`Kranj AP → Ljubljana AP`, `2026-12-25`) | `14.39 ms` | `< 300 ms` | PASS |
| 3-transfer search (`Kranj AP → Maribor AP`, `maxXfer=3`) | `96.35 ms` | `< 800 ms` | PASS |
| Late-evening search (`Ljubljana AP → Kamnik`, `23:00`) | `7.74 ms` | `< 300 ms` | PASS |

## Phase 4 Screenshots (`docs/screenshots/`)

- `phase4-home-airplane.png` — Fresh install in airplane mode (offline timetable ready).
- `phase4-autocomplete-sentvid.png` — Offline diacritics autocomplete (`sentvid` → `Ljubljana Šentvid`).
- `phase4-results-kranj-ljubljana.png` — Airplane-mode direct results (`Kranj AP → Ljubljana AP`, Thu 17 Dec, `04:25 → 05:04`).
- `phase4-detail-kranj-ljubljana.png` — Trip detail with expanded 12 intermediate stops and times.
- `phase4-results-holiday-2026-12-25.png` — Christmas holiday (`Fri, 25 Dec`) reduced service (`05:00` first bus; weekday `04:25` absent).
- `phase4-results-1transfer-kranj-maribor.png` — Real 1-transfer all-Arriva results (`Kranj AP → Maribor AP`, `07:10 → 09:50`).
- `phase4-detail-1transfer-kranj-maribor.png` — 1-transfer detail showing `A6345` (`07:10–07:47`), `Transfer: 13 min`, `A2527` (`08:00–09:50`).
- `phase4-results-after-midnight.png` — Late-evening search showing `23:30 → 00:26 +1 d` (`A5210`).
- `phase4-results-tz-newyork.png` — Device set to `America/New_York` (`3:34` status clock) showing identical `04:25 → 05:04` Ljubljana times.
- `phase4-settings-about.png` — Settings + About screen with unofficial disclaimer, DUJPP CC BY-SA 4.0 attribution, OpenFreeMap attribution, privacy note, and `arriva.si` ticket prices link.
- `phase4-update-swapped.png` — Check 8a: swapped to `feed 261299.9999999`.
- `phase4-update-bad-sha.png` — Check 8b: bad SHA-256 rejected, `261299.9999999` retained.
- `phase4-update-schema-too-new.png` — Check 8c: `schemaVersion=2` Home banner + Room recent searches preserved.
