#!/usr/bin/env python3
"""Run optional Pact V4 verification against an explicitly supplied provider."""

from __future__ import annotations

import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from importlib import import_module
import json
import os
from pathlib import Path
from threading import Thread
from urllib.parse import urlparse


def _verify(base_url: str, pact_path: Path, *, expect_mismatch: bool = False) -> None:
    """Run Pact's V4 verifier against a provider URL."""
    os.environ["PACT_DO_NOT_TRACK"] = "true"
    verifier = import_module("pact").Verifier("GeoSweepEDR", host=urlparse(base_url).hostname)
    verifier.add_transport(url=base_url)
    verifier.add_source(str(pact_path))
    try:
        verifier.verify()
    except RuntimeError:
        if not expect_mismatch or "$.type" not in json.dumps(verifier.results.get("errors")):
            raise
        return
    if expect_mismatch:
        raise RuntimeError("Pact accepted a non-Coverage document")


def _self_test(pact_path: Path) -> int:
    """Prove the V4 verifier accepts a matching loopback provider and rejects a bad one."""

    class ProviderHandler(BaseHTTPRequestHandler):
        mismatch = False

        def do_GET(self) -> None:
            """Serve the discovery and point responses consumed by GeoSweep."""
            parsed = urlparse(self.path)
            body: dict[str, object]
            if parsed.path == "/collections":
                body = {"collections": [{"id": "surface"}]}
                content_type = "application/json"
            elif parsed.path == "/collections/surface/position":
                body = {
                    "type": "Invalid" if self.mismatch else "Coverage",
                    "domain": {
                        "type": "Domain",
                        "axes": {"x": {"values": [-75.5602]}, "y": {"values": [39.0707]}},
                        "domainType": "Point",
                    },
                    "parameters": {
                        "temperature": {
                            "type": "Parameter",
                            "description": {"en": "Air temperature"},
                            "unit": {"symbol": {"value": "K"}},
                        }
                    },
                    "ranges": {
                        "temperature": {
                            "type": "NdArray",
                            "axisNames": [],
                            "shape": [],
                            "values": [293.15],
                        }
                    },
                }
                content_type = "application/prs.coverage+json"
            else:
                self.send_error(404)
                return
            payload = json.dumps(body).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)

        def log_message(self, _format: str, *_args: object) -> None:
            """Keep test output limited to the verifier results."""

    server = ThreadingHTTPServer(("127.0.0.1", 0), ProviderHandler)
    thread = Thread(target=server.serve_forever, daemon=True)
    thread.start()
    base_url = f"http://127.0.0.1:{server.server_port}"
    try:
        _verify(base_url, pact_path)
        print("PASS: Pact V4 accepted the matching loopback provider.")
        ProviderHandler.mismatch = True
        _verify(base_url, pact_path, expect_mismatch=True)
        print("PASS: Pact V4 rejected the mismatching loopback provider.")
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=5)
    return 0


def main() -> int:
    """Verify the checked-in web consumer Pact against a running EDR provider.

    Returns
    -------
    int
        Zero after all interactions match the provider.
    """
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--base-url", help="Base URL of the EDR provider")
    group.add_argument(
        "--self-test", action="store_true", help="Verify matching and mismatching loopback fixtures"
    )
    args = parser.parse_args()
    pact_path = Path(__file__).resolve().parents[2] / "contracts/pacts/geosweep-web-edr.json"
    if args.self_test:
        return _self_test(pact_path)
    _verify(args.base_url, pact_path)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
