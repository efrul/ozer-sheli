#!/usr/bin/env python3
"""Documentation checks for Ozer Sheli (docs/dev/documentation.md, section "אכיפה").

Rules:
  links      relative links in every *.md file point to existing files, and #anchors exist
             (GitHub heading slugs, duplicates get -1, -2, ...). Links in code are ignored.
  map        every top-level directory and every Gradle module from settings.gradle.kts
             is mentioned in docs/PROJECT_MAP.md.
  skills     every skills/<pack>/ directory has a README.md.
  adr        every docs/adr/NNNN-*.md (except 0000-template.md) has a "**סטטוס:**" line.
  changelog  only with --changelog-base REF: files under core/ android/ skills/ tools/ nlu-data/
             changed since REF, but CHANGELOG.md did not; or a section of CHANGELOG.md for a version that
             was already released at the merge base with REF changed (its lines belong under [Unreleased]).

Output: one "path:line: message" per problem. Exit status: 0 clean, 1 problems found, 2 usage or git error.
Python 3.11+, standard library only.
"""

from __future__ import annotations

import argparse
import bisect
import difflib
import html
import os
import re
import subprocess
import sys
import unicodedata
from collections.abc import Callable, Iterator
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import unquote

# Directories never scanned for Markdown files (build outputs, tool state, dependencies).
SKIP_DIRS = frozenset(
    {
        ".git",
        ".gradle",
        ".idea",
        ".kotlin",
        ".venv",
        ".pytest_cache",
        ".cxx",
        ".externalNativeBuild",
        "__pycache__",
        "node_modules",
        "build",
        "dist",
        "captures",
        "venv",
        "apkrun-report",
    }
)
# Top-level directories that are build outputs, not part of the project structure.
BUILD_OUTPUT_DIRS = frozenset(
    {"build", "dist", "out", "node_modules", "captures", "apkrun-report", "__pycache__", "venv"}
)
PROJECT_MAP = "docs/PROJECT_MAP.md"
SETTINGS_FILES = ("settings.gradle.kts", "settings.gradle")
CHANGELOG = "CHANGELOG.md"
CHANGELOG_PATHS = ("core/", "android/", "skills/", "tools/", "nlu-data/")
ADR_DIR = "docs/adr"
ADR_FILE_RE = re.compile(r"^\d{4}-.+\.md$")
ADR_TEMPLATE = "0000-template.md"
ADR_STATUS_RE = re.compile(r"\*\*סטטוס:\*\*|\*\*סטטוס\*\*:")


@dataclass(frozen=True, order=True)
class Problem:
    path: str  # relative to the repository root, with "/"
    line: int  # 1-based; 0 when the problem has no line
    message: str

    def __str__(self) -> str:
        if self.line:
            return f"{self.path}:{self.line}: {self.message}"
        return f"{self.path}: {self.message}"


class GitError(Exception):
    pass


# --------------------------------------------------------------------------------------------------
# Markdown masking: blank out what is not prose, keeping every offset and line break in place.
# --------------------------------------------------------------------------------------------------

_FENCE_OPEN_RE = re.compile(r"^[ \t]*(?P<fence>`{3,}|~{3,})(?P<info>.*)$")
_FENCE_CLOSE_RE = re.compile(r"^[ \t]*(?P<fence>`{3,}|~{3,})[ \t]*$")
_HTML_COMMENT_RE = re.compile(r"<!--.*?-->", re.DOTALL)
_NOT_NEWLINE_RE = re.compile(r"[^\r\n]")


def _blank(text: str) -> str:
    return _NOT_NEWLINE_RE.sub(" ", text)


