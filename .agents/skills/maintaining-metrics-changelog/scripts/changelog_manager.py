#!/usr/bin/env python3
"""Manage, render, validate, and release the canonical changelog.

The manager writes crash-safe JSON and Markdown files, routes branch changes
through fragments, and reconciles Change-Id provenance. It uses the standard
library only.
"""

from __future__ import annotations

import argparse
from collections import defaultdict
from collections.abc import Iterator
import contextlib
import datetime as dt
import hashlib
import json
import os
from pathlib import Path
import random
import re
import stat
import subprocess
import sys
import tempfile
import time

# Changelog and handoff structures come from external JSON schema documents.
from typing import Any, NoReturn, Protocol, cast


class _FcntlApi(Protocol):
    """Describe the POSIX advisory-lock API exposed by ``fcntl``.

    Attributes
    ----------
    LOCK_EX : int
        Operation code for acquiring an exclusive lock.
    LOCK_NB : int
        Operation code for non-blocking lock acquisition.
    LOCK_UN : int
        Operation code for releasing a lock.
    """

    LOCK_EX: int
    LOCK_NB: int
    LOCK_UN: int

    def flock(self, fd: int, operation: int, /) -> None:
        """Apply a lock operation to an open file descriptor.

        Parameters
        ----------
        fd : int
            Open file descriptor to lock.
        operation : int
            Lock or unlock operation flags.
        """
        ...


class _MsvcrtApi(Protocol):
    """Describe the Windows byte-range locking API exposed by ``msvcrt``.

    Attributes
    ----------
    LK_NBLCK : int
        Operation code for non-blocking lock acquisition.
    LK_UNLCK : int
        Operation code for releasing a lock.
    """

    LK_NBLCK: int
    LK_UNLCK: int

    def locking(self, fd: int, mode: int, nbytes: int, /) -> None:
        """Lock or unlock a byte range on an open file descriptor.

        Parameters
        ----------
        fd : int
            Open file descriptor to lock.
        mode : int
            Lock or unlock operation code.
        nbytes : int
            Number of bytes in the range.
        """
        ...


try:
    import fcntl  # POSIX advisory locking
except ImportError:
    fcntl = None  # type: ignore[assignment]
fcntl_api = cast(_FcntlApi | None, fcntl)
try:
    import msvcrt  # Windows locking
except ImportError:
    msvcrt = None  # type: ignore[assignment]
msvcrt_api = cast(_MsvcrtApi | None, msvcrt)

FCI_ORDER = ["Breaking Changes", "Security", "Fixes", "Changes", "Improvements"]
KAC2_ORDER = ["Added", "Changed", "Deprecated", "Removed", "Fixed", "Security"]
FCI_TO_KAC2 = {
    "Fixes": "Fixed",
    "Changes": "Changed",
    "Improvements": "Changed",
    "Security": "Security",
    "Breaking Changes": "Changed",
}
AUTOGEN_BANNER = (
    "<!-- GENERATED FROM CHANGELOG.json BY maintaining-metrics-changelog — DO NOT EDIT MANUALLY. -->\n"
    "<!-- Update CHANGELOG.json (or changelog.d/*.json) via scripts/changelog_manager.py and re-render. -->\n\n"
)
SECTION_RE = re.compile(r"^(Fixes|Changes|Improvements|Security|Breaking Changes):$")
BULLET_RE = re.compile(r"^- (?P<heading>[^:\n]{2,60}): (?P<desc>.+)$")
PERF_SPLIT_RE = re.compile(r"\bPerformance:\s*(.+)$", flags=re.IGNORECASE)
LOC_RE = re.compile(r"`([^`]+)`")
TRAILER_RE = re.compile(r"^([A-Za-z][A-Za-z0-9-]*): (.+)$")
CHANGE_ID_RE = re.compile(r"^chg_[0-9a-f]{12,40}$")
SEMVER_PARTS_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$")


