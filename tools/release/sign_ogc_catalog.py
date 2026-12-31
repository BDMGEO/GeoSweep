#!/usr/bin/env python3
r"""Generate Ed25519 keys, sign OGC catalogs, and verify detached signatures.

Implements ADR-004 (S-11) for signing https://geosweep.app/catalog/v1.json
so GeoSweep (via `Ed25519CatalogSignatureVerifier` in
`app/src/main/java/com/geoauto/app/catalog/CatalogSignatureVerifier.kt`, gated
to Android 13+ / API 33+) verifies every remote catalog update before
replacing the bundled fallback asset.

Subcommands:
  1. keygen  Generate an offline Ed25519 keypair and print the 64-char hex
             public key for `GEOSWEEP_CATALOG_PUBKEY_HEX` build configuration.
  2. sign    Validate schema v2 + attributions, sign default_ogc_catalog.json,
             write v1.json.sig (Base64), and optionally stage v1.json.
  3. verify  Verify a catalog JSON against its Base64 .sig file and public key.

Dependencies:
  pip install cryptography
  (Falls back automatically to system `openssl` CLI if `cryptography` is absent.)

Examples (PowerShell, run from repository root; keep private keys OUTSIDE the repo):
  # 1. Generate offline signing keypair (keep private key OUT of Git!)
  python tools/release/sign_ogc_catalog.py keygen --out-dir "$env:USERPROFILE\geosweep-offline-keys"

  # 2. Sign default_ogc_catalog.json and stage catalog artifacts
  python tools/release/sign_ogc_catalog.py sign `
      --input app/src/main/assets/default_ogc_catalog.json `
      --private-key "$env:USERPROFILE\geosweep-offline-keys\catalog_signing_private.pem" `
      --out-sig ./out/v1.json.sig `
      --copy-catalog-to ./out/v1.json

  # 3. Verify using a PEM file, 64-char hex key, or Base64 public key
  python tools/release/sign_ogc_catalog.py verify `
      --input ./out/v1.json `
      --sig ./out/v1.json.sig `
      --public-key "$env:USERPROFILE\geosweep-offline-keys\catalog_signing_public.pem"
"""

import argparse
import base64
from collections.abc import Callable
from contextlib import suppress
import json
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import tempfile
from typing import NotRequired, TypedDict, cast

try:
    from cryptography.hazmat.primitives import serialization
    from cryptography.hazmat.primitives.asymmetric.ed25519 import (
        Ed25519PrivateKey,
        Ed25519PublicKey,
    )

    HAS_CRYPTOGRAPHY = True
except ImportError:
    HAS_CRYPTOGRAPHY = False


SUPPORTED_SCHEMA_VERSION = 2
MAX_CATALOG_BYTES = 512 * 1024


class _Catalog(TypedDict):
    schemaVersion: int
    catalogVersion: NotRequired[str | int]
    basemaps: list[dict[str, object]]
    layers: list[dict[str, object]]
    edrEndpoints: NotRequired[list[dict[str, object]]]


