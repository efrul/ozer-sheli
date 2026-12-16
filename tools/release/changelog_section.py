#!/usr/bin/env python3
"""Print the CHANGELOG.md section of one version, for the release notes (docs/dev/release.md §3).

    python3 tools/release/changelog_section.py 0.1.0-alpha.1            # or v0.1.0-alpha.1
    python3 tools/release/changelog_section.py 0.1.0-alpha.1 --allow-missing

The section starts at a "## [0.1.0-alpha.1] - 2026-12-20" heading (brackets, a leading "v" and the date
are optional) and ends at the next "## " heading. The heading line itself is not printed, nor are
Keep a Changelog link definitions ("[0.1.0]: https://...") at its end.
Exit status: 0 printed, 1 no such section (0 with --allow-missing, printing nothing), 2 unreadable file.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

_HEADING_RE = re.compile(r"^##[ \t]+\[?v?(?P<version>[^\]\s]+)\]?(?:[ \t].*)?$")
_LINK_DEF_RE = re.compile(r"^\s{0,3}\[[^\]]+\]:\s+\S+")
_FENCE_RE = re.compile(r"^\s*(`{3,}|~{3,})")


def find_section(text: str, version: str) -> str | None:
    """Body of the section for `version` (case-insensitive, "v" prefix allowed), or None."""
    wanted = version.strip().removeprefix("v").lower()
    lines = text.splitlines()
    body: list[str] | None = None
    fence: str | None = None
    for line in lines:
        m = _FENCE_RE.match(line)
        if m:
            marker = m.group(1)
            if fence is None:
                fence = marker
            elif marker[0] == fence[0] and len(marker) >= len(fence):
                fence = None
        elif fence is None and line.startswith("## "):
            heading = _HEADING_RE.match(line)
            if body is not None:
                break  # the next section starts
            if heading and heading.group("version").lower() == wanted:
                body = []
                continue
        if body is not None:
            body.append(line)
    if body is None:
        return None
    while body and (not body[-1].strip() or _LINK_DEF_RE.match(body[-1])):
        body.pop()
    while body and not body[0].strip():
        body.pop(0)
    return "\n".join(body)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Print one version's section of CHANGELOG.md.")
    parser.add_argument("version", help="e.g. 0.1.0-alpha.1 or v0.1.0-alpha.1")
    parser.add_argument(
        "--file",
        type=Path,
        default=Path(__file__).resolve().parents[2] / "CHANGELOG.md",
        help="the changelog (default: CHANGELOG.md at the repository root)",
    )
    parser.add_argument(
        "--allow-missing", action="store_true", help="exit 0 with no output when the section is missing"
    )
    args = parser.parse_args(argv)
    try:
        text = args.file.read_text(encoding="utf-8")
    except OSError as e:
        print(f"changelog_section.py: {e}", file=sys.stderr)
        return 2
    section = find_section(text, args.version)
    if section is None:
        print(
            f"changelog_section.py: no '## [{args.version.removeprefix('v')}]' section in {args.file}",
            file=sys.stderr,
        )
        return 0 if args.allow_missing else 1
    if section:
        print(section)
    return 0


if __name__ == "__main__":
    sys.exit(main())
