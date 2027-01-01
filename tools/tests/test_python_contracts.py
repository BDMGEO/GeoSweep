"""Exercise signature, exception, and attribute checks without importing test fixtures."""

from pathlib import Path
import sys
import unittest

CHECKS_DIR = Path(__file__).resolve().parents[1] / "checks"
if str(CHECKS_DIR) not in sys.path:
    sys.path.insert(0, str(CHECKS_DIR))

from check_python_contracts import check_source  # noqa: E402 - support standalone discovery


class PythonContractTests(unittest.TestCase):
    """Check NumPy documentation against Python syntax trees."""

    def test_missing_and_obsolete_fields(self) -> None:
        """Report stale parameter names, missing output, and qualified exceptions."""
        issues = check_source('''
def parse(raw: bytes, *, mode: str) -> int:
    """Parse a record.

    Parameters
    ----------
    data : bytes
        Original bytes.
    """
    raise struct.error("invalid record")
''')
        self.assertEqual(
            issues,
            [
                "2: parse: missing parameter mode",
                "2: parse: missing parameter raw",
                "2: parse: obsolete parameter data",
                "2: parse: missing Returns section",
                "2: parse: missing raised exception struct.error",
            ],
        )

    def test_generator_and_nested_callable(self) -> None:
        """Accept variadic parameters and avoid attributing an inner raise to the caller."""
        source = '''
def pairs(*args: int, **kwargs: int) -> Iterator[int]:
    """Yield values in argument order.

    Parameters
    ----------
    *args : int
        Positional values.
    **kwargs : int
        Named values.

    Yields
    ------
    int
        One integer per argument.
    """
    def inner():
        raise RuntimeError
    yield from args
    yield from kwargs.values()
'''
        self.assertEqual(check_source(source), [])
        self.assertIn("missing Yields section", check_source(source.replace("Yields", "Output"))[0])

    def test_constructor_attributes_and_placeholders(self) -> None:
        """Require public instance attributes and reject a placeholder summary."""
        issues = check_source('''
class Item:
    def __init__(self) -> None:
        """Process data."""
        self.count = 0
        self._state = {}
''')
        self.assertEqual(
            issues,
            [
                "3: Item.__init__: replace placeholder documentation",
                "5: Item: missing attribute count",
            ],
        )
