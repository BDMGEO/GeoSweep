#!/usr/bin/env python3
"""Run all GeoSweep Python validation checks and unit tests in a single process."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parent
CHECKS_DIR = TOOLS_DIR / "checks"
TESTS_DIR = TOOLS_DIR / "tests"
if str(CHECKS_DIR) not in sys.path:
    sys.path.insert(0, str(CHECKS_DIR))

import check_contrast  # noqa: E402
import validate_repo_policy  # noqa: E402
import validate_site  # noqa: E402


def main() -> int:
    exit_code = 0
    for name, fn in (
        ("validate_site", validate_site.main),
        ("validate_repo_policy", validate_repo_policy.main),
        ("check_contrast", check_contrast.main),
    ):
        rc = fn()
        if rc != 0:
            print(f"FAIL: {name} exited with {rc}", file=sys.stderr)
            exit_code = rc

    suite = unittest.defaultTestLoader.discover(str(TESTS_DIR), pattern="test_*.py")
    result = unittest.TextTestRunner(verbosity=1).run(suite)
    if not result.wasSuccessful():
        exit_code = 1
    return exit_code


if __name__ == "__main__":
    raise SystemExit(main())