def mask_fenced_code(text: str) -> str:
    """Blank out fenced code blocks (``` and ~~~) and a leading YAML front matter block."""
    lines = text.splitlines(keepends=True)
    out: list[str] = []
    start = 0
    if lines and lines[0].rstrip("\r\n") == "---":
        for j in range(1, len(lines)):
            if lines[j].rstrip("\r\n") in ("---", "..."):
                out.extend(_blank(line) for line in lines[: j + 1])
                start = j + 1
                break
    fence: tuple[str, int] | None = None
    for line in lines[start:]:
        bare = line.rstrip("\r\n")
        if fence is None:
            m = _FENCE_OPEN_RE.match(bare)
            if m and not (m.group("fence")[0] == "`" and "`" in m.group("info")):
                fence = (m.group("fence")[0], len(m.group("fence")))
                out.append(_blank(line))
            else:
                out.append(line)
        else:
            out.append(_blank(line))
            m = _FENCE_CLOSE_RE.match(bare)
            if m and m.group("fence")[0] == fence[0] and len(m.group("fence")) >= fence[1]:
                fence = None
    return "".join(out)


def mask_code_spans(text: str) -> str:
    """Blank out inline code spans (`x`, ``x``). A span never crosses a blank line."""
    chars = list(text)
    n = len(text)
    i = 0
    while i < n:
        c = text[i]
        if c == "\\":
            i += 2
            continue
        if c != "`":
            i += 1
            continue
        j = i
        while j < n and text[j] == "`":
            j += 1
        run = j - i
        k = j
        close = -1
        while k < n:
            if text[k] == "`":
                m = k
                while m < n and text[m] == "`":
                    m += 1
                if m - k == run:
                    close = k
                    break
                k = m
                continue
            if text[k] == "\n":
                q = k + 1
                while q < n and text[q] in " \t\r":
                    q += 1
                if q >= n or text[q] == "\n":
                    break  # blank line: the paragraph ends, so the span never closes
            k += 1
        if close < 0:
            i = j  # an unmatched backtick run is literal text
            continue
        for p in range(i, close + run):
            if chars[p] not in "\r\n":
                chars[p] = " "
        i = close + run
    return "".join(chars)


def mask_html_comments(text: str) -> str:
    return _HTML_COMMENT_RE.sub(lambda m: _blank(m.group(0)), text)


def mask_markdown(text: str) -> str:
    """Prose only: fenced code, inline code and HTML comments are blanked."""
    return mask_html_comments(mask_code_spans(mask_fenced_code(text)))


# --------------------------------------------------------------------------------------------------
# Headings and GitHub anchors
# --------------------------------------------------------------------------------------------------

# Unicode general categories in GitHub's \p{Word} (letters, marks, decimal digits, connector
# punctuation such as "_"; "Nl" is part of Alphabetic). Everything else except " " and "-" is dropped.
_SLUG_KEEP_CATEGORIES = frozenset({"Lu", "Ll", "Lt", "Lm", "Lo", "Nl", "Mn", "Mc", "Me", "Nd", "Pc"})
_JOIN_CONTROLS = frozenset({"\u200c", "\u200d"})


def github_slug(text: str) -> str:
    """The anchor GitHub gives a heading: lowercase, punctuation removed, each space becomes "-".

    Hebrew letters (and niqqud) are kept, as are digits, "_" and "-". Runs of spaces are not collapsed.
    """
    kept = [
        ch
        for ch in text.strip().lower()
        if ch in " -" or ch in _JOIN_CONTROLS or unicodedata.category(ch) in _SLUG_KEEP_CATEGORIES
    ]
    return "".join(kept).replace(" ", "-")


class Slugger:
    """Unique heading anchors within one document, like github-slugger: foo, foo-1, foo-2, ..."""

    def __init__(self) -> None:
        self._occurrences: dict[str, int] = {}

    def slug(self, text: str) -> str:
        base = github_slug(text)
        result = base
        while result in self._occurrences:
            self._occurrences[base] += 1
            result = f"{base}-{self._occurrences[base]}"
        self._occurrences[result] = 0
        return result


