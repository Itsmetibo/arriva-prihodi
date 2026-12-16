# Odhod Timetable Database (`odhod.db`) & Data Pipeline Specification

## Data Source & Licence
- **Feed URL:** `https://dujpp.si/gtfs/dujpp-ijpp.zip` (DUJPP, listed on nap.si)
- **Licence:** CC BY-SA 4.0 — the compiled `odhod.db` / `odhod.db.gz` is a derived dataset under the same licence.
- **Required attribution:**
  - Slovenian: *Vir podatkov: DUJPP (nap.si), licenca CC BY-SA 4.0*
  - English: *Data source: DUJPP (nap.si), licensed CC BY-SA 4.0*
- **Operator filter:** Strictly agencies where `agency_name` starts with `"Arriva"` (fails loudly if none match; never falls back to all agencies).
- **Omitted feed fields (never invented):** `trip_headsign`, `direction_id`, fares/ticket prices, `transfers.txt`, `parent_station`, platform codes, wheelchair accessibility, realtime data. Direction stand-in is strictly factual: the pattern's last stop station (`pattern_direction.last_station_id`). `shapes.txt` is skipped in v1.

---

## Pipeline Output & Cache Layout
- **Cache directory (gitignored):** `data-cache/` holds `dujpp-ijpp.zip` and `dujpp-ijpp.zip.meta` (`ETag` / `Last-Modified`).
- **Build outputs (gitignored):** Written **only** under `--output-dir` (default `pipeline/build/out/`), staged in a temp folder and moved atomically into `--output-dir` only after all safety gates pass:
  - `odhod.db` — uncompressed SQLite database (`PRAGMA page_size = 4096`, `VACUUM`, `PRAGMA integrity_check = ok`)
  - `odhod.db.gz` — gzipped database (target ≤ 5 MB, hard safety gate ≤ 15 MB)
  - `manifest.json` — metadata, `sha256` of `odhod.db.gz`, `sizeBytes`, and stats
  - `last-run.json` — draft keep-alive record (copied and committed to `data/last-run.json` only by `.github/workflows/nightly-data.yml`)

---

## SQLite Schema (`schema_version = 1`)

### `meta`
```sql
CREATE TABLE meta (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL
) WITHOUT ROWID;
```
Keys written: `schema_version`, `feed_version`, `feed_start`, `feed_end`, `built_at_utc`, `source_url`, `source_sha256`, `agency_name`, `attribution`, `routes`, `trips`, `stop_times`, `after_midnight_stop_times`, `stops`, `stations`, `services`, `patterns`, `pattern_splits`, `footpaths`, `max_station_spread_m`.

### `station`
```sql
CREATE TABLE station (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL UNIQUE,
    name_folded TEXT NOT NULL,
    lat REAL NOT NULL,
    lon REAL NOT NULL,
    weekly_departures INTEGER NOT NULL
);
CREATE INDEX idx_station_folded ON station(name_folded);
```
- Stops with byte-identical `stop_name` (preserving č/š/ž) are grouped into one `station` at their arithmetic centroid `(avg lat, avg lon)`.
- `name_folded`: lowercased with `Locale.ROOT`, `đ → d` / `ł → l`, then NFD combining diacritical marks stripped (`č → c`, `š → s`, `ž → z`, `ć → c`, etc.).
- `weekly_departures`: total Arriva boarding departures (`seq < stopCount - 1`) across the 7 days starting on the build's Ljubljana date, used for autocomplete ranking.

### `stop`
```sql
CREATE TABLE stop (
    id TEXT PRIMARY KEY,
    idx INTEGER NOT NULL UNIQUE,
    station_id INTEGER NOT NULL,
    lat REAL NOT NULL,
    lon REAL NOT NULL
);
CREATE INDEX idx_stop_station ON stop(station_id);
```
- Dense `idx` (`0 .. N-1`) allows zero-allocation primitive-array indexing in `:core:routing`.

### `route`
```sql
CREATE TABLE route (
    id TEXT PRIMARY KEY,
    idx INTEGER NOT NULL UNIQUE,
    short_name TEXT NOT NULL,
    long_name TEXT NOT NULL,
    color TEXT,
    text_color TEXT,
    network TEXT
);
```

