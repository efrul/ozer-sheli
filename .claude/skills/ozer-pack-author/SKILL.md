---
name: ozer-pack-author
description: Teaches how to add a capability to the Ozer Sheli Hebrew voice assistant by writing a skill pack (a pack.yaml in the ozer-pack/1 format) — choosing between a builtin, an Android intent or chained steps, writing Hebrew sentence templates, params, examples and negatives, permissions and confirmation, then validating, testing, documenting and packaging it. Use it whenever someone wants the assistant to do something new ("make my assistant open Moovit…", "add a tool that…", "תוסיף לעוזר יכולת ש…", "תלמד את העוזר ל…"), to fix a tool that misunderstands a request or add sentences or examples, or to edit anything under skills/, even if they never say "pack", "skill" or "YAML".
---

# Authoring skill packs for Ozer Sheli

Ozer Sheli is an offline, Hebrew-first assistant for Android. It does not have capabilities hard-coded: every tool it
can run comes from a **skill pack**, a YAML file that says which Hebrew sentences mean the tool, which parameters to
pull out of them, and what to run. Packs can be updated or imported from a file without a new app version, which is
why new capabilities should be packs whenever possible.

When a request arrives, the rules engine matches it offline against every tool's `sentences`, fills the `params`, and
runs the tool's `run`: a **builtin** (code in the app), an **Android intent** (another app does the work), or
**steps** (a chain of other tools). The `examples` and `negatives` you write are both the tests and the training data
for the optional understanding model, so their quality matters as much as the templates.

This skill works in two settings:
- **Inside the ozer-sheli repo** (you can run `ozer`): follow the workflow below, and deliver as in step 10.
- **Elsewhere** (a chat with an AI tool, the user uploaded this skill as a zip): produce `pack.yaml`, `README.md` and
  `CHANGELOG.md` in a folder named after the pack id, and check it with `scripts/check_pack.py`. The user imports the
  result on the phone (Skills → Import) or sends it as a PR.

References, read when you reach the step that needs them:

| File | Read it when |
|---|---|
| `references/format.md` | Writing any part of `pack.yaml`: every field, param types, filters, `run` kinds, `confirm`, `requires` |
| `references/sentences.md` | Writing `sentences`, `lexicon` and `lists`: template syntax and Hebrew-specific guidance |
| `references/builtins.md` | Deciding whether a builtin already does the job, and what args it takes |
| `references/android-intents.md` | Driving another app: finding its intents and deep links, a catalog of known ones |
| `references/example-pack.yaml` | You want a complete, valid pack to start from |
| `scripts/check_pack.py` | Checking a pack without the `ozer` CLI (step 8). Run it rather than reading it |

Inside the repo, the specs under `docs/skills-system/` and `docs/nlu/stage1-rules.md` are authoritative; the
references are snapshots of them for use outside the repo.

## Workflow

### 1. Pin down the capability

