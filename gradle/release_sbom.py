"""Describe the verified Maven runtime inputs to each release before R8 shrinking."""

import hashlib
import json
from pathlib import Path
from urllib.parse import quote


def write_sbom(flavor: str, directory: Path) -> None:
    """Write a CycloneDX inventory alongside the single release APK.

    Parameters
    ----------
    flavor : str
        Build flavor prefix used to select verified runtime components.
    directory : Path
        Artifact directory containing exactly one APK. Its digest and matching Maven
        entries are written to the sibling .cdx.json file.

    Raises
    ------
    ValueError
        The APK count differs from one, an integrity row is malformed, or no verified
        dependencies match the release variant.
    OSError
        The integrity list or APK cannot be read, or the inventory cannot be saved.
    """
    (apk,) = directory.glob("*.apk")
    components = []
    for entry in Path("build/runtime-integrity.txt").read_text(encoding="utf-8").splitlines():
        variant, coordinate, filename, checksum = entry.split()
        if variant != flavor + "Release":
            continue
        group, name, version = coordinate.split(":")
        purl = f"pkg:maven/{quote(group)}/{quote(name)}@{quote(version)}"
        components.append(
            {
                "type": "library",
                "group": group,
                "name": name,
                "version": version,
                "purl": purl,
                "bom-ref": purl + "#" + filename,
                "hashes": [{"alg": "SHA-256", "content": checksum}],
            }
        )
    if not components:
        raise ValueError(f"No verified dependencies for {flavor}")
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    document = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.6",
        "version": 1,
        "metadata": {
            "component": {
                "type": "application",
                "name": apk.name,
                "hashes": [{"alg": "SHA-256", "content": digest}],
                "description": "GeoSweep "
                + flavor
                + " Android release and its Maven runtime inputs before shrinking",
            }
        },
        "components": components,
    }
    apk.with_suffix(".cdx.json").write_text(json.dumps(document, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    write_sbom("play", Path("play-artifacts"))
    write_sbom("sideload", Path("release-artifacts"))