### `pattern`, `pattern_stop`, `pattern_direction`
```sql
CREATE TABLE pattern (
    id INTEGER PRIMARY KEY,
    route_id TEXT NOT NULL
);

CREATE TABLE pattern_stop (
    pattern_id INTEGER NOT NULL,
    seq INTEGER NOT NULL,
    stop_id TEXT NOT NULL,
    PRIMARY KEY (pattern_id, seq)
) WITHOUT ROWID;

CREATE TABLE pattern_direction (
    pattern_id INTEGER PRIMARY KEY,
    last_station_id INTEGER NOT NULL
);
```
- Base patterns group Arriva trips by `(route_id, exact stop_id sequence)`.
- Each base pattern is split into minimal FIFO sub-patterns so trips ordered by `sort_order` satisfy `prev.arr_s[seq] <= next.arr_s[seq]` and `prev.dep_s[seq] <= next.dep_s[seq]` for **every** `seq` (required for RAPTOR binary-search correctness).

### `trip` and `stop_time`
```sql
CREATE TABLE trip (
    id TEXT PRIMARY KEY,
    pattern_id INTEGER NOT NULL,
    service_id TEXT NOT NULL,
    sort_order INTEGER NOT NULL
);
CREATE INDEX idx_trip_pattern_order ON trip(pattern_id, sort_order);

CREATE TABLE stop_time (
    trip_id TEXT NOT NULL,
    seq INTEGER NOT NULL,
    arr_s INTEGER NOT NULL,
    dep_s INTEGER NOT NULL,
    PRIMARY KEY (trip_id, seq)
) WITHOUT ROWID;
```
- `arr_s` and `dep_s` are integer seconds since GTFS service-day start ("noon minus 12 h" in `Europe/Ljubljana`) and may be `>= 86400` for after-midnight trips belonging to the previous service day.

### `service` (Calendar Bitsets)
```sql
CREATE TABLE service (
    id TEXT PRIMARY KEY,
    start_date TEXT NOT NULL,
    bits BLOB NOT NULL
) WITHOUT ROWID;
```
- Covers `feed_start..feed_end` inclusive (`start_date` is ISO `YYYY-MM-DD`, equal to `meta.feed_start`).
- Evaluation rule: `(calendar weekday == 1 AND start_date <= d <= end_date AND NOT exception_type=2) OR exception_type=1`.
- **Bit layout (LSB-first):**
  - `dayIndex = ChronoUnit.DAYS.between(start_date, d)` (`0` = `feed_start`; out-of-range dates are inactive).
  - `byteIndex = dayIndex / 8`
  - `bitOffset = dayIndex % 8`
  - Active iff `(bits[byteIndex] >> bitOffset) & 1 == 1`.

### `footpath`
```sql
CREATE TABLE footpath (
    from_stop TEXT NOT NULL,
    to_stop TEXT NOT NULL,
    meters INTEGER NOT NULL,
    seconds INTEGER NOT NULL,
    same_station INTEGER NOT NULL,
    PRIMARY KEY (from_stop, to_stop)
) WITHOUT ROWID;
```
- Symmetric (both `(u, v)` and `(v, u)` stored), zero self-loops (`from_stop != to_stop`).
- `meters = round(haversine_meters(R = 6,371,000) * 1.3)`.
- `seconds = 0` when `meters == 0`, else `ceil(meters / 1.25 / 60) * 60` (4.5 km/h rounded up to whole minutes).
- Cross-station pairs (`same_station = 0`): stored iff `meters <= 1000`.
- Same-station pairs (`same_station = 1`): stored iff `meters <= 1500` (exempt from user's `maxWalkMeters` setting at query time; pairs `> 1500 m` are omitted and logged to prevent teleportation on malformed future feeds).

---

## Safety Gates
The pipeline exits non-zero and moves **no** files into `--output-dir` if any check fails:
1. No agency with `agency_name` starting with `"Arriva"`.
2. `routes < 300`, `trips < 4,000`, or `stop_times < 80,000`.
3. `feed_end < today(Europe/Ljubljana) + 30 days`.
4. `odhod.db.gz > 15 MB`.
5. `PRAGMA integrity_check != "ok"` or `PRAGMA page_size != 4096`.
6. Busiest-day smoke query (`Kranj AP -> Ljubljana AP` on the day with the most active Arriva trips in `[today, today + 6]` in `Europe/Ljubljana`) returns `< 30` direct trips.
