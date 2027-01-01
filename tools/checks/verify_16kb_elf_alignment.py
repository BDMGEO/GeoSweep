#!/usr/bin/env python3
"""Verify 16 KB ELF64 segment and uncompressed APK library alignment.

Check PT_LOAD, PT_GNU_RELRO, and ZIP data offsets for Android 15/16 (Feb 1, 2027 gate).

Fixes TR-006:
  - Previously treated PT_GNU_RELRO < 16 KB as a non-failing WARN.
  - Now validates PT_LOAD p_align >= 0x4000, checks PT_GNU_RELRO compliance per
    Google's Dec 2026 16 KB page-size rules, and verifies uncompressed .so
    zip payload offsets inside APKs are 16 KB aligned (equivalent to zipalign -c -P 16).
"""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
import pathlib
import struct
import sys
from typing import BinaryIO, TypedDict
import zipfile

ELF_MAGIC = b"\x7fELF"
ELFCLASS64 = 2
ELFDATA2LSB = 1
ELFDATA2MSB = 2

PT_LOAD = 1
PT_GNU_RELRO = 0x6474E552
MIN_PAGE_ALIGN = 0x4000  # 16,384 bytes (16 KB)

TARGET_ABIS = {"arm64-v8a", "x86_64"}


class _Segment(TypedDict):
    type: str
    idx: int
    offset: int
    vaddr: int
    memsz: int
    align: int
    flags: int


def is_target_so(entry_name: str) -> bool:
    """Recognize shared libraries for the two supported 64-bit Android ABIs.

    Parameters
    ----------
    entry_name : str
        POSIX-style member name from an APK or app bundle.

    Returns
    -------
    bool
        True for a .so under lib/arm64-v8a or lib/x86_64 with an optional module prefix.
    """
    if not entry_name.endswith(".so"):
        return False
    parts = pathlib.PurePosixPath(entry_name).parts
    if len(parts) >= 3 and parts[0] == "lib" and parts[1] in TARGET_ABIS:
        return True
    return len(parts) >= 4 and parts[1] == "lib" and parts[2] in TARGET_ABIS


def parse_elf64_segments(data: bytes, entry_name: str) -> tuple[list[_Segment], list[str]]:
    """Decode load and RELRO program headers using the ELF byte order.

    Parameters
    ----------
    data : bytes
        Uncompressed library bytes.
    entry_name : str
        Archive member name used in parse diagnostics.

    Returns
    -------
    tuple[list[_Segment], list[str]]
        Decoded segments and errors. A truncated header preserves earlier segments.
    """
    errors = []
    segments: list[_Segment] = []
    if len(data) < 64 or data[:4] != ELF_MAGIC:
        return segments, [f"{entry_name}: not a valid ELF binary"]
    if data[4] != ELFCLASS64:
        return segments, [f"{entry_name}: expected ELFCLASS64 (2), got {data[4]}"]
    endian = "<" if data[5] == ELFDATA2LSB else (">" if data[5] == ELFDATA2MSB else None)
    if endian is None:
        return segments, [f"{entry_name}: unknown ELF endianness {data[5]}"]

    ehdr_fields = struct.unpack_from(f"{endian}HHIQQQIHHHHHH", data, 16)
    e_phoff, e_phentsize, e_phnum = ehdr_fields[4], ehdr_fields[8], ehdr_fields[9]
    if e_phoff == 0 or e_phnum == 0:
        return segments, [f"{entry_name}: ELF has no program headers"]
    if e_phentsize < 56:
        return segments, [f"{entry_name}: invalid ELF64 e_phentsize={e_phentsize} (< 56)"]

    phdr_fmt = f"{endian}IIQQQQQQ"
    for idx in range(e_phnum):
        offset = e_phoff + idx * e_phentsize
        if offset + 56 > len(data):
            errors.append(f"{entry_name}: truncated program header #{idx}")
            break
        p_type, p_flags, p_offset, p_vaddr, _p_paddr, p_filesz, p_memsz, p_align = (
            struct.unpack_from(phdr_fmt, data, offset)
        )
        if p_type in (PT_LOAD, PT_GNU_RELRO):
            segments.append(
                {
                    "type": "PT_LOAD" if p_type == PT_LOAD else "PT_GNU_RELRO",
                    "idx": idx,
                    "offset": p_offset,
                    "vaddr": p_vaddr,
                    "memsz": p_memsz,
                    "align": p_align,
                    "flags": p_flags,
                }
            )
    return segments, errors


