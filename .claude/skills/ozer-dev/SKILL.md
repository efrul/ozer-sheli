---
name: ozer-dev
description: How to make any change in the ozer-sheli repository (Ozer Sheli, an offline Hebrew-first Android assistant) so that it is actually done — where each kind of code lives, the mandatory documentation matrix (CHANGELOG, PROJECT_MAP, ADRs, specs and schemas), Conventional Commits, branch and PR flow, which tests and gates each change needs (ozer test, ozer bench, Roborazzi screenshots), and the release process. Use it before editing code, docs, Gradle modules, CI workflows, schemas or skill packs in this repo, before committing or opening a pull request here, and when cutting a release or pre-release, even for a one-line fix, because the documentation and changelog rules apply to every change.
---

# Working in ozer-sheli

Ozer Sheli ("my assistant") is an offline, Hebrew-first personal assistant for Android. It has a dashboard UI (not a
chat), understands Hebrew with a rules engine (stage 1) and an optional imported model (stage 2), and executes tools
that are defined as data packs in YAML, not in app code.

This skill is the working agreement for the repo. The rules exist because the project is built by several people and
several AI agents at once: the docs are the only shared memory, and the gates (tests, benchmark, screenshots) are what
keeps one change from silently breaking another. A change that skips them pushes the cost onto the next person.

## 1. Orient first

