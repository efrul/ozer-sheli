"""Unit tests for check_docs.py. Run: python3 -m unittest discover -s tools/docs-check"""

from __future__ import annotations

import contextlib
import io
import shutil
import subprocess
import tempfile
import textwrap
import unittest
from pathlib import Path

import check_docs as cd


def write(root: Path, rel: str, content: str = "") -> Path:
    path = root / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(textwrap.dedent(content).lstrip("\n"), encoding="utf-8")
    return path


class SlugTest(unittest.TestCase):
    def test_hebrew_and_numbers(self) -> None:
        self.assertEqual(cd.github_slug("4. הרשאות"), "4-הרשאות")
        self.assertEqual(cd.github_slug("מדדי הצלחה ל-1.0"), "מדדי-הצלחה-ל-10")
        self.assertEqual(cd.github_slug("1. לוח הבית (במקום צ'אט)"), "1-לוח-הבית-במקום-צאט")

    def test_punctuation_case_and_spaces(self) -> None:
        self.assertEqual(cd.github_slug("Conventional Commits"), "conventional-commits")
        self.assertEqual(cd.github_slug("3.2 Restricted settings / ECM"), "32-restricted-settings--ecm")
        self.assertEqual(cd.github_slug("snake_case & kebab-case!"), "snake_case--kebab-case")
        self.assertEqual(cd.github_slug("Android 13–17"), "android-1317")  # en dash is punctuation

    def test_hebrew_punctuation_is_dropped_and_niqqud_kept(self) -> None:
        self.assertEqual(cd.github_slug("צה״ל וגרש׳"), "צהל-וגרש")
        self.assertEqual(cd.github_slug("בֹּקֶר"), "בֹּקֶר")
        self.assertEqual(cd.github_slug("אל־על"), "אלעל")  # maqaf is a dash, not "-"

    def test_duplicates(self) -> None:
        slugger = cd.Slugger()
        self.assertEqual([slugger.slug(t) for t in ("דוגמה", "דוגמה", "דוגמה")], ["דוגמה", "דוגמה-1", "דוגמה-2"])
        slugger = cd.Slugger()
        self.assertEqual([slugger.slug(t) for t in ("a", "a-1", "a")], ["a", "a-1", "a-2"])


class HeadingTextTest(unittest.TestCase):
    def test_inline_markdown(self) -> None:
        self.assertEqual(cd.heading_text("3. `update.json`"), "3. update.json")
        self.assertEqual(cd.heading_text("2. תחביר התבניות (`ozer-sentences/1`)"), "2. תחביר התבניות (ozer-sentences/1)")
        self.assertEqual(cd.heading_text("**Bold** and *em* and [link](x.md)"), "Bold and em and link")
        self.assertEqual(cd.heading_text("`__init__` file"), "__init__ file")
        self.assertEqual(cd.heading_text("snake_case_name"), "snake_case_name")
        self.assertEqual(cd.heading_text("a &amp; b <span>c</span> ![img](i.png)"), "a & b c")

    def test_headings_in_code_are_ignored(self) -> None:
        text = """
        # Title

        ```bash
        # not a heading
        ```

        Setext heading
        --------------

        ## Closed ##
        """
        titles = [t for _, t in cd.iter_headings(textwrap.dedent(text))]
        self.assertEqual(titles, ["Title", "Setext heading", "Closed"])

    def test_list_item_and_table_are_not_setext(self) -> None:
        text = "- item\n---\n\n| a | b |\n---\n"
        self.assertEqual(list(cd.iter_headings(text)), [])

    def test_anchors_include_html_ids(self) -> None:
        anchors = cd.collect_anchors('# Title\n\n<a id="Custom-Anchor"></a>\n')
        self.assertEqual(anchors, {"title", "custom-anchor"})


