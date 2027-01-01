#!/usr/bin/env python3
"""Build the GSWB v1 widget boundary asset from public-domain geometry.

Generate app/src/main/assets/widget_boundaries.bin (GSWB v1 compact vector boundary format,
consumed by app/src/main/java/com/geoauto/app/map/WidgetBoundaryOverlayDrawer.kt)
from public-domain Natural Earth 1:50m coastlines, lakes, country borders, state/province
borders, and US Census 20m cartographic county boundaries.

Expected raw input files in --input-dir (not committed to this repository):
  - coastline.geojson     (Natural Earth 1:50m physical ne_50m_coastline)
  - lakes.geojson         (Natural Earth 1:50m physical ne_50m_lakes; scalerank <= 3 kept)
  - admin0_lines.geojson  (Natural Earth 1:50m cultural ne_50m_admin_0_boundary_lines_land)
  - admin1_lines.geojson  (Natural Earth 1:50m cultural ne_50m_admin_1_states_provinces_lines)
  - us_counties.json      (US Census cb_*_us_county_20m GeoJSON FeatureCollection)

Example:
  python tools/builders/build_widget_boundaries.py \
      --input-dir /path/to/boundary-inputs \
      --output app/src/main/assets/widget_boundaries.bin
"""

import argparse
from collections.abc import Iterable, Mapping, Sequence
import json
import math
from pathlib import Path
import struct
from typing import cast

Point = tuple[float, float]
GridPoint = tuple[int, int]
RawLine = list[list[float]]


def rdp(points: list[Point], eps: float) -> list[Point]:
    """Simplify an ordered line by retaining points beyond the segment tolerance.

    Parameters
    ----------
    points : list[Point]
        Longitude and latitude pairs in source order.
    eps : float
        Maximum perpendicular distance in degrees before a segment is subdivided.

    Returns
    -------
    list[Point]
        Retained vertices in input order. Lines of at most two vertices are returned
        unchanged.
    """
    if len(points) <= 2:
        return points
    keep = [False] * len(points)
    keep[0] = True
    keep[-1] = True
    stack = [(0, len(points) - 1)]
    eps_sq = eps * eps
    while stack:
        i, j = stack.pop()
        if j - i <= 1:
            continue
        x1, y1 = points[i]
        x2, y2 = points[j]
        dx = x2 - x1
        dy = y2 - y1
        denom = dx * dx + dy * dy
        max_d = -1.0
        idx = -1
        for k in range(i + 1, j):
            px, py = points[k]
            if denom == 0.0:
                d = (px - x1) ** 2 + (py - y1) ** 2
            else:
                t = max(0.0, min(1.0, ((px - x1) * dx + (py - y1) * dy) / denom))
                d = (px - (x1 + t * dx)) ** 2 + (py - (y1 + t * dy)) ** 2
            if d > max_d:
                max_d = d
                idx = k
        if max_d > eps_sq and idx != -1:
            keep[idx] = True
            stack.append((i, idx))
            stack.append((idx, j))
    return [pt for pt, k in zip(points, keep, strict=False) if k]


def split_antimeridian_and_large_steps(coords: Sequence[Point]) -> list[list[Point]]:
    """Split at longitude jumps over 180 degrees and interpolate long steps.

    Parameters
    ----------
    coords : Sequence[Point]
        Longitude and latitude pairs in degrees.

    Returns
    -------
    list[list[Point]]
        Parts with at least two points and steps of at most three degrees per axis.
    """
    if len(coords) < 2:
        return []
    parts = []
    cur = [coords[0]]
    for lon, lat in coords[1:]:
        plon, plat = cur[-1]
        if abs(lon - plon) > 180.0:
            if len(cur) >= 2:
                parts.append(cur)
            cur = [(lon, lat)]
        else:
            dlon = lon - plon
            dlat = lat - plat
            steps = max(1, int(math.ceil(max(abs(dlon), abs(dlat)) / 3.0)))
            for s in range(1, steps + 1):
                cur.append((plon + dlon * s / steps, plat + dlat * s / steps))
    if len(cur) >= 2:
        parts.append(cur)
    return parts


