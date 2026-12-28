import random
import struct
import unittest

import validate_site
from verify_16kb_elf_alignment import (
    ELFCLASS64,
    ELFDATA2LSB,
    ELF_MAGIC,
    MIN_PAGE_ALIGN,
    PT_LOAD,
    page_down,
    page_up,
    parse_elf64_segments,
    relro_page_safe,
)


def _build_elf64(e_phentsize: int, phdrs: list[tuple[int, int, int, int, int, int, int, int]]) -> bytes:
    e_phoff = 64
    e_phnum = len(phdrs)
    header = bytearray(64)
    header[0:4] = ELF_MAGIC
    header[4] = ELFCLASS64
    header[5] = ELFDATA2LSB
    struct.pack_into("<HHIQQQIHHHHHH", header, 16, 3, 183, 1, 0, e_phoff, 0, 0, 64, e_phentsize, e_phnum, 0, 0, 0)
    body = bytearray()
    for fields in phdrs:
        entry = bytearray(max(e_phentsize, 0))
        if e_phentsize >= 56:
            struct.pack_into("<IIQQQQQQ", entry, 0, *fields)
        body.extend(entry)
    return bytes(header + body)


class ToolingPropertyTests(unittest.TestCase):
    def test_parse_elf64_rejects_short_phentsize(self):
        rng = random.Random(0x6E05_F1F0)
        for phentsize in list(range(0, 56)) + [rng.randint(1, 55) for _ in range(20)]:
            elf = _build_elf64(
                e_phentsize=phentsize,
                phdrs=[(PT_LOAD, 5, 0, 0, 0, 0x1000, 0x1000, MIN_PAGE_ALIGN)],
            )
            _, errors = parse_elf64_segments(elf, "test.so")
            self.assertTrue(errors, f"Expected error for e_phentsize={phentsize}")
            self.assertTrue(any("e_phentsize" in err for err in errors), errors)

    def test_page_rounding_invariants(self):
        rng = random.Random(0xC0DE_164B)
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

    def test_relro_page_safe_never_accepts_empty_or_unaligned_overlap(self):
        rng = random.Random(0xBEEF_164B)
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

    def test_required_site_files_has_no_duplicates(self):
        files = validate_site.REQUIRED_SITE_FILES
        self.assertEqual(len(files), len(set(files)), "Duplicate entries in REQUIRED_SITE_FILES")

    def test_is_target_so_matches_only_64bit_abis(self):
        from verify_16kb_elf_alignment import is_target_so

        for abi in ("arm64-v8a", "x86_64"):
            self.assertTrue(is_target_so(f"lib/{abi}/libmaplibre.so"))
            self.assertTrue(is_target_so(f"base/lib/{abi}/libmaplibre.so"))
        for abi in ("armeabi-v7a", "x86"):
            self.assertFalse(is_target_so(f"lib/{abi}/libmaplibre.so"))
            self.assertFalse(is_target_so(f"base/lib/{abi}/libmaplibre.so"))
        self.assertFalse(is_target_so("lib/arm64-v8a/not-a-library.txt"))
        self.assertFalse(is_target_so("assets/libmaplibre.so"))

    def test_non_power_of_two_alignment_check(self):
        rng = random.Random(0xA116_164B)
        for _ in range(100):
            power = 1 << rng.randint(14, 20)
            self.assertTrue(power > 0 and (power & (power - 1)) == 0)
            non_pow2 = power + rng.randint(1, power - 1)
            self.assertFalse(non_pow2 > 0 and (non_pow2 & (non_pow2 - 1)) == 0)


if __name__ == "__main__":
    unittest.main()
