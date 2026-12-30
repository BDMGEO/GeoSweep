#!/usr/bin/env python3
"""Build the Identify routing boundary from the Census 2024 1:500,000 state shapefile.

Download cb_2024_us_state_500k.zip from the Census cartographic boundary page and
pass its path as the sole argument. Requires geopandas and shapely 2. The binary
contains simplified state/territory polygons; it is not an NWS service-area map.
"""
import gzip
import struct
import sys
from pathlib import Path

import geopandas
import shapely

OUTPUT = Path(__file__).resolve().parents[2] / "app/src/main/resources/us-identify-boundary.bin.gz"


def main() -> None:
    states = geopandas.read_file(f"zip://{Path(sys.argv[1]).resolve().as_posix()}")
    merged = shapely.union_all(states.geometry.values).simplify(0.001, preserve_topology=True)
    polygons = list(merged.geoms)
    data = bytearray(struct.pack(">II", 1, len(polygons)))
    for polygon in polygons:
        rings = [polygon.exterior, *polygon.interiors]
        data.extend(struct.pack(">I", len(rings)))
        for ring in rings:
            points = list(ring.coords)
            data.extend(struct.pack(">I", len(points)))
            for lon, lat in points:
                data.extend(struct.pack(">ii", round(lon * 1_000_000), round(lat * 1_000_000)))
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_bytes(gzip.compress(data, compresslevel=9, mtime=0))
    print(f"Wrote {len(polygons)} polygons to {OUTPUT} ({OUTPUT.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
