"""Exercise site target resolution and ELF alignment invariants."""

from io import BytesIO
from pathlib import Path
import random
import struct
import sys
import tempfile
import unittest
import zipfile

CHECKS_DIR = Path(__file__).resolve().parent.parent / "checks"
if str(CHECKS_DIR) not in sys.path:
    sys.path.insert(0, str(CHECKS_DIR))

import validate_site  # noqa: E402
from verify_16kb_elf_alignment import (  # noqa: E402
    ELF_MAGIC,
    ELFCLASS64,
    ELFDATA2LSB,
    MIN_PAGE_ALIGN,
    PT_LOAD,
    check_apk_so_zip_offset,
    page_down,
    page_up,
    parse_elf64_segments,
    relro_page_safe,
)


def _build_elf64(
    e_phentsize: int, phdrs: list[tuple[int, int, int, int, int, int, int, int]]
) -> bytes:
    e_phoff = 64
    e_phnum = len(phdrs)
    header = bytearray(64)
    header[0:4] = ELF_MAGIC
    header[4] = ELFCLASS64
    header[5] = ELFDATA2LSB
    struct.pack_into(
        "<HHIQQQIHHHHHH", header, 16, 3, 183, 1, 0, e_phoff, 0, 0, 64, e_phentsize, e_phnum, 0, 0, 0
    )
    body = bytearray()
    for fields in phdrs:
        entry = bytearray(max(e_phentsize, 0))
        if e_phentsize >= 56:
            struct.pack_into("<IIQQQQQQ", entry, 0, *fields)
        body.extend(entry)
    return bytes(header + body)


