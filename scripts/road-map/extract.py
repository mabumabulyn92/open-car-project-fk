#!/usr/bin/env python3
"""Extracts speed bumps and sharp curves from an OpenStreetMap extract into the launcher's road map.

    pip install -r requirements.txt
    python3 extract.py mexico-latest.osm.pbf MX.roads

The output is read by core/pure/assist/RoadMap.kt. Little endian:
    "OCPR", u8 version, u8[3] zero, u32 date (days since 1970), u32 cells, u32 records
    cells, sorted by key:  i32 key = floor(lat*10) * 3600 + floor(lon*10), u32 first record
    records, by cell:      u16 lat, u16 lon (65536ths of the 0.1 degree cell),
                           u8 heading (256ths of a turn, clockwise from north),
                           i8 radius/5 m, positive = to the left; 0 = speed bump, in both directions
"""
import struct
import sys
import time
from collections import defaultdict

import numpy as np

VERSION = 1
# Half of Mexico in 2026: with less something went wrong, and it would replace a good map in every car.
MIN_CURVES, MIN_BUMPS = 1_800_000, 3_300
EARTH_M = 111_320.0
# Those a driver must slow down for: rumble strips are meant to be crossed at speed.
BUMPS = {"bump", "hump", "table", "cushion", "mini_bumps", "dip", "double_dip"}
# Ramps are left out: from the main road nobody can tell whether the car will take them.
ROADS = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified"}
STREETS = ROADS | {"residential", "living_street", "service", "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link"}

STEP_M = 10.0
SMOOTH_M = 30.0       # curvature is measured over this length: shorter is drawing noise
MIN_RADIUS_M = 30.0   # tighter ones are street corners
MAX_RADIUS_M = 300.0  # wider ones are comfortable at any legal speed
MIN_TURN_DEG = 20.0
ENTRY_SHARE = 0.4     # the curve begins where it has this share of its tightest curvature
STRAIGHT_DEG = 45.0   # a road goes on through a junction if it bends less than this
ALONGSIDE = ROADS - {"unclassified"}  # busy enough to matter to whoever drives on them
CURVE_ASIDE_M = 35.0  # as wide as the app looks for each (RoadMemory)
BUMP_ASIDE_M = 20.0
ALIGNED_DEG = 35.0
FORK_M = 40.0         # a curve this close to where a road branches off depends on the way taken


def read(path):
    """Roads as (node ids, lats, lons, oneway, busy) and bump points (lat, lon, heading)."""
    import osmium

    marked, roads, bumps = set(), [], []
    entities = osmium.osm.NODE | osmium.osm.WAY
    source = osmium.FileProcessor(path, entities).with_locations().with_filter(osmium.filter.KeyFilter("highway", "traffic_calming"))
    for o in source:
        calming = o.tags.get("traffic_calming", "")
        is_bump = not BUMPS.isdisjoint(v.strip() for v in calming.split(";"))
        if o.is_node():
            if is_bump:
                marked.add(o.id)
            continue
        kind = o.tags.get("highway")
        if kind not in STREETS or o.tags.get("area") == "yes":
            continue
        nodes = [(n.ref, n.lat, n.lon) for n in o.nodes if n.location.valid()]
        if len(nodes) < 2:
            continue
        for i, (ref, lat, lon) in enumerate(nodes):
            if ref in marked or is_bump and i == len(nodes) // 2:
                marked.discard(ref)  # a node shared by two ways is one bump
                a, b = nodes[max(i - 1, 0)], nodes[min(i + 1, len(nodes) - 1)]
                bumps.append((lat, lon, heading(a[1], a[2], b[1], b[2])))
        roundabout = o.tags.get("junction") in ("roundabout", "circular")
        if kind in ROADS and not roundabout:
            oneway = {"yes": 1, "1": 1, "true": 1, "-1": -1}.get(o.tags.get("oneway"), 1 if kind == "motorway" else 0)
            if oneway < 0:
                nodes.reverse()
            ids, lats, lons = zip(*nodes)
            roads.append((ids, lats, lons, oneway != 0, kind in ALONGSIDE))
    return roads, bumps


def heading(lat1, lon1, lat2, lon2):
    return float(np.degrees(np.arctan2((lon2 - lon1) * np.cos(np.radians(lat1)), lat2 - lat1)) % 360)


