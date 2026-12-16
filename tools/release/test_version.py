"""Unit tests for version.py. Run: python3 -m unittest discover -s tools/release"""

from __future__ import annotations

import contextlib
import io
import tempfile
import unittest
from pathlib import Path

import version as v


class VersionCodeTest(unittest.TestCase):
    def test_table_from_release_md(self) -> None:
        # docs/dev/release.md §1
        cases = {
            "0.1.0-alpha.3": 10003,
            "0.1.0-beta.2": 10032,
            "0.1.0-rc.1": 10061,
            "0.1.0": 10099,
            "0.1.1": 10199,
            "1.2.3": 1_020_399,
        }
        for text, code in cases.items():
            with self.subTest(text):
                self.assertEqual(v.parse_version(text).code, code)

    def test_ordering(self) -> None:
        ordered = ["0.1.0-alpha.1", "0.1.0-alpha.29", "0.1.0-beta.1", "0.1.0-beta.29", "0.1.0-rc.1",
                   "0.1.0-rc.38", "0.1.0", "0.1.1-alpha.1", "0.1.1", "0.2.0-alpha.1", "0.99.99", "1.0.0"]
        codes = [v.parse_version(t).code for t in ordered]
        self.assertEqual(codes, sorted(codes))
        self.assertEqual(len(set(codes)), len(codes))

    def test_facts(self) -> None:
        version = v.parse_version("0.2.0-beta.1")
        self.assertEqual(
            v.facts(version, "v0.2.0-beta.1"),
            {
                "tag": "v0.2.0-beta.1",
                "version": "0.2.0-beta.1",
                "base": "0.2.0",
                "suffix": "beta.1",
                "versionCode": "20031",
                "prerelease": "true",
                "channel": "beta",
            },
        )
        final = v.parse_version("0.2.0")
        self.assertEqual((final.suffix, final.prerelease, final.channel), ("", False, "stable"))

    def test_invalid_versions(self) -> None:
        for text in ["0.1", "0.1.0-alpha", "0.1.0-alpha.0", "0.1.0-alpha.30", "0.1.0-beta.30", "0.1.0-rc.39",
                     "0.1.0-gamma.1", "01.0.0", "0.100.0", "0.1.100", "2100.0.0", "0.1.0-alpha.1+build", ""]:
            with self.subTest(text), self.assertRaises(ValueError):
                v.parse_version(text)


class TagTest(unittest.TestCase):
    def test_tag_must_match_version_file(self) -> None:
        self.assertEqual(v.check_tag("v0.1.0-alpha.2", "0.1.0\n").code, 10002)
        self.assertEqual(v.check_tag("v0.1.0", "0.1.0").code, 10099)
        with self.assertRaisesRegex(ValueError, "does not match VERSION"):
            v.check_tag("v0.2.0-alpha.1", "0.1.0")

    def test_invalid_tags_and_version_files(self) -> None:
        with self.assertRaisesRegex(ValueError, "invalid tag"):
            v.check_tag("0.1.0", "0.1.0")
        with self.assertRaisesRegex(ValueError, "invalid tag"):
            v.check_tag("v0.1.0-preview.1", "0.1.0")
        with self.assertRaisesRegex(ValueError, "must not carry a suffix"):
            v.check_tag("v0.1.0-alpha.1", "0.1.0-alpha.1")

    def test_previous_tag(self) -> None:
        tags = ["v0.1.0-alpha.1", "v0.1.0-alpha.2", "v0.1.0", "v0.1.1", "v0.2.0-alpha.1", "channel-beta",
                "v0.2.0-beta.1", "v0.3.0-alpha.1", "not-a-tag"]
        self.assertEqual(v.previous_tag(v.parse_version("0.2.0-beta.1"), tags), "v0.2.0-alpha.1")
        self.assertEqual(v.previous_tag(v.parse_version("0.2.0-alpha.1"), tags), "v0.1.1")
        self.assertEqual(v.previous_tag(v.parse_version("0.2.0"), tags), "v0.1.1")  # finals compare to finals
        self.assertEqual(v.previous_tag(v.parse_version("0.1.0-alpha.1"), tags), None)


class MainTest(unittest.TestCase):
    def run_main(self, *args: str, version_file: str = "0.1.0\n") -> tuple[int, str, str]:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "VERSION"
            path.write_text(version_file, encoding="utf-8")
            tags = Path(tmp) / "tags.txt"
            tags.write_text("v0.0.9\nv0.1.0-alpha.1\n", encoding="utf-8")
            argv = [arg.replace("TAGS", str(tags)) for arg in args] + ["--version-file", str(path)]
            out, err = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                status = v.main(argv)
            return status, out.getvalue(), err.getvalue()

    def test_github_output_lines(self) -> None:
        status, out, _ = self.run_main("v0.1.0-alpha.2", "--tags-file", "TAGS")
        self.assertEqual(status, 0)
        self.assertEqual(
            out.splitlines(),
            [
                "tag=v0.1.0-alpha.2",
                "version=0.1.0-alpha.2",
                "base=0.1.0",
                "suffix=alpha.2",
                "versionCode=10002",
                "prerelease=true",
                "channel=beta",
                "previousTag=v0.1.0-alpha.1",
            ],
        )

    def test_mismatch_fails(self) -> None:
        status, out, err = self.run_main("v0.2.0")
        self.assertEqual(status, 1)
        self.assertEqual(out, "")
        self.assertIn("does not match VERSION (0.1.0)", err)


if __name__ == "__main__":
    unittest.main()
