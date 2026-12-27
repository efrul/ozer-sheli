# AGENTS.md

Instructions for AI coding agents (Claude Code, Codex, Gemini, Cursor, …) working in this repository.
Humans: see [CONTRIBUTING.md](CONTRIBUTING.md). Both follow the same rules.

## What this is

**Ozer Sheli** ("my assistant") is an **offline, Hebrew-first personal assistant for Android**. It can be the system
default assistant, has a dashboard UI (not a chat), understands Hebrew requests with a rules engine (stage 1) and an
optional imported embedding model (stage 2), and executes **tools defined in data packs** (YAML), not in app code.

Start with [docs/README.md](docs/README.md) and [docs/PROJECT_MAP.md](docs/PROJECT_MAP.md).

## Before you start

Read the plan before writing anything; the decisions are already made there, and the owner expects a new session to know them.

1. `git fetch`, and start one branch: from the branch that the last handoff in
   [agent-sessions.md](docs/dev/agent-sessions.md) names, or from `origin/main` when it names none. Check the open PRs and
   the table in [§3](docs/dev/agent-sessions.md#3-סשנים-במקביל): another session may hold what you are about to change.
2. Always: the section of the version you work on in [docs/roadmap.md](docs/roadmap.md), with its **מצב** block, and the
   last handoff in [agent-sessions.md](docs/dev/agent-sessions.md).
3. By what you change:

| The change | Read first |
|---|---|
| A screen, a component, a widget | [docs/design/README.md](docs/design/README.md), the screen's section in [screens.md](docs/design/screens.md) or [widgets.md](docs/design/widgets.md), its sketch (`design/screenshots/small-phone/`, [design/README.md](design/README.md)), and the open decisions in the reviews (`docs/design/review-*.md`) |
| An item with an id (`U7`, `D10`) | Its row and details in the review, the research it links to, and the ADR if it has one |
| Understanding Hebrew (NLU) | [docs/nlu/README.md](docs/nlu/README.md) and the stage's document |
| A skill pack | The `ozer-pack-author` skill and [docs/skills-system/README.md](docs/skills-system/README.md) |
| Assistant, speech, automations, updates | The document in `docs/platform/`, and its ADR |

4. In the first message, say which of these you read and what they decided about the task. If the task contradicts them, ask.

## Repository layout (short)

| Path | What |
|---|---|
| `core/{nlu,skills,engine,builtins,zim}` | Pure Kotlin/JVM core. **No `android.*` imports.** (ADR-0003) |
| `tools/cli` | `ozer` CLI: `validate`, `test`, `run`, `pack`, `bench`, `learn` |
| `android/{designsystem,data,widgets,app}` | Android app (Compose, M3 Expressive, Glance, Room) |
| `skills/` | Skill packs (`pack.yaml`), `categories.yaml` |
| `schemas/` | JSON Schemas for all formats |
| `nlu-data/` | Hebrew lexicon data, the requests that the learned layer learns from, and the NLU benchmark |
| `docs/` | All documentation (Hebrew), ADRs, research |
| `design/` | HTML design sketches and screenshots |

## Commands

```bash
./gradlew check                                  # all tests + lint
./gradlew :core:nlu:test                         # one module
./gradlew :android:app:assembleDebug             # build the APK
./gradlew :android:app:verifyRoborazziDebug      # screenshot tests
./gradlew :tools:cli:installDist                 # build ozer → tools/cli/build/install/ozer/bin/ozer
ozer validate skills/ && ozer test skills/       # validate and test all packs
ozer run "תזכיר לי מחר בשמונה לקנות חלב"          # see what the NLU produces
python3 tools/docs-check/check_docs.py           # documentation checks (also in CI)
tools/apk-run/run.sh                             # run the app (Robolectric): typed requests, answers, screenshots
```

## Rules

1. **Documentation is mandatory.** A change is not done until its docs are updated next to it. See the table in
   [docs/dev/documentation.md](docs/dev/documentation.md). At minimum: `CHANGELOG.md` `[Unreleased]` for anything
   user-visible, `docs/PROJECT_MAP.md` for new/moved directories or modules, an ADR for architectural decisions.
2. **Language.** Code, identifiers, comments, commit messages and PR titles in English. Docs, UI strings, CHANGELOG
   and release notes in Hebrew. UI copy is gender-neutral: the assistant speaks in first-person past ("כיוונתי"), and
   addresses the user in plural by default. A string that addresses the user also gets its masculine and feminine
   forms in `strings_address.xml` and is shown with `addressedString` ("צורת פנייה"). (ADR-0011)
3. **Commits:** Conventional Commits, `type(scope): summary`. Scopes: `nlu skills engine builtins cli app ui widgets
   assist speech automation updates data design docs release ci build`. One logical change per commit.
4. **One branch, one PR** ([agent-sessions.md §1](docs/dev/agent-sessions.md#1-סדר-העבודה)). Work on one branch, in small
   commits, and push after every step. No PR in the middle, not even a draft: one PR for everything, at the end, and only
   after the owner approved it in the conversation. CI does not run without a PR, so run in the session what it would run
   ([testing.md §6](docs/dev/testing.md#בלי-pr-אותן-בדיקות-בסשן)). The PR's title is in Conventional Commits form, and its
   template checklist is filled in. Never push to `main` or to another session's branch; never force-push shared branches.
5. **Tests are required.** Bug fix → regression test. New tool → ≥10 `examples` + ≥3 `negatives`. NLU change → run
   `ozer bench`; a drop of more than 1 point on any intent blocks the PR. UI change → re-record Roborazzi screenshots.
6. **Skills are data.** Add capabilities as packs (`run.intent` or `run.steps`) first. Add a Kotlin builtin only when
   no intent/steps solution exists, and document it in `docs/skills-system/builtins.md`. (ADR-0004)
7. **Offline.** No network in any understanding or execution path. `INTERNET` is used only by the updater.
8. **Formats are contracts.** Changing `ozer-pack`, `ozer-sentences`, `ozer-plan`, `ozer-model`, `update.json` or
   `catalog.json` requires updating the spec in `docs/`, the schema in `schemas/` (every format but the sentence
   syntax has one), a migration note, and an ADR if breaking.
9. **Secrets.** Never commit keystores, keys, tokens or `.env` files. Signing keys live only in GitHub secrets.
10. **Dependencies** go in `gradle/libs.versions.toml` only, with license noted in `THIRD_PARTY_NOTICES.md`.
11. **Progress is recorded with the change.** Work that implements an item of [docs/roadmap.md](docs/roadmap.md), or
    part of one, ticks it in that version's **מצב** block (a partial item gets a line saying what is in and what is
    left). Work that implements a design-review decision (`D7`, …) adds a row to the review's "מה כבר נכנס" table in
    `docs/design/review-*.md` and takes the decision out of its "עוד לא נכנס" list. Both name the branch until the PR is
    opened at the end, and then the PR's number. A release adds its line to the same **מצב** block.
12. **Private material.** What the repo owner shares in a session (personal logs, other people's code, files with keys
    or tokens) never goes into the repo and is never quoted. Requests written fresh in the same spirit are fine. Don't
    name the owner's private apps.

## Definition of done

- [ ] Everything `ci.yml` runs passed in the session, and CI is green once the PR is open
- [ ] Tests added/updated (and `ozer test` / `ozer bench` when skills or NLU changed)
- [ ] Docs updated per the documentation table, including `CHANGELOG.md` and `docs/PROJECT_MAP.md` when relevant
- [ ] Screenshots re-recorded for UI changes
- [ ] Progress recorded: the roadmap's **מצב** block, and the design review's "מה כבר נכנס" for review decisions
- [ ] Conventional Commit messages; PR template filled

## Skills for agents

- [`.claude/skills/ozer-dev`](.claude/skills/ozer-dev/SKILL.md): how to work in this repo (docs, commits, PRs, tests, releases).
- [`.claude/skills/ozer-pack-author`](.claude/skills/ozer-pack-author/SKILL.md): how to author a skill pack (tools,
  sentences, intents, tests). Portable: works for any AI tool that can read Markdown.
- [`.claude/skills/ozer-run-app`](.claude/skills/ozer-run-app/SKILL.md): run the app in the session with APK-Runner
  (Robolectric), check typed requests and take screenshots. No computer, phone or emulator needed.
- [`docs/dev/agent-sessions.md`](docs/dev/agent-sessions.md): habits that save time, cloud-session recipes, which
  session holds what, and the handoff from the last session.