class MaskTest(unittest.TestCase):
    def test_masking_keeps_offsets(self) -> None:
        text = "a `[x](y.md)` b\n```\n[z](w.md)\n```\n<!-- [c](d.md) -->\n"
        masked = cd.mask_markdown(text)
        self.assertEqual(len(masked), len(text))
        self.assertEqual(masked.count("\n"), text.count("\n"))
        self.assertEqual(list(cd.iter_links(masked)), [])

    def test_double_backtick_span(self) -> None:
        masked = cd.mask_code_spans("``a ` [x](y.md)`` [real](r.md)")
        self.assertEqual([d for _, d in cd.iter_links(masked)], ["r.md"])

    def test_unclosed_backtick_is_text(self) -> None:
        masked = cd.mask_code_spans("it`s [real](r.md)")
        self.assertEqual([d for _, d in cd.iter_links(masked)], ["r.md"])

    def test_span_does_not_cross_blank_line(self) -> None:
        masked = cd.mask_code_spans("one ` tick\n\n[real](r.md) `")
        self.assertEqual([d for _, d in cd.iter_links(masked)], ["r.md"])

    def test_front_matter_is_masked(self) -> None:
        masked = cd.mask_fenced_code("---\nname: [x](y.md)\n---\n[z](z.md)\n")
        self.assertEqual([d for _, d in cd.iter_links(masked)], ["z.md"])

    def test_link_forms(self) -> None:
        text = (
            '[a](a.md "title") ![img](i.png) [b](<with space.md>) [c](c_(1).md)\n'
            "[ref]: r.md\n[^1]: footnote text\n<a href=\"h.md\">h</a> <img src='s.png'>\n"
        )
        self.assertEqual(
            sorted(d for _, d in cd.iter_links(cd.mask_markdown(text))),
            sorted(["a.md", "i.png", "<with space.md>", "c_(1).md", "r.md", "h.md", "s.png"]),
        )


class RepoTestCase(unittest.TestCase):
    def setUp(self) -> None:
        self.root = Path(tempfile.mkdtemp(prefix="docs-check-")).resolve()

    def tearDown(self) -> None:
        shutil.rmtree(self.root)

    def problems(self, changelog_base: str | None = None) -> list[str]:
        found, _ = cd.run(self.root, changelog_base)
        return [str(p) for p in found]

    def minimal_repo(self) -> None:
        write(
            self.root,
            "docs/PROJECT_MAP.md",
            """
            # מפה
            ```text
            ├── docs/
            ├── core/
            │   └── nlu/        :core:nlu
            └── tools/cli/
            ```
            """,
        )
        write(self.root, "settings.gradle.kts", 'include(":core:nlu")\ninclude(":tools:cli")\n')
        (self.root / "core" / "nlu").mkdir(parents=True)
        (self.root / "tools" / "cli").mkdir(parents=True)


class LinkCheckTest(RepoTestCase):
    def test_links_and_anchors(self) -> None:
        self.minimal_repo()
        write(
            self.root,
            "docs/a.md",
            """
            # מסמך א

            ## 2. פרק שני

            [ok](b.md#3-updatejson) [self](#2-פרק-שני) [dir](../core/) [root](/docs/b.md)
            [missing](nope.md) [bad anchor](b.md#4-nope) [encoded](b.md#3-update%6Ason)
            [external](https://example.com/x.md) [mail](mailto:a@b.c) `[code](nope.md)`

            ```
            [fenced](nope.md)
            ```
            """,
        )
        write(self.root, "docs/b.md", "# ב\n\n## 3. `update.json`\n")
        self.assertEqual(
            self.problems(),
            [
                "docs/a.md:6: broken link: nope.md (no such file or directory: docs/nope.md)",
                "docs/a.md:6: missing anchor #4-nope in docs/b.md",
            ],
        )

    def test_case_sensitive_paths(self) -> None:
        self.minimal_repo()
        write(self.root, "docs/a.md", "[x](B.md)\n")
        write(self.root, "docs/b.md", "# b\n")
        self.assertEqual(
            self.problems(), ["docs/a.md:1: broken link: B.md (no such file or directory: docs/B.md)"]
        )

    def test_link_outside_repository(self) -> None:
        self.minimal_repo()
        write(self.root, "docs/a.md", "[x](../../outside.md)\n")
        self.assertEqual(self.problems(), ["docs/a.md:1: link leaves the repository: ../../outside.md"])

    def test_anchor_hint(self) -> None:
        self.minimal_repo()
        write(self.root, "docs/a.md", "## Conventional Commits\n\n[x](#conventional-comits)\n")
        self.assertEqual(
            self.problems(),
            ["docs/a.md:3: missing anchor #conventional-comits (did you mean #conventional-commits?)"],
        )

    def test_skips_build_outputs_and_nested_worktrees(self) -> None:
        self.minimal_repo()
        write(self.root, "core/nlu/build/report.md", "[x](nope.md)\n")
        write(self.root, "node_modules/pkg/README.md", "[x](nope.md)\n")
        write(self.root, ".claude/worktrees/agent/.git", "gitdir: /elsewhere\n")
        write(self.root, ".claude/worktrees/agent/docs/a.md", "[x](nope.md)\n")
        write(self.root, ".github/pull_request_template.md", "[x](nope.md)\n")
        self.assertEqual(
            self.problems(),
            [".github/pull_request_template.md:1: broken link: nope.md (no such file or directory: .github/nope.md)"],
        )


