"""Reviewer routing oracle for Odhod: a layered Connection Scan (CSA), independent of Neon's RAPTOR.

Reads odhod.db (already proven byte-equal to the raw feed by oracle.py) and answers
"earliest arrival at station B with <= r rides, leaving station A at or after T on date D".

Transfer semantics (agreed in docs/reviews/phase-1.md, DECISIONS-FOR-USER #11):
  * board a different trip at stop u iff  dep >= arrival_at_u + minTransfer   (arrival_at_u includes any walk)
  * no min transfer on the first boarding (origin) nor on the final walk to the target
  * footpaths: usable iff same_station=1 or meters <= maxWalk; relaxed after every ride AND from the origin (S2);
    never walk -> walk
  * staying on the same trip instance is free (not a transfer)
  * trips from service days D-1, D, D+1, each anchored at its own "noon minus 12 h" in Europe/Ljubljana

Stdlib only; Europe/Ljubljana is computed from the EU DST rule (no tzdata on this Windows Python).

  python -I csa.py --db odhod.db --from "Kranj AP" --to "Maribor AP" --date 2026-12-17 --time 06:00 [--max-transfers 3]
"""
import argparse, bisect, datetime as dt, sqlite3, sys
from collections import defaultdict

INF = float("inf")


def last_sunday(year, month):
    d = dt.date(year, month + 1, 1) - dt.timedelta(days=1) if month < 12 else dt.date(year, 12, 31)
    return d - dt.timedelta(days=(d.weekday() - 6) % 7)


def is_dst_noon(d):
    return last_sunday(d.year, 3) <= d < last_sunday(d.year, 10)


def utc_midnight_epoch(d):
    return int(dt.datetime(d.year, d.month, d.day, tzinfo=dt.timezone.utc).timestamp())


def service_day_start(d):
    """'noon minus 12 h' in Europe/Ljubljana as a UTC epoch second."""
    off = 7200 if is_dst_noon(d) else 3600
    return utc_midnight_epoch(d) - off


def local_to_epoch(d, secs):
    """Local wall-clock time on date d -> epoch (first occurrence if ambiguous)."""
    spring, autumn = last_sunday(d.year, 3), last_sunday(d.year, 10)
    if d == spring:
        off = 3600 if secs < 2 * 3600 else 7200
    elif d == autumn:
        off = 7200 if secs < 3 * 3600 else 3600
    else:
        off = 7200 if is_dst_noon(d) else 3600
    return utc_midnight_epoch(d) + secs - off


def epoch_to_local(e):
    """epoch -> 'YYYY-MM-DDTHH:MM+0X:00' in Europe/Ljubljana."""
    u = dt.datetime.fromtimestamp(e, dt.timezone.utc)
    y = u.year
    start = dt.datetime.combine(last_sunday(y, 3), dt.time(1), dt.timezone.utc)
    end = dt.datetime.combine(last_sunday(y, 10), dt.time(1), dt.timezone.utc)
    off = 2 if start <= u < end else 1
    loc = u + dt.timedelta(hours=off)
    return loc.strftime("%Y-%m-%dT%H:%M") + f"+0{off}:00"