def join(roads):
    """Ways joined into whole roads: at each node, the two ends that go on straightest are one road."""
    ends = defaultdict(list)
    crossed = defaultdict(int)
    for i, (ids, lats, lons, *_) in enumerate(roads):
        for n in ids[1:-1]:
            crossed[n] += 1
        # Heading out of the node, into the way.
        ends[ids[0]].append((i, 0, heading(lats[0], lons[0], lats[1], lons[1])))
        ends[ids[-1]].append((i, 1, heading(lats[-1], lons[-1], lats[-2], lons[-2])))
    link = {}
    for at in ends.values():
        pairs = []
        for a in range(len(at)):
            for b in range(a + 1, len(at)):
                (i, side_i, h_i), (j, side_j, h_j) = at[a], at[b]
                one_i, one_j = roads[i][3], roads[j][3]
                # Two one-way roads must follow each other, and a two-way one isn't half of a one-way pair.
                if i == j or one_i != one_j or one_i and side_i == side_j:
                    continue
                bend = abs((h_i - h_j) % 360 - 180)
                if bend <= STRAIGHT_DEG or len(at) == 2 and not crossed[roads[i][0][-side_i]]:
                    pairs.append((bend, (i, side_i), (j, side_j)))
        for _, a, b in sorted(pairs):
            if a not in link and b not in link:
                link[a], link[b] = b, a
    seen = set()
    for first in range(len(roads)):
        if first in seen:
            continue
        # Back to the beginning of the road (or once around, if it is a loop), then along it.
        way, side = first, 0
        while (way, side) in link:
            way, other = link[way, side]
            side = 1 - other
            if way == first:
                break
        ids, lats, lons = [], [], []
        while way not in seen:
            seen.add(way)
            step = 1 if side == 0 else -1
            skip = 1 if ids else 0
            ids += roads[way][0][::step][skip:]
            lats += roads[way][1][::step][skip:]
            lons += roads[way][2][::step][skip:]
            if (way, 1 - side) not in link:
                break
            way, side = link[way, 1 - side]
        oneway = roads[first][3]
        if oneway and step < 0:
            ids.reverse(), lats.reverse(), lons.reverse()
        branches = lambda n: len(ends[n]) + 2 * crossed[n] > 1
        yield np.array(lats), np.array(lons), oneway, branches(ids[0]), branches(ids[-1]), roads[first][4]


def curves(lats, lons, oneway, branch_start, branch_end):
    """Curves of a road as (lat, lon, heading, radius), one for each direction of travel."""
    x = (lons - lons[0]) * EARTH_M * np.cos(np.radians(lats))
    y = (lats - lats[0]) * EARTH_M
    along = np.concatenate([[0], np.cumsum(np.hypot(np.diff(x), np.diff(y)))])
    if along[-1] < SMOOTH_M * 2:
        return
    s = np.arange(0, along[-1], STEP_M)
    px, py = np.interp(s, along, x), np.interp(s, along, y)
    theta = np.unwrap(np.arctan2(np.diff(py), np.diff(px)))  # counterclockwise: + = left
    w = int(SMOOTH_M / STEP_M)
    if len(theta) <= w:
        return
    k = (theta[w:] - theta[:-w]) / SMOOTH_M  # curvature around s[i + (w + 1) / 2]
    middle = (w + 1) / 2
    sharp = np.abs(k) >= 1 / MAX_RADIUS_M
    i = 0
    while i < len(k):
        if not sharp[i]:
            i += 1
            continue
        end = i
        while end + 1 < len(k) and sharp[end + 1] and k[end + 1] * k[i] > 0:
            end += 1
        peak = i + int(np.argmax(np.abs(k[i:end + 1])))
        limit = abs(k[peak]) * ENTRY_SHARE
        a, b = peak, peak
        while a > 0 and k[a - 1] * k[peak] > 0 and abs(k[a - 1]) >= limit:
            a -= 1
        while b + 1 < len(k) and k[b + 1] * k[peak] > 0 and abs(k[b + 1]) >= limit:
            b += 1
        radius = 1 / k[peak]
        turned = np.degrees(abs(k[a:b + 1].sum() * STEP_M))
        if abs(radius) >= MIN_RADIUS_M and turned >= MIN_TURN_DEG:
            for at, forward in ((a, True), (b, False)):
                if oneway and not forward:
                    continue
                m = min(max((at + middle) * STEP_M, 0), s[-1])
                if forward and branch_start and m < FORK_M or not forward and branch_end and along[-1] - m < FORK_M:
                    continue
                h = theta[min(at if forward else at + w, len(theta) - 1)] + (0 if forward else np.pi)
                yield (float(np.interp(m, along, lats)), float(np.interp(m, along, lons)),
                       float((90 - np.degrees(h)) % 360), float(radius if forward else -radius))
        i = max(end, b) + 1


def meters(lat1, lon1, lat2, lon2):
    return np.hypot((lat1 - lat2) * EARTH_M, (lon1 - lon2) * EARTH_M * np.cos(np.radians(lat1)))