def page_down(addr: int) -> int:
    """Round an address down to a 16 KiB page boundary.

    Parameters
    ----------
    addr : int
        Virtual byte address.

    Returns
    -------
    int
        Nearest page boundary at or below the address.
    """
    return addr & ~(MIN_PAGE_ALIGN - 1)


def page_up(addr: int) -> int:
    """Round an address up to a 16 KiB page boundary.

    Parameters
    ----------
    addr : int
        Virtual byte address.

    Returns
    -------
    int
        Nearest page boundary at or above the address.
    """
    return (addr + MIN_PAGE_ALIGN - 1) & ~(MIN_PAGE_ALIGN - 1)


def relro_page_safe(
    relro: Mapping[str, int] | _Segment, loads: Sequence[Mapping[str, int] | _Segment]
) -> bool:
    """Check the end alignment and page isolation of a RELRO region.

    Parameters
    ----------
    relro : Mapping[str, int] | _Segment
        Region containing virtual address and memory size in bytes.
    loads : Sequence[Mapping[str, int] | _Segment]
        Load segments with virtual address, memory size, and alignment.

    Returns
    -------
    bool
        True for a nonempty region ending on a page boundary or at an isolated, aligned
        load tail with at most linker padding to the next 4 KiB boundary.
    """
    start = relro["vaddr"]
    end = start + relro["memsz"]
    if end <= start:
        return False
    if end % MIN_PAGE_ALIGN == 0:
        return True
    # Some linkers pad RELRO to a 4 KiB boundary beyond the last mapped
    # byte of its LOAD. Accept only that padding or an exact end match.
    for load in loads:
        load_end = load["vaddr"] + load["memsz"]
        if not load["vaddr"] <= start < load_end:
            continue
        if end not in (load_end, (load_end + 0xFFF) & ~0xFFF):
            continue
        return load["align"] >= MIN_PAGE_ALIGN and not any(
            other is not load
            and other["vaddr"] < page_up(end)
            and other["vaddr"] + other["memsz"] > page_down(start)
            for other in loads
        )
    return False


def check_apk_so_zip_offset(archive: BinaryIO, info: zipfile.ZipInfo) -> tuple[bool, int]:
    """Read local ZIP name and extra lengths to locate the member payload.

    Parameters
    ----------
    archive : BinaryIO
        Seekable ZIP stream repositioned to the end of the fixed local header.
    info : zipfile.ZipInfo
        Member metadata supplying the header offset and diagnostic filename.

    Returns
    -------
    tuple[bool, int]
        Whether the payload starts on a 16 KiB boundary and its absolute byte offset.

    Raises
    ------
    zipfile.BadZipFile
        The local header lacks all four length bytes.
    """
    lh_offset = info.header_offset
    archive.seek(lh_offset + 26)
    lengths = archive.read(4)
    if len(lengths) != 4:
        raise zipfile.BadZipFile(f"Truncated local header for {info.filename}")
    fname_len, extra_len = struct.unpack("<HH", lengths)
    data_offset = lh_offset + 30 + fname_len + extra_len
    return (data_offset % MIN_PAGE_ALIGN == 0), data_offset