class Timetable:
    def __init__(self, db_path):
        db = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
        q = lambda s: db.execute(s).fetchall()
        meta = dict(q("SELECT key, value FROM meta"))
        self.feed_start = dt.date.fromisoformat(meta["feed_start"])
        self.station_name = dict(q("SELECT id, name FROM station"))
        self.stop_station = {}
        self.station_stops = defaultdict(list)
        for sid, stn in q("SELECT id, station_id FROM stop"):
            self.stop_station[sid] = stn
            self.station_stops[self.station_name[stn]].append(sid)
        self.route_short = dict(q("SELECT id, short_name FROM route"))
        pat_route = dict(q("SELECT id, route_id FROM pattern"))
        pat_stops = defaultdict(list)
        for p, _, s in q("SELECT pattern_id, seq, stop_id FROM pattern_stop ORDER BY pattern_id, seq"):
            pat_stops[p].append(s)
        times = defaultdict(list)
        for t, _, a, d in q("SELECT trip_id, seq, arr_s, dep_s FROM stop_time ORDER BY trip_id, seq"):
            times[t].append((a, d))
        self.trips = {}
        for t, p, svc in q("SELECT id, pattern_id, service_id FROM trip"):
            self.trips[t] = (svc, pat_stops[p], times[t], self.route_short[pat_route[p]])
        self.svc_bits = {}
        for s, start, bits in q("SELECT id, start_date, bits FROM service"):
            self.svc_bits[s] = (dt.date.fromisoformat(start), bits)
        self.fp = defaultdict(list)
        for u, v, m, s, same in q("SELECT from_stop, to_stop, meters, seconds, same_station FROM footpath"):
            self.fp[u].append((v, m, s, same))
        self._conn_cache = {}

    def active(self, svc, d):
        start, bits = self.svc_bits[svc]
        i = (d - start).days
        return 0 <= i < len(bits) * 8 and (bits[i >> 3] >> (i & 7)) & 1 == 1

    def connections(self, D, include_next=True):
        """All connections of trip instances on service days D-1, D (and D+1), times as epoch seconds, sorted by dep."""
        key = (D, include_next)
        if key in self._conn_cache:
            return self._conn_cache[key]
        conns, inst = [], []
        days = [D - dt.timedelta(days=1), D] + ([D + dt.timedelta(days=1)] if include_next else [])
        for S in days:
            base = service_day_start(S)
            for t, (svc, stops, tms, _) in self.trips.items():
                if not self.active(svc, S):
                    continue
                k = len(inst)
                inst.append((t, S))
                for i in range(len(stops) - 1):
                    conns.append((base + tms[i][1], base + tms[i + 1][0], k, i, stops[i], stops[i + 1]))
        conns.sort(key=lambda c: (c[0], c[1], c[2], c[3]))
        deps = [c[0] for c in conns]
        self._conn_cache[key] = (conns, deps, inst)
        return self._conn_cache[key]

    def earliest_arrival(self, a, b, D, t0_epoch, max_rides, min_transfer, max_walk, include_next=True):
        """Layered CSA. Returns {rides: (arrival_epoch, journey)} with the best arrival using exactly <= rides rides."""
        conns, deps, inst = self.connections(D, include_next)
        A, B = set(self.station_stops[a]), set(self.station_stops[b])
        R = max_rides
        stand = [defaultdict(lambda: INF) for _ in range(R + 1)]  # stand[r][stop]: standing at stop after r rides (incl. walk)
        parent = [dict() for _ in range(R + 1)]
        usable = lambda m, same: same == 1 or m <= max_walk
        for u in A:
            stand[0][u] = t0_epoch
            parent[0][u] = ("origin",)
        for u in A:  # origin footpaths (S2), no min transfer
            for v, m, s, same in self.fp[u]:
                if usable(m, same) and t0_epoch + s < stand[0][v] and v not in A:
                    stand[0][v] = t0_epoch + s
                    parent[0][v] = ("walk", u, m, s)
        boarded = [dict() for _ in range(R + 1)]  # boarded[r][instance] = (board_stop, board_dep, board_seq)
        best_target = [INF] * (R + 1)
        best_label = [None] * (R + 1)
        start = bisect.bisect_left(deps, t0_epoch)
        for ci in range(start, len(conns)):
            dep, arr, k, seq, u, v = conns[ci]
            # A connection departing after the best DIRECT arrival can't improve any "<= r rides" optimum
            # (the cumulative optima are non-increasing in r). Also stop after a 30 h horizon.
            if dep > best_target[1] or dep > t0_epoch + 30 * 3600:
                break
            for r in range(1, R + 1):
                if k not in boarded[r]:
                    # first boarding (r == 1): no min transfer, also after an origin walk
                    ready = stand[r - 1][u] + (0 if r == 1 else min_transfer)
                    if ready > dep:
                        continue
                    boarded[r][k] = (u, dep, seq)
                if arr < stand[r][v]:
                    stand[r][v] = arr
                    parent[r][v] = ("ride", k, boarded[r][k], seq + 1, arr)
                    if v in B and arr < best_target[r]:
                        best_target[r] = arr
                        best_label[r] = (r, v)
                    for x, m, s, same in self.fp[v]:
                        if usable(m, same) and arr + s < stand[r][x]:
                            stand[r][x] = arr + s
                            parent[r][x] = ("walk", v, m, s)
                            if x in B and arr + s < best_target[r]:
                                best_target[r] = arr + s
                                best_label[r] = (r, x)
        out = {}
        for r in range(1, R + 1):
            # best with <= r rides
            cands = [(best_target[q], q) for q in range(1, r + 1) if best_target[q] < INF]
            if cands:
                arr, q = min(cands)
                out[r] = (arr, self._journey(parent, inst, best_label[q]))
        return out

    def _journey(self, parent, inst, label):
        r, stop = label
        legs = []
        while True:
            p = parent[r][stop]
            if p[0] == "origin":
                break
            if p[0] == "walk":
                _, frm, m, s = p
                legs.append(("walk", frm, stop, m, s))
                stop = frm
                if r == 0 and parent[0][stop][0] == "origin":
                    break
                continue
            _, k, (bstop, bdep, bseq), aseq, arr = p
            t, S = inst[k]
            legs.append(("ride", t, S.isoformat(), self.trips[t][3], bstop, bdep, stop, arr))
            stop = bstop
            r -= 1
        return list(reversed(legs))

    def describe(self, legs):
        out = []
        for L in legs:
            if L[0] == "ride":
                _, t, S, line, u, dep, v, arr = L
                out.append(f"{line} trip {t} ({S}) {self.station_name[self.stop_station[u]]} {epoch_to_local(dep)[11:16]}"
                           f" -> {self.station_name[self.stop_station[v]]} {epoch_to_local(arr)[11:16]}")
            else:
                _, u, v, m, s = L
                out.append(f"walk {self.station_name[self.stop_station[u]]} -> {self.station_name[self.stop_station[v]]} {m} m {s // 60} min")
        return " | ".join(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--db", required=True)
    ap.add_argument("--from", dest="a", required=True)
    ap.add_argument("--to", dest="b", required=True)
    ap.add_argument("--date", required=True)
    ap.add_argument("--time", required=True)
    ap.add_argument("--max-transfers", type=int, default=3)
    ap.add_argument("--min-transfer", type=int, default=3)
    ap.add_argument("--max-walk", type=int, default=400)
    a = ap.parse_args()
    sys.stdout.reconfigure(encoding="utf-8")
    tt = Timetable(a.db)
    D = dt.date.fromisoformat(a.date)
    hh, mm = map(int, a.time.split(":"))
    t0 = local_to_epoch(D, hh * 3600 + mm * 60)
    res = tt.earliest_arrival(a.a, a.b, D, t0, a.max_transfers + 1, a.min_transfer * 60, a.max_walk)
    for r, (arr, legs) in sorted(res.items()):
        print(f"<= {r - 1} transfers: arrive {epoch_to_local(arr)}  via {tt.describe(legs)}")


if __name__ == "__main__":
    main()
