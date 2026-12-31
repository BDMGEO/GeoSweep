"""Check RELRO page alignment behavior used by the ELF verifier."""

from pathlib import Path
import sys
import unittest

CHECKS_DIR = Path(__file__).resolve().parent.parent / "checks"
if str(CHECKS_DIR) not in sys.path:
    sys.path.insert(0, str(CHECKS_DIR))

from verify_16kb_elf_alignment import relro_page_safe  # noqa: E402


class RelroPageTest(unittest.TestCase):
    """Check whether RELRO segments end on safe page boundaries."""

    def test_isolated_tail_with_linker_padding(self) -> None:
        """Verify isolated tail with linker padding."""
        load = dict(vaddr=0x51C0, memsz=0x268, align=0x4000)
        relro = dict(vaddr=0x51C0, memsz=0xE40)
        other = dict(vaddr=0x9428, memsz=1, align=0x4000)
        self.assertTrue(relro_page_safe(relro, [load, other]))
        self.assertFalse(relro_page_safe(relro, [load, dict(other, vaddr=0x7000)]))
        self.assertFalse(relro_page_safe(relro, [dict(load, memsz=0xE41)]))
        self.assertFalse(relro_page_safe(dict(relro, memsz=0x1E40), [load]))

    def test_exact_tail_and_aligned_boundary(self) -> None:
        """Verify exact tail and aligned boundary."""
        load = dict(vaddr=0x4000, memsz=0x5000, align=0x4000)
        self.assertTrue(relro_page_safe(dict(vaddr=0x4000, memsz=0x5000), [load]))
        self.assertTrue(relro_page_safe(dict(vaddr=0x4000, memsz=0x4000), [load]))
        self.assertFalse(relro_page_safe(dict(vaddr=0x4000, memsz=0x3000), [load]))
