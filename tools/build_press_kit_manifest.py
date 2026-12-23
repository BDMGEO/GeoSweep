#!/usr/bin/env python3
"""Compute exact byte size and SHA-256 for site/press-kit.zip into site/press-kit.json."""
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path

ZIP_PATH = Path("site/press-kit.zip")
OUT_PATH = Path("site/press-kit.json")


def main():
    if not ZIP_PATH.exists():
        print("site/press-kit.zip not found; skipping manifest update.")
        return
    data = ZIP_PATH.read_bytes()
    size_bytes = len(data)
    existing = json.loads(OUT_PATH.read_text(encoding="utf-8")) if OUT_PATH.exists() else {}
    manifest = {
        **existing,
        "product": existing.get("product", "GeoSweep"),
        "version": existing.get("version", "1.0.0"),
        "archive": "press-kit.zip",
        "sizeBytes": size_bytes,
        "sizeHuman": f"{size_bytes / (1024 * 1024):.2f} MB",
        "sha256": hashlib.sha256(data).hexdigest(),
        "updatedUtc": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    }
    OUT_PATH.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Updated {OUT_PATH} ({manifest['sizeHuman']}, sha256={manifest['sha256'][:12]}...).")


if __name__ == "__main__":
    main()