_CODE_SPAN_RE = re.compile(r"(?<!`)(`+)(?!`)(.+?)(?<!`)\1(?!`)")
_IMAGE_RE = re.compile(r"!\[[^\]]*\]\([^)]*\)")
_INLINE_LINK_TEXT_RE = re.compile(r"\[([^\]]*)\]\([^)]*\)")
_REF_LINK_TEXT_RE = re.compile(r"\[([^\]]*)\]\[[^\]]*\]")
_AUTOLINK_RE = re.compile(r"<((?:[A-Za-z][A-Za-z0-9+.-]*:|mailto:)[^<>\s]*)>")
_HTML_TAG_RE = re.compile(r"</?[A-Za-z][^<>]*>")
_STRONG_RE = re.compile(r"(\*\*|__)(?=\S)(.+?)(?<=\S)\1")
_EM_STAR_RE = re.compile(r"(?<![\w*])\*(?=\S)(.+?)(?<=\S)\*(?![\w*])")
_EM_UNDERSCORE_RE = re.compile(r"(?<![\w])_(?=\S)(.+?)(?<=\S)_(?![\w])")
_STRIKE_RE = re.compile(r"~~(?=\S)(.+?)(?<=\S)~~")
_ESCAPE_RE = re.compile(r"\\([!-/:-@\[-`{-~])")


def heading_text(raw: str) -> str:
    """Plain text of a heading's inline Markdown, as GitHub renders it (the input of the slug)."""
    spans: list[str] = []

    def keep_code(m: re.Match[str]) -> str:
        content = m.group(2)
        if len(content) > 1 and content.startswith(" ") and content.endswith(" ") and content.strip():
            content = content[1:-1]
        spans.append(content)
        return f"\x00{len(spans) - 1}\x00"

    s = _CODE_SPAN_RE.sub(keep_code, raw)
    s = _IMAGE_RE.sub("", s)
    s = _INLINE_LINK_TEXT_RE.sub(r"\1", s)
    s = _REF_LINK_TEXT_RE.sub(r"\1", s)
    s = _AUTOLINK_RE.sub(r"\1", s)
    s = _HTML_TAG_RE.sub("", s)
    for pattern in (_STRONG_RE, _EM_STAR_RE, _EM_UNDERSCORE_RE, _STRIKE_RE):
        s = pattern.sub(lambda m: m.group(m.lastindex or 1), s)
    s = _ESCAPE_RE.sub(r"\1", s)
    s = html.unescape(s)
    s = re.sub("\x00(\\d+)\x00", lambda m: spans[int(m.group(1))], s)
    return s.strip()


_ATX_RE = re.compile(r"^ {0,3}(#{1,6})(?:[ \t]+(?P<text>.*?))?[ \t]*$")
_ATX_CLOSING_RE = re.compile(r"(?:^|[ \t]+)#+[ \t]*$")
_SETEXT_RE = re.compile(r"^ {0,3}(?:=+|-+)[ \t]*$")
_NOT_PARAGRAPH_RE = re.compile(r"^ {0,3}(?:#|>|\||<|[-*+][ \t]|\d{1,9}[.)][ \t]|[-*_=]{3,}[ \t]*$)")
_HTML_ANCHOR_RE = re.compile(
    r"""<[A-Za-z][^<>]*?\s(?:id|name)\s*=\s*(?:"([^"]*)"|'([^']*)')""", re.IGNORECASE
)


def iter_headings(text: str) -> Iterator[tuple[int, str]]:
    """(line, plain text) for each ATX and single-line setext heading outside code blocks."""
    lines = mask_html_comments(mask_fenced_code(text)).splitlines()
    previous = ""
    for number, line in enumerate(lines, start=1):
        m = _ATX_RE.match(line)
        if m:
            raw = _ATX_CLOSING_RE.sub("", m.group("text") or "")
            yield number, heading_text(raw)
            previous = ""
            continue
        if _SETEXT_RE.match(line) and previous.strip() and not _NOT_PARAGRAPH_RE.match(previous):
            yield number - 1, heading_text(previous.strip())
            previous = ""
            continue
        previous = line


