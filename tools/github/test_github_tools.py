"""Unit tests for junit_summary.py and bootstrap.sh. Run: python3 -m unittest discover -s tools/github

bootstrap.sh runs against a stub `gh` (via $GH) that only records its arguments: nothing reaches GitHub.
"""

from __future__ import annotations

import os
import shutil
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import junit_summary as js

HERE = Path(__file__).resolve().parent
PASSING = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="a.PassTest" tests="2" skipped="1" failures="0" errors="0" time="0.5">
  <testcase name="one" classname="a.PassTest" time="0.2"/>
  <testcase name="two" classname="a.PassTest" time="0.3"><skipped/></testcase>
</testsuite>
"""
FAILING = """<?xml version="1.0" encoding="UTF-8"?>
<testsuites>
  <testsuite name="b.FailTest" tests="3" skipped="0" failures="1" errors="1" time="1.25">
    <testcase name="ok" classname="b.FailTest"/>
    <testcase name="parses | pipes" classname="b.FailTest">
      <failure message="expected: &lt;1&gt; but was: &lt;2&gt;&#10;at line 2" type="AssertionError">trace</failure>
    </testcase>
    <testcase name="crashes" classname="b.FailTest"><error type="IllegalStateException">boom
more</error></testcase>
  </testsuite>
</testsuites>
"""


class JunitSummaryTest(unittest.TestCase):
    def setUp(self) -> None:
        self.root = Path(tempfile.mkdtemp(prefix="junit-")).resolve()

    def tearDown(self) -> None:
        shutil.rmtree(self.root)

    def write(self, rel: str, text: str) -> None:
        path = self.root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def test_collect_groups_by_module_and_task(self) -> None:
        self.write("core/nlu/build/test-results/test/TEST-a.PassTest.xml", PASSING)
        self.write("android/app/build/test-results/testDebugUnitTest/TEST-b.FailTest.xml", FAILING)
        self.write("android/app/build/test-results/testDebugUnitTest/broken.xml", "<not xml")
        self.write("node_modules/x/build/test-results/test/TEST-c.xml", PASSING)
        results = js.collect(self.root, [js.DEFAULT_PATTERN])
        self.assertEqual([(r.module, r.task, r.tests, r.failures, r.skipped) for r in results],
                         [("android/app", "testDebugUnitTest", 3, 2, 0), ("core/nlu", "test", 2, 0, 1)])
        self.assertEqual(results[0].failed, [("b.FailTest > parses | pipes", "expected: <1> but was: <2>"),
                                             ("b.FailTest > crashes", "boom")])

    def test_render(self) -> None:
        self.write("core/nlu/build/test-results/test/TEST-a.PassTest.xml", PASSING)
        self.write("android/app/build/test-results/testDebugUnitTest/TEST-b.FailTest.xml", FAILING)
        text = js.render(js.collect(self.root, [js.DEFAULT_PATTERN]), "Tests")
        self.assertIn("### Tests", text)
        self.assertIn("| `core/nlu` | test | 2 | 1 | 0 | 1 | 0.5 s |", text)
        self.assertIn("| `android/app` | testDebugUnitTest | 3 | 1 | **2** | 0 | 1.2 s |", text)
        self.assertIn("| **Total** | | **5** | **2** | **2** | **1** | **1.8 s** |", text)
        self.assertIn("- `b.FailTest > parses \\| pipes`: expected: <1> but was: <2>", text)

    def test_no_results_and_summary_file(self) -> None:
        summary = self.root / "summary.md"
        env = {"GITHUB_STEP_SUMMARY": str(summary)}
        with mock.patch.dict(os.environ, env):
            self.assertEqual(js.main(["--root", str(self.root), "--title", "Core"]), 0)
        self.assertIn("_No JUnit test results were found._", summary.read_text(encoding="utf-8"))


STUB_GH = """\
#!/usr/bin/env bash
printf '%s\\n' "$*" >> "$STUB_LOG"
case "$*" in
  *"/labels?per_page=100"*) cat "$STUB_LABELS" ;;
  *"/milestones?state=all"*) cat "$STUB_MILESTONES" ;;
