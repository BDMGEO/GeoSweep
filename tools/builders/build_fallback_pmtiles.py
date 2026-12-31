"""Build the label-free low-zoom map from GeoSweep's bundled boundary data.

Run with Python 3.10+ and Shapely 2. No network or third-party tiles are used.
"""
import gzip
import json
import math
from pathlib import Path
import struct

from shapely.geometry import LineString, box

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets"
EXTENT = 4096


def varint(n):
    assert n >= 0
    buf = bytearray()
    while n > 127:
        buf.append(128 | (n & 127))
        n >>= 7
    buf.append(n)
    return bytes(buf)


def field(tag, value):
    return varint(tag * 8 + 2) + varint(len(value)) + value


def lines():
    with (ASSETS / "widget_boundaries.bin").open("rb") as f:
        assert f.read(5) == b"GSWB\x01"
        for _ in range(struct.unpack(">I", f.read(4))[0]):
            tier, count = struct.unpack(">B8xH", f.read(11))
            x, y = struct.unpack(">ii", f.read(8))
            deltas = f.read(4 * (count - 1))
            if tier > 2:
                continue
            pts = []
            for dx, dy in [(0, 0), *struct.iter_unpack(">hh", deltas)]:
                x, y = x + dx, y + dy
                lat = math.radians(y / 10000)
                pts.append((x / 3600000 + .5, .5 - math.asinh(math.tan(lat)) / (2 * math.pi)))
            if len(pts) > 1:
                yield LineString(pts)


def tile_id(z, x, y):
    # PMTiles v3 orders each zoom along a Hilbert curve.
    dist = ((1 << (2 * z)) - 1) // 3
    s = (1 << z) // 2
    while s:
        rx, ry = int(bool(x & s)), int(bool(y & s))
        dist += s * s * ((3 * rx) ^ ry)
        if not ry:
            if rx:
                x, y = s - 1 - x, s - 1 - y
            x, y = y, x
        s //= 2
    return dist


def encode_line(coords):
    points = []
    for x, y in coords:
        p = round(x), round(y)
        if not points or p != points[-1]:
            points.append(p)
    if len(points) < 2:
        return b""
    geom = bytearray()
    x = y = 0
    for idx, (xx, yy) in enumerate(points):
        if idx == 0:
            geom += varint(9)
        if idx == 1:
            geom += varint(((len(points) - 1) << 3) | 2)
        for delta in (xx - x, yy - y):
            geom += varint((delta << 1) ^ (delta >> 31))
        x, y = xx, yy
    return field(2, b"\x18\x02" + field(4, geom))


def build():
    tiles = {}
    boundaries = list(lines())
    for z in range(6):
        n = 1 << z
        for line in boundaries:
            simple = line.simplify(.6 / (n * 256), preserve_topology=False)
            x0, y0, x1, y1 = (math.floor(v * n) for v in simple.bounds)
            for x in range(max(0, x0), min(n, x1 + 1)):
                for y in range(max(0, y0), min(n, y1 + 1)):
                    clipped = simple.intersection(box(x/n, y/n, (x+1)/n, (y+1)/n))
                    for part in getattr(clipped, "geoms", [clipped]):
                        if part.geom_type != "LineString" or part.is_empty:
                            continue
                        feature = encode_line(((a*n-x)*EXTENT, (b*n-y)*EXTENT) for a, b in part.coords)
                        if feature:
                            tiles.setdefault(tile_id(z, x, y), bytearray()).extend(feature)
    bodies = []
    ids = sorted(tiles)
    for key in ids:
        layer = b"\x78\x02" + field(1, b"boundaries") + tiles[key] + b"\x28" + varint(EXTENT)
        bodies.append(gzip.compress(field(3, layer), mtime=0))
    count = len(ids)
    directory = varint(count) + b"".join(varint(i-j) for i, j in zip(ids, [0] + ids))
    directory += b"\x01" * count + b"".join(varint(len(b)) for b in bodies)
    directory += b"\x01" + b"\x00" * (count - 1)
    root = gzip.compress(directory, mtime=0)
    assert len(root) + 127 <= 16384
    metadata = gzip.compress(json.dumps({
        "name": "GeoSweep boundaries", "attribution": "Natural Earth",
        "vector_layers": [{"id": "boundaries", "fields": {}}],
    }).encode(), mtime=0)
    data = b"".join(bodies)
    start = 127 + len(root) + len(metadata)
    header = b"PMTiles\x03" + struct.pack("<11Q", 127, len(root), 127+len(root),
        len(metadata), start, 0, start, len(data), count, count, count)
    header += struct.pack("<6B4iB2i", 1, 2, 2, 1, 0, 5, -1800000000, -850500000,
                          1800000000, 850500000, 2, 0, 0)
    assert len(header) == 127
    (ASSETS / "boundaries.pmtiles").write_bytes(header + root + metadata + data)


if __name__ == "__main__":
    build()