def drop_ambiguous(records, owners, roads, aside, own_m=0.0):
    """Records without those next to another busy road that goes the same way and has nothing like it.

    The GPS can't tell a side road from the main one, so whoever drives on the main one would be
    warned about the side one. owners: index in roads of each record, -1 if unknown; then a road that
    passes closer than own_m is its own.
    """
    if not records:
        return []
    cell = 40 / EARTH_M / 0.8  # degrees; no smaller than 40 m anywhere up to 36 degrees of latitude
    row_of = 1 << 32
    keys, points = [], []
    for i, (lats, lons, oneway, _, _, busy) in enumerate(roads):
        if not busy:
            continue
        east = np.cos(np.radians(lats[0]))
        x, y = lons * EARTH_M * east, lats * EARTH_M
        along = np.concatenate([[0], np.cumsum(np.hypot(np.diff(x), np.diff(y)))])
        s = np.arange(0, along[-1], 10.0)
        la, lo = np.interp(s, along, lats), np.interp(s, along, lons)
        step = np.clip(np.searchsorted(along, s, "right") - 1, 0, len(lats) - 2)
        course = np.degrees(np.arctan2(np.diff(x), np.diff(y)))[step]
        points.append(np.column_stack([la, lo, course, np.full(len(s), i), np.full(len(s), oneway)]).astype(np.float64))
    if not points:
        return records
    points = np.concatenate(points)
    keys = np.floor(points[:, 0] / cell).astype(np.int64) * row_of + np.floor(points[:, 1] / cell).astype(np.int64)
    order = np.argsort(keys)
    keys, points = keys[order], points[order]
    r = np.array(records, dtype=np.float64)
    owners = np.array(owners)
    mine = np.floor(r[:, 0] / cell).astype(np.int64) * row_of + np.floor(r[:, 1] / cell).astype(np.int64)
    pairs = set()
    for shift in [a * row_of + b for a in (-1, 0, 1) for b in (-1, 0, 1)]:
        at, end = np.searchsorted(keys, mine + shift, "left"), np.searchsorted(keys, mine + shift, "right")
        left = np.nonzero(at < end)[0]
        while len(left):
            p = points[at[left]]
            away = meters(r[left, 0], r[left, 1], p[:, 0], p[:, 1])
            turn = np.abs((p[:, 2] - r[left, 2] + 180) % 360 - 180)
            turn = np.where((p[:, 4] == 0) | (r[left, 3] == 0), np.minimum(turn, 180 - turn), turn)
            course = np.radians(p[:, 2])
            north = (r[left, 0] - p[:, 0]) * EARTH_M
            east = (r[left, 1] - p[:, 1]) * EARTH_M * np.cos(np.radians(p[:, 0]))
            to_side = np.abs(east * np.cos(course) - north * np.sin(course))
            near = (away <= aside) & (to_side >= own_m) & (turn <= ALIGNED_DEG) & (p[:, 3] != owners[left])
            pairs.update(zip(left[near].tolist(), p[near, 3].astype(int).tolist()))
            at[left] += 1
            left = left[at[left] < end[left]]
    of_road = defaultdict(list)
    for i, owner in enumerate(owners.tolist()):
        of_road[owner].append(i)
    dropped = set()
    for i, road in pairs:
        # The two sides of an avenue, or a side road that follows the main one: warned either way.
        like = [j for j in of_road.get(road if owners[i] >= 0 else -1, ()) if j != i and r[j, 3] * r[i, 3] >= 0
                and (r[i, 3] == 0 or abs((r[j, 2] - r[i, 2] + 180) % 360 - 180) <= ALIGNED_DEG)]
        if i not in dropped and not (like and (meters(r[i, 0], r[i, 1], r[like, 0], r[like, 1]) <= 60).any()):
            dropped.add(i)
    return [x for i, x in enumerate(records) if i not in dropped]


def write(path, records):
    cells = defaultdict(set)
    for lat, lon, course, radius in records:
        row, column = int(np.floor(lat * 10)), int(np.floor(lon * 10))
        r = 0 if radius == 0 else int(np.sign(radius)) * max(1, round(abs(radius) / 5))
        cells[row * 3600 + column].add(struct.pack(
            "<HHBb", min(int((lat * 10 - row) * 65536), 65535), min(int((lon * 10 - column) * 65536), 65535),
            round(course / 360 * 256) % 256, r))
    total = sum(map(len, cells.values()))
    with open(path, "wb") as f:
        f.write(struct.pack("<4sB3xIII", b"OCPR", VERSION, int(time.time() // 86400), len(cells), total))
        first = 0
        for key in sorted(cells):
            f.write(struct.pack("<iI", key, first))
            first += len(cells[key])
        for key in sorted(cells):
            f.write(b"".join(sorted(cells[key])))
    return total


def main(source, target):
    roads, bumps = read(source)
    print(f"{len(roads)} ways, {len(bumps)} bumps", flush=True)
    roads = list(join(roads))
    found = [(i, c) for i, road in enumerate(roads) for c in curves(*road[:5])]
    print(f"{len(found)} curves", flush=True)
    found = drop_ambiguous([c for _, c in found], [i for i, _ in found], roads, CURVE_ASIDE_M)
    bumps = drop_ambiguous([(*b, 0) for b in bumps], [-1] * len(bumps), roads, BUMP_ASIDE_M, own_m=3.0)
    if len(found) < MIN_CURVES or len(bumps) < MIN_BUMPS:
        sys.exit(f"too little: {len(bumps)} bumps and {len(found)} curves")
    total = write(target, bumps + found)
    print(f"kept {len(bumps)} bumps and {len(found)} curves, {total} records")


if __name__ == "__main__":
    main(*sys.argv[1:3])
