"""Reviewer oracle for Odhod: recomputes everything from the RAW GTFS zip, independently of Neon's code.

Stdlib only. Run with `python -I`.

  python -I oracle.py compare --zip data-cache/dujpp-ijpp.zip --db pipeline/build/out/odhod.db [--today 2026-12-16]
  python -I oracle.py direct  --zip ZIP --from "Kranj AP" --to "Ljubljana AP" --date 2026-12-17

Exit code 0 = every check passed, 1 = at least one mismatch.
"""
import argparse, csv, datetime as dt, gzip, hashlib, io, json, math, sqlite3, sys, unicodedata, zipfile
from collections import defaultdict

FAILS = []


def check(name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + (f"  [{detail}]" if detail else ""))
    if not ok:
        FAILS.append(name)


def gtime(s):
    h, m, sec = s.strip().split(":")
    return int(h) * 3600 + int(m) * 60 + int(sec)


def ymd(s):
    return dt.date(int(s[0:4]), int(s[4:6]), int(s[6:8]))


def read_csv(z, name):
    with z.open(name) as f:
        yield from csv.DictReader(io.TextIOWrapper(f, encoding="utf-8-sig", newline=""))


def fold(name):
    s = name.lower().replace("đ", "d").replace("ł", "l")
    s = unicodedata.normalize("NFD", s)
    return "".join(c for c in s if not unicodedata.combining(c))


def haversine(lat1, lon1, lat2, lon2):
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))


def walk_m(a, b):
    return math.floor(haversine(a[0], a[1], b[0], b[1]) * 1.3 + 0.5)  # Kotlin Math.round = half-up


def walk_s(m):
    return 0 if m == 0 else math.ceil(m / 1.25 / 60) * 60


class Feed:
    def __init__(self, path):
        z = zipfile.ZipFile(path)
        self.feed_info = next(read_csv(z, "feed_info.txt"))
        self.agencies = {r["agency_id"]: r["agency_name"] for r in read_csv(z, "agency.txt")}
        self.arriva = {a for a, n in self.agencies.items() if n.strip().startswith("Arriva")}
        self.routes = {r["route_id"]: r for r in read_csv(z, "routes.txt") if r["agency_id"] in self.arriva}
        self.trips = {r["trip_id"]: r for r in read_csv(z, "trips.txt") if r["route_id"] in self.routes}
        st = defaultdict(list)
        for r in read_csv(z, "stop_times.txt"):
            if r["trip_id"] in self.trips:
                st[r["trip_id"]].append((int(r["stop_sequence"]), r["stop_id"], gtime(r["arrival_time"]), gtime(r["departure_time"])))
        self.st = {t: [(s, a, d) for _, s, a, d in sorted(v)] for t, v in st.items()}
        used = {s for v in self.st.values() for s, _, _ in v}
        self.stops = {r["stop_id"]: r for r in read_csv(z, "stops.txt") if r["stop_id"] in used}
        self.cal = {r["service_id"]: r for r in read_csv(z, "calendar.txt")}
        self.exc = defaultdict(dict)
        for r in read_csv(z, "calendar_dates.txt"):
            self.exc[r["service_id"]][ymd(r["date"])] = int(r["exception_type"])
        self.services = {t["service_id"] for t in self.trips.values()}
        self.station_of = {sid: s["stop_name"] for sid, s in self.stops.items()}
        self.stations = defaultdict(list)
        for sid, name in self.station_of.items():
            self.stations[name].append(sid)
        self.feed_start = ymd(self.feed_info["feed_start_date"])
        self.feed_end = ymd(self.feed_info["feed_end_date"])
        self.wd = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]

    def active(self, service, d):
        e = self.exc.get(service, {}).get(d)
        if e == 1:
            return True
        if e == 2:
            return False
        c = self.cal.get(service)
        return bool(c) and c[self.wd[d.weekday()]] == "1" and ymd(c["start_date"]) <= d <= ymd(c["end_date"])

    def active_trips(self, d):
        return [t for t, r in self.trips.items() if self.active(r["service_id"], d)]

    def direct(self, a, b, d):
        A, B = set(self.stations.get(a, [])), set(self.stations.get(b, []))
        out = []
        for t in self.active_trips(d):
            seq = self.st[t]
            # board at the LAST visit of A that is still followed by a visit of B
            for i, (s, _, dep) in enumerate(seq):
                if s in A:
                    j = next((j for j in range(i + 1, len(seq)) if seq[j][0] in B), None)
                    if j is not None:
                        later = [k for k in range(i + 1, j) if seq[k][0] in A]
                        if not later:
                            out.append((dep, seq[j][1], t))
        return sorted(out)


def hhmm(s):
    return f"{s // 3600:02d}:{s % 3600 // 60:02d}"


