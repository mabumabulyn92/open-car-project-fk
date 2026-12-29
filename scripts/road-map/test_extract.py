#!/usr/bin/env python3
"""Self-check of extract.py on made-up roads (needs numpy only): python3 test_extract.py"""
import struct
import tempfile

import numpy as np

from extract import CURVE_ASIDE_M, EARTH_M, curves, drop_ambiguous, join, write

LAT, LON = 19.0, -99.0


def road(*points, ids=None, oneway=False):
    lats = tuple(LAT + y / EARTH_M for x, y in points)
    lons = tuple(LON + x / EARTH_M / np.cos(np.radians(LAT)) for x, y in points)
    return (tuple(ids or range(len(points))), lats, lons, oneway, True)


def bend(radius, degrees, before=300, after=300):
    """North, then a curve to the left, then straight."""
    points = [(0, 0), (0, before)]
    for a in np.radians(np.arange(5, degrees + 1, 5)):
        points.append((radius * (np.cos(a) - 1), before + radius * np.sin(a)))
    a, (x, y) = np.radians(degrees), points[-1]
    return points + [(x - after * np.sin(a), y + after * np.cos(a))]


def found(*roads):
    return [c for r in join(list(roads)) for c in curves(*r[:5])]


both = found(road(*bend(80, 60)))
assert len(both) == 2, both
there, back = both
assert 65 <= there[3] <= 95 and -95 <= back[3] <= -65, both  # left one way, right the other
assert abs((there[0] - LAT) * EARTH_M - 300) < 25, there      # where the curve begins
assert min(there[2], 360 - there[2]) < 25, there              # heading north

points = bend(80, 60)
assert len(found(road(*points, oneway=True))) == 1
split = 6  # in the middle of the curve: two ways are still one curve
ways = [road(*points[:split + 1]), road(*points[split:], ids=range(split, len(points)))]
assert len(found(*ways)) == 2, found(*ways)
backwards = tuple(v[::-1] if isinstance(v, tuple) else v for v in ways[1])
assert len(found(ways[0], backwards)) == 2

assert found(road((0, 0), (0, 1000))) == []
assert found(road((0, 0), (0, 300), (300, 300))) == []        # a street corner
assert found(road(*bend(500, 60))) == []                      # comfortable at any speed

# A road that leaves a straight one: from the main road the curve must not exist.
main_road = road((0, 0), (0, 300), (0, 900), ids=(100, 1, 101))
branch = road(*bend(80, 60, before=0)[1:], ids=[1] + list(range(200, 212)))
assert all(c[3] < 0 for c in found(main_road, branch)), found(main_road, branch)



def unambiguous(*ways):
    roads = list(join(list(ways)))
    pairs = [(i, c) for i, r in enumerate(roads) for c in curves(*r[:5])]
    return drop_ambiguous([c for _, c in pairs], [i for i, _ in pairs], roads, CURVE_ASIDE_M)


# A side road 20 m away turns off: whoever goes straight on the main one must not be warned.
side = road(*bend(80, 60), oneway=True)
beside = lambda *points: road(*((x + 20, y) for x, y in points), ids=range(300, 300 + len(points)), oneway=True)
assert len(unambiguous(side)) == 1
assert unambiguous(side, beside((0, 0), (0, 900))) == []
assert len(unambiguous(side, beside((0, 900), (0, 0)))) == 1   # the other way
assert len(unambiguous(side, beside(*bend(100, 60)))) == 2     # both sides of an avenue
main_road = [r for r in join([road((0, 0), (0, 900))])]
bump = lambda x: (LAT + 400 / EARTH_M, LON + x / EARTH_M / np.cos(np.radians(LAT)), 0.0, 0)
assert len(drop_ambiguous([bump(0)], [-1], main_road, 20, own_m=3)) == 1
assert drop_ambiguous([bump(12)], [-1], main_road, 20, own_m=3) == []

with tempfile.NamedTemporaryFile() as f:
    assert write(f.name, [(19.05, -99.05, 90, 80), (19.05, -99.05, 90, 80), (19.25, -99.05, 0, 0)]) == 2
    data = open(f.name, "rb").read()
    assert len(data) == 20 + 2 * 8 + 2 * 6
    assert struct.unpack_from("<iI", data, 20) == (190 * 3600 - 991, 0)
    assert struct.unpack_from("<HHBb", data, 36)[2:] == (64, 16)
print("ok")
