#!/usr/bin/env python3
"""Verify 16 KB (0x4000) ELF64 segment alignment for native libraries in .aab or .apk archives."""

from __future__ import annotations

import pathlib
import struct
import sys
import zipfile

ELF_MAGIC = b"\x7fELF"
ELFCLASS64 = 2
ELFDATA2LSB = 1
ELFDATA2MSB = 2

PT_LOAD = 1
PT_GNU_RELRO = 0x6474E552
MIN_PAGE_ALIGN = 0x4000  # 16384 bytes (16 KB)

TARGET_ABIS = {"arm64-v8a", "x86_64"}


def is_target_so(entry_name: str) -> bool:
    if not entry_name.endswith(".so"):
        return False
    parts = pathlib.PurePosixPath(entry_name).parts
    # APK: lib/<abi>/<name>.so
    if len(parts) >= 3 and parts[0] == "lib" and parts[1] in TARGET_ABIS:
        return True
    # AAB: base/lib/<abi>/<name>.so or <feature>/lib/<abi>/<name>.so
    if len(parts) >= 4 and parts[1] == "lib" and parts[2] in TARGET_ABIS:
        return True
    return False


def parse_elf64_segments(data: bytes, entry_name: str) -> tuple[list[tuple[str, int, int]], list[str]]:
    errors: list[str] = []
    segments: list[tuple[str, int, int]] = []

    if len(data) < 64 or data[:4] != ELF_MAGIC:
        return segments, [f"{entry_name}: not a valid ELF binary"]

    ei_class = data[4]
    ei_data = data[5]
    if ei_class != ELFCLASS64:
        return segments, [f"{entry_name}: expected ELFCLASS64 (2), got {ei_class}"]

    if ei_data == ELFDATA2LSB:
        endian = "<"
    elif ei_data == ELFDATA2MSB:
        endian = ">"
    else:
        return segments, [f"{entry_name}: unknown ELF data encoding {ei_data}"]

    # Elf64_Ehdr fields from offset 16:
    # e_type(H), e_machine(H), e_version(I), e_entry(Q), e_phoff(Q), e_shoff(Q),
    # e_flags(I), e_ehsize(H), e_phentsize(H), e_phnum(H), e_shentsize(H), e_shnum(H), e_shstrndx(H)
    ehdr_fmt = f"{endian}HHIQQQIHHHHHH"
    ehdr_fields = struct.unpack_from(ehdr_fmt, data, 16)
    e_phoff = ehdr_fields[4]
    e_phentsize = ehdr_fields[8]
    e_phnum = ehdr_fields[9]

    if e_phoff == 0 or e_phnum == 0:
        return segments, [f"{entry_name}: ELF has no program headers"]
    if e_phentsize < 56:
        return segments, [f"{entry_name}: unexpected Elf64_Phdr size {e_phentsize}"]

    phdr_fmt = f"{endian}IIQQQQQQ"
    for idx in range(e_phnum):
        offset = e_phoff + idx * e_phentsize
        if offset + 56 > len(data):
            errors.append(f"{entry_name}: truncated program header #{idx}")
            break
        p_type, _p_flags, _p_offset, _p_vaddr, _p_paddr, _p_filesz, _p_memsz, p_align = (
            struct.unpack_from(phdr_fmt, data, offset)
        )
        if p_type == PT_LOAD:
            segments.append(("PT_LOAD", idx, p_align))
        elif p_type == PT_GNU_RELRO:
            segments.append(("PT_GNU_RELRO", idx, p_align))

    return segments, errors


def verify_archive(archive_path: pathlib.Path) -> int:
    if not archive_path.is_file():
        print(f"ERROR: Archive not found: {archive_path}", file=sys.stderr)
        return 2

    if not zipfile.is_zipfile(archive_path):
        print(f"ERROR: Not a valid .aab/.apk zip archive: {archive_path}", file=sys.stderr)
        return 2

    failures: list[str] = []
    checked_count = 0

    with zipfile.ZipFile(archive_path, "r") as zf:
        so_entries = sorted(name for name in zf.namelist() if is_target_so(name))
        if not so_entries:
            print(
                f"ERROR: No 64-bit native libraries found under lib/(arm64-v8a|x86_64) in {archive_path}",
                file=sys.stderr,
            )
            return 1

        print(f"Inspecting {len(so_entries)} 64-bit ELF shared object(s) in {archive_path}:")
        for entry in so_entries:
            checked_count += 1
            data = zf.read(entry)
            segments, parse_errors = parse_elf64_segments(data, entry)
            if parse_errors:
                for err in parse_errors:
                    print(f"  FAIL {err}")
                    failures.append(err)
                continue

            pt_load_segments = [s for s in segments if s[0] == "PT_LOAD"]
            if not pt_load_segments:
                msg = f"{entry}: no PT_LOAD segments found"
                print(f"  FAIL {msg}")
                failures.append(msg)
                continue

            print(f"  {entry}:")
            for seg_name, idx, p_align in segments:
                aligned = p_align >= MIN_PAGE_ALIGN
                if seg_name == "PT_LOAD":
                    status = "PASS" if aligned else "FAIL"
                    print(
                        f"    [{status}] {seg_name}[{idx}] p_align=0x{p_align:x} ({p_align} bytes)"
                    )
                    if not aligned:
                        failures.append(
                            f"{entry} {seg_name}[{idx}] p_align=0x{p_align:x} < 0x{MIN_PAGE_ALIGN:x}"
                        )
                else:
                    # PT_GNU_RELRO is informational; PT_LOAD is the mandatory 16 KB requirement.
                    status = "PASS" if aligned else "WARN (non-mandatory < 16 KB)"
                    print(
                        f"    [{status}] {seg_name}[{idx}] p_align=0x{p_align:x} ({p_align} bytes)"
                    )

    if failures:
        print(
            f"\nFAILED: {len(failures)} mandatory PT_LOAD 16 KB alignment issue(s) across {checked_count} library(ies).",
            file=sys.stderr,
        )
        return 1

    print(
        f"\nPASSED: All {checked_count} 64-bit native library(ies) satisfy mandatory PT_LOAD p_align >= 0x{MIN_PAGE_ALIGN:x} (16384)."
    )
    return 0


def main(argv: list[str]) -> int:
    if len(argv) != 2 or argv[1] in ("-h", "--help"):
        print("Usage: verify_16kb_elf_alignment.py <path-to-app.aab|app.apk>", file=sys.stderr)
        return 0 if (len(argv) == 2 and argv[1] in ("-h", "--help")) else 2
    return verify_archive(pathlib.Path(argv[1]))


if __name__ == "__main__":
    sys.exit(main(sys.argv))