def collect_anchors(text: str) -> set[str]:
    """All link targets a Markdown document offers: heading slugs and HTML id/name attributes."""
    slugger = Slugger()
    anchors = {slugger.slug(title) for _, title in iter_headings(text)}
    for m in _HTML_ANCHOR_RE.finditer(mask_html_comments(mask_fenced_code(text))):
        anchors.add(m.group(1) if m.group(1) is not None else m.group(2))
    return {a.lower() for a in anchors}


# --------------------------------------------------------------------------------------------------
# Links
# --------------------------------------------------------------------------------------------------

_INLINE_LINK_RE = re.compile(
    r"""
    !?\[(?:[^\[\]\\]|\\.|\[(?:[^\[\]\\]|\\.)*\])*\]       # [text], one level of nested brackets
    \(\s*
    (?P<dest><[^<>\n]*>|(?:[^\s()\\]|\\.|\((?:[^\s()\\]|\\.)*\))*)
    (?:\s+(?:"(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|\((?:[^()\\]|\\.)*\)))?
    \s*\)
    """,
    re.VERBOSE,
)
_REF_DEF_RE = re.compile(
    r"^ {0,3}\[(?P<label>(?:[^\[\]\\]|\\.)+)\]:[ \t]*\n?[ \t]*(?P<dest><[^<>\n]*>|\S+)", re.MULTILINE
)
_HTML_LINK_RE = re.compile(
    r"""<(?:a|img|source)\b[^<>]*?\s(?:href|src)\s*=\s*(?:"(?P<d1>[^"]*)"|'(?P<d2>[^']*)')""",
    re.IGNORECASE,
)
_SCHEME_RE = re.compile(r"^[A-Za-z][A-Za-z0-9+.-]*:")


def iter_links(masked: str) -> Iterator[tuple[int, str]]:
    """(offset, raw destination) for inline links, images, reference definitions and HTML href/src."""
    for m in _INLINE_LINK_RE.finditer(masked):
        yield m.start("dest"), m.group("dest")
    for m in _REF_DEF_RE.finditer(masked):
        if not m.group("label").startswith("^"):  # [^1]: is a footnote, not a link
            yield m.start("dest"), m.group("dest")
    for m in _HTML_LINK_RE.finditer(masked):
        group = "d1" if m.group("d1") is not None else "d2"
        yield m.start(group), m.group(group)


def clean_destination(raw: str) -> str:
    dest = raw.strip()
    if dest.startswith("<") and dest.endswith(">"):
        dest = dest[1:-1]
    return html.unescape(_ESCAPE_RE.sub(r"\1", dest)).strip()


class Repo:
    """File system access relative to the repository root, with exact-case path checks and caches."""

    def __init__(self, root: Path) -> None:
        self.root = root
        self._listing: dict[Path, set[str] | None] = {}
        self._anchors: dict[Path, set[str]] = {}

    def rel(self, path: Path) -> str:
        try:
            return path.relative_to(self.root).as_posix() or "."
        except ValueError:
            return path.as_posix()

    def _names(self, directory: Path) -> set[str] | None:
        if directory not in self._listing:
            try:
                self._listing[directory] = set(os.listdir(directory))
            except OSError:
                self._listing[directory] = None
        return self._listing[directory]

    def exists(self, path: Path) -> bool:
        """True when the path exists with exactly this spelling (GitHub is case-sensitive)."""
        try:
            parts = path.relative_to(self.root).parts
        except ValueError:
            return False
        current = self.root
        for part in parts:
            names = self._names(current)
            if names is None or part not in names:
                return False
            current = current / part
        return True

    def anchors(self, path: Path) -> set[str]:
        if path not in self._anchors:
            self._anchors[path] = collect_anchors(read_text(path))
        return self._anchors[path]


