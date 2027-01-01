#!/usr/bin/env python3
"""Validate canonical contract schemas against checked-in client fixtures."""

from __future__ import annotations

import json
from pathlib import Path

from jsonschema import Draft202012Validator, FormatChecker

ROOT = Path(__file__).resolve().parents[2]


def _read_json(path: Path) -> dict[str, object]:
    """Read a JSON object from a UTF-8 contract file."""
    with path.open(encoding="utf-8") as stream:
        data: dict[str, object] = json.load(stream)
        return data


def _validate(schema_path: Path, document_path: Path) -> None:
    """Validate a fixture or bundled document against a JSON Schema."""
    schema = _read_json(schema_path)
    document = _read_json(document_path)
    Draft202012Validator.check_schema(schema)
    errors = sorted(
        Draft202012Validator(schema, format_checker=FormatChecker()).iter_errors(document),
        key=lambda error: list(error.absolute_path),
    )
    if errors:
        details = "\n".join(
            f"  {'/'.join(map(str, error.absolute_path)) or '<root>'}: {error.message}"
            for error in errors
        )
        raise ValueError(
            f"{document_path.relative_to(ROOT)} violates {schema_path.name}:\n{details}"
        )


def main() -> int:
    """Check schema parity and validate the client fixtures.

    Returns
    -------
    int
        Zero when the contracts match the published schema and bundled catalog.

    Raises
    ------
    ValueError
        If the public and test versions of the configuration schema diverge.
    """
    contracts = ROOT / "contracts"
    if _read_json(contracts / "schemas/portable-config-v1.schema.json") != _read_json(
        ROOT / "site/schemas/portable-config.v1.schema.json"
    ):
        raise ValueError("PortableConfig contract differs from the published schema")
    _validate(
        contracts / "schemas/portable-config-v1.schema.json",
        contracts / "fixtures/portable-config-v1.json",
    )
    _validate(
        contracts / "schemas/catalog-v2.schema.json",
        ROOT / "app/src/main/assets/default_ogc_catalog.json",
    )

    print("PASS: PortableConfig v1 and Catalog v2 fixtures match their schemas.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