esac
"""


@unittest.skipIf(shutil.which("bash") is None, "bash is not installed")
class BootstrapTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = Path(tempfile.mkdtemp(prefix="bootstrap-")).resolve()
        self.stub = self.tmp / "gh"
        self.stub.write_text(STUB_GH, encoding="utf-8")
        self.stub.chmod(self.stub.stat().st_mode | stat.S_IEXEC)
        self.log = self.tmp / "calls.log"
        self.labels = self.tmp / "labels.txt"
        self.milestones = self.tmp / "milestones.txt"
        self.labels.write_text("", encoding="utf-8")
        self.milestones.write_text("", encoding="utf-8")

    def tearDown(self) -> None:
        shutil.rmtree(self.tmp)

    def run_script(self, *args: str, repo_env: str | None = None) -> subprocess.CompletedProcess[str]:
        env = {
            "PATH": os.environ.get("PATH", ""),
            "GH": str(self.stub),  # never the real gh
            "STUB_LOG": str(self.log),
            "STUB_LABELS": str(self.labels),
            "STUB_MILESTONES": str(self.milestones),
        }
        if repo_env:
            env["GITHUB_REPOSITORY"] = repo_env
        return subprocess.run(["bash", str(HERE / "bootstrap.sh"), *args], env=env, capture_output=True,
                              text=True, check=False)

    def calls(self) -> list[str]:
        return self.log.read_text(encoding="utf-8").splitlines() if self.log.exists() else []

    def test_creates_everything_in_an_empty_repository(self) -> None:
        result = self.run_script("efrul/ozer-sheli")
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.calls()
        self.assertEqual(len([c for c in calls if "--method POST repos/efrul/ozer-sheli/labels " in c]), 23)
        self.assertEqual(len([c for c in calls if "--method POST repos/efrul/ozer-sheli/milestones " in c]), 10)
        self.assertIn("api --method POST repos/efrul/ozer-sheli/labels --silent -f name=skip-changelog "
                      "-f color=fef2c0 -f description=שינוי שהמשתמש לא מרגיש: בלי רשומה ב-CHANGELOG.md", calls)
        self.assertIn("api --method POST repos/efrul/ozer-sheli/milestones --silent -f title=v0.1 "
                      "-f description=יסודות: אפשר להתקין, להגדיר כעוזר, ולבצע פקודות ליבה בעברית מכללים", calls)
        self.assertNotIn("PATCH", "\n".join(calls))

    def test_updates_existing_labels_and_milestones(self) -> None:
        self.labels.write_text("Breaking\ngood first issue\nbug\n", encoding="utf-8")
        self.milestones.write_text("7\tv0.1\n9\tsomething else\n", encoding="utf-8")
        result = self.run_script(repo_env="efrul/ozer-sheli")
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.calls()
        self.assertIn("api --method PATCH repos/efrul/ozer-sheli/labels/Breaking --silent -f new_name=breaking "
                      "-f color=e11d21 -f description=שינוי שובר (BREAKING CHANGE)", calls)
        self.assertTrue(any(c.startswith("api --method PATCH repos/efrul/ozer-sheli/labels/good%20first%20issue ")
                            for c in calls))
        self.assertTrue(any(c.startswith("api --method PATCH repos/efrul/ozer-sheli/milestones/7 ") for c in calls))
        self.assertEqual(len([c for c in calls if "--method POST repos/efrul/ozer-sheli/labels " in c]), 21)
        self.assertEqual(len([c for c in calls if "--method POST repos/efrul/ozer-sheli/milestones " in c]), 9)
        self.assertNotIn("DELETE", "\n".join(calls))

    def test_label_names_are_percent_encoded(self) -> None:
        self.labels.write_text("type:feat\n", encoding="utf-8")
        self.run_script("efrul/ozer-sheli")
        self.assertTrue(any(c.startswith("api --method PATCH repos/efrul/ozer-sheli/labels/type%3Afeat ")
                            for c in self.calls()))

    def test_dry_run_calls_nothing(self) -> None:
        result = self.run_script("efrul/ozer-sheli", "--dry-run")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.calls(), [])
        self.assertIn("label      skip-changelog  #fef2c0", result.stdout)
        self.assertIn("milestone  v1.0", result.stdout)

    def test_repository_is_required(self) -> None:
        result = self.run_script()
        self.assertEqual(result.returncode, 2)
        self.assertIn("OWNER/REPO", result.stderr)
        self.assertEqual(self.calls(), [])

    def test_labels_match_the_github_guide(self) -> None:
        """Every label named in docs/dev/github.md §3 is created, and nothing else."""
        guide = (HERE.parents[1] / "docs" / "dev" / "github.md").read_text(encoding="utf-8")
        section = guide.split("## 3.", 1)[1].split("\n## ", 1)[0]
        rows = [line for line in section.splitlines() if line.startswith("| ") and "`" in line]
        documented = {name for row in rows for name in row.split("`")[1::2]}
        result = self.run_script("o/r", "--dry-run")
        created = {line.split()[1] if not line.startswith("label      good first issue") else "good first issue"
                   for line in result.stdout.splitlines() if line.startswith("label ")}
        self.assertEqual(created, documented)


if __name__ == "__main__":
    unittest.main()