Before writing YAML, write down in plain words:
- **5 or more real ways** people would say it, in Hebrew, including feminine and plural forms, short forms ("טיימר 5
  דקות"), indirect requests ("אפשר ל…"), and the way speech recognition mangles them.
- **What should happen**, and which app or data it touches.
- **The parameters** and their types (a time? a contact? free text?), which are required, and what to ask when one is
  missing.
- **What it is not**: the closest requests that must *not* trigger it. These become `negatives`.

If the user's description is vague ("something for the bus"), ask one or two concrete questions about what they would
say and what they expect to see, rather than guessing.

### 2. Check it doesn't exist already

Search `skills/*/pack.yaml` for a tool that does this or something close (`grep -rn "id: " skills/`, or search a
characteristic word). Run `ozer run "<one of the sentences>"` to see what the assistant does today. Adding sentences
or examples to an existing tool is often the whole fix, and duplicating a tool makes the two compete.

### 3. Decide where it lives

- **An existing pack** when it belongs to the same domain (another navigation tool → `core.navigation`).
- **A new pack** for a new domain or a specific app. The pack id is lowercase, dot-separated, and is also the folder
  name: `skills/app.moovit/pack.yaml`. `core.*` ids are reserved for the project's own packs; app-specific packs use
  `app.<name>`; personal or community packs use any other prefix (`my.`, `community.`).
- **Tool ids** are `area.verb` (`youtube.search`, `bus.next`) and unique across all packs. Builtin ids share the same
  namespace, so don't reuse one unless the tool simply wraps that builtin.
- **Category** from `skills/categories.yaml` (`navigation`, `time/alarms`, `productivity/notes`, `media`, …). Adding a
  category is a separate change.

### 4. Choose how it runs

Go down this list and take the first that works:

1. **A builtin already does it** (notes, reminders, lists, torch, volume, calculations, Hebrew calendar…):
   `run: { builtin: <id>, args: {…} }`. See `references/builtins.md`.
2. **An installed app can do it through an intent or deep link** (navigate, play, search inside an app, open a
   screen): `run: { intent: {…} }`, with `requires` naming the app and a `fallback` for when it's missing. See
   `references/android-intents.md` for how to find an app's intents.
3. **It's a combination of existing tools** (find a contact, then open WhatsApp with their number): `run: { steps: [...] }`.
4. **None of these**: it needs new Kotlin code in the app (a new builtin). Don't invent a builtin id; it will fail
   validation and can't run. Describe what the builtin would need to do (inputs, outputs, Android API, permission) and
   file it as a capability request instead.

Prefer the intent route for anything another app owns: the assistant never needs network access or that app's
credentials, and the user stays in control of the final action.

### 5. Write the tool

Start from `references/example-pack.yaml` or a similar tool in `skills/`, and fill in (details in `references/format.md`):

- `name` and `description` in Hebrew. The description tells both the UI and the understanding model when to use the
  tool, so say what it does and, if there is a near neighbor, how it differs ("בלי זמן; עם זמן זו תזכורת").
- The pack's `summary`: one line of at most 80 characters, for someone who doesn't know the pack, saying what can be
  done with it ("לחפש ולנגן סרטונים ביוטיוב"). Neutral wording, no gender. It needs `engine: ">=0.5.0"`.
- `kind`: `action` changes something, `query` only answers; `trigger` and `condition` are for automations.
- `params`, each with a `type`, `required`, and an `ask` question when required. Use typed slots (`time`, `duration`,
  `number`, `date`, `contact`, `app`, `place`, `enum`) whenever the value has structure: they parse Hebrew numbers and
  times ("רבע לשמונה", "עשרים דקות") and score better than free `text`.
- `confirm`: `never` for reversible things (torch, timer, a note); `always` for anything that sends, deletes or spends;
  `ambiguous` (the default for actions) asks only when the match is uncertain.
- `say`: what the assistant answers. Speak in first-person past and stay gender-neutral: "כיוונתי שעון ל-{time|hm}",
  "רשמתי", "פתחתי חיפוש". Address the user in plural if at all ("אפשר לומר…"). Add `he.fail` with a useful hint.
- `followups` (optional, up to 3): chips under the result card for what people usually ask next, such as
  "להתקשר ל-{contact}" after a contact's number. Write them in the infinitive; a chip whose request the assistant would
  not understand is left out. See `references/format.md` §8.1 (needs `engine: ">=0.3.0"`).
- `requires`: apps (`apps` all needed, `anyApp` at least one), permissions, `minSdk`. A tool whose requirements fail
  is hidden from matching rather than failing at run time.
- `permissions` at the pack level: every Android permission any of its builtins or intents needs.

### 6. Write the sentences

Details and Hebrew pitfalls are in `references/sentences.md`. The short version:

```yaml
sentences:
  he:
    - "~search [לי] (ב|עם) <youtube> [את] {query}"
    - "~search [לי] [את] {query} (ב|עם) <youtube>"
    - "(שים|תשים|תשימי|תשימו) [לי] (ב|עם) <youtube> {query}"
```

- `~verb` expands to every person, gender and form of a verb from the lexicon (תחפש, תחפשי, תחפשו, חפש, לחפש, שתחפש).
  Use it instead of listing forms by hand. If the verb you need is missing, define it in the pack's `lexicon` under a
  specific name (`order_taxi`, not `order`): a pack's lexicon is visible only to its own templates, and a name that
  exists globally extends that entry rather than creating a new one.
- `(a|b)` alternatives, `[a]` optional, `{param}` a slot, `ל{param}` a prefix glued to a slot, `<rule>` a named
  pattern from the lexicon. A prefix glued to a word or rule is written as its own token: `(ב|עם) <youtube>` matches
  both "ביוטיוב" and "עם יוטיוב".
- Don't write ה or ו prefixes, fillers ("בבקשה", "יאללה", "תוכל"), punctuation or spelling variants: the matcher
  handles them, and writing them adds nothing but noise.
- Anchor every free `{text}` slot with literal words. A template that is just `{text}`, or two free slots side by side,
  matches almost anything and will steal other tools' requests.
- 3 to 8 templates per tool is typical. Cover word order variants rather than synonyms the lexicon already covers.

### 7. Write examples and negatives

At least **10 examples** and **3 negatives** per tool that has sentences (fewer than 3 examples is an error; fewer than
10, or fewer than 3 negatives, fails CI, which runs `--strict`). Internal tools (no `sentences`, only called from
`steps` or `fallback`) need none.

```yaml
examples:
  - "תחפש ביוטיוב שירים של עומר אדם"                  # must match this tool
  - text: "תשימי ביוטיוב מתכון לשקשוקה"
    params: { query: "מתכון לשקשוקה" }                 # expected values (partial is fine)
  - text: "תזכיר לי מחר בשמונה לקנות חלב"
    now: "2026-12-16T14:00"                            # reference time for time-dependent params
    params: { when: "2026-12-17T08:00" }
negatives:
  - "תפתח את יוטיוב"                                  # must not match this tool (apps.open owns it)
```

Make examples sound like people: mix masculine, feminine and plural forms, imperative, future and infinitive, polite
and blunt, digits and number words, an English app name, a typo or a speech-recognition error ("יו טיוב"). Give
`params` on at least two or three, so slot boundaries are tested. Negatives are the near misses from neighboring tools,
not random sentences: they are what keeps two tools from fighting over the same request.

From engine 0.6 a tool may also have `phrasings`: requests that the sentences do not match, which only the learned layer
learns from, so that it can offer the tool ("התכוונתם ל…?"). Forty requests in the words of forty different people help a
lot (`references/format.md` §10). They need `engine: ">=0.6.0"`. In this repo write them in `nlu-data/phrasings` instead.

### 8. Validate and test

Inside the repo:

```bash
./gradlew :tools:cli:installDist                 # once; ozer is then tools/cli/build/install/ozer/bin/ozer
ozer validate --strict skills/<pack-id>          # schema, references, permissions, quality rules
ozer test skills/<pack-id>                       # every example matches, every negative doesn't
ozer run "תחפש ביוטיוב שירים של עומר אדם"          # the interpretation and plan for one sentence
ozer run "תזכיר לי לקנות חלב" --reply "מחר בשמונה"  # an `ask` question and its answer, in one conversation
ozer test skills/ && ozer bench                  # the new pack didn't break other tools
```

When an example fails, look at what `ozer run` returned before changing anything: a wrong tool usually means a
missing negative elsewhere or an over-broad template; a right tool with wrong params usually means a slot needs a
literal word next to it. Fix the templates, not the examples, unless the example was unrealistic. `ozer bench` must not
drop more than 1 point on any other intent.

Without the CLI (outside the repo, or before `ozer` is built), run the bundled checker from this skill's folder:

```bash
python3 scripts/check_pack.py path/to/<pack-id> --strict   # needs PyYAML; jsonschema adds the schema check
```

It reports what `ozer validate` would (ERROR, WARNING; `--strict` fails on warnings as CI does) plus hints about
common mistakes: fillers in templates, unanchored free slots, URIs without `|url`, missing `he.fail`. Fix the errors
and warnings and weigh the hints. It cannot run the matcher, so then read each example against the templates by hand
and say in your answer that `ozer test` has not been run.

### 9. Document and version

- `skills/<pack-id>/README.md` in Hebrew: what the pack does, a table with version, engine, category, permissions and
  apps, then a section per tool (description, params, how it runs, a few examples), and notes on limits. The "גרסה"
  and "מנוע" rows give `version` and `engine` exactly as in `pack.yaml` (the engine in backticks, a note after it is
  fine); in the repo, `docs-check` fails when they differ.
- `skills/<pack-id>/CHANGELOG.md` with a `## [x.y.z] - YYYY-MM-DD` section listing what was added, changed or fixed.
- `version` in `pack.yaml` follows SemVer: new sentences or fixes → patch; a new tool → minor; a renamed tool or
  param, or a changed param type → major. Inside the repo a pack is bumped once per app release: if its version already
  went up since the last release, add to that version's section instead of bumping again.
- Inside the repo also: a line in the root `CHANGELOG.md` under `[Unreleased]`, and `docs/PROJECT_MAP.md` when you
  add a new pack folder.

### 10. Deliver

- **Repo:** a branch, Conventional Commits (`feat(skills): add YouTube search pack`, `fix(skills): …`), and one PR at the
  end, after the owner approved it (`AGENTS.md`, rule 4), that fills in the template and pastes the `ozer test` summary.
  CI runs validate, test and bench on every pack, but only once there is a PR: until then run them yourself.
- **Without a PR:** `ozer pack skills/<pack-id>` produces `<pack-id>-<version>.ozpack`. A single `pack.yaml` can also be
  imported directly: on the phone, Skills → Import. The review screen shows the permissions and tools before anything
  is enabled, and the pack is marked as imported.

## Before you hand it over

- [ ] Every `{param}` in a sentence is defined in `params`; every required param appears in a sentence or has `ask`.
- [ ] Every `~verb` and `<rule>` exists in the global lexicon or the pack's `lexicon`.
- [ ] `run` uses a real builtin id, or an intent with an `action`, or steps that call real tools.
- [ ] Permissions declared; `requires` and `fallback` set for anything that depends on an installed app.
- [ ] `confirm: always` on anything that sends, deletes or pays.
- [ ] `say` is first-person past and gender-neutral, with a `he.fail`.
- [ ] 10+ realistic examples (some with `params`), 3+ near-miss negatives, per tool with sentences.
- [ ] README and CHANGELOG written, `version` bumped, and the README's "גרסה" row says the new version.
- [ ] Validation and tests run, or you said plainly that they could not be run.

## Safety

Packs are data, but they can still do harm through what they launch. Don't write tools that send messages, place
calls, delete data or make purchases without `confirm: always`. Don't put personal data (phone numbers, addresses,
tokens) in a pack; read them from contacts or settings at run time. Don't point intents at URLs that collect data, and
don't add network access: the assistant's understanding and execution paths are offline by design.
