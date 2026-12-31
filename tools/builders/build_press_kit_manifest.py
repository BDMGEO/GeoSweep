#!/usr/bin/env python3
"""Compute exact byte size and SHA-256 for site/press-kit.zip into site/press-kit.json."""

from datetime import UTC, datetime
import hashlib
import json
import os
from pathlib import Path
import re

REPO_ROOT = Path(__file__).resolve().parent.parent.parent
ZIP_PATH = REPO_ROOT / "site" / "press-kit.zip"
OUT_PATH = REPO_ROOT / "site" / "press-kit.json"
APP_GRADLE_PATH = REPO_ROOT / "app" / "build.gradle.kts"


def _read_app_version_name() -> str:
    """Read the first literal versionName from the Android build script.

    Returns
    -------
    str
        Declared version name or 0.0.0 if no literal is available.
    """
    if APP_GRADLE_PATH.is_file():
        text = APP_GRADLE_PATH.read_text(encoding="utf-8")
        match = re.search(r'versionName\s*=\s*"([^"]+)"', text)
        if match:
            return match.group(1)
    return "0.0.0"


def main() -> None:
    """Refresh press-kit size, digest, and UTC timestamp while retaining existing metadata.

    Raises
    ------
    SystemExit
        The press archive is absent.
    json.JSONDecodeError
        An existing manifest contains invalid JSON.
    """
    if not ZIP_PATH.exists():
        raise SystemExit(f"ERROR: {ZIP_PATH} not found.")
    with ZIP_PATH.open("rb") as archive:
        size_bytes = os.fstat(archive.fileno()).st_size
        digest = hashlib.file_digest(archive, "sha256").hexdigest()
    existing = json.loads(OUT_PATH.read_text(encoding="utf-8")) if OUT_PATH.exists() else {}
    manifest = {
        **existing,
        "product": existing.get("product", "GeoSweep"),
        "version": existing.get("version", _read_app_version_name()),
        "archive": "press-kit.zip",
        "sizeBytes": size_bytes,
        "sizeHuman": f"{size_bytes / (1024 * 1024):.2f} MB",
        "sha256": digest,
        "updatedUtc": datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
    }
    OUT_PATH.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(
        f"Updated {OUT_PATH.relative_to(REPO_ROOT)} ({manifest['sizeHuman']}, sha256={manifest['sha256'][:12]}...)."
    )


if __name__ == "__main__":
    main()
