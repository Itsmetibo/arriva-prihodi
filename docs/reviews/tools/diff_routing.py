"""Differential test: Neon's RAPTOR CLI (--batch JSONL) vs the reviewer's CSA oracle (csa.py).

  python -I diff_routing.py gen  --db odhod.db --out queries.txt [--pairs 200 --seed 7]
  python -I diff_routing.py check --db odhod.db --queries queries.txt --results results.jsonl [--report report.txt]

For every query and every ride budget r = 1..maxTransfers+1:
  E_r  = earliest arrival among the engine's journeys with <= r rides
  C_r  = CSA earliest arrival with <= r rides leaving at/after T
  C'_r = CSA earliest arrival leaving strictly after the window end
  * E_r < C_r                -> engine journey better than possible        (ILLEGAL)
  * C_r < C'_r and E_r != C_r -> optimum departs inside the window but the engine missed it (MISSED)
Each engine journey is also checked leg by leg against the DB (LEG), for transfer gaps (GAP),
window bounds (WINDOW), endpoints (ENDPOINT), Pareto dominance inside the result set (PARETO), and
dominance by any later departure, even outside the window (OUTSIDE, added at the Phase 6 gate).
"""
import argparse, datetime as dt, json, os, random, sys
from collections import Counter

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from csa import Timetable, service_day_start, local_to_epoch, epoch_to_local, INF  # noqa: E402


def iso_to_epoch(s):
    return int(dt.datetime.fromisoformat(s).timestamp())


def gen(a):
    tt = Timetable(a.db)
    import sqlite3
    db = sqlite3.connect(f"file:{a.db}?mode=ro", uri=True)
    st = db.execute("SELECT name, weekly_departures FROM station WHERE weekly_departures > 0").fetchall()
    rnd = random.Random(a.seed)
    names, weights = [s[0] for s in st], [s[1] for s in st]
    pairs = set()
    while len(pairs) < a.pairs:
        x = rnd.choices(names, weights)[0] if rnd.random() < 0.8 else rnd.choice(names)
        y = rnd.choices(names, weights)[0] if rnd.random() < 0.8 else rnd.choice(names)
        if x != y:
            pairs.add((x, y))
    pairs = sorted(pairs)
    lines = []
    for x, y in pairs:  # main grid: weekday / Saturday / holiday x morning / afternoon / late evening
        for d in ("2026-12-17", "2026-12-19", "2026-12-25"):
            for t in ("06:00", "13:30", "21:30"):
                lines.append(f"{x};{y};{d};{t}")
    for x, y in pairs[:40]:  # DST nights and cross-midnight windows
        for d, t in (("2027-03-27", "22:30"), ("2027-03-28", "04:30"), ("2027-10-30", "22:30"), ("2027-10-31", "04:30"), ("2027-01-01", "07:00")):
            lines.append(f"{x};{y};{d};{t}")
    for i, (x, y) in enumerate(pairs[40:140]):  # settings variations
        w, mt, ms, mw = [(240, 0, 3, 400), (180, 1, 1, 1000), (180, 3, 10, 200), (120, 4, 5, 1000)][i % 4]
        lines.append(f"{x};{y};2026-12-18;07:15;{w};{mt};{ms};{mw}")
    lines += ["Kranj AP;Maribor AP;2026-12-17;05:00;240;3;3;400", "Kranj AP;Ljubljana AP;2026-12-17;23:00;180;3;3;400",
              "Kranj AP;Koper;2026-12-25;08:00;180;3;3;400"]
    open(a.out, "w", encoding="utf-8", newline="\n").write("\n".join(lines) + "\n")
    print(f"{len(lines)} queries -> {a.out}")