def _reject_dup_keys(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    """Build a JSON object while rejecting repeated keys.

    Parameters
    ----------
    pairs : list[tuple[str, Any]]
        Object key and value pairs supplied by the JSON decoder.

    Returns
    -------
    dict[str, Any]
        Object assembled from unique keys.

    Raises
    ------
    ValueError
        If a key occurs more than once.
    """
    out: dict[str, Any] = {}
    for k, v in pairs:
        if k in out:
            raise ValueError(f"Duplicate JSON key {k!r} violates I-JSON (RFC 7493).")
        out[k] = v
    return out


def _reject_non_finite(val: str) -> NoReturn:
    """Reject a non-finite constant during JSON decoding.

    Parameters
    ----------
    val : str
        Non-finite token reported by the JSON decoder.

    Raises
    ------
    ValueError
        Always, because I-JSON does not permit non-finite numbers.
    """
    raise ValueError(f"Non-finite JSON constant {val!r} violates I-JSON (RFC 7493).")


def load_strict_json(path: Path) -> Any:  # noqa: ANN401 - decoded JSON shape depends on its schema
    """Load JSON while enforcing unique keys and finite numeric values.

    Parameters
    ----------
    path : pathlib.Path
        File to decode as UTF-8 JSON.

    Returns
    -------
    Any
        Decoded JSON value.

    Raises
    ------
    OSError
        If the file cannot be read.
    UnicodeDecodeError
        If the file is not valid UTF-8.
    json.JSONDecodeError
        If the file is malformed JSON.
    ValueError
        If the document repeats a key or contains a non-finite number.
    """
    return json.loads(
        path.read_text(encoding="utf-8"),
        object_pairs_hook=_reject_dup_keys,
        parse_constant=_reject_non_finite,
    )


def canonical_digest(obj: object) -> str:
    """Hash a JSON-compatible value using canonical compact serialization.

    Parameters
    ----------
    obj : object
        JSON-compatible value to serialize.

    Returns
    -------
    str
        Lowercase hexadecimal SHA-256 digest.
    """
    return hashlib.sha256(
        json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    ).hexdigest()


def _fmt_num(v: float, decimals: int = 4) -> str:
    """Format a number without redundant trailing zeros.

    Parameters
    ----------
    v : float
        Number to format.
    decimals : int, default=4
        Maximum decimal places for non-integral values.

    Returns
    -------
    str
        Compact decimal representation.
    """
    if v == 0:
        return "0"
    if float(v).is_integer():
        return str(int(v))
    s = f"{v:.{decimals}f}".rstrip("0").rstrip(".")
    return "0" if s in ("", "-0") else s


def git_out(cmd: list[str], cwd: Path | None = None) -> str:
    """Run a Git command and return stripped output, suppressing failures.

    Parameters
    ----------
    cmd : list[str]
        Git command argument vector.
    cwd : pathlib.Path or None, default=None
        Directory in which to run Git.

    Returns
    -------
    str
        Standard output, or an empty string when the command fails.
    """
    try:
        return subprocess.check_output(cmd, cwd=cwd, text=True, stderr=subprocess.DEVNULL).strip()
    except Exception:
        return ""


def detect_solo_mode(cwd: Path | None = None) -> tuple[str, str]:
    """Choose direct changelog storage or a worktree fragment.

    Parameters
    ----------
    cwd : pathlib.Path or None, default=None
        Repository directory to inspect.

    Returns
    -------
    tuple[str, str]
        Selected mode (``direct`` or ``fragment``) and the routing reason.
    """
    git_dir = git_out(["git", "rev-parse", "--path-format=absolute", "--git-dir"], cwd=cwd)
    common_dir = git_out(
        ["git", "rev-parse", "--path-format=absolute", "--git-common-dir"], cwd=cwd
    )
    branch = git_out(["git", "branch", "--show-current"], cwd=cwd)
    if git_dir and common_dir and Path(git_dir).resolve() != Path(common_dir).resolve():
        return "fragment", f"linked git worktree detected ({branch or 'detached'})"
    if branch and branch not in ("main", "master", "trunk"):
        return "fragment", f"non-default branch '{branch}'"
    return "direct", f"primary checkout on '{branch or 'detached'}'"


@contextlib.contextmanager
def sidecar_lock(target: Path, timeout: float = 10.0) -> Iterator[None]:
    """Hold an exclusive persistent sidecar lock for a target file.

    Parameters
    ----------
    target : pathlib.Path
        File whose updates need serialization.
    timeout : float, default=10.0
        Maximum seconds to wait for the lock.

    Yields
    ------
    None
        Control while the sidecar lock is held.

    Raises
    ------
    TimeoutError
        If the lock cannot be acquired before the timeout.
    OSError
        If the lock file cannot be opened or locked.
    """
    lock_dir = target.parent / ".perf-evidence" / "locks"
    lock_dir.mkdir(parents=True, exist_ok=True)
    lock_path = lock_dir / f"{target.name}.lock"
    flags = os.O_CREAT | os.O_RDWR | getattr(os, "O_NOFOLLOW", 0)
    fd = os.open(lock_path, flags, 0o600)
    deadline = time.monotonic() + timeout
    try:
        if fcntl_api is not None:
            while True:
                try:
                    fcntl_api.flock(fd, fcntl_api.LOCK_EX | fcntl_api.LOCK_NB)
                    break
                except BlockingIOError:
                    if time.monotonic() >= deadline:
                        raise TimeoutError(f"Timed out waiting for lock {lock_path}")  # noqa: B904 - preserve a direct lock-timeout exception
                    time.sleep(0.05)
        elif msvcrt_api is not None:
            os.lseek(fd, 0, os.SEEK_SET)
            while True:
                try:
                    msvcrt_api.locking(fd, msvcrt_api.LK_NBLCK, 1)
                    break
                except OSError:
                    if time.monotonic() >= deadline:
                        raise TimeoutError(f"Timed out waiting for lock {lock_path}")  # noqa: B904 - preserve a direct lock-timeout exception
                    time.sleep(0.05)
        yield
    finally:
        if fcntl_api is not None:
            with contextlib.suppress(OSError):
                fcntl_api.flock(fd, fcntl_api.LOCK_UN)
        elif msvcrt_api is not None:
            with contextlib.suppress(OSError):
                os.lseek(fd, 0, os.SEEK_SET)
                msvcrt_api.locking(fd, msvcrt_api.LK_UNLCK, 1)
        os.close(fd)


def atomic_write_text(target: Path, content: str, retries: int = 6) -> None:
    """Atomically replace a text file and synchronize it to storage.

    Parameters
    ----------
    target : pathlib.Path
        Destination path. A symlink destination is resolved first.
    content : str
        Text content written with UTF-8 and LF newlines.
    retries : int, default=6
        Maximum replacement attempts on Windows after permission failures.

    Raises
    ------
    OSError
        If directory creation, writing, synchronization, or replacement fails.
    """
    dst = target.resolve() if target.is_symlink() else target
    dst.parent.mkdir(parents=True, exist_ok=True)
    orig_mode = stat.S_IMODE(dst.stat().st_mode) if dst.exists() else 0o644
    fd, tmp_name = tempfile.mkstemp(dir=dst.parent, prefix=f".tmp-{dst.name}-", suffix=".part")
    tmp_path = Path(tmp_name)
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(content)
            fh.flush()
            os.fsync(fh.fileno())
        with contextlib.suppress(OSError):
            tmp_path.chmod(orig_mode)
        for attempt in range(retries):
            try:
                tmp_path.replace(dst)
                break
            except PermissionError:
                if os.name != "nt" or attempt == retries - 1:
                    raise
                time.sleep(0.02 * (2**attempt) + random.uniform(0.0, 0.01))  # noqa: S311 - backoff jitter is not security-sensitive
        if os.name == "posix":
            dir_fd = os.open(dst.parent, os.O_RDONLY)
            try:
                os.fsync(dir_fd)
            finally:
                os.close(dir_fd)
    except BaseException:
        with contextlib.suppress(OSError):
            tmp_path.unlink(missing_ok=True)
        raise


def default_changelog_doc(repo_root: Path) -> dict[str, Any]:
    """Create an empty changelog document with repository metadata.

    Parameters
    ----------
    repo_root : pathlib.Path
        Repository root used for the project name and remote URL.

    Returns
    -------
    dict[str, Any]
        Initial schema-version 1.0.0 changelog document.
    """
    remote = git_out(["git", "config", "--get", "remote.origin.url"], cwd=repo_root)
    repo_url: str | None = None
    if remote:
        m = re.match(r"^git@([^:]+):(.+?)(?:\.git)?$", remote)
        if m:
            repo_url = f"https://{m.group(1)}/{m.group(2)}"
        elif remote.startswith(("https://", "http://")):
            repo_url = re.sub(r"\.git$", "", remote)
    return {
        "$schema": "./.agents/skills/maintaining-metrics-changelog/schemas/changelog.schema.json",
        "schema_version": "1.0.0",
        "project": {
            "name": repo_root.name,
            "repository_url": repo_url,
            "versioning": "semver",
            "default_profile": "fci",
            "tag_prefix": "v",
        },
        "unreleased": {"entries": []},
        "releases": [],
    }


def format_metric_inline(m: dict[str, Any]) -> str:
    """Render one metric record as concise inline performance text.

    Parameters
    ----------
    m : dict[str, Any]
        Metric record containing values, status, and unit metadata.

    Returns
    -------
    str
        Human-readable before/after comparison.
    """
    sign = "+" if m["pct_change"] > 0 else ""
    pct_s = f"{sign}{m['pct_change']:.2f}%"
    b_s = _fmt_num(float(m["before"]))
    a_s = _fmt_num(float(m["after"]))
    base_str = f"`{m['location']}` {m['metric']} {b_s} -> {a_s} {m['unit']} ({pct_s}"
    if m["statistical_status"] == "DETERMINISTIC":
        return f"{base_str}, deterministic)"
    if m["statistical_status"] == "NOISE":
        p_s = f", p={_fmt_num(float(m['p_value']), 6)}" if m.get("p_value") is not None else ""
        return f"{base_str}, within noise{p_s})"
    if m["direction"] == "lower_is_better":
        verb = "faster" if m["after"] < m["before"] else "slower"
    else:
        verb = "higher" if m["after"] > m["before"] else "lower"
    p_s = f", p={_fmt_num(float(m['p_value']), 6)}" if m.get("p_value") is not None else ""
    return f"{base_str}, {m['factor']:.2f}x {verb}, n={m['samples']}{p_s})"


def render_entry_bullet(entry: dict[str, Any], profile: str) -> str:
    """Render one changelog entry as a Markdown bullet.

    Parameters
    ----------
    entry : dict[str, Any]
        Validated changelog entry.
    profile : str
        ``fci`` or ``kac2`` rendering profile.

    Returns
    -------
    str
        Markdown bullet with description, performance, and provenance.
    """
    heading = entry["heading"].strip()
    desc = entry["description"].strip().rstrip(".")
    locs = [f"`{loc}`" for loc in entry.get("locations", []) if loc not in desc]
    loc_sfx = f" ({', '.join(locs)})" if locs else ""
    perf = entry["performance"]
    if perf["status"] == "na":
        perf_str = f"N/A ({perf.get('na_reason', 'no performance impact')})"
    else:
        perf_str = "; ".join(format_metric_inline(m) for m in perf.get("metrics", []))
    prov = entry.get("provenance", {})
    ref_parts = []
    if prov.get("ref"):
        ref_parts.append(prov["ref"])
    if prov.get("commit_sha"):
        ref_parts.append(f"`{prov['commit_sha'][:7]}`")
    ref_sfx = f" ({', '.join(ref_parts)})" if ref_parts else ""
    brk = (
        "**Breaking:** "
        if (entry.get("breaking") or entry.get("section") == "Breaking Changes")
        and profile == "kac2"
        else ""
    )
    return f"- {brk}**{heading}**: {desc}{loc_sfx}. Performance: {perf_str}.{ref_sfx}"


def render_entries_block(entries: list[dict[str, Any]], profile: str) -> str:
    """Group changelog entries into ordered Markdown section blocks.

    Parameters
    ----------
    entries : list[dict[str, Any]]
        Entries to render.
    profile : str
        ``fci`` or ``kac2`` section mapping profile.

    Returns
    -------
    str
        Markdown section blocks, or an empty string when no entries exist.
    """
    order = KAC2_ORDER if profile == "kac2" else FCI_ORDER
    grouped: dict[str, list[str]] = defaultdict(list)
    for e in entries:
        if profile == "kac2":
            sec = (
                cast(str, e.get("kac_section"))
                if e.get("kac_section") in KAC2_ORDER
                else FCI_TO_KAC2.get(cast(str, e["section"]), "Changed")
            )
        else:
            sec = e["section"]
        grouped[sec].append(render_entry_bullet(e, profile))
    return "\n\n".join(
        f"### {sec}\n\n" + "\n".join(grouped[sec]) for sec in order if grouped.get(sec)
    )


def render_markdown(doc: dict[str, Any], profile: str | None = None) -> str:
    """Render a complete changelog document deterministically as Markdown.

    Parameters
    ----------
    doc : dict[str, Any]
        Canonical changelog document.
    profile : str or None, default=None
        Optional rendering profile overriding the document default.

    Returns
    -------
    str
        Complete Markdown text with generated banner and final newline.
    """
    prof = profile or doc["project"].get("default_profile", "fci")
    proj = doc["project"]
    ver_note = (
        "[Semantic Versioning](https://semver.org/spec/v2.0.0.html)"
        if proj.get("versioning") == "semver"
        else "Calendar Versioning"
    )
    out: list[str] = [
        AUTOGEN_BANNER
        + "# Changelog\n\n"
        + f"All notable changes to **{proj['name']}** are recorded canonically in `CHANGELOG.json` and rendered deterministically here.\n\n"
        + f"This changelog follows structured Fixes, Changes, and Improvements sections inspired by [Keep a Changelog](https://keepachangelog.com/en/2.0.0/) and uses {ver_note}."
    ]
    unrel_entries = doc["unreleased"].get("entries", [])
    out.append(
        "## [Unreleased]\n\n" + render_entries_block(unrel_entries, prof)
        if unrel_entries
        else "## [Unreleased]"
    )

    for rel in doc.get("releases", []):
        yanked = " [YANKED]" if rel.get("yanked") else ""
        parts = [f"## [{rel['version']}] - {rel['date']}{yanked}"]
        if rel.get("summary"):
            parts.append(rel["summary"].strip())
        parts.append(render_entries_block(rel["entries"], prof))
        out.append("\n\n".join(parts))

    repo_url = proj.get("repository_url")
    tp = proj.get("tag_prefix", "v")
    releases = doc.get("releases", [])
    if repo_url and releases:
        links = [f"[Unreleased]: {repo_url}/compare/{tp}{releases[0]['version']}...HEAD"]
        for i, rel in enumerate(releases):
            if rel.get("compare_url"):
                links.append(f"[{rel['version']}]: {rel['compare_url']}")
            elif i + 1 < len(releases):
                links.append(
                    f"[{rel['version']}]: {repo_url}/compare/{tp}{releases[i + 1]['version']}...{tp}{rel['version']}"
                )
            else:
                links.append(f"[{rel['version']}]: {repo_url}/releases/tag/{tp}{rel['version']}")
        out.append("\n".join(links))
    return "\n\n".join(out) + "\n"


def verify_handoff(handoff_path: Path) -> dict[str, Any]:
    """Load a handoff document and verify its entry and evidence digests.

    Parameters
    ----------
    handoff_path : pathlib.Path
        Path to the commit handoff JSON.

    Returns
    -------
    dict[str, Any]
        Validated handoff document.

    Raises
    ------
    ValueError
        If the handoff schema markers or digests do not match.
    OSError
        If a required file cannot be read.
    """
    doc = load_strict_json(handoff_path)
    if (
        doc.get("schema_version") != 1
        or not isinstance(doc.get("entries"), list)
        or not doc["entries"]
    ):
        raise ValueError(f"Invalid commit-handoff.json in {handoff_path}.")
    if doc.get("handoff_sha256") != canonical_digest(doc["entries"]):
        raise ValueError("commit-handoff.json SHA-256 mismatch (tampered).")
    ev_path, ev_sha = doc.get("perf_evidence_path"), doc.get("perf_evidence_sha256")
    if ev_path and ev_sha and Path(ev_path).exists():
        ev_doc = load_strict_json(Path(ev_path))
        if canonical_digest(ev_doc.get("results", [])) != ev_sha:
            raise ValueError(
                "Referenced .perf-evidence/latest.json SHA-256 no longer matches handoff contract."
            )
    return cast(dict[str, Any], doc)


def upsert_entries(
    existing: list[dict[str, Any]], incoming: list[dict[str, Any]]
) -> list[dict[str, Any]]:
    """Replace entries with matching IDs and append new IDs in input order.

    Parameters
    ----------
    existing : list[dict[str, Any]]
        Current changelog entries.
    incoming : list[dict[str, Any]]
        Entries to insert or replace.

    Returns
    -------
    list[dict[str, Any]]
        Updated entries while retaining existing positions for replacements.
    """
    by_id = {e["id"]: idx for idx, e in enumerate(existing)}
    out = list(existing)
    for entry in incoming:
        if entry["id"] in by_id:
            out[by_id[entry["id"]]] = entry
        else:
            by_id[entry["id"]] = len(out)
            out.append(entry)
    return out


def semver_tuple(ver: str) -> tuple[int, int, int, int, str]:
    """Convert a semantic version string into sortable components.

    Parameters
    ----------
    ver : str
        Version string to parse.

    Returns
    -------
    tuple[int, int, int, int, str]
        Major, minor, patch, release-over-prerelease marker, and prerelease.

    Raises
    ------
    ValueError
        If ``ver`` does not match the supported SemVer pattern.
    """
    m = SEMVER_PARTS_RE.match(ver)
    if not m:
        raise ValueError(f"Invalid SemVer: {ver!r}")
    return (
        int(m.group(1)),
        int(m.group(2)),
        int(m.group(3)),
        0 if m.group(4) else 1,
        m.group(4) or "",
    )


def suggest_bump(doc: dict[str, Any], frag_dir: Path) -> tuple[str, str, str]:
    """Recommend the next version from unreleased entries and fragments.

    Parameters
    ----------
    doc : dict[str, Any]
        Canonical changelog document.
    frag_dir : pathlib.Path
        Directory containing pending changelog fragments.

    Returns
    -------
    tuple[str, str, str]
        Suggested version, bump class, and rationale.
    """
    entries = list(doc["unreleased"].get("entries", []))
    if frag_dir.exists():
        for fp in sorted(frag_dir.glob("*.json")):
            entries.extend(load_strict_json(fp).get("entries", []))
    releases = doc.get("releases", [])
    if not releases:
        return "0.1.0", "initial", "no prior release in CHANGELOG.json"
    maj, mn, pat, _, _ = semver_tuple(releases[0]["version"])
    if any(
        e.get("breaking")
        or e.get("section") == "Breaking Changes"
        or e.get("kac_section") == "Removed"
        for e in entries
    ):
        if maj == 0:
            return f"0.{mn + 1}.0", "minor", "breaking change under 0.x (capped to minor)"
        return f"{maj + 1}.0.0", "major", "breaking change present"
    if any(
        e.get("section") == "Changes" or e.get("kac_section") in ("Added", "Deprecated")
        for e in entries
    ):
        return f"{maj}.{mn + 1}.0", "minor", "Changes/Added/Deprecated entries present"
    return f"{maj}.{mn}.{pat + 1}", "patch", "Fixes/Improvements/Security entries only"


def extract_from_git(rev_range: str) -> list[dict[str, Any]]:
    """Backfill changelog entries from structured commit bodies.

    Parameters
    ----------
    rev_range : str
        Git revision range passed to ``git log``.

    Returns
    -------
    list[dict[str, Any]]
        Entries parsed from recognized sections and bullets.

    Raises
    ------
    subprocess.CalledProcessError
        If Git cannot resolve or read the revision range.
    """
    raw = subprocess.check_output(
        ["git", "log", "--no-merges", "--format=%H%x1f%aI%x1f%s%x1f%b%x1e", rev_range],  # noqa: S607 - required local Git executable
        text=True,
        stderr=subprocess.PIPE,
    )
    entries: list[dict[str, Any]] = []
    for rec in raw.split("\x1e"):
        rec = rec.strip()
        if not rec:
            continue
        parts = rec.split("\x1f", 3)
        if len(parts) < 4:
            continue
        sha, a_iso, subject, body = parts[0], parts[1].strip(), parts[2].strip(), parts[3]
        trailers: dict[str, list[str]] = {}
        for ln in body.splitlines():
            tm = TRAILER_RE.match(ln.strip())
            if tm and tm.group(1) in ("Change-Id", "Refs", "Closes"):
                trailers.setdefault(tm.group(1), []).append(tm.group(2).strip())
        cid = (trailers.get("Change-Id") or [f"chg_{sha[:12]}"])[0]
        if not CHANGE_ID_RE.match(cid):
            cid = f"chg_{sha[:12]}"
        cur_sec: str | None = None
        cur_item: list[str] | None = None
        raw_items: list[list[str]] = []
        for ln in body.splitlines():
            s = ln.rstrip()
            sm = SECTION_RE.match(s)
            if sm:
                cur_sec, cur_item = sm.group(1), None
                continue
            if s.startswith("- ") and cur_sec:
                bm = BULLET_RE.match(s)
                if bm:
                    cur_item = [cur_sec, bm.group("heading").strip(), bm.group("desc").strip()]
                    raw_items.append(cur_item)
            elif s.startswith("  ") and cur_item:
                cur_item[2] += " " + s.strip()
            elif s == "":
                cur_item = None
        for seq, (sec, heading, full_desc) in enumerate(raw_items, 1):
            pm = PERF_SPLIT_RE.search(full_desc)
            desc = full_desc[: pm.start()].strip() if pm else full_desc
            perf_s = pm.group(1).strip().rstrip(".") if pm else "N/A (backfilled from git commit)"
            locs = list(dict.fromkeys(LOC_RE.findall(full_desc))) or ["repo"]
            entries.append(
                {
                    "id": f"{cid}-{seq:02d}",
                    "section": sec,
                    "kac_section": FCI_TO_KAC2.get(sec, "Changed"),
                    "breaking": ("!:" in subject) or (sec == "Breaking Changes"),
                    "heading": heading,
                    "description": desc if len(desc) >= 15 else f"{desc} (backfilled commit)",
                    "locations": locs,
                    "performance": {"status": "na", "na_reason": perf_s[:200], "metrics": []},
                    "provenance": {
                        "change_id": cid,
                        "commit_sha": sha[:12],
                        "commit_type": subject.split("(")[0].split(":")[0].rstrip("!")
                        if ":" in subject
                        else None,
                        "commit_scope": None,
                        "ref": (trailers.get("Refs") or trailers.get("Closes") or [""])[0],
                    },
                    "recorded_at": a_iso,
                }
            )
    return entries


def reconcile_provenance(doc: dict[str, Any], rev_range: str = "HEAD") -> int:
    """Refresh entry commit hashes from rebase-surviving Change-Id trailers.

    Parameters
    ----------
    doc : dict[str, Any]
        Changelog document updated in place.
    rev_range : str, default="HEAD"
        Git revision range searched for Change-Id trailers.

    Returns
    -------
    int
        Number of entry commit hashes updated.
    """
    raw = git_out(
        [
            "git",
            "log",
            "--format=%H%x1f%(trailers:key=Change-Id,valueonly,separator=,)%x1e",
            rev_range,
        ]
    )
    cid_to_sha: dict[str, str] = {}
    for rec in raw.split("\x1e"):
        rec = rec.strip()
        if not rec or "\x1f" not in rec:
            continue
        sha, cids = rec.split("\x1f", 1)
        for cid in [c.strip() for c in cids.split(",") if c.strip()]:
            cid_to_sha.setdefault(cid, sha[:12])
    updated = 0
    for entries in [doc["unreleased"]["entries"]] + [r["entries"] for r in doc.get("releases", [])]:
        for e in entries:
            cid = e.get("provenance", {}).get("change_id")
            if cid and cid in cid_to_sha and e["provenance"].get("commit_sha") != cid_to_sha[cid]:
                e["provenance"]["commit_sha"] = cid_to_sha[cid]
                updated += 1
    return updated


def main() -> int:
    """Run a changelog management operation selected by command-line options.

    Returns
    -------
    int
        Process exit status; argparse exits for invalid command-line inputs.
    """
    p = argparse.ArgumentParser(
        description="Manage canonical CHANGELOG.json, fragments, and deterministic CHANGELOG.md."
    )
    p.add_argument("--json-path", type=Path, default=Path("CHANGELOG.json"))
    p.add_argument("--md-path", type=Path, default=Path("CHANGELOG.md"))
    p.add_argument("--fragments-dir", type=Path, default=Path("changelog.d"))
    p.add_argument("--mode", choices=("auto", "direct", "fragment"), default="auto")
    p.add_argument("--profile", choices=("fci", "kac2"), default=None)
    p.add_argument("--from-handoff", type=Path)
    p.add_argument("--from-git", metavar="RANGE")
    p.add_argument("--compact", action="store_true")
    p.add_argument("--render", action="store_true")
    p.add_argument("--check-drift", action="store_true")
    p.add_argument("--suggest-bump", action="store_true")
    p.add_argument("--release", metavar="VERSION_OR_AUTO")
    p.add_argument("--summary", default="")
    p.add_argument("--date", default=dt.date.today().isoformat())
    p.add_argument("--reconcile", action="store_true")
    p.add_argument("--emit-receipt", type=Path)
    p.add_argument("--slug", default="update")
    p.add_argument("--dry-run", action="store_true")
    p.add_argument("--write", action="store_true")
    args = p.parse_args()
    do_write = args.write and not args.dry_run
    repo_root = Path.cwd()

    def load_doc() -> dict[str, Any]:
        """Load the configured changelog or create a default document.

        Returns
        -------
        dict[str, Any]
            Parsed changelog document or its default initial structure.
        """
        return (
            load_strict_json(args.json_path)
            if args.json_path.exists()
            else default_changelog_doc(repo_root)
        )

    if args.check_drift:
        if not args.json_path.exists():
            print(f"DRIFT CHECK FAILED: {args.json_path} does not exist.", file=sys.stderr)
            return 1
        expected = render_markdown(load_doc(), args.profile)
        if not args.md_path.exists() or args.md_path.read_text(encoding="utf-8") != expected:
            print(
                f"DRIFT CHECK FAILED: {args.md_path} is out of sync with {args.json_path}. "
                f"Run changelog_manager.py --render --write (never edit {args.md_path} manually).",
                file=sys.stderr,
            )
            return 1
        print(f"DRIFT CHECK PASSED: {args.md_path} matches {args.json_path} byte-for-byte.")
        return 0

    if args.suggest_bump:
        nxt, bump, reason = suggest_bump(load_doc(), args.fragments_dir)
        print(f"Suggested next version: {nxt} ({bump}: {reason})")
        return 0

    if args.render:
        md = render_markdown(load_doc(), args.profile)
        if do_write:
            with sidecar_lock(args.md_path):
                atomic_write_text(args.md_path, md)
            print(f"Rendered {args.md_path} deterministically from {args.json_path}.")
        else:
            print(md)
        return 0

    if args.reconcile:
        with sidecar_lock(args.json_path):
            doc = load_doc()
            cnt = reconcile_provenance(doc)
            md = render_markdown(doc, args.profile)
            if do_write:
                atomic_write_text(
                    args.json_path, json.dumps(doc, indent=2, ensure_ascii=False) + "\n"
                )
                atomic_write_text(args.md_path, md)
                print(f"Reconciled {cnt} commit SHA provenance pointer(s) via Change-Id trailers.")
            else:
                print(f"Dry-run: would update {cnt} commit SHA provenance pointer(s).")
        return 0

    if args.compact:
        with sidecar_lock(args.json_path):
            doc = load_doc()
            frags = sorted(args.fragments_dir.glob("*.json")) if args.fragments_dir.exists() else []
            if not frags:
                print("No changelog.d/*.json fragments to compact.")
                return 0
            for fp in frags:
                doc["unreleased"]["entries"] = upsert_entries(
                    doc["unreleased"]["entries"], load_strict_json(fp).get("entries", [])
                )
            md = render_markdown(doc, args.profile)
            if do_write:
                atomic_write_text(
                    args.json_path, json.dumps(doc, indent=2, ensure_ascii=False) + "\n"
                )
                atomic_write_text(args.md_path, md)
                for fp in frags:
                    fp.unlink()
                print(
                    f"Compacted {len(frags)} fragment(s) into {args.json_path} and rendered {args.md_path}."
                )
            else:
                print(md)
        return 0

    if args.release:
        with sidecar_lock(args.json_path):
            doc = load_doc()
            ver = (
                suggest_bump(doc, args.fragments_dir)[0] if args.release == "auto" else args.release
            )
            if doc["releases"] and semver_tuple(ver) <= semver_tuple(doc["releases"][0]["version"]):
                print(
                    f"ERROR: target version {ver} must be newer than {doc['releases'][0]['version']}.",
                    file=sys.stderr,
                )
                return 1
            frags = sorted(args.fragments_dir.glob("*.json")) if args.fragments_dir.exists() else []
            entries = list(doc["unreleased"]["entries"])
            for fp in frags:
                entries = upsert_entries(entries, load_strict_json(fp).get("entries", []))
            if not entries:
                print("ERROR: no unreleased entries or fragments to release.", file=sys.stderr)
                return 1
            repo_url = doc["project"].get("repository_url")
            tp = doc["project"].get("tag_prefix", "v")
            compare_url = (
                f"{repo_url}/compare/{tp}{doc['releases'][0]['version']}...{tp}{ver}"
                if (repo_url and doc["releases"])
                else (f"{repo_url}/releases/tag/{tp}{ver}" if repo_url else None)
            )
            rel_obj: dict[str, Any] = {
                "version": ver,
                "date": args.date,
                "yanked": False,
                "entries": entries,
            }
            if args.summary:
                rel_obj["summary"] = args.summary
            if compare_url:
                rel_obj["compare_url"] = compare_url
            doc["releases"].insert(0, rel_obj)
            doc["unreleased"]["entries"] = []
            reconcile_provenance(doc)
            md = render_markdown(doc, args.profile)
            if do_write:
                atomic_write_text(
                    args.json_path, json.dumps(doc, indent=2, ensure_ascii=False) + "\n"
                )
                atomic_write_text(args.md_path, md)
                for fp in frags:
                    fp.unlink()
                print(
                    f"Compiled release [{ver}] - {args.date} into {args.json_path} and {args.md_path} (consumed {len(frags)} fragments)."
                )
            else:
                print(md)
        return 0

    handoff_doc = verify_handoff(args.from_handoff) if args.from_handoff else None
    entries = (
        handoff_doc["entries"]
        if handoff_doc
        else (extract_from_git(args.from_git) if args.from_git else [])
    )
    if not entries:
        print("No entries to process.")
        return 0

    resolved_mode, mode_reason = (
        detect_solo_mode(repo_root) if args.mode == "auto" else (args.mode, "explicit")
    )
    if resolved_mode == "fragment":
        cid = handoff_doc["change_id"] if handoff_doc else entries[0]["provenance"]["change_id"]
        raw_slug = (
            args.slug
            if args.slug != "update"
            else (handoff_doc.get("commit_scope") if handoff_doc else "change") or "change"
        )
        safe_slug = re.sub(r"[^a-z0-9-]+", "-", raw_slug.lower()).strip("-") or "change"
        frag_id = f"{dt.date.today().strftime('%Y%m%d')}-{cid.removeprefix('chg_')[:8]}-{safe_slug}"
        frag_path = args.fragments_dir / f"{frag_id}.json"
        frag_payload = {
            "$schema": "../.agents/skills/maintaining-metrics-changelog/schemas/fragment.schema.json",
            "schema_version": "1.0.0",
            "fragment_id": frag_id,
            "change_id": cid,
            "branch": git_out(["git", "branch", "--show-current"]) or None,
            "created_at": dt.datetime.now(dt.UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "perf_evidence_sha256": handoff_doc.get("perf_evidence_sha256")
            if handoff_doc
            else None,
            "entries": entries,
        }
        rendered_frag = json.dumps(frag_payload, indent=2, ensure_ascii=False) + "\n"
        if do_write:
            atomic_write_text(frag_path, rendered_frag)
            print(f"Wrote lock-free fragment {frag_path} (mode=fragment: {mode_reason}).")
        else:
            print(f"Fragment preview ({frag_path}, mode=fragment: {mode_reason}):\n{rendered_frag}")
        sync_ref, ready_paths = str(frag_path), [str(frag_path)]
    else:
        with sidecar_lock(args.json_path):
            doc = load_doc()
            doc["unreleased"]["entries"] = upsert_entries(doc["unreleased"]["entries"], entries)
            md = render_markdown(doc, args.profile)
            if do_write:
                atomic_write_text(
                    args.json_path, json.dumps(doc, indent=2, ensure_ascii=False) + "\n"
                )
                atomic_write_text(args.md_path, md)
                print(
                    f"Updated {args.json_path} and rendered {args.md_path} (mode=direct: {mode_reason})."
                )
            else:
                print(f"Direct preview (mode=direct: {mode_reason}):\n{md}")
        sync_ref, ready_paths = (
            f"{args.json_path}#unreleased -> {args.md_path}",
            [str(args.json_path), str(args.md_path)],
        )

    if args.emit_receipt:
        receipt = {
            "schema_version": 1,
            "producer": "maintaining-metrics-changelog",
            "created_at": dt.datetime.now(dt.UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "change_id": handoff_doc["change_id"]
            if handoff_doc
            else entries[0]["provenance"]["change_id"],
            "handoff_sha256": handoff_doc.get("handoff_sha256") if handoff_doc else None,
            "perf_evidence_sha256": handoff_doc.get("perf_evidence_sha256")
            if handoff_doc
            else None,
            "mode": resolved_mode,
            "mode_reason": mode_reason,
            "profile": args.profile or "fci",
            "entry_count": len(entries),
            "synced_sections": sorted({e["section"] for e in entries}),
            "changelog_sync_ref": sync_ref,
            "ready_to_stage_paths": ready_paths,
            "persisted": do_write,
        }
        atomic_write_text(
            args.emit_receipt, json.dumps(receipt, indent=2, ensure_ascii=False) + "\n"
        )
        print(f"Sync receipt emitted to {args.emit_receipt} ({sync_ref}).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