def validate_catalog_bytes(raw_bytes: bytes) -> _Catalog:
    """Check catalog size, schema version, required collections, and attribution.

    Parameters
    ----------
    raw_bytes : bytes
        Exact UTF-8 JSON bytes to sign or verify, without a byte order mark.

    Returns
    -------
    _Catalog
        Decoded catalog retaining additional metadata and the original collection order.

    Raises
    ------
    ValueError
        The payload exceeds 512 KiB, contains a BOM, fails UTF-8 or JSON decoding, uses
        the wrong schema, lacks basemaps or layers, or has blank attribution.
    AttributeError
        A JSON root or collection entry lacks mapping methods.
    """
    if len(raw_bytes) > MAX_CATALOG_BYTES:
        raise ValueError(f"Catalog exceeds {MAX_CATALOG_BYTES} byte cap ({len(raw_bytes)} bytes).")
    if raw_bytes.startswith(b"\xef\xbb\xbf"):
        raise ValueError("Catalog JSON must be UTF-8 without a BOM.")
    doc: _Catalog = json.loads(raw_bytes.decode("utf-8"))
    if doc.get("schemaVersion") != SUPPORTED_SCHEMA_VERSION:
        raise ValueError(
            f"Unsupported schemaVersion: {doc.get('schemaVersion')} "
            f"(expected {SUPPORTED_SCHEMA_VERSION})."
        )
    basemaps = doc.get("basemaps") or []
    layers = doc.get("layers") or []
    edr_endpoints = doc.get("edrEndpoints") or []
    if not basemaps:
        raise ValueError("Catalog must declare at least one basemap.")
    if not layers:
        raise ValueError("Catalog must declare at least one layer.")
    for bm in basemaps:
        if not str(bm.get("attribution", "")).strip():
            raise ValueError(f"Basemap '{bm.get('id')}' is missing attribution (S-27).")
    for layer in layers:
        if not str(layer.get("attribution", "")).strip():
            raise ValueError(f"Layer '{layer.get('id')}' is missing attribution (S-27).")
    for edr in edr_endpoints:
        if not str(edr.get("attribution", "")).strip():
            raise ValueError(f"EDR endpoint '{edr.get('id')}' is missing attribution (S-27).")
    return doc


def _require_openssl() -> str:
    """Locate the OpenSSL fallback executable on PATH.

    Returns
    -------
    str
        Resolved executable path for subprocess calls.

    Raises
    ------
    RuntimeError
        OpenSSL is unavailable when the fallback is requested.
    """
    exe = shutil.which("openssl")
    if not exe:
        raise RuntimeError(
            "Neither Python 'cryptography' nor 'openssl' CLI was found. "
            "Install cryptography via: pip install cryptography"
        )
    return exe


def _spki_der_from_raw32(raw32: bytes) -> bytes:
    """Wrap an Ed25519 public key in a DER SubjectPublicKeyInfo header.

    Parameters
    ----------
    raw32 : bytes
        Raw public key bytes.

    Returns
    -------
    bytes
        The 44-byte encoded public key.

    Raises
    ------
    ValueError
        The supplied key is not exactly 32 bytes.
    """
    if len(raw32) != 32:
        raise ValueError(f"Expected 32 raw Ed25519 public key bytes, got {len(raw32)}.")
    # RFC 8410 Ed25519 SubjectPublicKeyInfo DER header (12 bytes) + 32-byte raw key
    spki_prefix = bytes.fromhex("302a300506032b6570032100")
    return spki_prefix + raw32


def _extract_raw32_from_public_key_arg(pub_arg: str) -> bytes:
    """Decode a PEM path, hexadecimal key, or Base64 public key.

    Parameters
    ----------
    pub_arg : str
        Existing PEM filename or encoded raw or SPKI key.

    Returns
    -------
    bytes
        Raw Ed25519 public key material.

    Raises
    ------
    ValueError
        The PEM key type, encoded bytes, or decoded key length is unsupported.
    """
    path = Path(pub_arg)
    if path.exists():
        data = path.read_bytes()
        if HAS_CRYPTOGRAPHY:
            pub = serialization.load_pem_public_key(data)
            if not isinstance(pub, Ed25519PublicKey):
                raise ValueError("Provided PEM is not an Ed25519 public key.")
            return pub.public_bytes(
                encoding=serialization.Encoding.Raw,
                format=serialization.PublicFormat.Raw,
            )
        # Parse PEM body manually -> 44-byte SPKI DER -> trailing 32 bytes
        lines = [
            ln.strip()
            for ln in data.decode("utf-8").splitlines()
            if ln.strip() and not ln.startswith("-----")
        ]
        der = base64.b64decode("".join(lines))
        if len(der) != 44:
            raise ValueError(f"Unexpected SPKI DER length: {len(der)} bytes.")
        return der[-32:]

    clean = pub_arg.strip()
    if len(clean) == 64:
        try:
            return bytes.fromhex(clean)
        except ValueError:
            pass

    decoded = base64.b64decode(clean)
    if len(decoded) == 32:
        return decoded
    if len(decoded) == 44:
        return decoded[-32:]
    raise ValueError(
        "Unrecognized --public-key value. Pass a PEM file path, 64-char hex key, "
        "or Base64-encoded 32-byte raw / 44-byte X.509 SPKI key."
    )