def check_destination(repo: Repo, source: Path, dest: str) -> str | None:
    """Problem message for one link destination of `source`, or None when it resolves."""
    if not dest:
        return "empty link target"
    if _SCHEME_RE.match(dest) or dest.startswith("//"):
        return None  # external (https:, mailto:, ...): not checked here
    path_part, _, fragment = dest.partition("#")
    path_part = unquote(path_part.split("?", 1)[0])
    fragment = unquote(fragment)
    if path_part:
        base = repo.root if path_part.startswith("/") else source.parent
        target = Path(os.path.normpath(base / path_part.lstrip("/")))
        if target != repo.root and repo.root not in target.parents:
            return f"link leaves the repository: {dest}"
        if not repo.exists(target):
            return f"broken link: {dest} (no such file or directory: {repo.rel(target)})"
    else:
        target = source
    if fragment and target.is_file() and target.suffix.lower() == ".md":
        anchors = repo.anchors(target)
        wanted = fragment.lower()
        if wanted not in anchors and wanted != "top":
            where = "" if target == source else f" in {repo.rel(target)}"
            message = f"missing anchor #{fragment}{where}"
            hint = difflib.get_close_matches(wanted, sorted(anchors), n=1, cutoff=0.6)
            if hint:
                message += f" (did you mean #{hint[0]}?)"
            return message
    return None


def read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def iter_markdown_files(root: Path) -> Iterator[Path]:
    """Every *.md file, skipping build outputs, tool state and nested repositories or git worktrees."""
    for dirpath, dirnames, filenames in os.walk(root):
        current = Path(dirpath)
        kept = []
        for name in dirnames:
            if name in SKIP_DIRS:
                continue
            if (current / name / ".git").exists():
                continue  # another repository or worktree (e.g. .claude/worktrees/*)
            kept.append(name)
        dirnames[:] = sorted(kept)
        for name in sorted(filenames):
            if name.lower().endswith(".md"):
                yield current / name


def line_index(text: str) -> Callable[[int], int]:
    starts = [0] + [m.end() for m in re.finditer(r"\n", text)]
    return lambda offset: bisect.bisect_right(starts, offset)


def check_links(repo: Repo, files: list[Path]) -> tuple[list[Problem], int]:
    problems: list[Problem] = []
    checked = 0
    for path in files:
        rel = repo.rel(path)
        try:
            text = read_text(path)
        except UnicodeDecodeError:
            problems.append(Problem(rel, 0, "not valid UTF-8"))
            continue
        masked = mask_markdown(text)
        line_of = line_index(masked)
        for offset, raw in iter_links(masked):
            checked += 1
            message = check_destination(repo, path, clean_destination(raw))
            if message:
                problems.append(Problem(rel, line_of(offset), message))
    return problems, checked


# --------------------------------------------------------------------------------------------------
# Project map, skills, ADRs
# --------------------------------------------------------------------------------------------------


def git_ignored(root: Path, relpath: str) -> bool:
    try:
        result = subprocess.run(
            ["git", "-C", str(root), "check-ignore", "-q", "--", relpath],
            capture_output=True,
            check=False,
        )
    except OSError:
        return False
    return result.returncode == 0


def top_level_dirs(root: Path) -> list[str]:
    names = []
    for entry in sorted(os.scandir(root), key=lambda e: e.name):
        if not entry.is_dir() or entry.name.startswith(".") or entry.name in BUILD_OUTPUT_DIRS:
            continue
        if git_ignored(root, entry.name + "/"):
            continue
        names.append(entry.name)
    return names


_COMMENT_RE = re.compile(r"//[^\n]*|/\*.*?\*/", re.DOTALL)
_INCLUDE_RE = re.compile(r"\binclude\s*\((?P<paren>[^)]*)\)|\binclude[ \t]+(?P<bare>[^\n]+)")
_STRING_RE = re.compile(r"""["']([^"'\n]+)["']""")


def gradle_modules(settings_text: str) -> list[tuple[str, int]]:
    """(":core:nlu", line) for every project included in a settings.gradle(.kts) file."""
    text = _COMMENT_RE.sub(lambda m: _blank(m.group(0)), settings_text)
    line_of = line_index(text)
    modules = []
    for m in _INCLUDE_RE.finditer(text):
        group = "paren" if m.group("paren") is not None else "bare"
        for s in _STRING_RE.finditer(m.group(group)):
            name = s.group(1).strip()
            if not name.startswith(":"):
                name = ":" + name
            modules.append((name, line_of(m.start(group) + s.start())))
    return modules