class StructureCheckTest(RepoTestCase):
    def test_clean_minimal_repo(self) -> None:
        self.minimal_repo()
        self.assertEqual(self.problems(), [])

    def test_project_map(self) -> None:
        self.minimal_repo()
        write(
            self.root,
            "settings.gradle.kts",
            """
            include(":core:nlu")
            // include(":core:commented")
            include(
                ":tools:cli",
                ":android:app",
            )
            """,
        )
        (self.root / "android" / "app").mkdir(parents=True)
        (self.root / "build").mkdir()
        (self.root / ".github").mkdir()
        self.assertEqual(
            self.problems(),
            [
                "android/: top-level directory is not mentioned in docs/PROJECT_MAP.md",
                "settings.gradle.kts:5: module :android:app (android/app/) is not mentioned in docs/PROJECT_MAP.md",
            ],
        )

    def test_missing_project_map(self) -> None:
        self.assertEqual(
            self.problems(),
            ["docs/PROJECT_MAP.md: missing (every directory and module must be listed there)"],
        )

    def test_conflict_markers(self) -> None:
        self.minimal_repo()
        write(
            self.root,
            "docs/merged.md",
            """
            # merged

            <<<<<<< HEAD
            ours
            =======
            theirs
            >>>>>>> main

            ```text
            <<<<<<< HEAD
            ```
            >>>>>>>> not a marker
            """,
        )
        self.assertEqual(
            self.problems(),
            [
                "docs/merged.md:3: merge conflict marker: the conflict was not resolved",
                "docs/merged.md:7: merge conflict marker: the conflict was not resolved",
            ],
        )

    def test_skill_readme(self) -> None:
        self.minimal_repo()
        write(self.root, "docs/PROJECT_MAP.md", "docs/ core/ tools/ skills/ :core:nlu :tools:cli\n")
        write(self.root, "skills/notes/pack.yaml", "format: ozer-pack/1\n")
        write(self.root, "skills/notes/README.md", "# notes\n")
        write(self.root, "skills/timers/pack.yaml", "format: ozer-pack/1\n")
        write(self.root, "skills/categories.yaml", "categories: []\n")
        self.assertEqual(self.problems(), ["skills/timers/: skill pack has no README.md"])

    def test_pack_readme_versions(self) -> None:
        self.minimal_repo()
        write(self.root, "docs/PROJECT_MAP.md", "docs/ core/ tools/ skills/ :core:nlu :tools:cli\n")
        pack = 'format: ozer-pack/1\nid: core.{0}\nversion: "0.3.1"   # bumped once per release\nengine: ">=0.5.0"\n'
        table = "# {0}\n\n| | |\n|---|---|\n| גרסה | {1} |\n| מנוע | `{2}` (בגלל `rows`) |\n"
        for name in ("same", "old", "engine", "norows"):
            write(self.root, f"skills/{name}/pack.yaml", pack.format(name))
        write(self.root, "skills/same/README.md", table.format("same", "`0.3.1`", ">=0.5.0"))
        write(self.root, "skills/old/README.md", table.format("old", "0.3.0", ">=0.5.0"))
        write(self.root, "skills/engine/README.md", table.format("engine", "0.3.1", ">=0.3.0"))
        write(self.root, "skills/norows/README.md", "# norows\n")
        write(self.root, "skills/categories.yaml", "categories: []\n")
        self.assertEqual(
            self.problems(),
            [
                "skills/engine/README.md:6: '| מנוע |' says >=0.3.0, pack.yaml says >=0.5.0",
                "skills/norows/README.md: no '| גרסה |' row with the pack's version (0.3.1)",
                "skills/norows/README.md: no '| מנוע |' row with the pack's engine (>=0.5.0)",
                "skills/old/README.md:5: '| גרסה |' says 0.3.0, pack.yaml says 0.3.1",
            ],
        )

    def test_adr_status(self) -> None:
        self.minimal_repo()
        write(self.root, "docs/adr/0000-template.md", "# ADR-NNNN\n")
        write(self.root, "docs/adr/0001-good.md", "# ADR-0001\n\n- **סטטוס:** התקבלה\n")
        write(self.root, "docs/adr/0002-missing.md", "# ADR-0002\n\nסטטוס: התקבלה\n")
        write(self.root, "docs/adr/0003-empty.md", "# ADR-0003\n\n- **סטטוס:**   \n")
        write(self.root, "docs/adr/0004-other-style.md", "# ADR-0004\n\n- **סטטוס**: מוצעת\n")
        write(self.root, "docs/adr/README.md", "# ADRs\n")
        self.assertEqual(
            self.problems(),
            [
                "docs/adr/0002-missing.md:1: no status line (`- **סטטוס:** מוצעת | התקבלה | ...`)",
                "docs/adr/0003-empty.md:3: the **סטטוס:** line has no value",
            ],
        )


