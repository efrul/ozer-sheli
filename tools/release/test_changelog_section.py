"""Unit tests for changelog_section.py. Run: python3 -m unittest discover -s tools/release"""

from __future__ import annotations

import contextlib
import io
import tempfile
import unittest
from pathlib import Path

import changelog_section as cs

CHANGELOG = """\
# יומן שינויים

כל שינוי משמעותי מתועד כאן.

## [Unreleased]

### נוסף
- משהו שעוד לא שוחרר.

## [0.1.0-alpha.2] - 2026-12-27

### תוקן
- התזכורת מגיעה בזמן.

```text
## not a heading inside code
```

## [0.1.0-alpha.1] - 2026-12-20

### נוסף
- גרסה ראשונה.

[Unreleased]: https://github.com/efrul/ozer-sheli/compare/v0.1.0-alpha.2...HEAD
[0.1.0-alpha.2]: https://github.com/efrul/ozer-sheli/compare/v0.1.0-alpha.1...v0.1.0-alpha.2
"""


class FindSectionTest(unittest.TestCase):
    def test_middle_section_keeps_code_blocks(self) -> None:
        self.assertEqual(
            cs.find_section(CHANGELOG, "0.1.0-alpha.2"),
            "### תוקן\n- התזכורת מגיעה בזמן.\n\n```text\n## not a heading inside code\n```",
        )

    def test_last_section_drops_link_definitions(self) -> None:
        self.assertEqual(cs.find_section(CHANGELOG, "v0.1.0-alpha.1"), "### נוסף\n- גרסה ראשונה.")

    def test_unreleased_and_missing(self) -> None:
        self.assertEqual(cs.find_section(CHANGELOG, "unreleased"), "### נוסף\n- משהו שעוד לא שוחרר.")
        self.assertIsNone(cs.find_section(CHANGELOG, "0.2.0"))
        self.assertIsNone(cs.find_section(CHANGELOG, "0.1.0"))  # no prefix matching

    def test_heading_without_brackets(self) -> None:
        self.assertEqual(cs.find_section("## 1.0.0 - 2027-06-01\n\n- יציב\n", "1.0.0"), "- יציב")


class MainTest(unittest.TestCase):
    def run_main(self, *args: str) -> tuple[int, str, str]:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "CHANGELOG.md"
            path.write_text(CHANGELOG, encoding="utf-8")
            out, err = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                status = cs.main([*args, "--file", str(path)])
            return status, out.getvalue(), err.getvalue()

    def test_found(self) -> None:
        self.assertEqual(self.run_main("0.1.0-alpha.1")[:2], (0, "### נוסף\n- גרסה ראשונה.\n"))

    def test_missing(self) -> None:
        status, out, err = self.run_main("0.3.0")
        self.assertEqual((status, out), (1, ""))
        self.assertIn("no '## [0.3.0]' section", err)
        self.assertEqual(self.run_main("0.3.0", "--allow-missing")[:2], (0, ""))


if __name__ == "__main__":
    unittest.main()