def compare(f, db_path, today):
    db = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
    q = lambda sql, *a: db.execute(sql, a).fetchall()
    meta = dict(q("SELECT key, value FROM meta"))
    print(f"feed_version={f.feed_info.get('feed_version')}  db meta feed_version={meta.get('feed_version')}")

    # --- integrity
    check("page_size == 4096", q("PRAGMA page_size")[0][0] == 4096)
    check("integrity_check ok", q("PRAGMA integrity_check")[0][0] == "ok")
    tables = {r[0] for r in q("SELECT name FROM sqlite_master WHERE type='table'")}
    check("no shape tables", not any("shape" in t for t in tables), ",".join(sorted(tables)))

    # --- agency + counts
    check("exactly the Arriva agency selected", meta.get("agency_name", "").startswith("Arriva") and len(f.arriva) >= 1,
          f"feed arriva={[(a, f.agencies[a]) for a in f.arriva]} db={meta.get('agency_name')}")
    after = sum(1 for v in f.st.values() for _, a, d in v if a >= 86400 or d >= 86400)
    exp = {"routes": len(f.routes), "trips": len(f.trips), "stop_times": sum(map(len, f.st.values())),
           "stops": len(f.stops), "stations": len(f.stations), "services": len(f.services), "after_midnight_stop_times": after}
    got = {"routes": q("SELECT count(*) FROM route")[0][0], "trips": q("SELECT count(*) FROM trip")[0][0],
           "stop_times": q("SELECT count(*) FROM stop_time")[0][0], "stops": q("SELECT count(*) FROM stop")[0][0],
           "stations": q("SELECT count(*) FROM station")[0][0], "services": q("SELECT count(*) FROM service")[0][0],
           "after_midnight_stop_times": q("SELECT count(*) FROM stop_time WHERE arr_s>=86400 OR dep_s>=86400")[0][0]}
    for k in exp:
        check(f"count {k}", exp[k] == got[k] and str(exp[k]) == meta.get(k, str(exp[k])), f"oracle={exp[k]} db={got[k]} meta={meta.get(k)}")
    for k, v in (("feed_start", f.feed_start.isoformat()), ("feed_end", f.feed_end.isoformat())):
        check(f"meta {k}", meta.get(k) == v, f"oracle={v} meta={meta.get(k)}")

    # --- stations / stops
    st_rows = {r[0]: r[1:] for r in q("SELECT id, name, name_folded, lat, lon, weekly_departures FROM station")}
    check("station names identical (bytes)", {r[0] for r in st_rows.values()} == set(f.stations))
    bad_fold = [(r[0], r[1], fold(r[0])) for r in st_rows.values() if r[1] != fold(r[0])]
    check("name_folded for every station", not bad_fold, f"{len(bad_fold)} bad, e.g. {bad_fold[:3]}")
    stop_rows = {r[0]: r[1:] for r in q("SELECT id, station_id, lat, lon FROM stop")}
    bad_map = [s for s, (stn, _, _) in stop_rows.items() if s not in f.stops or st_rows[stn][0] != f.station_of[s]]
    check("every stop maps to the station with its exact name", not bad_map and set(stop_rows) == set(f.stops), f"{len(bad_map)} bad")
    bad_pos = [s for s, (_, la, lo) in stop_rows.items() if s in f.stops and (abs(la - float(f.stops[s]["stop_lat"])) > 1e-7 or abs(lo - float(f.stops[s]["stop_lon"])) > 1e-7)]
    check("stop coordinates", not bad_pos, f"{len(bad_pos)} bad")
    bad_c = []
    for name, sids in f.stations.items():
        la = sum(float(f.stops[s]["stop_lat"]) for s in sids) / len(sids)
        lo = sum(float(f.stops[s]["stop_lon"]) for s in sids) / len(sids)
        r = next(v for v in st_rows.values() if v[0] == name)
        if abs(r[2] - la) > 1e-6 or abs(r[3] - lo) > 1e-6:
            bad_c.append(name)
    check("station centroids", not bad_c, f"{len(bad_c)} bad, e.g. {bad_c[:3]}")

    # --- trips: stop sequences and times, byte-for-byte vs the feed
    ps = defaultdict(list)
    for p, seq, s in q("SELECT pattern_id, seq, stop_id FROM pattern_stop ORDER BY pattern_id, seq"):
        ps[p].append(s)
    stt = defaultdict(list)
    for t, seq, a, d in q("SELECT trip_id, seq, arr_s, dep_s FROM stop_time ORDER BY trip_id, seq"):
        stt[t].append((a, d))
    trip_rows = {r[0]: r[1:] for r in q("SELECT id, pattern_id, service_id, sort_order FROM trip")}
    bad_t = []
    for t, seq in f.st.items():
        r = trip_rows.get(t)
        if not r or r[1] != f.trips[t]["service_id"] or ps[r[0]] != [s for s, _, _ in seq] or stt[t] != [(a, d) for _, a, d in seq]:
            bad_t.append(t)
    check("every trip: service, stop sequence and times equal the feed", not bad_t and set(trip_rows) == set(f.st), f"{len(bad_t)} bad, e.g. {bad_t[:3]}")
    pat_route = dict(q("SELECT id, route_id FROM pattern"))
    bad_r = [t for t, r in trip_rows.items() if t in f.trips and pat_route.get(r[0]) != f.trips[t]["route_id"]]
    check("pattern.route_id equals each trip's route", not bad_r, f"{len(bad_r)} bad")

    # --- FIFO: no overtaking inside any pattern
    by_p = defaultdict(list)
    for t, (p, _, so) in trip_rows.items():
        by_p[p].append((so, t))
    viol = 0
    for p, lst in by_p.items():
        lst.sort()
        for (_, t1), (_, t2) in zip(lst, lst[1:]):
            if any(a1 > a2 or d1 > d2 for (a1, d1), (a2, d2) in zip(stt[t1], stt[t2])):
                viol += 1
    dup_so = sum(len(l) - len({so for so, _ in l}) for l in by_p.values())
    check("FIFO: 0 overtaking pairs across all patterns", viol == 0, f"violations={viol}, patterns={len(by_p)}, splits(meta)={meta.get('pattern_splits')}")
    check("sort_order unique within each pattern", dup_so == 0)

    # --- pattern_direction = station of the last stop
    pd = dict(q("SELECT pattern_id, last_station_id FROM pattern_direction"))
    bad_d = [p for p, stops in ps.items() if pd.get(p) != stop_rows[stops[-1]][0]]
    check("pattern_direction = last stop's station (all patterns)", not bad_d and set(pd) == set(ps), f"{len(bad_d)} bad")

    # --- calendar bitsets: every service x every day of the feed range
    svc = {r[0]: (dt.date.fromisoformat(r[1]), r[2]) for r in q("SELECT id, start_date, bits FROM service")}
    mism = []
    ndays = (f.feed_end - f.feed_start).days + 1
    for s in f.services:
        start, bits = svc.get(s, (None, b""))
        for i in range(ndays):
            d = f.feed_start + dt.timedelta(days=i)
            di = (d - start).days if start else -1
            got_b = 0 <= di < len(bits) * 8 and (bits[di >> 3] >> (di & 7)) & 1 == 1
            if got_b != f.active(s, d):
                mism.append((s, d.isoformat(), got_b))
    check(f"calendar bits: {len(f.services)} services x {ndays} days", not mism and set(svc) == f.services, f"{len(mism)} mismatches, e.g. {mism[:5]}")
    check("bitset length covers the range", all(len(b) * 8 >= ndays for _, b in svc.values()))

    # --- active-trip counts on key dates (holidays vs normal Fridays)
    for d in ["2026-12-17", "2026-12-18", "2026-12-24", "2026-12-25", "2026-12-26", "2027-01-01", "2027-03-28", "2027-10-31"]:
        print(f"  info active Arriva trips {d} ({dt.date.fromisoformat(d):%a}): {len(f.active_trips(dt.date.fromisoformat(d)))}")

    # --- footpaths, recomputed from scratch with a grid
    pos = {s: (float(r["stop_lat"]), float(r["stop_lon"])) for s, r in f.stops.items()}
    grid = defaultdict(list)
    for s, (la, lo) in pos.items():
        grid[(int(la / 0.01), int(lo / 0.015))].append(s)
    exp_fp = {}
    for (gx, gy), cell in grid.items():
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for u in cell:
                    for v in grid.get((gx + dx, gy + dy), ()):
                        if u != v:
                            m = walk_m(pos[u], pos[v])
                            if m <= 1000:
                                exp_fp[(u, v)] = (m, walk_s(m), int(f.station_of[u] == f.station_of[v]))
    spread = 0
    for name, sids in f.stations.items():
        for u in sids:
            for v in sids:
                if u != v:
                    m = walk_m(pos[u], pos[v])
                    spread = max(spread, m)
                    if m <= 1500:
                        exp_fp[(u, v)] = (m, walk_s(m), 1)
    got_fp = {(r[0], r[1]): tuple(r[2:]) for r in q("SELECT from_stop, to_stop, meters, seconds, same_station FROM footpath")}
    missing = [k for k in exp_fp if k not in got_fp]
    extra = [k for k in got_fp if k not in exp_fp]
    diff = [(k, exp_fp[k], got_fp[k]) for k in exp_fp if k in got_fp and exp_fp[k] != got_fp[k]]
    near = lambda k: abs(exp_fp.get(k, got_fp.get(k))[0] - 1000) <= 1  # float edge at the 1,000 m limit
    check("footpaths: set equal (ignoring +-1 m at the 1,000 m edge)", not [k for k in missing + extra if not near(k)],
          f"oracle={len(exp_fp)} db={len(got_fp)} missing={len(missing)} extra={len(extra)} e.g. {(missing + extra)[:3]}")
    check("footpaths: meters/seconds/same_station equal", not [d for d in diff if abs(d[1][0] - d[2][0]) > 1 or d[1][2] != d[2][2]],
          f"{len(diff)} differ, e.g. {diff[:3]}")
    check("footpaths: symmetric, no self-loops", all((v, u) in got_fp for (u, v) in got_fp) and not any(u == v for u, v in got_fp))
    check("max_station_spread_m", str(spread) == meta.get("max_station_spread_m", str(spread)) or abs(spread - int(meta.get("max_station_spread_m", spread))) <= 1,
          f"oracle={spread} meta={meta.get('max_station_spread_m')}")

    # --- weekly_departures (7 days from the build's Ljubljana date; built ~02:30 UTC, so UTC date == local date)
    build_day = dt.date.fromisoformat(meta["built_at_utc"][:10])
    wdep = defaultdict(int)
    for i in range(7):
        for t in f.active_trips(build_day + dt.timedelta(days=i)):
            for s, _, _ in f.st[t][:-1]:
                wdep[f.station_of[s]] += 1
    bad_w = [(r[0], r[4], wdep[r[0]]) for r in st_rows.values() if r[4] != wdep[r[0]]]
    check(f"weekly_departures (7 days from {build_day})", not bad_w, f"{len(bad_w)} differ, e.g. {bad_w[:3]}")

    # --- smoke query: busiest of the next 7 days, plus the reference Thursday
    days = [today + dt.timedelta(days=i) for i in range(7)]
    busiest = max(days, key=lambda d: len(f.active_trips(d)))
    res = f.direct("Kranj AP", "Ljubljana AP", busiest)
    check(f"smoke: Kranj AP -> Ljubljana AP on busiest day {busiest} >= 30", len(res) >= 30,
          f"{len(res)} trips, first {[(hhmm(d), hhmm(a), t) for d, a, t in res[:3]]}")
    ref = f.direct("Kranj AP", "Ljubljana AP", dt.date(2026, 12, 17))
    print(f"  info Kranj AP -> Ljubljana AP 2026-12-17: {len(ref)} trips, first {[(hhmm(d), hhmm(a), t) for d, a, t in ref[:3]]}")

    db.close()