def _mentions(text: str, needle: str) -> bool:
    """`needle` appears as a path or module name of its own ("core/" also counts inside "core/nlu/")."""
    tail = "" if needle.endswith("/") else r"(?![\w-])"
    return re.search(r"(?<![\w./:-])" + re.escape(needle) + tail, text) is not None


def check_project_map(root: Path) -> list[Problem]:
    map_path = root / PROJECT_MAP
    if not map_path.is_file():
        return [Problem(PROJECT_MAP, 0, "missing (every directory and module must be listed there)")]
    text = read_text(map_path)
    problems = []
    for name in top_level_dirs(root):
        if not _mentions(text, name + "/"):
            problems.append(Problem(name + "/", 0, f"top-level directory is not mentioned in {PROJECT_MAP}"))
    for settings in SETTINGS_FILES:
        settings_path = root / settings
        if not settings_path.is_file():
            continue
        for module, line in gradle_modules(read_text(settings_path)):
            directory = module.strip(":").replace(":", "/")
            if not (_mentions(text, module) or _mentions(text, directory)):
                problems.append(
                    Problem(
                        settings,
                        line,
                        f"module {module} ({directory}/) is not mentioned in {PROJECT_MAP}",
                    )
                )
    return problems


def check_skill_readmes(root: Path) -> list[Problem]:
    skills = root / "skills"
    if not skills.is_dir():
        return []
    problems = []
    for entry in sorted(os.scandir(skills), key=lambda e: e.name):
        if entry.is_dir() and not entry.name.startswith(".") and entry.name not in SKIP_DIRS:
            if not (Path(entry.path) / "README.md").is_file():
                problems.append(Problem(f"skills/{entry.name}/", 0, "skill pack has no README.md"))
    return problems


_CONFLICT_RE = re.compile(r"^(<{7}|>{7})(?: |$)")


def check_conflict_markers(repo: Repo, files: list[Path]) -> list[Problem]:
    """A line that opens or closes a side of a merge conflict (`<<<<<<< HEAD`, `>>>>>>> main`), outside code blocks."""
    problems = []
    for path in files:
        masked = mask_fenced_code(read_text(path))
        for number, line in enumerate(masked.splitlines(), start=1):
            if _CONFLICT_RE.match(line):
                problems.append(Problem(repo.rel(path), number, "merge conflict marker: the conflict was not resolved"))
    return problems


_PACK_VERSION_RE = re.compile(r"^version:[ \t]*[\"']?([^\"'\s#]+)", re.MULTILINE)
_PACK_ENGINE_RE = re.compile(r"^engine:[ \t]*[\"']([^\"']+)[\"']", re.MULTILINE)
_README_ROW_RE = {
    "version": re.compile(r"^\|[ \t]*גרסה[ \t]*\|[ \t]*`?([^|`]+?)`?[ \t]*\|", re.MULTILINE),
    "engine": re.compile(r"^\|[ \t]*מנוע[ \t]*\|[ \t]*`([^`]+)`", re.MULTILINE),
}


def check_pack_readme_versions(root: Path) -> list[Problem]:
    """The table at the top of a pack's README gives the `version` and `engine` of its pack.yaml."""
    skills = root / "skills"
    if not skills.is_dir():
        return []
    problems = []
    for entry in sorted(os.scandir(skills), key=lambda e: e.name):
        pack, readme = Path(entry.path) / "pack.yaml", Path(entry.path) / "README.md"
        if not entry.is_dir() or not pack.is_file() or not readme.is_file():
            continue
        yaml, text = read_text(pack), read_text(readme)
        line = line_index(text)
        rel = f"skills/{entry.name}/README.md"
        for key, pattern, label in (("version", _PACK_VERSION_RE, "גרסה"), ("engine", _PACK_ENGINE_RE, "מנוע")):
            declared = pattern.search(yaml)
            if not declared:
                continue
            row = _README_ROW_RE[key].search(text)
            if not row:
                problems.append(Problem(rel, 0, f"no '| {label} |' row with the pack's {key} ({declared.group(1)})"))
            elif row.group(1).strip() != declared.group(1).strip():
                message = f"'| {label} |' says {row.group(1).strip()}, pack.yaml says {declared.group(1).strip()}"
                problems.append(Problem(rel, line(row.start()), message))
    return problems


