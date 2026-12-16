#!/usr/bin/env python3
"""Summarize JUnit XML test results (Gradle's build/test-results) as Markdown for the GitHub job summary.

    python3 tools/github/junit_summary.py --title "Core tests"          # appends to $GITHUB_STEP_SUMMARY
    python3 tools/github/junit_summary.py 'android/*/build/test-results/**/*.xml'

Writes to $GITHUB_STEP_SUMMARY when set, else to stdout. Only reports: the exit status is always 0,
the Gradle step that ran the tests is what fails the job. Python 3.11+, standard library only.
"""

from __future__ import annotations

import argparse
import os
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from pathlib import Path

DEFAULT_PATTERN = "**/build/test-results/**/*.xml"
SKIP_PARTS = frozenset({"node_modules", ".git", ".gradle"})
MAX_FAILURES = 50


@dataclass
class Result:
    module: str
    task: str
    tests: int = 0
    failures: int = 0
    skipped: int = 0
    seconds: float = 0.0
    failed: list[tuple[str, str]] = field(default_factory=list)  # (test name, first line of the message)


def _int(value: str | None) -> int:
    try:
        return int(float(value or 0))
    except ValueError:
        return 0


def _float(value: str | None) -> float:
    try:
        return float(value or 0)
    except ValueError:
        return 0.0


def module_and_task(path: Path, root: Path) -> tuple[str, str]:
    """core/nlu/build/test-results/test/TEST-x.xml -> ("core/nlu", "test")."""
    parts = path.relative_to(root).parts
    for i in range(len(parts) - 1):
        if parts[i] == "build" and parts[i + 1] == "test-results":
            module = "/".join(parts[:i]) or "."
            task = parts[i + 2] if i + 3 < len(parts) else "?"
            return module, task
    return str(path.parent.relative_to(root)), "?"


def collect(root: Path, patterns: list[str]) -> list[Result]:
    results: dict[tuple[str, str], Result] = {}
    seen: set[Path] = set()
    for pattern in patterns:
        for path in sorted(root.glob(pattern)):
            if path in seen or not path.is_file() or SKIP_PARTS & set(path.relative_to(root).parts):
                continue
            seen.add(path)
            try:
                tree = ET.parse(path)
            except ET.ParseError:
                continue
            module, task = module_and_task(path, root)
            result = results.setdefault((module, task), Result(module, task))
            element = tree.getroot()
            suites = [element] if element.tag == "testsuite" else element.iter("testsuite")
            for suite in suites:
                result.tests += _int(suite.get("tests"))
                result.failures += _int(suite.get("failures")) + _int(suite.get("errors"))
                result.skipped += _int(suite.get("skipped"))
                result.seconds += _float(suite.get("time"))
                for case in suite.iter("testcase"):
                    problem = case.find("failure")
                    if problem is None:
                        problem = case.find("error")
                    if problem is not None:
                        message = (problem.get("message") or problem.text or "").strip().splitlines()
                        name = f"{case.get('classname', '')} > {case.get('name', '')}"
                        result.failed.append((name, message[0][:300] if message else ""))
    return [results[key] for key in sorted(results)]


def _cell(text: str) -> str:
    return text.replace("|", "\\|").replace("\n", " ")


def render(results: list[Result], title: str) -> str:
    lines = [f"### {title}", ""]
    if not results:
        lines += ["_No JUnit test results were found._", ""]
        return "\n".join(lines)
    total = Result("Total", "")
    lines += ["| Module | Task | Tests | Passed | Failed | Skipped | Time |", "|---|---|---:|---:|---:|---:|---:|"]
    for r in results:
        passed = r.tests - r.failures - r.skipped
        failed = f"**{r.failures}**" if r.failures else "0"
        lines.append(
            f"| `{_cell(r.module)}` | {_cell(r.task)} | {r.tests} | {passed} | {failed} | {r.skipped} "
            f"| {r.seconds:.1f} s |"
        )
        total.tests += r.tests
        total.failures += r.failures
        total.skipped += r.skipped
        total.seconds += r.seconds
        total.failed += r.failed
    passed = total.tests - total.failures - total.skipped
    lines.append(
        f"| **Total** | | **{total.tests}** | **{passed}** | **{total.failures}** | **{total.skipped}** "
        f"| **{total.seconds:.1f} s** |"
    )
    if total.failed:
        lines += ["", f"<details open><summary>{len(total.failed)} failed test(s)</summary>", ""]
        for name, message in total.failed[:MAX_FAILURES]:
            lines.append(f"- `{_cell(name)}`" + (f": {_cell(message)}" if message else ""))
        if len(total.failed) > MAX_FAILURES:
            lines.append(f"- … and {len(total.failed) - MAX_FAILURES} more")
        lines += ["", "</details>"]
    lines.append("")
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Write a Markdown summary of JUnit XML results.")
    parser.add_argument("patterns", nargs="*", default=[DEFAULT_PATTERN], help=f"globs (default: {DEFAULT_PATTERN})")
    parser.add_argument("--title", default="Test results")
    parser.add_argument("--root", type=Path, default=Path.cwd())
    args = parser.parse_args(argv)
    root = args.root.resolve()
    text = render(collect(root, args.patterns), args.title)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write(text + "\n")
    else:
        sys.stdout.write(text + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
