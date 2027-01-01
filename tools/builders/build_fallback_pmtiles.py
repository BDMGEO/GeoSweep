"""Build the label-free low-zoom map from GeoSweep's bundled boundary data.

Run with Python 3.10+ and Shapely 2. No network or third-party tiles are used.
"""

from collections.abc import Iterable, Iterator
import gzip
import json
import math
from pathlib import Path
import struct

from shapely.geometry import LineString, box

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets"
EXTENT = 4096


def varint(n: int) -> bytes:
    """Encode an unsigned integer in base-128 continuation bytes.

    Parameters
    ----------
    n : int
        Nonnegative value to encode.

    Returns
    -------
    bytes
        Least-significant groups first, with a clear continuation bit on the last byte.

    Raises
    ------
    AssertionError
        The input is negative and assertions are enabled.
    """
    assert n >= 0  # noqa: S101 - offline encoder invariant
    buf = bytearray()
    while n > 127:
        buf.append(128 | (n & 127))
        n >>= 7
    buf.append(n)
    return bytes(buf)


def field(tag: int, value: bytes | bytearray) -> bytes:
    """Prefix a length-delimited protobuf field with its key and byte count.

    Parameters
    ----------
    tag : int
        Field number for wire type two.
    value : bytes | bytearray
        Payload to append without text conversion.

    Returns
    -------
    bytes
        Encoded key, length, and payload.
    """
    return varint(tag * 8 + 2) + varint(len(value)) + value


def lines() -> Iterator[LineString]:
    """Stream normalized Mercator lines from the bundled widget boundaries.

    Yields
    ------
    LineString
        A non-county boundary with at least two decoded points in world coordinates.

    Raises
    ------
    AssertionError
        The widget asset lacks the expected GSWB version marker with assertions enabled.
    struct.error
        A record is truncated or its delta buffer has an invalid length.
    """
    with (ASSETS / "widget_boundaries.bin").open("rb") as f:
        assert f.read(5) == b"GSWB\x01"  # noqa: S101 - offline encoder invariant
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
                pts.append((x / 3600000 + 0.5, 0.5 - math.asinh(math.tan(lat)) / (2 * math.pi)))
            if len(pts) > 1:
                yield LineString(pts)


def tile_id(z: int, x: int, y: int) -> int:
    # PMTiles v3 orders each zoom along a Hilbert curve.
    """Map a tile to its zoom-prefixed PMTiles Hilbert index.

    Parameters
    ----------
    z : int
        Zero-based zoom level.
    x : int
        Tile column at that zoom.
    y : int
        Tile row at that zoom.

    Returns
    -------
    int
        Global tile identifier ordered after every lower zoom.
    """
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


def encode_line(coords: Iterable[tuple[float, float]]) -> bytes:
    """Encode a tile-local polyline as a vector tile feature field.

    Parameters
    ----------
    coords : Iterable[tuple[float, float]]
        Tile coordinates in drawing order, rounded before duplicate removal.

    Returns
    -------
    bytes
        A length-delimited line feature, or empty bytes for fewer than two distinct
        consecutive points.
    """
    points: list[tuple[int, int]] = []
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


def build() -> None:
    """Overwrite the bundled PMTiles archive with boundary tiles at zooms zero to five.

    Raises
    ------
    AssertionError
        The root directory exceeds the initial 16 KiB range, the header length differs
        from 127 bytes, or an input invariant fails with assertions enabled.
    OSError
        The widget asset cannot be read or the archive cannot be written.
    """
    tiles: dict[int, bytearray] = {}
    boundaries = list(lines())
    for z in range(6):
        n = 1 << z
        for line in boundaries:
            simple = line.simplify(0.6 / (n * 256), preserve_topology=False)
            x0, y0, x1, y1 = (math.floor(v * n) for v in simple.bounds)
            for x in range(max(0, x0), min(n, x1 + 1)):
                for y in range(max(0, y0), min(n, y1 + 1)):
                    clipped = simple.intersection(box(x / n, y / n, (x + 1) / n, (y + 1) / n))
                    for part in getattr(clipped, "geoms", [clipped]):
                        if part.geom_type != "LineString" or part.is_empty:
                            continue
                        feature = encode_line(
                            ((a * n - x) * EXTENT, (b * n - y) * EXTENT) for a, b in part.coords
                        )
                        if feature:
                            tiles.setdefault(tile_id(z, x, y), bytearray()).extend(feature)
    bodies = []
    ids = sorted(tiles)
    for key in ids:
        layer = b"\x78\x02" + field(1, b"boundaries") + tiles[key] + b"\x28" + varint(EXTENT)
        bodies.append(gzip.compress(field(3, layer), mtime=0))
    count = len(ids)
    directory = varint(count) + b"".join(
        varint(i - j) for i, j in zip(ids, [0] + ids, strict=False)
    )
    directory += b"\x01" * count + b"".join(varint(len(b)) for b in bodies)
    directory += b"\x01" + b"\x00" * (count - 1)
    root = gzip.compress(directory, mtime=0)
    assert len(root) + 127 <= 16384  # noqa: S101 - offline encoder invariant
    metadata = gzip.compress(
        json.dumps(
            {
                "name": "GeoSweep boundaries",
                "attribution": "Natural Earth",
                "vector_layers": [{"id": "boundaries", "fields": {}}],
            }
        ).encode(),
        mtime=0,
    )
    data = b"".join(bodies)
    start = 127 + len(root) + len(metadata)
    header = b"PMTiles\x03" + struct.pack(
        "<11Q",
        127,
        len(root),
        127 + len(root),
        len(metadata),
        start,
        0,
        start,
        len(data),
        count,
        count,
        count,
    )
    header += struct.pack(
        "<6B4iB2i", 1, 2, 2, 1, 0, 5, -1800000000, -850500000, 1800000000, 850500000, 2, 0, 0
    )
    assert len(header) == 127  # noqa: S101 - offline encoder invariant
    (ASSETS / "boundaries.pmtiles").write_bytes(header + root + metadata + data)


if __name__ == "__main__":
    build()