def check_adr_status(root: Path) -> list[Problem]:
    adr_dir = root / ADR_DIR
    if not adr_dir.is_dir():
        return []
    problems = []
    for path in sorted(adr_dir.iterdir()):
        if not path.is_file() or not ADR_FILE_RE.match(path.name) or path.name == ADR_TEMPLATE:
            continue
        rel = f"{ADR_DIR}/{path.name}"
        lines = mask_fenced_code(read_text(path)).splitlines()
        for number, line in enumerate(lines, start=1):
            m = ADR_STATUS_RE.search(line)
            if m:
                if not line[m.end() :].strip():
                    problems.append(Problem(rel, number, "the **סטטוס:** line has no value"))
                break
        else:
            problems.append(Problem(rel, 1, "no status line (`- **סטטוס:** מוצעת | התקבלה | ...`)"))
    return problems


# --------------------------------------------------------------------------------------------------
# CHANGELOG rule
# --------------------------------------------------------------------------------------------------


def changed_files(root: Path, base: str, head: str = "HEAD") -> list[str]:
    command = ["git", "-C", str(root), "diff", "--name-only", "--no-renames", "-z", f"{base}...{head}"]
    try:
        result = subprocess.run(command, capture_output=True, check=False)
    except OSError as e:
        raise GitError(str(e)) from e
    if result.returncode != 0:
        raise GitError(result.stderr.decode("utf-8", "replace").strip() or f"exit {result.returncode}")
    return [p for p in result.stdout.decode("utf-8", "replace").split("\0") if p]


# The heading of a released version, "## [0.4.0-beta.2] - 2026-12-21". "## [Unreleased]" has no date.
RELEASED_HEADING_RE = re.compile(r"^## \[(?P<version>[^\]]+)\] - ")


def released_sections(text: str) -> dict[str, tuple[int, list[str]]]:
    """The sections of released versions in a CHANGELOG, by version: the line number of the heading, and the lines
    from the heading up to the next "## [" heading, without trailing blank lines."""
    sections: dict[str, tuple[int, list[str]]] = {}
    current: list[str] | None = None
    for number, line in enumerate(text.splitlines(), 1):
        if line.startswith("## ["):
            match = RELEASED_HEADING_RE.match(line)
            current = None
            if match and match["version"] not in sections:
                current = [line]
                sections[match["version"]] = (number, current)
        elif current is not None:
            current.append(line)
    for _, lines in sections.values():
        while lines and not lines[-1].strip():
            lines.pop()
    return sections


def git_show(root: Path, revision: str, path: str) -> str | None:
    """The text of `path` at `revision`, or None when it is not there."""
    command = ["git", "-C", str(root), "show", f"{revision}:{path}"]
    try:
        result = subprocess.run(command, capture_output=True, check=False)
    except OSError as e:
        raise GitError(str(e)) from e
    return result.stdout.decode("utf-8", "replace") if result.returncode == 0 else None


def merge_base(root: Path, base: str, head: str = "HEAD") -> str:
    command = ["git", "-C", str(root), "merge-base", base, head]
    try:
        result = subprocess.run(command, capture_output=True, check=False)
    except OSError as e:
        raise GitError(str(e)) from e
    if result.returncode != 0:
        raise GitError(result.stderr.decode("utf-8", "replace").strip() or f"exit {result.returncode}")
    return result.stdout.decode().strip()