def check(a):
    tt = Timetable(a.db)
    fails = Counter()
    examples = {}
    rep = open(a.report, "w", encoding="utf-8") if a.report else None
    stats = Counter()

    def fail(kind, msg):
        fails[kind] += 1
        if rep:
            rep.write(f"{kind}: {msg}\n")
        examples.setdefault(kind, msg)

    for line in open(a.results, encoding="utf-8"):
        line = line.strip()
        if not line or not line.startswith("{"):
            continue
        res = json.loads(line)
        q = res["query"]
        stats["queries"] += 1
        D = dt.date.fromisoformat(q["date"])
        hh, mm = map(int, q["time"].split(":"))
        t0 = local_to_epoch(D, hh * 3600 + mm * 60)
        tend = t0 + q["window"] * 60
        include_next = dt.date.fromisoformat(epoch_to_local(tend)[:10]) > D
        maxr, mt, mw = q["maxTransfers"] + 1, q["minTransfer"] * 60, q["maxWalk"]
        A, B = set(tt.station_stops[q["from"]]), set(tt.station_stops[q["to"]])
        tag = f"{q['from']} -> {q['to']} {q['date']} {q['time']} w{q['window']} t{q['maxTransfers']} m{q['minTransfer']} walk{q['maxWalk']}"
        js = res.get("journeys", [])
        if js:
            stats["non_empty"] += 1
        stats["journeys"] += len(js)
        summ = []
        for j in js:
            dep, arr = iso_to_epoch(j["departure"]), iso_to_epoch(j["arrival"])
            rides = [l for l in j["legs"] if l["type"] == "ride"]
            if j["transfers"] != len(rides) - 1 or not rides:
                fail("TRANSFERS", f"{tag}: transfers={j['transfers']} rides={len(rides)}")
            if not (t0 <= dep <= tend):
                fail("WINDOW", f"{tag}: departure {j['departure']} outside window")
            legs = j["legs"]
            if legs[0]["fromStopId"] not in A or legs[-1]["toStopId"] not in B:
                fail("ENDPOINT", f"{tag}: {legs[0]['fromStopId']} .. {legs[-1]['toStopId']}")
            prev_arr, prev_kind, walk_since_ride = None, None, 0
            for i, l in enumerate(legs):
                ld, la = iso_to_epoch(l["departure"]), iso_to_epoch(l["arrival"])
                if l["type"] == "ride":
                    t = tt.trips.get(l["tripId"])
                    S = dt.date.fromisoformat(l["serviceDate"])
                    ok = t is not None and tt.active(t[0], S)
                    if ok:
                        svc, stops, tms, _ = t
                        base = service_day_start(S)
                        ok = any(stops[x] == l["fromStopId"] and stops[y] == l["toStopId"] and base + tms[x][1] == ld and base + tms[y][0] == la
                                 for x in range(len(stops)) for y in range(x + 1, len(stops)))
                    if not ok:
                        fail("LEG", f"{tag}: ride {l['tripId']} {l['serviceDate']} {l['fromStopId']}@{l['departure']} -> {l['toStopId']}@{l['arrival']} not in timetable")
                    if prev_arr is not None:
                        need = prev_arr + (mt if any(x["type"] == "ride" for x in legs[:i]) else 0)
                        if ld < need:
                            fail("GAP", f"{tag}: board {l['departure']} < ready {epoch_to_local(need)}")
                    prev_arr = la
                else:
                    fp = {v: (m, s, same) for v, m, s, same in tt.fp.get(l["fromStopId"], [])}.get(l["toStopId"])
                    if fp is None or fp[0] != l["meters"] or fp[1] != l["seconds"] or not (fp[2] == 1 or fp[0] <= mw):
                        fail("LEG", f"{tag}: walk {l['fromStopId']}->{l['toStopId']} {l['meters']} m {l['seconds']} s not a usable footpath {fp}")
                    if i + 1 < len(legs) and legs[i + 1]["type"] == "walk":
                        fail("LEG", f"{tag}: walk followed by walk")
                    start = prev_arr if prev_arr is not None else ld
                    if ld < start:
                        fail("GAP", f"{tag}: walk starts before arrival")
                    prev_arr = la
                    if la - ld != l["seconds"]:
                        fail("LEG", f"{tag}: walk duration {la - ld} != {l['seconds']}")
            summ.append((dep, arr, len(rides)))
        for x in summ:
            for y in summ:
                if x != y and y[0] >= x[0] and y[1] <= x[1] and y[2] <= x[2]:
                    fail("PARETO", f"{tag}: {x} dominated by {y}")
                    break
        if len(set(summ)) != len(summ):
            fail("PARETO", f"{tag}: duplicate journeys")
        # OUTSIDE (added at the Phase 6 gate): no journey may be dominated by a journey that leaves
        # later (even after the window end) with <= rides and an arrival no later than it.
        for (dep, arr, nr) in set(summ):
            later = tt.earliest_arrival(q["from"], q["to"], D, dep + 60, nr, mt, mw, True)
            best = min((later[r][0] for r in later if r <= nr), default=INF)
            stats["outside_checks"] += 1
            if best <= arr:
                r_best = min((r for r in later if r <= nr and later[r][0] == best))
                fail("OUTSIDE", f"{tag}: {epoch_to_local(dep)}->{epoch_to_local(arr)} ({nr} rides) dominated by later departure arriving {epoch_to_local(best)} via {tt.describe(later[r_best][1])}")
        ea = tt.earliest_arrival(q["from"], q["to"], D, t0, maxr, mt, mw, include_next)
        ea2 = tt.earliest_arrival(q["from"], q["to"], D, tend + 1, maxr, mt, mw, include_next)
        for r in range(1, maxr + 1):
            E = min((s[1] for s in summ if s[2] <= r), default=INF)
            C = ea[r][0] if r in ea else INF
            C2 = ea2[r][0] if r in ea2 else INF
            if E < C:
                fail("ILLEGAL", f"{tag}: <= {r - 1} transfers engine {epoch_to_local(E)} beats CSA {epoch_to_local(C) if C < INF else 'none'}")
            elif C < C2 and E != C:
                fail("MISSED", f"{tag}: <= {r - 1} transfers engine {epoch_to_local(E) if E < INF else 'none'} vs CSA {epoch_to_local(C)} via {tt.describe(ea[r][1])}")
            elif C < C2:
                stats["ea_checks_binding"] += 1
            stats["ea_checks"] += 1
    print(dict(stats))
    print("FAILURES:", dict(fails) if fails else "none")
    for k, v in examples.items():
        print(f"  e.g. {k}: {v}")
    if rep:
        rep.close()
    sys.exit(1 if fails else 0)


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    g = sub.add_parser("gen")
    g.add_argument("--db", required=True)
    g.add_argument("--out", required=True)
    g.add_argument("--pairs", type=int, default=200)
    g.add_argument("--seed", type=int, default=7)
    c = sub.add_parser("check")
    c.add_argument("--db", required=True)
    c.add_argument("--queries")
    c.add_argument("--results", required=True)
    c.add_argument("--report")
    a = ap.parse_args()
    sys.stdout.reconfigure(encoding="utf-8")
    gen(a) if a.cmd == "gen" else check(a)


if __name__ == "__main__":
    main()
