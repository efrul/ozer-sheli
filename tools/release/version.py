#!/usr/bin/env python3
"""Validate a release tag against the VERSION file and derive the release facts (docs/dev/release.md §1).

    python3 tools/release/version.py v0.1.0-alpha.2             # VERSION must hold 0.1.0
    python3 tools/release/version.py v0.1.0 --tags-file tags.txt  # also pick the previous release tag

Prints key=value lines, ready for $GITHUB_OUTPUT:

    tag=v0.1.0-alpha.2  version=0.1.0-alpha.2  base=0.1.0  suffix=alpha.2
    versionCode=10002   prerelease=true        channel=beta  [previousTag=v0.1.0-alpha.1]

versionCode = MAJOR*1,000,000 + MINOR*10,000 + PATCH*100 + (alpha N | beta 30+N | rc 60+N | final 99),
so every pre-release sorts below its final release and above every earlier version (ADR-0012).
Python 3.11+, standard library only. Exit status: 0 valid, 1 invalid tag or VERSION.
"""

from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass
from pathlib import Path

_NUMBER = r"(?:0|[1-9]\d*)"
_VERSION_RE = re.compile(
    rf"^(?P<major>{_NUMBER})\.(?P<minor>{_NUMBER})\.(?P<patch>{_NUMBER})"
    rf"(?:-(?P<kind>alpha|beta|rc)\.(?P<n>[1-9]\d*))?$"
)
SUFFIX_OFFSET = {"alpha": 0, "beta": 30, "rc": 60}
SUFFIX_MAX_N = {"alpha": 29, "beta": 29, "rc": 38}  # keeps alpha < beta < rc < final (99)
FINAL_SUFFIX = 99
MAX_MAJOR = 2099  # versionCode must stay below 2,100,000,000


@dataclass(frozen=True)
class Version:
    major: int
    minor: int
    patch: int
    kind: str | None = None  # "alpha" | "beta" | "rc", None for a final release
    n: int | None = None

    @property
    def base(self) -> str:
        return f"{self.major}.{self.minor}.{self.patch}"

    @property
    def suffix(self) -> str:
        return f"{self.kind}.{self.n}" if self.kind else ""

    @property
    def full(self) -> str:
        return f"{self.base}-{self.suffix}" if self.kind else self.base

    @property
    def prerelease(self) -> bool:
        return self.kind is not None

    @property
    def channel(self) -> str:
        return "beta" if self.prerelease else "stable"

    @property
    def code(self) -> int:
        """The Android versionCode (docs/dev/release.md §1)."""
        suffix = FINAL_SUFFIX if self.kind is None else SUFFIX_OFFSET[self.kind] + (self.n or 0)
        return self.major * 1_000_000 + self.minor * 10_000 + self.patch * 100 + suffix


def parse_version(text: str) -> Version:
    """Parse "0.1.0" or "0.1.0-beta.2". Raises ValueError with a readable message."""
    m = _VERSION_RE.match(text.strip())
    if not m:
        raise ValueError(
            f"invalid version {text!r}: expected MAJOR.MINOR.PATCH with an optional -alpha.N, -beta.N or -rc.N"
        )
    version = Version(
        int(m["major"]), int(m["minor"]), int(m["patch"]), m["kind"], int(m["n"]) if m["n"] else None
    )
    if version.major > MAX_MAJOR or version.minor > 99 or version.patch > 99:
        raise ValueError(f"invalid version {text!r}: MINOR and PATCH must be 0-99 and MAJOR at most {MAX_MAJOR}")
    if version.kind and version.n and version.n > SUFFIX_MAX_N[version.kind]:
        raise ValueError(f"invalid version {text!r}: {version.kind}.N must be 1-{SUFFIX_MAX_N[version.kind]}")
    return version


def parse_base(text: str) -> Version:
    """Parse the VERSION file content: a plain MAJOR.MINOR.PATCH, no suffix."""
    version = parse_version(text)
    if version.prerelease:
        raise ValueError(f"VERSION must not carry a suffix ({text.strip()!r}); the suffix comes from the tag")
    return version


def parse_tag(tag: str) -> Version:
    if not tag.startswith("v"):
        raise ValueError(f"invalid tag {tag!r}: release tags look like v0.1.0 or v0.1.0-alpha.1")
    try:
        return parse_version(tag[1:])
    except ValueError as e:
        raise ValueError(f"invalid tag {tag!r}: {e}") from None


def check_tag(tag: str, version_file_text: str) -> Version:
    """The tag's version, after checking that its MAJOR.MINOR.PATCH equals the VERSION file."""
    base = parse_base(version_file_text)
    version = parse_tag(tag)
    if version.base != base.base:
        raise ValueError(
            f"tag {tag} does not match VERSION ({base.base}); tag v{base.base}[-alpha.N|-beta.N|-rc.N] "
            "or update VERSION in a PR first"
        )
    return version


def previous_tag(current: Version, tags: list[str]) -> str | None:
    """The release to compare against in the notes: the latest earlier tag, or the latest earlier
    final release when `current` is final. Tags that are not release tags are ignored."""
    best: tuple[int, str] | None = None
    for tag in tags:
        tag = tag.strip()
        try:
            other = parse_tag(tag)
        except ValueError:
            continue
        if other.code >= current.code or (not current.prerelease and other.prerelease):
            continue
        if best is None or other.code > best[0]:
            best = (other.code, tag)
    return best[1] if best else None


def facts(version: Version, tag: str) -> dict[str, str]:
    return {
        "tag": tag,
        "version": version.full,
        "base": version.base,
        "suffix": version.suffix,
        "versionCode": str(version.code),
        "prerelease": "true" if version.prerelease else "false",
        "channel": version.channel,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate a release tag against VERSION; print versionCode etc.")
    parser.add_argument("tag", help="the release tag, e.g. v0.1.0-alpha.2")
    parser.add_argument(
        "--version-file",
        type=Path,
        default=Path(__file__).resolve().parents[2] / "VERSION",
        help="the VERSION file (default: VERSION at the repository root)",
    )
    parser.add_argument(
        "--tags-file",
        type=Path,
        help="existing tags, one per line ('-' for stdin); adds previousTag= for the release notes",
    )
    args = parser.parse_args(argv)
    try:
        version = check_tag(args.tag, args.version_file.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        print(f"version.py: {e}", file=sys.stderr)
        return 1
    out = facts(version, args.tag)
    if args.tags_file is not None:
        text = sys.stdin.read() if str(args.tags_file) == "-" else args.tags_file.read_text(encoding="utf-8")
        out["previousTag"] = previous_tag(version, text.splitlines()) or ""
    for key, value in out.items():
        print(f"{key}={value}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