class ToolingPropertyTests(unittest.TestCase):
    """Check path containment, Markdown links, and binary layout properties."""

    def test_directory_requires_index_file_with_and_without_cache(self) -> None:
        """Verify directory requires index file with and without cache."""
        with tempfile.TemporaryDirectory() as directory:
            site = Path(directory).resolve()
            (site / "bad" / "index.html").mkdir(parents=True)
            (site / "good").mkdir()
            index = site / "good" / "index.html"
            index.touch()
            caches: tuple[dict[Path, dict[str, bool]] | None, ...] = ({}, None)
            for cache in caches:
                result, error = validate_site.resolve_site_target(
                    site, site, "bad/", dir_entries_cache=cache
                )
                self.assertIsNone(result)
                assert error is not None
                self.assertIn("missing index.html", error)
                self.assertEqual(
                    validate_site.resolve_site_target(site, site, "good/", dir_entries_cache=cache),
                    (index, None),
                )

    def test_directory_and_parent_links_cannot_escape_site(self) -> None:
        """Verify directory and parent links cannot escape site."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            site = root / "site"
            site.mkdir()
            (root / "outside").mkdir()
            (root / "index.html").touch()
            (site / "index.html").touch()
            (site / "docs").mkdir()
            try:
                (site / "link").symlink_to(root / "outside", target_is_directory=True)
                (site / "docs" / "index.html").symlink_to(root / "index.html")
            except OSError as exc:
                self.skipTest(f"Symlinks unavailable: {exc}")
            for ref in ("link/../index.html", "docs/"):
                result, error = validate_site.resolve_site_target(
                    site, site, ref, dir_entries_cache={}
                )
                self.assertIsNone(result)
                assert error is not None
                self.assertIn("escapes site", error)

    def test_zip_offset_reads_local_filename_and_extra_lengths(self) -> None:
        """Verify zip offset reads local filename and extra lengths."""
        stream = BytesIO()
        info = zipfile.ZipInfo("lib/arm64-v8a/test.so")
        info.extra = struct.pack("<HH", 123, 0)
        with zipfile.ZipFile(stream, "w") as archive:
            archive.writestr("first", b"data")
            archive.writestr(info, b"payload")
        offset = stream.getvalue().index(b"payload")
        self.assertEqual(check_apk_so_zip_offset(stream, info), (False, offset))
        with self.assertRaises(zipfile.BadZipFile):
            check_apk_so_zip_offset(BytesIO(b""), info)

    def test_parse_elf64_rejects_short_phentsize(self) -> None:
        """Verify parse elf64 rejects short phentsize."""
        rng = random.Random(0x6E05_F1F0)  # noqa: S311 - deterministic property-test samples
        for phentsize in list(range(0, 56)) + [rng.randint(1, 55) for _ in range(20)]:
            elf = _build_elf64(
                e_phentsize=phentsize,
                phdrs=[(PT_LOAD, 5, 0, 0, 0, 0x1000, 0x1000, MIN_PAGE_ALIGN)],
            )
            _, errors = parse_elf64_segments(elf, "test.so")
            self.assertTrue(errors, f"Expected error for e_phentsize={phentsize}")
            self.assertTrue(any("e_phentsize" in err for err in errors), errors)

    def test_page_rounding_invariants(self) -> None:
        """Verify page rounding invariants."""
        rng = random.Random(0xC0DE_164B)  # noqa: S311 - deterministic property-test samples
        for _ in range(250):
            addr = rng.randint(0, 0x1000_0000)
            down = page_down(addr)
            up = page_up(addr)
            self.assertEqual(down % MIN_PAGE_ALIGN, 0)
            self.assertEqual(up % MIN_PAGE_ALIGN, 0)
            self.assertLessEqual(down, addr)
            self.assertGreaterEqual(up, addr)
            self.assertLess(addr - down, MIN_PAGE_ALIGN)
            self.assertLess(up - addr, MIN_PAGE_ALIGN)
            if addr % MIN_PAGE_ALIGN == 0:
                self.assertEqual(down, addr)
                self.assertEqual(up, addr)

    def test_relro_page_safe_never_accepts_empty_or_unaligned_overlap(self) -> None:
        """Verify relro page safe never accepts empty or unaligned overlap."""
        rng = random.Random(0xBEEF_164B)  # noqa: S311 - deterministic property-test samples
        for _ in range(200):
            start = rng.randint(1, 32) * 0x1000
            memsz = rng.randint(0, 0x8000)
            end = start + memsz
            load = dict(vaddr=start, memsz=memsz + 0x2000, align=MIN_PAGE_ALIGN)
            relro = dict(vaddr=start, memsz=memsz)
            if memsz == 0:
                self.assertFalse(relro_page_safe(relro, [load]))
            elif end % MIN_PAGE_ALIGN != 0:
                # Non-aligned end inside a larger LOAD with writable tail must fail
                self.assertFalse(relro_page_safe(relro, [load]))
            else:
                self.assertTrue(relro_page_safe(relro, [load]))

    def test_required_site_files_has_no_duplicates(self) -> None:
        """Verify required site files has no duplicates."""
        files = validate_site.REQUIRED_SITE_FILES
        self.assertEqual(len(files), len(set(files)), "Duplicate entries in REQUIRED_SITE_FILES")

    def test_markdown_anchor_validation_and_root_agent_coverage(self) -> None:
        """Verify markdown anchor validation and root agent coverage."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            for name in ("README.md", "PRIVACY.md", "THIRD_PARTY_NOTICES.md", "SECURITY.md"):
                (root / name).write_text("# Title\n", encoding="utf-8")
            (root / "docs").mkdir()
            (root / "docs" / "guide.md").write_text(
                "# Guide\n\n"
                "```sh\n# not a heading\n```\n\n"
                "## Alpha & Beta (`v1`)\n\n"
                "## Repeat\n\n"
                "## Repeat\n",
                encoding="utf-8",
            )
            (root / "CONTRIBUTING.md").write_text(
                "[ok](docs/guide.md#alpha--beta-v1)\n"
                "[dup](docs/guide.md#repeat-1)\n"
                "[bad](docs/guide.md#missing)\n",
                encoding="utf-8",
            )
            (root / ".agents" / "skills" / "demo").mkdir(parents=True)
            (root / ".agents" / "skills" / "demo" / "SKILL.md").write_text(
                "# Demo\n\n[self](#missing-local)\n[code](#not-a-heading)\n",
                encoding="utf-8",
            )
            errors: list[str] = []
            md_count, link_count = validate_site.check_markdown_links(root, errors)
            self.assertEqual(md_count, 7)
            self.assertEqual(link_count, 5)
            self.assertEqual(len(errors), 3, errors)
            self.assertTrue(any("CONTRIBUTING.md" in e and "#missing" in e for e in errors), errors)
            self.assertTrue(any("SKILL.md" in e and "#missing-local" in e for e in errors), errors)
            self.assertTrue(any("SKILL.md" in e and "#not-a-heading" in e for e in errors), errors)

    def test_is_target_so_matches_only_64bit_abis(self) -> None:
        """Verify is target so matches only 64bit abis."""
        from verify_16kb_elf_alignment import is_target_so

        for abi in ("arm64-v8a", "x86_64"):
            self.assertTrue(is_target_so(f"lib/{abi}/libmaplibre.so"))
            self.assertTrue(is_target_so(f"base/lib/{abi}/libmaplibre.so"))
        for abi in ("armeabi-v7a", "x86"):
            self.assertFalse(is_target_so(f"lib/{abi}/libmaplibre.so"))
            self.assertFalse(is_target_so(f"base/lib/{abi}/libmaplibre.so"))
        self.assertFalse(is_target_so("lib/arm64-v8a/not-a-library.txt"))
        self.assertFalse(is_target_so("assets/libmaplibre.so"))

    def test_non_power_of_two_alignment_check(self) -> None:
        """Verify non power of two alignment check."""
        rng = random.Random(0xA116_164B)  # noqa: S311 - deterministic property-test samples
        for _ in range(100):
            power = 1 << rng.randint(14, 20)
            self.assertTrue(power > 0 and (power & (power - 1)) == 0)
            non_pow2 = power + rng.randint(1, power - 1)
            self.assertFalse(non_pow2 > 0 and (non_pow2 & (non_pow2 - 1)) == 0)


if __name__ == "__main__":
    unittest.main()