@unittest.skipIf(shutil.which("git") is None, "git is not installed")
class ChangelogTest(RepoTestCase):
    def git(self, *args: str) -> None:
        subprocess.run(
            ["git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", *args],
            cwd=self.root,
            check=True,
            capture_output=True,
        )

    def setUp(self) -> None:
        super().setUp()
        self.minimal_repo()
        write(self.root, "CHANGELOG.md", "# יומן שינויים\n\n## [Unreleased]\n")
        self.git("init", "-q", "-b", "main")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "base")
        self.git("checkout", "-q", "-b", "feature")

    def test_code_change_without_changelog_fails(self) -> None:
        write(self.root, "core/nlu/src/A.kt", "class A\n")
        write(self.root, "docs/x.md", "# x\n")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "change")
        problems = self.problems("main")
        self.assertEqual(len(problems), 1)
        self.assertTrue(problems[0].startswith("CHANGELOG.md: not updated, but 1 file(s) under"), problems[0])
        self.assertIn("core/nlu/src/A.kt", problems[0])

    def test_code_change_with_changelog_passes(self) -> None:
        write(self.root, "tools/cli/Main.kt", "fun main() {}\n")
        write(self.root, "CHANGELOG.md", "# יומן שינויים\n\n## [Unreleased]\n\n- כלי חדש\n")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "change")
        self.assertEqual(self.problems("main"), [])

    def test_docs_only_change_passes(self) -> None:
        write(self.root, "docs/x.md", "# x\n")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "docs")
        self.assertEqual(self.problems("main"), [])

    def commit(self, message: str) -> None:
        self.git("add", "-A")
        self.git("commit", "-q", "-m", message)

    def test_released_sections(self) -> None:
        text = (
            "# יומן\n\n## [Unreleased]\n\n- חדש\n\n## [0.2.0] - 2026-02-01\n\nגרסה.\n\n- א\n\n\n"
            "## [0.1.0] - 2026-01-01\n\n- ישן\n"
        )
        sections = cd.released_sections(text)
        self.assertEqual(list(sections), ["0.2.0", "0.1.0"])
        self.assertEqual(sections["0.2.0"], (7, ["## [0.2.0] - 2026-02-01", "", "גרסה.", "", "- א"]))
        self.assertEqual(sections["0.1.0"], (14, ["## [0.1.0] - 2026-01-01", "", "- ישן"]))

    def test_line_moved_into_a_release_by_a_merge_fails(self) -> None:
        head = "# יומן שינויים\n\n## [Unreleased]\n\n"
        old = "## [0.1.0] - 2026-01-01\n\n- ישן\n"
        self.git("checkout", "-q", "main")
        write(self.root, "CHANGELOG.md", head + "### נוסף\n\n- א\n\n" + old)
        self.commit("a line on main")
        self.git("checkout", "-q", "-B", "feature")
        write(self.root, "core/nlu/src/A.kt", "class A\n")
        write(self.root, "CHANGELOG.md", head + "### נוסף\n\n- א\n- ב\n\n" + old)
        self.commit("the branch adds its line")
        # main releases 0.2.0, and the branch merges main: git puts "- ב" into 0.2.0 without a conflict.
        self.git("checkout", "-q", "main")
        release = "## [0.2.0] - 2026-02-01\n\nגרסה.\n\n### נוסף\n\n- א\n\n"
        write(self.root, "CHANGELOG.md", head + release + old)
        self.commit("release 0.2.0")
        self.git("checkout", "-q", "feature")
        self.git("merge", "-q", "--no-edit", "main")
        self.assertEqual((self.root / "CHANGELOG.md").read_text(encoding="utf-8").splitlines()[11], "- ב")
        problems = self.problems("main")
        self.assertEqual(len(problems), 1, problems)
        self.assertTrue(problems[0].startswith("CHANGELOG.md:12: the section of [0.2.0] changed"), problems[0])
        # Moved under [Unreleased], it passes.
        write(
            self.root,
            "CHANGELOG.md",
            head + "### נוסף\n\n- ב\n\n" + release + old,
        )
        self.commit("move the line")
        self.assertEqual(self.problems("main"), [])

    def test_release_and_unreleased_lines_pass(self) -> None:
        old = "## [0.1.0] - 2026-01-01\n\n- ישן\n"
        self.git("checkout", "-q", "main")
        write(self.root, "CHANGELOG.md", "# יומן שינויים\n\n## [Unreleased]\n\n- א\n\n" + old)
        self.commit("a line on main")
        self.git("checkout", "-q", "-B", "feature")
        released = "# יומן שינויים\n\n## [Unreleased]\n\n## [0.2.0] - 2026-02-01\n\n- א\n\n" + old
        write(self.root, "CHANGELOG.md", released)
        self.commit("release 0.2.0")
        self.assertEqual(self.problems("main"), [])
        write(self.root, "core/nlu/src/A.kt", "class A\n")
        write(self.root, "CHANGELOG.md", released.replace("## [Unreleased]\n", "## [Unreleased]\n\n- ב\n"))
        self.commit("a line after the release")
        self.assertEqual(self.problems("main"), [])

    def test_released_section_removed_fails(self) -> None:
        self.git("checkout", "-q", "main")
        released = "# יומן שינויים\n\n## [Unreleased]\n\n## [0.1.0] - 2026-01-01\n\n- ישן\n"
        write(self.root, "CHANGELOG.md", released)
        self.commit("a release on main")
        self.git("checkout", "-q", "-B", "feature")
        write(self.root, "CHANGELOG.md", "# יומן שינויים\n\n## [Unreleased]\n\n- ישן\n")
        self.commit("drop the section")
        self.assertEqual(
            self.problems("main"),
            ["CHANGELOG.md: the section of [0.1.0], a version already released, is gone"],
        )

    def test_bad_ref_is_a_usage_error(self) -> None:
        with contextlib.redirect_stderr(io.StringIO()) as err, contextlib.redirect_stdout(io.StringIO()):
            status = cd.main(["--root", str(self.root), "--changelog-base", "no-such-ref"])
        self.assertEqual(status, 2)
        self.assertIn("no-such-ref", err.getvalue())


class MainTest(RepoTestCase):
    def test_exit_status_and_output(self) -> None:
        self.minimal_repo()
        with contextlib.redirect_stdout(io.StringIO()) as out:
            self.assertEqual(cd.main(["--root", str(self.root)]), 0)
        self.assertIn("docs-check: OK", out.getvalue())
        write(self.root, "docs/a.md", "text\n[x](missing.md)\n")
        with contextlib.redirect_stdout(io.StringIO()) as out:
            self.assertEqual(cd.main(["--root", str(self.root)]), 1)
        self.assertIn("docs/a.md:2: broken link: missing.md", out.getvalue())

    def test_annotation_escaping(self) -> None:
        problem = cd.Problem("docs/a,b.md", 3, "50% broken\nlink")
        self.assertEqual(cd._annotation(problem), "::error file=docs/a%2Cb.md,line=3::50%25 broken%0Alink")


if __name__ == "__main__":
    unittest.main()