def check_outputs(out_dir, zip_path):
    import os
    man = json.load(open(os.path.join(out_dir, "manifest.json"), encoding="utf-8"))
    gz = open(os.path.join(out_dir, man["dbFile"]), "rb").read()
    check("manifest sha256 == sha256(odhod.db.gz)", hashlib.sha256(gz).hexdigest() == man["sha256"])
    check("manifest sizeBytes", len(gz) == man["sizeBytes"], f"{len(gz)} vs {man['sizeBytes']}")
    check("odhod.db.gz <= 5 MB target", len(gz) <= 5 * 1024 * 1024, f"{len(gz):,} B")
    raw = open(os.path.join(out_dir, "odhod.db"), "rb").read()
    check("gunzip(odhod.db.gz) == odhod.db", gzip.decompress(gz) == raw)
    check("manifest schemaVersion == 1", man.get("schemaVersion") == 1)
    print("  info manifest:", json.dumps(man, ensure_ascii=False))
    print("  info source zip sha256:", hashlib.sha256(open(zip_path, "rb").read()).hexdigest())


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    c = sub.add_parser("compare")
    c.add_argument("--zip", required=True)
    c.add_argument("--db", required=True)
    c.add_argument("--out-dir")
    c.add_argument("--today", default=dt.date.today().isoformat())
    d = sub.add_parser("direct")
    d.add_argument("--zip", required=True)
    d.add_argument("--from", dest="a", required=True)
    d.add_argument("--to", dest="b", required=True)
    d.add_argument("--date", required=True)
    a = ap.parse_args()
    sys.stdout.reconfigure(encoding="utf-8")
    f = Feed(a.zip)
    if a.cmd == "compare":
        compare(f, a.db, dt.date.fromisoformat(a.today))
        if a.out_dir:
            check_outputs(a.out_dir, a.zip)
        print(f"\n{len(FAILS)} FAILED: {FAILS}" if FAILS else "\nALL CHECKS PASSED")
        sys.exit(1 if FAILS else 0)
    else:
        res = f.direct(a.a, a.b, dt.date.fromisoformat(a.date))
        print(f"{len(res)} direct trips")
        for dep, arr, t in res:
            print(hhmm(dep), "->", hhmm(arr), t, f.routes[f.trips[t]["route_id"]]["route_short_name"])


if __name__ == "__main__":
    main()