Do "Before you start" in `AGENTS.md`: fetch `main`, then read the roadmap section of the version you work on and the
documents for the kind of change (the design language, the screen's spec and its sketch, the review item, the research).
The plan, the sketches and the research hold decisions that are not visible in the code, and redoing them costs the owner
a round of corrections.

Read `docs/PROJECT_MAP.md` before touching anything; it says where every concern lives and is kept current.
The short version:

| Path | What | Hard rule |
|---|---|---|
| `core/{nlu,skills,engine,builtins,zim}` | Pure Kotlin/JVM core | No `android.*` imports (ADR-0003). No network. |
| `tools/cli` | The `ozer` CLI: `validate`, `test`, `run`, `pack`, `bench`, `learn` | Runs the same core code as the app |
| `android/{designsystem,data,widgets,app}` | Compose M3 Expressive app, Room, Glance widgets | `INTERNET` only for the updater |
| `skills/<pack-id>/` | Skill packs (`pack.yaml`) and `categories.yaml` | Capabilities are data first (ADR-0004) |
| `schemas/` | JSON Schemas for every format | Formats are contracts |
| `nlu-data/` | Hebrew lexicon (`he/`), what the learned layer learns from (`phrasings/`) and the NLU benchmark (`benchmark/he/`) | Benchmark is written blind to the templates |
| `docs/` | All documentation, in Hebrew, plus ADRs | Updated next to the change, on the same branch |
| `design/` | HTML design sketches and screenshots | |

When the task is a new capability ("make the assistant do X"), first ask whether it can be a pack: an existing builtin,
an Android intent, or `steps` that chain existing tools. Only when none of those works does it become a Kotlin builtin,
documented in `docs/skills-system/builtins.md`. For writing the pack itself, use the `ozer-pack-author` skill.

## 2. Classify the change, then do all of its parts

Before editing, decide which rows of this table the change hits. Each row lists what "done" means for it. Most changes
hit two or three rows; do every part in the same branch, because the PR checklist and `docs-check` in CI enforce it.

| The change… | Also update | Tests and gates |
|---|---|---|
| Anything a user can see or feel | `CHANGELOG.md` → `## [Unreleased]`, in Hebrew | – |
| Adds, moves or deletes a directory or Gradle module | `docs/PROJECT_MAP.md` (tree, mermaid, "where is…" table) and a `README.md` in the new directory; for a module or a new top-level area also the layout tables in `AGENTS.md` and in §1 of this skill | `python3 tools/docs-check/check_docs.py` |
| Architectural decision, significant dependency, rejected alternative | New ADR in `docs/adr/NNNN-title.md` from `0000-template.md`, plus the index in `docs/adr/README.md` | – |
| A format: `ozer-pack`, `ozer-sentences`, `ozer-plan`, `ozer-model`, `update.json`, `catalog.json` | The spec in `docs/`, the schema in `schemas/`, a migration note, an ADR if breaking, and the copies in `.claude/skills/ozer-pack-author/references/` (and its `scripts/check_pack.py` when validation rules change) | Schema tests, `ozer validate skills/` |
| New builtin | Row in `docs/skills-system/builtins.md`, KDoc, permissions in its spec | Unit test (pure) or Robolectric test (platform) |
| Skill pack | `skills/<id>/README.md`, `skills/<id>/CHANGELOG.md`, bump `version` once per app release (already bumped since the last release: add to that section) | `ozer validate --strict`, `ozer test`, `ozer bench` |
| NLU (normalizer, matcher, lexicon, slot parsers) | `docs/nlu/` if behavior changed | `./gradlew :core:nlu:test`, `ozer bench`: more than 1 point drop on any intent blocks the PR |
| New Android permission | Permissions table in `docs/platform/assistant.md` §4, with the reason | – |
| Screen, component or widget | `docs/design/`, and the sketch when the design changed (it has to work on the small phone too: `docs/design/README.md` §6) | Re-record Roborazzi: `./gradlew :android:app:recordRoborazziDebug`, attach before/after to the PR |
| New term | `docs/glossary.md` | – |
| New dependency | `gradle/libs.versions.toml` only, and its license in `THIRD_PARTY_NOTICES.md` | – |
| Build, test or release step | `docs/dev/` | – |
| Bug fix | – | A regression test that fails before the fix |
| Implements an item of `docs/roadmap.md` (or part of one), or a design-review decision (`D7`, …) | `docs/roadmap.md`: tick the item in the current version's **מצב** block, or say what is in and what is left, with the branch's name until the PR has a number. The review in `docs/design/review-*.md`: a row in "מה כבר נכנס", and take the decision out of "עוד לא נכנס" | – |

The full policy is `docs/dev/documentation.md`; read it if a case is not covered here.

## 3. Write it the project's way

**Language** (ADR-0011). Code, identifiers, comments, KDoc, commit messages, PR titles, `AGENTS.md`, `CLAUDE.md` and
skills are in English. Docs, UI strings, `CHANGELOG.md` and release notes are in Hebrew. Hebrew Markdown files do not
use `<div dir="rtl">` (GitHub detects direction per paragraph); the root `README.md` is the only exception.

**UI copy is gender-neutral.** The assistant speaks in first-person past ("כיוונתי שעון ל-7:00", "רשמתי") and
addresses the user in plural ("אפשר לומר…", "תרצו…") rather than choosing a gender. Prefer neutral forms; when a string
has to address the user, the user's form of address ("צורת פנייה" on the appearance screen) picks plural, masculine or
feminine: write the plural in `strings.xml`, add `<name>_masculine` and `<name>_feminine` to `strings_address.xml` and
to `AddressedStrings`, and show it with `addressedString(...)`. `AddressedStringsTest` fails on a plural string without
its two forms.

**Code.** ktlint with the `intellij_idea` style (`./gradlew ktlintFormat` fixes most of it). Public APIs in `core:*`
get KDoc saying what they return and throw. Comments explain *why*, pointing to an ADR or spec section when the
reason is not obvious. A `TODO` carries an issue number: `// TODO(#42): …`.

**Dependencies** are declared only in `gradle/libs.versions.toml`. Manual DI through `AppGraph` (ADR-0008); don't add a
DI framework without an ADR.

**Never commit** keystores, keys, tokens, `.env` files or `local.properties`. Signing keys live only in GitHub secrets.

## 4. Verify before you commit

```bash
./gradlew check                                  # all JVM/Android tests + ktlint
./gradlew :core:nlu:test                         # a single module, while iterating
./gradlew :tools:cli:installDist                 # builds tools/cli/build/install/ozer/bin/ozer
ozer validate --strict skills/ && ozer test skills/
ozer bench                                       # when NLU or packs changed; compare with nlu-data/benchmark/baseline.json
ozer run "תזכיר לי מחר בשמונה לקנות חלב"          # see what the NLU produces for one sentence
python3 tools/docs-check/check_docs.py           # links, anchors, PROJECT_MAP coverage, pack READMEs
```

If a command can't run in your environment (no Android SDK, no emulator), say so in the PR description rather than
claiming it passed. An improvement in `ozer bench` updates `nlu-data/benchmark/baseline.json` next to the change; a
drop is never written into it without the owner's approval.

While working, run what the change touches: the module's tests, the pack and NLU gates when packs or NLU changed,
screenshots when the UI changed. CI does not run on a branch without a PR (§6), so before the phone trial and the PR run
once everything that `ci.yml` runs: the commands are in `docs/dev/testing.md` §6.
Never run `recordRoborazziDebug` in the same Gradle invocation as `verifyRoborazziDebug` or `check`.
Numbers quoted in docs (benchmark results and the like) are as of the change; don't chase them later
(`docs/dev/documentation.md`, "מספרים").

## 5. Commit

Conventional Commits, one logical change per commit, subject in English, imperative, lower case, no period:

```text
<type>(<scope>): <what changed>

<why, when it isn't obvious>

Refs #12
```

- **types:** `feat`, `fix`, `docs`, `test`, `refactor`, `perf`, `build`, `ci`, `chore`.
- **scopes:** `nlu skills engine builtins cli app ui widgets assist speech automation updates data design docs release
  ci build`.
- **Breaking change:** `feat(skills)!: …` and a `BREAKING CHANGE:` line in the body.

Good: `feat(nlu): parse Hebrew ordinal dates`, `fix(skills): accept "תדליקי" in torch.set`,
`docs(adr): record choice of ONNX Runtime for stage 2`.
Bad: `update stuff`, `Fixed bug.`, `feat: nlu + widgets + docs` (three changes in one commit).

Docs that belong to a change go in the same commit as the change, or in a commit right next to it on the same branch.

## 6. One branch, one pull request

The owner's decision (2026-12-24), in `docs/dev/agent-sessions.md` §1:

- One branch for all the work of the session, in small commits, pushed after every step: a session can be closed in the
  middle, and what was not pushed is lost. Never push to `main` or to another session's branch; never force-push a
  shared branch.
- No PR in the middle, not even a draft. One PR for everything, at the end, and only after the owner approved it in the
  conversation. Before it: everything that `ci.yml` runs passed in the session, and the owner tried the APK on the phone
  (`docs/dev/release.md` §7). What the trial finds is fixed on the same branch.
- Title in Conventional Commits form (it becomes the squash commit). Description may be in Hebrew.
- Fill in `.github/pull_request_template.md`: what and why, how it was tested, the documentation checklist, screenshots
  for UI changes, `ozer bench` numbers for NLU changes.
- Record progress with each change (§2): most features tick an item in the roadmap's **מצב** block, and many add a row to
  the design review. The next session and the repo owner learn what is done from those two documents, not from the PR
  list. They name the branch until the PR is opened, and then its number.
- Labels: add `breaking` or `skip-changelog` (only for changes no user can notice) when they apply.
- A change users can see or feel: run the app with `tools/apk-run/run.sh` (skill `ozer-run-app`) and attach screenshots.
- Cloud sessions (only `gh api` works, no tag pushes, Maven Central 429s, the design tools): `docs/dev/agent-sessions.md`.
- Squash merge, when CI is green, and then check that `main` is green too.
- Before you stop: write in `docs/dev/agent-sessions.md` what was done, what is left, what was not checked and the next
  step, and push.

## 7. Releases

Versions follow SemVer from `0.1.0`. The `VERSION` file holds the base version; tags add a suffix:
`v0.1.0-alpha.1` → GitHub pre-release and the beta update channel; `v0.1.0` → latest release and the stable channel.
`versionCode = MAJOR·1,000,000 + MINOR·10,000 + PATCH·100 + (alpha N | beta 30+N | rc 60+N | final 99)` (ADR-0012).

1. CI green on `main` and no benchmark drop.
2. In `CHANGELOG.md`, turn `[Unreleased]` into `## [0.1.0-alpha.1] - YYYY-MM-DD` and open a new `[Unreleased]`. In the
   same PR, add a `[x] 0.1.0-alpha.1 שוחררה (YYYY-MM-DD)` line to the version's **מצב** block in `docs/roadmap.md`, and
   update the status line at the top of `README.md`.
3. PR `chore(release): 0.1.0-alpha.1`; after merge, tag `v0.1.0-alpha.1` on `main` and push the tag. Where tags
   cannot be pushed (a cloud session), start the release without a tag push instead:
   `gh api -X POST repos/efrul/ozer-sheli/actions/workflows/release.yml/dispatches -f ref=main -f 'inputs[version]=0.1.0-alpha.1'`
   (on a computer: `gh workflow run release.yml -f version=0.1.0-alpha.1`). The workflow checks the version,
   makes the tag and runs the release on it; `inputs[dry_run]=true` only checks.
4. `release.yml` builds, signs, tests and publishes the APK, `update.json`, signed packs with `catalog.json`, the CLI,
   the `ozer-pack-author` zip and `SHA256SUMS`.
5. After a final release, bump `VERSION` to the next version in a PR.

Details, signing and the pre-release checklist: `docs/dev/release.md`.

## 8. Mistakes that keep recurring

- Code change without a `CHANGELOG.md` line: CI fails unless the PR has `skip-changelog`.
- New directory without a `PROJECT_MAP.md` entry: `docs-check` fails.
- `import android.…` in `core/*`, or any network call outside the updater: rejected in review, because the core must run
  in the CLI and offline.
- A capability added as a Kotlin builtin when an intent or `steps` would do: it can no longer be updated without an
  app release, which is exactly what packs are for.
- Hebrew identifiers in code, or English UI strings: see §3.
- Gendered UI copy ("תרצה", "בחר"): use plural or neutral forms, and give a string that addresses the user its
  masculine and feminine forms (§3).
- Editing a spec without its schema (or the reverse), or without the copy under `ozer-pack-author/references/`.
- Claiming a check passed when it was not run.
- Merging a feature without ticking it in the roadmap's **מצב** block, or a design decision without its row in the
  review's "מה כבר נכנס": the plan then says nothing is done. In 0.3 the status block was first written only after
  items 1–3 and most of the design work had been merged.