def check_released_sections(root: Path, base: str) -> list[Problem]:
    """A version released at the merge base keeps its CHANGELOG section as it was. After a release, a merge of main
    puts a line written before it into the released section without a conflict, so it has to be moved by hand."""
    path = root / CHANGELOG
    old_text = git_show(root, merge_base(root, base), CHANGELOG)
    if old_text is None or not path.is_file():
        return []
    new = released_sections(read_text(path))
    problems = []
    for version, (_, old_lines) in released_sections(old_text).items():
        if version not in new:
            problems.append(
                Problem(CHANGELOG, 0, f"the section of [{version}], a version already released, is gone")
            )
            continue
        start, new_lines = new[version]
        if new_lines == old_lines:
            continue
        offset = next(
            (i for i, (a, b) in enumerate(zip(old_lines, new_lines)) if a != b),
            min(len(old_lines), len(new_lines)),
        )
        problems.append(
            Problem(
                CHANGELOG,
                start + offset,
                f"the section of [{version}] changed, but that version was already released: lines of this PR "
                "belong under [Unreleased]. After a release, a merge of main puts lines written before it into the "
                "released section without a conflict. To fix a released section on purpose, label the PR "
                "skip-changelog.",
            )
        )
    return problems


def check_changelog(root: Path, base: str) -> list[Problem]:
    files = changed_files(root, base)
    problems = check_released_sections(root, base) if CHANGELOG in files else []
    code = [f for f in files if f.startswith(CHANGELOG_PATHS)]
    if not code or CHANGELOG in files:
        return problems
    example = ", ".join(code[:3]) + (", ..." if len(code) > 3 else "")
    return [
        Problem(
            CHANGELOG,
            0,
            f"not updated, but {len(code)} file(s) under {' '.join(CHANGELOG_PATHS)} changed since {base} "
            f"({example}). Add an entry under [Unreleased], or label the PR skip-changelog when users "
            "will not notice the change.",
        )
    ]


# --------------------------------------------------------------------------------------------------
# Main
# --------------------------------------------------------------------------------------------------


def _annotation(problem: Problem) -> str:
    def escape(value: str, prop: bool = False) -> str:
        value = value.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
        return value.replace(":", "%3A").replace(",", "%2C") if prop else value

    where = f"file={escape(problem.path.rstrip('/'), True)}"
    if problem.line:
        where += f",line={problem.line}"
    return f"::error {where}::{escape(problem.message)}"


def run(root: Path, changelog_base: str | None = None) -> tuple[list[Problem], str]:
    repo = Repo(root)
    files = list(iter_markdown_files(root))
    problems, links = check_links(repo, files)
    problems += check_conflict_markers(repo, files)
    problems += check_project_map(root)
    problems += check_skill_readmes(root)
    problems += check_pack_readme_versions(root)
    problems += check_adr_status(root)
    if changelog_base:
        problems += check_changelog(root, changelog_base)
    stats = f"{len(files)} Markdown files, {links} links"
    return sorted(set(problems)), stats


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Check links, anchors, conflict markers, the project map, skill READMEs, ADR status and (optionally) "
        "the CHANGELOG rule. Rules: docs/dev/documentation.md."
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path(__file__).resolve().parents[2],
        help="repository root (default: two levels above this script)",
    )
    parser.add_argument(
        "--changelog-base",
        metavar="GIT_REF",
        help="also fail when code changed since GIT_REF (e.g. origin/main) but CHANGELOG.md did not, or when a "
        "section of CHANGELOG.md for a version released at the merge base changed",
    )
    args = parser.parse_args(argv)
    root = args.root.resolve()
    if not root.is_dir():
        print(f"docs-check: not a directory: {root}", file=sys.stderr)
        return 2
    try:
        problems, stats = run(root, args.changelog_base)
    except GitError as e:
        print(f"docs-check: git diff against {args.changelog_base!r} failed: {e}", file=sys.stderr)
        return 2
    for problem in problems:
        print(problem)
    if os.environ.get("GITHUB_ACTIONS") == "true":
        for problem in problems:
            print(_annotation(problem))
    if problems:
        files = len({p.path for p in problems})
        print(f"docs-check: {len(problems)} problem(s) in {files} file(s) ({stats}). Rules: docs/dev/documentation.md")
        return 1
    print(f"docs-check: OK ({stats})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