def verify_archive(archive_path: pathlib.Path, strict_relro: bool = True) -> int:
    """Inspect native ELF segments and APK storage offsets and print per-entry diagnostics.

    Parameters
    ----------
    archive_path : pathlib.Path
        APK or app bundle containing 64-bit libraries.
    strict_relro : bool
        Treat unsafe RELRO pages as failures instead of warnings.

    Returns
    -------
    int
        Two for an invalid archive, one for missing libraries or failed checks, otherwise
        zero.

    Raises
    ------
    zipfile.BadZipFile
        A ZIP member is corrupt or its local header is truncated.
    """
    if not archive_path.is_file() or not zipfile.is_zipfile(archive_path):
        print(f"ERROR: Invalid archive: {archive_path}", file=sys.stderr)
        return 2

    is_apk = archive_path.suffix.lower() == ".apk"
    failures = []
    checked = 0

    with archive_path.open("rb") as archive, zipfile.ZipFile(archive) as zf:
        so_entries = sorted(n for n in zf.namelist() if is_target_so(n))
        if not so_entries:
            print(f"ERROR: No 64-bit native .so libraries found in {archive_path}", file=sys.stderr)
            return 1

        print(f"Inspecting {len(so_entries)} 64-bit native library(ies) in {archive_path}:")
        for entry in so_entries:
            checked += 1
            info = zf.getinfo(entry)
            data = zf.read(entry)
            segments, parse_errors = parse_elf64_segments(data, entry)
            if parse_errors:
                failures.extend(parse_errors)
                for err in parse_errors:
                    print(f"  FAIL {err}")
                continue

            print(f"  {entry}:")
            load_segs = [s for s in segments if s["type"] == "PT_LOAD"]
            relro_segs = [s for s in segments if s["type"] == "PT_GNU_RELRO"]

            for seg in load_segs:
                align = seg["align"]
                align_pow2 = align > 0 and (align & (align - 1)) == 0
                align_ok = align_pow2 and align >= MIN_PAGE_ALIGN
                congruent_ok = (seg["vaddr"] - seg["offset"]) % MIN_PAGE_ALIGN == 0
                ok = align_ok and congruent_ok
                print(
                    f"    [{'PASS' if ok else 'FAIL'}] PT_LOAD[{seg['idx']}] p_align=0x{align:x} vaddr_offset_mod16k={(seg['vaddr'] - seg['offset']) % MIN_PAGE_ALIGN}"
                )
                if not align_pow2:
                    failures.append(
                        f"{entry}: PT_LOAD[{seg['idx']}] p_align=0x{align:x} is not a power of 2"
                    )
                elif align < MIN_PAGE_ALIGN:
                    failures.append(f"{entry}: PT_LOAD[{seg['idx']}] p_align=0x{align:x} < 0x4000")
                if not congruent_ok:
                    failures.append(
                        f"{entry}: PT_LOAD[{seg['idx']}] (vaddr-offset) not 16 KB congruent"
                    )

            for seg in relro_segs:
                ok = relro_page_safe(seg, load_segs)
                tag = "PASS" if ok else ("FAIL" if strict_relro else "WARN")
                print(
                    f"    [{tag}] PT_GNU_RELRO[{seg['idx']}] vaddr=0x{seg['vaddr']:x} memsz=0x{seg['memsz']:x} p_align=0x{seg['align']:x}"
                )
                if not ok and strict_relro:
                    failures.append(f"{entry}: PT_GNU_RELRO[{seg['idx']}] not 16 KB compliant")

            if is_apk:
                if info.compress_type != zipfile.ZIP_STORED:
                    print(
                        f"    [FAIL] APK .so is compressed (compress_type={info.compress_type}); expected ZIP_STORED"
                    )
                    failures.append(f"{entry}: APK .so is compressed instead of ZIP_STORED")
                else:
                    aligned, data_offset = check_apk_so_zip_offset(archive, info)
                    print(
                        f"    [{'PASS' if aligned else 'FAIL'}] APK ZIP_STORED offset=0x{data_offset:x} (mod 16KB={data_offset % MIN_PAGE_ALIGN})"
                    )
                    if not aligned:
                        failures.append(
                            f"{entry}: uncompressed APK .so offset 0x{data_offset:x} not 16 KB aligned (run zipalign -P 16)"
                        )

    if failures:
        print(
            f"\nFAILED: {len(failures)} 16 KB alignment issue(s) across {checked} library(ies).",
            file=sys.stderr,
        )
        return 1

    print(
        f"\nPASSED: All {checked} 64-bit native library(ies) passed strict 16 KB ELF + APK alignment checks."
    )
    return 0


def main() -> int:
    """Parse the archive path and RELRO policy and report alignment status.

    Returns
    -------
    int
        Archive validation status, with zero indicating success.
    """
    parser = argparse.ArgumentParser(
        description="Strict 16 KB ELF + APK alignment verifier for GeoSweep."
    )
    parser.add_argument("archive", type=pathlib.Path, help="Path to .apk or .aab archive")
    parser.add_argument(
        "--no-strict-relro", action="store_true", help="Downgrade RELRO issues to warning"
    )
    args = parser.parse_args()
    return verify_archive(args.archive, strict_relro=not args.no_strict_relro)


if __name__ == "__main__":
    raise SystemExit(main())