def cmd_keygen(args: argparse.Namespace) -> int:
    """Write an offline keypair and print public key representations.

    Parameters
    ----------
    args : argparse.Namespace
        Output directory and overwrite flag from the keygen subcommand.

    Returns
    -------
    int
        Zero on success or one if existing key files prevent generation.

    Raises
    ------
    RuntimeError
        Neither key generation backend is available.
    subprocess.CalledProcessError
        OpenSSL key generation or export fails.
    """
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    priv_path = out_dir / "catalog_signing_private.pem"
    pub_path = out_dir / "catalog_signing_public.pem"

    if (priv_path.exists() or pub_path.exists()) and not args.force:
        print(
            f"ERROR: Key files already exist in {out_dir}. Pass --force to overwrite.",
            file=sys.stderr,
        )
        return 1

    if HAS_CRYPTOGRAPHY:
        priv = Ed25519PrivateKey.generate()
        pub = priv.public_key()
        priv_pem = priv.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption(),
        )
        pub_pem = pub.public_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        raw32 = pub.public_bytes(
            encoding=serialization.Encoding.Raw,
            format=serialization.PublicFormat.Raw,
        )
        spki_der = pub.public_bytes(
            encoding=serialization.Encoding.DER,
            format=serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        priv_path.write_bytes(priv_pem)
        pub_path.write_bytes(pub_pem)
    else:
        openssl = _require_openssl()
        subprocess.run(
            [openssl, "genpkey", "-algorithm", "ED25519", "-out", str(priv_path)],
            check=True,
        )
        subprocess.run(
            [openssl, "pkey", "-in", str(priv_path), "-pubout", "-out", str(pub_path)],
            check=True,
        )
        raw32 = _extract_raw32_from_public_key_arg(str(pub_path))
        spki_der = _spki_der_from_raw32(raw32)

    with suppress(OSError):
        priv_path.chmod(stat.S_IRUSR | stat.S_IWUSR)

    hex_pub = raw32.hex()
    spki_b64 = base64.b64encode(spki_der).decode("ascii")
    raw_b64 = base64.b64encode(raw32).decode("ascii")

    print("Generated offline Ed25519 catalog signing keypair:")
    print(f"  Private key (KEEP OFFLINE / NEVER COMMIT): {priv_path}")
    print(f"  Public key PEM:                            {pub_path}")
    print()
    print("Public key for GEOSWEEP_CATALOG_PUBKEY_HEX (Ed25519CatalogSignatureVerifier, API 33+):")
    print(f"  GEOSWEEP_CATALOG_PUBKEY_HEX={hex_pub}")
    print()
    print("Alternative Base64 formats:")
    print(f"  X.509 SPKI Base64 (44 bytes): {spki_b64}")
    print(f"  Raw Ed25519 Base64 (32 bytes): {raw_b64}")
    return 0


def _sign_bytes(payload: bytes, priv_path: Path) -> bytes:
    """Sign the exact catalog bytes with the selected offline backend.

    Parameters
    ----------
    payload : bytes
        Original catalog bytes without reserialization.
    priv_path : Path
        Path to an unencrypted Ed25519 private key in PEM form.

    Returns
    -------
    bytes
        Detached binary signature.

    Raises
    ------
    ValueError
        The loaded PEM key is invalid or is not Ed25519.
    subprocess.CalledProcessError
        The OpenSSL signing command fails.
    """
    if HAS_CRYPTOGRAPHY:
        priv = serialization.load_pem_private_key(priv_path.read_bytes(), password=None)
        if not isinstance(priv, Ed25519PrivateKey):
            raise ValueError("Private key PEM is not an Ed25519 key.")
        return priv.sign(payload)

    openssl = _require_openssl()
    with tempfile.TemporaryDirectory() as tmp:
        in_f = Path(tmp) / "payload.bin"
        sig_f = Path(tmp) / "sig.bin"
        in_f.write_bytes(payload)
        subprocess.run(
            [
                openssl,
                "pkeyutl",
                "-sign",
                "-inkey",
                str(priv_path),
                "-rawin",
                "-in",
                str(in_f),
                "-out",
                str(sig_f),
            ],
            check=True,
        )
        return sig_f.read_bytes()


def _verify_bytes(payload: bytes, sig_bytes: bytes, raw32_pub: bytes) -> bool:
    """Check a detached Ed25519 signature using the available backend.

    Parameters
    ----------
    payload : bytes
        Exact signed catalog bytes.
    sig_bytes : bytes
        Decoded signature bytes.
    raw32_pub : bytes
        Raw Ed25519 public key.

    Returns
    -------
    bool
        False for a wrong signature length or rejected verification, otherwise True.
    """
    if len(sig_bytes) != 64:
        return False
    if HAS_CRYPTOGRAPHY:
        try:
            pub = Ed25519PublicKey.from_public_bytes(raw32_pub)
            pub.verify(sig_bytes, payload)
            return True
        except Exception:
            return False

    openssl = _require_openssl()
    spki_der = _spki_der_from_raw32(raw32_pub)
    pem_body = base64.encodebytes(spki_der).decode("ascii").strip()
    pub_pem = f"-----BEGIN PUBLIC KEY-----\n{pem_body}\n-----END PUBLIC KEY-----\n"
    with tempfile.TemporaryDirectory() as tmp:
        in_f = Path(tmp) / "payload.bin"
        sig_f = Path(tmp) / "sig.bin"
        pub_f = Path(tmp) / "pub.pem"
        in_f.write_bytes(payload)
        sig_f.write_bytes(sig_bytes)
        pub_f.write_text(pub_pem, encoding="utf-8")
        proc = subprocess.run(
            [
                openssl,
                "pkeyutl",
                "-verify",
                "-pubin",
                "-inkey",
                str(pub_f),
                "-rawin",
                "-in",
                str(in_f),
                "-sigfile",
                str(sig_f),
            ],
            capture_output=True,
        )
        return proc.returncode == 0


def cmd_sign(args: argparse.Namespace) -> int:
    """Validate the catalog, write its Base64 signature, and optionally stage a copy.

    Parameters
    ----------
    args : argparse.Namespace
        Input, private key, signature path, and optional catalog destination.

    Returns
    -------
    int
        Zero after the requested artifacts have been written.

    Raises
    ------
    ValueError
        The catalog or signing key fails validation.
    AssertionError
        The optional in-process self-check fails after the files are written.
    """
    in_path = Path(args.input)
    priv_path = Path(args.private_key)
    out_sig = Path(args.out_sig)

    payload = in_path.read_bytes()
    doc = validate_catalog_bytes(payload)

    sig_bytes = _sign_bytes(payload, priv_path)
    sig_b64 = base64.b64encode(sig_bytes).decode("ascii")

    out_sig.parent.mkdir(parents=True, exist_ok=True)
    out_sig.write_text(sig_b64 + "\n", encoding="utf-8")

    if args.copy_catalog_to:
        dst = Path(args.copy_catalog_to)
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_bytes(payload)

    # Immediate self-verification using derived public key
    if HAS_CRYPTOGRAPHY:
        priv = serialization.load_pem_private_key(priv_path.read_bytes(), password=None)
        raw32 = priv.public_key().public_bytes(
            encoding=serialization.Encoding.Raw,
            format=serialization.PublicFormat.Raw,
        )
        assert _verify_bytes(payload, sig_bytes, raw32), "Self-verification failed!"  # noqa: S101 - existing diagnostic self-check

    print(f"Signed catalog: {in_path} ({len(payload):,} bytes)")
    print(
        f"  catalogVersion: {doc.get('catalogVersion')} (schemaVersion={doc.get('schemaVersion')})"
    )
    print(
        f"  basemaps={len(doc['basemaps'])}, layers={len(doc['layers'])}, edrEndpoints={len(doc.get('edrEndpoints', []))}"
    )
    print(f"  Signature written (Base64, 64 raw bytes): {out_sig}")
    if args.copy_catalog_to:
        print(f"  Staged catalog JSON for GitHub Pages:     {args.copy_catalog_to}")
    return 0


def cmd_verify(args: argparse.Namespace) -> int:
    """Validate the catalog and report whether its detached signature matches.

    Parameters
    ----------
    args : argparse.Namespace
        Catalog path, Base64 signature path, and public key argument.

    Returns
    -------
    int
        Zero for a valid signature or two for an unsuccessful verification.

    Raises
    ------
    ValueError
        The catalog or key encoding fails validation.
    """
    in_path = Path(args.input)
    sig_path = Path(args.sig)

    payload = in_path.read_bytes()
    validate_catalog_bytes(payload)
    sig_bytes = base64.b64decode(sig_path.read_text(encoding="utf-8").strip())
    raw32_pub = _extract_raw32_from_public_key_arg(args.public_key)

    ok = _verify_bytes(payload, sig_bytes, raw32_pub)
    if ok:
        print(f"OK: Valid Ed25519 signature for {in_path}")
        return 0
    print(f"FAIL: Invalid Ed25519 signature for {in_path}", file=sys.stderr)
    return 2


def build_parser() -> argparse.ArgumentParser:
    """Register catalog key generation, signing, and verification commands.

    Returns
    -------
    argparse.ArgumentParser
        Parser with a required subcommand and its corresponding handler.
    """
    parser = argparse.ArgumentParser(
        description="GeoSweep offline Ed25519 keygen and OGC catalog signing CLI."
    )
    sub = parser.add_subparsers(dest="command", required=True)

    p_gen = sub.add_parser("keygen", help="Generate offline Ed25519 keypair.")
    p_gen.add_argument(
        "--out-dir", default="./offline-keys", help="Output directory for PEM files."
    )
    p_gen.add_argument("--force", action="store_true", help="Overwrite existing key files.")
    p_gen.set_defaults(func=cmd_keygen)

    p_sign = sub.add_parser("sign", help="Validate and sign an OGC catalog JSON file.")
    p_sign.add_argument("--input", required=True, help="Path to default_ogc_catalog.json.")
    p_sign.add_argument("--private-key", required=True, help="Path to catalog_signing_private.pem.")
    p_sign.add_argument(
        "--out-sig",
        required=True,
        help="Output path for Base64 signature (e.g. catalog/v1.json.sig).",
    )
    p_sign.add_argument(
        "--copy-catalog-to",
        default=None,
        help="Optional output path to copy catalog bytes (e.g. catalog/v1.json).",
    )
    p_sign.set_defaults(func=cmd_sign)

    p_ver = sub.add_parser("verify", help="Verify an OGC catalog JSON file against its .sig file.")
    p_ver.add_argument("--input", required=True, help="Path to catalog JSON.")
    p_ver.add_argument("--sig", required=True, help="Path to Base64 .sig file.")
    p_ver.add_argument(
        "--public-key", required=True, help="PEM file path, 64-char hex key, or Base64 public key."
    )
    p_ver.set_defaults(func=cmd_verify)

    return parser


def main() -> int:
    """Dispatch the selected offline catalog operation.

    Returns
    -------
    int
        Exit status returned by the selected subcommand.

    Raises
    ------
    SystemExit
        The parser prints help or rejects invalid arguments.
    """
    parser = build_parser()
    args = parser.parse_args()
    return cast(Callable[[argparse.Namespace], int], args.func)(args)


if __name__ == "__main__":
    raise SystemExit(main())
