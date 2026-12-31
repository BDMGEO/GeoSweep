#!/usr/bin/env python3
"""Verify live HTTP security headers emitted by https://geosweep.app/ (AUD-01).

GitHub Pages does not parse Cloudflare Pages `site/_headers` files. Run this
script after deployment to confirm whether Cloudflare Transform Rules or
Cloudflare Pages actually emit each expected response header.
"""

from __future__ import annotations

import sys
import urllib.request

EXPECTED_HEADERS = {
    "strict-transport-security": "max-age=",
    "x-content-type-options": "nosniff",
    "x-frame-options": "DENY",
    "referrer-policy": "strict-origin-when-cross-origin",
    "permissions-policy": "geolocation=()",
    "content-security-policy": "frame-ancestors 'none'",
}


def main() -> int:
    """Probe the supplied URL or the production homepage with a HEAD request.

    Returns
    -------
    int
        Zero for matching headers, one for missing or mismatched values, or two if the
        request fails.
    """
    url = sys.argv[1] if len(sys.argv) > 1 else "https://geosweep.app/"
    req = urllib.request.Request(  # noqa: S310 - operator supplies the probe URL
        url, method="HEAD", headers={"User-Agent": "GeoSweep-HeaderCheck/1.0"}
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:  # noqa: S310 - explicit operator probe
            headers = {k.lower(): v for k, v in resp.headers.items()}
            print(f"HTTP {resp.status} {url}")
    except Exception as exc:
        print(f"ERROR: could not reach {url}: {exc}")
        return 2

    missing = 0
    for name, expected_sub in EXPECTED_HEADERS.items():
        val = headers.get(name)
        if not val or expected_sub.lower() not in val.lower():
            print(f"FAIL: {name} (got: {val!r}, expected substring: {expected_sub!r})")
            missing += 1
        else:
            print(f"PASS: {name}: {val}")
    return 1 if missing else 0


if __name__ == "__main__":
    raise SystemExit(main())