def extract_lines(
    geom: Mapping[str, object] | None, include_polygons: bool = False
) -> list[RawLine]:
    """Extract linear coordinate arrays and optionally polygon rings.

    Parameters
    ----------
    geom : Mapping[str, object] | None
        GeoJSON geometry with coordinate nesting matching its type, or None.
    include_polygons : bool
        Include exterior and interior rings for Polygon and MultiPolygon geometries.

    Returns
    -------
    list[RawLine]
        Lines in input order, or an empty list for absent or unsupported geometry.
    """
    if not geom:
        return []
    t = geom.get("type")
    c = geom.get("coordinates", [])
    if t == "LineString":
        return [cast(RawLine, c)]
    if t == "MultiLineString":
        return list(cast(list[RawLine], c))
    if include_polygons and t == "Polygon":
        return list(cast(list[RawLine], c))
    if include_polygons and t == "MultiPolygon":
        out = []
        for poly in cast(list[list[RawLine]], c):
            out.extend(poly)
        return out
    return []


def build_boundaries(input_dir: str, output_path: str) -> None:
    """Simplify and quantize four boundary tiers into a GSWB v1 binary file.

    Parameters
    ----------
    input_dir : str
        Directory containing the five GeoJSON datasets listed in the module documentation.
    output_path : str
        Binary destination to create or overwrite, including missing parent directories.

    Raises
    ------
    OSError
        A source is unavailable or the destination cannot be written.
    json.JSONDecodeError
        An input contains invalid JSON.
    KeyError
        An input lacks the required features array.
    """
    records: list[tuple[int, list[GridPoint]]] = []

    def add_polylines(
        raw_lines: Iterable[Iterable[Sequence[float]]], tier: int, eps: float
    ) -> None:
        """Append bounded, delta-encodable chunks to the output records.

        Parameters
        ----------
        raw_lines : Iterable[Iterable[Sequence[float]]]
            Source lines with longitude and latitude as their first two coordinates.
        tier : int
            Boundary category used to determine drawing order.
        eps : float
            Simplification tolerance in degrees.
        """
        for line in raw_lines:
            pts = [(float(p[0]), max(-85.05, min(85.05, float(p[1])))) for p in line if len(p) >= 2]
            for part in split_antimeridian_and_large_steps(pts):
                simp = rdp(part, eps)
                if len(simp) < 2:
                    continue
                for subpart in split_antimeridian_and_large_steps(simp):
                    q: list[GridPoint] = []
                    for lon, lat in subpart:
                        le4 = int(round(max(-180.0, min(180.0, lon)) * 10000))
                        la4 = int(round(max(-85.05, min(85.05, lat)) * 10000))
                        if not q or q[-1] != (le4, la4):
                            q.append((le4, la4))
                    for start in range(0, len(q) - 1, 3500):
                        chunk = q[start : start + 3501]
                        if len(chunk) >= 2:
                            records.append((tier, chunk))

    with (Path(input_dir) / "coastline.geojson").open(encoding="utf-8") as f:
        for feat in json.load(f)["features"]:
            add_polylines(extract_lines(feat.get("geometry")), tier=0, eps=0.005)

    with (Path(input_dir) / "lakes.geojson").open(encoding="utf-8") as f:
        for feat in json.load(f)["features"]:
            sr = (feat.get("properties") or {}).get("scalerank")
            if sr is None or sr <= 3:
                add_polylines(
                    extract_lines(feat.get("geometry"), include_polygons=True), tier=0, eps=0.005
                )

    with (Path(input_dir) / "admin0_lines.geojson").open(encoding="utf-8") as f:
        for feat in json.load(f)["features"]:
            add_polylines(extract_lines(feat.get("geometry")), tier=1, eps=0.005)

    with (Path(input_dir) / "admin1_lines.geojson").open(encoding="utf-8") as f:
        for feat in json.load(f)["features"]:
            add_polylines(extract_lines(feat.get("geometry")), tier=2, eps=0.004)

    with (Path(input_dir) / "us_counties.json").open(encoding="utf-8") as f:
        counties = json.load(f)

    pts: Sequence[Point]
    edge_counts: dict[tuple[Point, Point], int] = {}
    for feat in counties["features"]:
        for ring in extract_lines(feat.get("geometry"), include_polygons=True):
            pts = [
                (round(float(p[0]), 4), round(max(-85.05, min(85.05, float(p[1]))), 4))
                for p in ring
                if len(p) >= 2
            ]
            for a, b in zip(pts, pts[1:], strict=False):
                if a == b or abs(a[0] - b[0]) > 180.0:
                    continue
                key = (a, b) if a < b else (b, a)
                edge_counts[key] = edge_counts.get(key, 0) + 1

    adj: dict[Point, list[Point]] = {}
    unused = set()
    for (a, b), cnt in edge_counts.items():
        if cnt >= 2:
            unused.add((a, b))
            adj.setdefault(a, []).append(b)
            adj.setdefault(b, []).append(a)

    def pop_edge(u: Point, v: Point) -> bool:
        """Remove an undirected county edge once.

        Parameters
        ----------
        u : Point
            First endpoint in geographic degrees.
        v : Point
            Second endpoint in geographic degrees.

        Returns
        -------
        bool
            True if this edge was still available for chaining.
        """
        key = (u, v) if u < v else (v, u)
        if key in unused:
            unused.remove(key)
            return True
        return False

    county_chains = []
    for start_node, nbrs in list(adj.items()):
        if len(nbrs) != 2:
            for nxt in nbrs:
                if pop_edge(start_node, nxt):
                    chain = [start_node, nxt]
                    cur = nxt
                    while len(adj.get(cur, [])) == 2:
                        n1, n2 = adj[cur]
                        cand = n2 if n1 == chain[-2] else n1
                        if pop_edge(cur, cand):
                            chain.append(cand)
                            cur = cand
                        else:
                            break
                    county_chains.append(chain)

    while unused:
        a, b = next(iter(unused))
        unused.remove((a, b))
        chain = [a, b]
        cur = b
        while True:
            advanced = False
            for cand in adj.get(cur, []):
                if pop_edge(cur, cand):
                    chain.append(cand)
                    cur = cand
                    advanced = True
                    break
            if not advanced:
                break
        county_chains.append(chain)

    add_polylines(county_chains, tier=3, eps=0.004)

    tier_draw_order = {3: 0, 2: 1, 1: 2, 0: 3}
    records.sort(key=lambda r: tier_draw_order[r[0]])

    buf = bytearray(b"GSWB\x01")
    buf.extend(struct.pack(">I", len(records)))
    for tier, pts in records:
        lons = [p[0] for p in pts]
        lats = [p[1] for p in pts]
        min_lon = max(-18000, int(math.floor(min(lons) / 100.0)))
        min_lat = max(-9000, int(math.floor(min(lats) / 100.0)))
        max_lon = min(18000, int(math.ceil(max(lons) / 100.0)))
        max_lat = min(9000, int(math.ceil(max(lats) / 100.0)))
        buf.extend(struct.pack(">BhhhhH", tier, min_lon, min_lat, max_lon, max_lat, len(pts)))
        x0, y0 = pts[0]
        buf.extend(struct.pack(">ii", x0, y0))
        px, py = x0, y0
        for x, y in pts[1:]:
            buf.extend(struct.pack(">hh", x - px, y - py))
            px, py = x, y

    Path(output_path).absolute().parent.mkdir(parents=True, exist_ok=True)
    Path(output_path).write_bytes(buf)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--input-dir", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    build_boundaries(args.input_dir, args.output)
