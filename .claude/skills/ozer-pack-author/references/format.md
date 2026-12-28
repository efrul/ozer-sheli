# `ozer-pack/1` quick reference

Snapshot of `docs/skills-system/pack-format.md` (engine 0.4). Inside the repo that spec and
`schemas/ozer-pack.schema.json` win if they differ. The schema is closed: any field not listed here is an error,
except `x-*` keys for experiments.

## Contents

1. Layout
2. Manifest
3. Lexicon
4. Lists (enums)
5. Tool fields
6. Params and their types
7. `run`: builtin, intent, steps
8. `confirm`, `say`, placeholders and filters
9. `requires` and `fallback`
10. Examples, negatives and `tests.yaml`
11. Validation rules
12. Versioning

## 1. Layout

```text
skills/<pack-id>/
├── pack.yaml        # required: manifest, lexicon, lists, tools
├── README.md        # required: human description (Hebrew)
├── CHANGELOG.md     # required in the repo
├── tests.yaml       # optional: cross-tool tests (compound requests, context)
└── icons/           # optional: SVG icons
```

`ozer pack` zips the folder into `<pack-id>-<version>.ozpack`, adding `pack.json` (canonical JSON of the same
content) and, for official packs, `SIGNATURE` (ed25519 over `pack.json`). The app imports `.ozpack`, `pack.yaml` or
`pack.json`.

## 2. Manifest

```yaml
format: ozer-pack/1              # required
id: app.youtube                  # required: [a-z0-9]+(\.[a-z0-9_-]+)+ ; equals the folder name
version: 0.1.0                   # required: SemVer
engine: ">=0.1.0"                # required: compatible engine versions
name: { he: "יוטיוב", en: "YouTube" }   # required (he required)
description: { he: "חיפוש וניגון ביוטיוב." }
summary: { he: "לחפש ולנגן סרטונים ביוטיוב" }   # optional, engine 0.5.0: one line, at most 80 characters
category: media                  # default category for the tools; must exist in skills/categories.yaml
tags: [video, search]
author: "your-name"
license: Apache-2.0
homepage: https://example.org
permissions: []                  # every Android permission the pack's builtins or intents need
overrides: []                    # ids of tools from other packs that this pack deliberately replaces
lexicon: { ... }                 # §3
lists: { ... }                   # §4
tools: [ ... ]                   # §5, required, at least one
```

`summary` (optional, engine 0.5.0): one line for someone who doesn't know the pack yet, saying what can be done with it.
The skills screen shows it under the name, like a store's short description. At most 80 characters (`ozer validate`
warns, so `--strict` fails). Without it the screen shows `description`, which stays the full text that search reads.

## 3. Lexicon

Scoped to this pack: its verbs, rules and fillers overlay the global lexicon (`nlu-data/he/`) only while this pack's
tools are compiled and matched. Other packs never see them, so two packs can each define `<app_word>`. An entry with
the name of a global one extends it inside this pack (verb forms are added; a rule becomes another alternative), and
nothing global is removed. Give pack-local verbs and rules specific names (`order_taxi`, `moovit`) so it is clear
which one a template uses.

```yaml
lexicon:
  he:
    verbs:                       # used as ~play
      play:
        fut: [תנגן, תנגני, תנגנו, תשים, תשימי, תשימו]   # 2nd person future: m / f / plural
        imp: [נגן, נגני, נגנו, שים, שימי, שימו]           # imperative
        inf: [לנגן, לשים]                               # infinitive, after "אפשר", "תוכל", "אני רוצה"
    rules:                       # used as <youtube>
      youtube: "(יוטיוב|יו טיוב|יוטוב|youtube)"
    fillers: [דחוף]              # extra skippable words, for this pack's tools only
```

## 4. Lists (enums)

Fixed values with synonyms. A param of type `enum` points to a list; the tool receives the `id`.

```yaml
lists:
  sort:
    - id: newest
      he: [חדש, הכי חדש, חדשים, אחרון]
    - id: popular
      he: [פופולרי, הכי נצפה, הכי פופולרי]
```

The registry qualifies list names as `<pack-id>/<name>`, so two packs can each have a list called `sort`.

An item with `known: places` in place of an `id` stands for the places the user saved in the settings besides home and
work (engine 0.5). On the phone it becomes an item for each of them: its `id` is the place's, and `{name}`, written once
in every form, is what the user calls it. After ב, כ or ל a name is also said without its ה ("הסופר" → "לסופר").

```yaml
lists:
  saved_place:
    - { id: home, he: [הביתה, לבית] }
    - { id: work, he: [לעבודה, למשרד] }
    - { known: places, he: ["ל{name}", "אל {name}"] }
```

`known: shuls` is the same for the synagogues the user saved (`minyanim.next`): `["ב{name}", "בבית הכנסת {name}"]`.
Their neighborhoods are in it too, and the value is then the neighborhood's name.

`places.saved` gives the address or the position of the item's `id`. A tool that is only told where to go does not need
it: a `place` param finds a saved place by itself (§5).

## 5. Tool fields

```yaml
tools:
  - id: youtube.search               # required, unique system-wide; builtin ids share this namespace
    kind: action                     # action (default) | query | trigger | condition
    name: { he: "חיפוש ביוטיוב" }    # required
    description: { he: "…" }         # for the UI and the understanding model: when to use it, and when not
    category: media                  # default: the pack's
    tags: [search]
    params: { ... }                  # §6
    returns: { ... }                 # optional: data for say and for later steps
    run: { ... }                     # §7, required
    confirm: never                   # §8
    say: { he: "…" }                 # §8
    followups: [ ... ]               # §8.1, optional: chips under the result card
    rows: { ... }                    # §8.2, optional: the answer as rows
    ask: { he: "{result.ask}" }      # §8.3, optional: a question at the end of the answer
    requires: { ... }                # §9
    fallback: [youtube.search_web]   # §9
    sentences: { he: [ ... ] }       # required for tools that are spoken; see sentences.md
    examples: [ ... ]                # §10
    negatives: [ ... ]               # §10
    phrasings: [ ... ]               # §10, optional, engine 0.6: more requests, for the learned layer only
```

A tool without `sentences` is **internal**: it is only called from another tool's `steps` or `fallback`, and needs no
examples.

`kind: trigger` and `kind: condition` tools are written **without** the conditional marker: "אני מגיע הביתה", not
"כשאני מגיע הביתה". The engine adds "כש…", "אם…" itself.
A trigger and a condition may read the same words ("הסוללה מתחת ל-20"), and the marker decides: "כש" the trigger,
"אם" the condition. So a trigger's examples are changes ("הסוללה יורדת ל-20"), a condition's are states ("הסוללה מתחת
ל-20"), and whole requests with both markers are checked in `tests.yaml` (§10).

## 6. Params and their types

```yaml
params:
  time:
    type: time
    required: true
    prefer: morning              # time policy: future (default) | morning | daytime ("בערב" alone is 19:00);
                                 # on a date param, calendar (engine 0.5): only a day of a month ("כ״ו בטבת", "5 בינואר"), not "שבת" or "מחר"
    ask: { he: "לאיזו שעה?" }    # question when missing
    suggest: ["07:00", "08:00"]  # ready-made answer chips
  name:
    type: text
    known: automations           # engine 0.5: the value is one of the names the phone knows: automations (text), contacts,
                                 # stops (place), lists, notes, artists. A known name ranks above an equal reading
                                 # ("תפעילו את בוקר טוב"), an unknown one a little lower
                                 # (not an artist: the phone does not know all music). A sentence that is only this
                                 # slot ("{contact}") matches a known name and nothing else. `addresses` (place): a town, a
                                 # street and a house or a site, for a sentence with no word of its own ("ל{destination}")
    known_only: true             # with `known` (or an `app` param, without it): no other name matches in any sentence, so "תפעילו {artist}" is safe,
                                 # and "~add ל{to!} {item}" can stand without a word that says it is a list
  when:
    type: datetime
    as_said: true                # engine 0.5: a day said without a time stays a day, and the value names the calendar
                                 # its date was said by; see below
  label:
    type: text
    required: false
    default: ""
  setting:
    type: enum
    list: setting                # a list from §4
```

| Type | Value in `run` | Fields for templates |
|---|---|---|
| `text` | string | (free text; anchor it with literal words). Without the fillers at its edges, and with `as_said` every word that was said |
| `number`, `integer`, `percent` | number | |
| `duration` | seconds | `{d.minutes}`, `{d.seconds}`, `{d.human}` |
| `time` | `HH:mm` | `{t.hour}`, `{t.minute}` |
| `date` | `yyyy-MM-dd` | `{d.weekday}`, `{d.hebrew}`. Also said as a Hebrew date ("כ״ו בטבת", "כו טבת") or "יום חמישי עוד שבועיים" |
| `datetime` | ISO-8601 | `{w.epochMillis}`, `{w.time}`, `{w.date}`. A day without a time is 09:00, and with `as_said` it stays a day |
| `weekdays` | list of days 1–7 | Sunday = 1. Days that repeat: "כל יום ראשון", "בימי חול", "כל"; one day alone ("ביום חמישי") is a date |
| `boolean` | `true` / `false` | |
| `enum` | the list item's `id` | |
| `contact` | contact object | `{c.query}` as spoken; after `contacts.find`: `{c.name}`, `{c.phone}`, `{c.phoneDigits}`, `{c.intl}` |
| `app` | app object | `{a.query}`, `{a.package}`, `{a.label}` |
| `place` | place object | `{p.query}` is what a map app looks for: the name as spoken, or the address (else the position) of a place saved in the settings. `{p}` alone is always the spoken name. For a saved place also `{p.saved}`, `{p.lat}`, `{p.lon}`; `{p.point}` ("lat,lon") has a value only when the position is all there is |
| `list` | user list | `{l.query}`, `{l.id}`, `{l.name}` |
| `phone`, `url` | string | |
| `expression` | string | Arithmetic: numbers joined by operators ("15 כפול 4", "שורש של 81"). Only arithmetic fills it, so it may stand alone in a template; percentages are not included |

Entity params (`contact`, `app`, `place`, `list`) are captured as the spoken text and resolved at run time. A
placeholder without a field (`{contact}`) renders that text; for anything else name the field, e.g.
`{destination.query|url}`.

**A date as it was said** (`as_said: true` on a `datetime` param, engine 0.5, after 0.5.0-beta.1). A day said without a
time reaches `run` as a day (`2027-07-22`) instead of 09:00, and a day of a month also says which calendar it was said
by, in the notation of RFC 9557: `2027-07-22[u-ca=hebrew]` ("י״ז בתמוז"), `2027-01-05T15:00[u-ca=gregory]` ("ב-5 בינואר
בשלוש"). "מחר" and "ביום שלישי" carry no mark. Every filter and field works on them; `{w.dayOnly}` says whether it is a
day alone, and then `{w.epochMillis}` is its noon. In examples write the day alone (`when: "2027-07-22"`), without the
mark. For an event of a calendar: without a time it takes the whole day, and one on a Hebrew date repeats by it.
In a tool that also has a `time` or a `date` param, the hour or the other day is said in that one, and this param is only
the day: "מחר" of "מחר מעשר עד אחת עשרה".

**Days as they were said** (`as_said: true` on a `weekdays` param, engine 0.6). Only days that nobody said repeat: "ביום שני
ורביעי", and not "כל יום שני" or "בימי שני ורביעי". For an action once on each of the days.

**A text as it was said** (`as_said: true` on a `text` param, engine 0.5, after 0.5.0-beta.1). The value is every word
that was said, with the fillers at its start and end: "שלום" of "כשאני אומר שלום בית". Without the field they are left
out, for in most requests they are not part of what was asked. For words that are kept to be said again.

**A required param with no `ask` and no `default`** has to be said in the request, for the assistant has nothing to ask.
A request without it scores lower (engine 0.6): it does not run, and another tool that fits comes first. Write a value
this way when without it the request is another one, like "הביתה" of "אוטובוס הביתה". For a sentence that must not match
at all without the value, write `{param!}` in it (sentences.md §5).

**Answers to `ask`.** When a required param is missing, the assistant asks its `ask` question and shows the `suggest`
chips. The reply is first understood together with the request ("תזכיר לי לקנות חלב", then "מחר בשמונה"); when that
gives no value, the reply alone is read as a value of the param's type, with the same parsers as slots: "בעשר" is a time
placed by `prefer`, "ב-10" or "בעשירי" an integer, "רבע שעה" a duration. Words that repeat the question are ignored
("באיזה יום בחודש?", then "בעשירי לחודש"). A reply that is clearly another request runs as one, and "עזוב" drops the
question. Inside the repo, check a dialog with `ozer run "<request>" --reply "<answer>"`.

**Kept answers.** An answer to a required `enum` param said with "תמיד" ("תמיד בפרדס") is kept, and the question is not
asked again. Every tool of the pack that asks from the same list shares it; a value said in the request goes first, and
"תשאלו אותי בכל פעם" forgets it. Where that fits the question, offer it as a chip: `suggest: [pardes, sefaria, "תמיד
בפרדס"]`. The format did not change: an engine that does not know this takes the answer for that request only.

**An app by choice** (engine 0.5). The same kept answer fills an `enum` param with a `list` and a `default`, or an
optional one, when the request does not say it, and wins over the `default`: the app `navigate.to` opens, chosen in the
app's "ברירות מחדל" settings. The value "ask" (`*ask` in the engine, never a list id) asks the param's `ask` each time;
with no `ask` the default stays. A tool called from `steps` gets the `default`, not the choice. Older engines always take
the `default`.

**Only what can be done here** (engine 0.5). The question's chips and the settings offer only the entries of a list that
can run on this phone, with nothing to write for it: an `id` that is a package name needs that app; any other is judged by
the step it chooses with `if` (`app == 'waze'`), by its `requires` and by whether an app takes its intent. A `default`
that is not installed becomes the first entry that is, and the only one installed is taken without asking. A pack that
passes the value on as an intent's `package` (`"{app|default:}"`) also gets apps it does not list.

## 7. `run`

Exactly one of `builtin`, `intent`, `steps`.

**builtin**

```yaml
run:
  builtin: notes.create                 # an id from builtins.md
  args: { text: "{text}" }              # optional; default passes the params as they are
```

A value that is exactly one placeholder (`"{time}"`) reaches the builtin with its type: a number, a list, a map. An
optional param that was not said and has no `default` reaches it as no value, and is empty inside text (`"ביטול {text}"`
gives "ביטול "). Before engine 0.4 such a value arrived as the placeholder's own text, `{text}`: a pack that must also run
on older engines writes `"{text|default:}"`.

**intent**

```yaml
run:
  intent:
    action: android.intent.action.SEARCH
    data: null                          # URI template, e.g. "geo:0,0?q={place.query|url}"
    package: com.google.android.youtube # optional: target one app
    component: null                     # optional, engine 0.3.0: "<package>/<class>" or "<package>/.<Class>"
    type: null                          # MIME type
    categories: []
    extras:
      query: "{query}"                                       # string is the default
      android.intent.extra.alarm.HOUR: { int: "{time.hour}" }
      android.intent.extra.alarm.SKIP_UI: { bool: "true" }
    flags: [NEW_TASK]
    target: activity                    # activity | broadcast | service
```

Extra types: `string` (default), `int`, `long`, `bool`, `double`, `stringList`, `intList`. If the app is not
installed, or no activity resolves the intent, the engine moves to `fallback`. When several apps can handle it and
there is no `package`, the user's preferred app is used, otherwise a chooser.

The home screen of an app is `action: android.intent.action.MAIN` with `categories: [android.intent.category.LAUNCHER]`
and its `package`; the assistant fills in the name of the screen.

`component` targets one exported component by name, even when its filter does not declare the action (a shortcut's
target, a screen with no public action). Write it out, without placeholders, in the same package as `package`; find it
with `adb shell dumpsys shortcut` or `dumpsys package <package>`. A pack that uses it starts `engine` at `>=0.3.0`.

**steps**

```yaml
run:
  steps:
    - call: contacts.find               # a tool id, or a builtin id when no tool has it
      args: { query: "{contact.query}" }
      as: c                             # name for the result
    - call: whatsapp.open_chat
      args: { phone: "{c.intl}", text: "{text}" }
      if: "c.found"                     # condition expression (plan-ir)
```

`if` is a small safe expression over earlier steps' results and the tool's params: `c.found`, `!c.found` or
`not(c.found)`, `c.percent < 20`, `destination.saved && now.hour >= 22`, `c.kind in ["mobile", "home"]`. Operators:
`== != < <= > >= && || !`, `not()`, `in [..]`, quoted strings, numbers, `true`/`false`. A step whose `if` is false
is skipped. For an if/else, give two steps opposite conditions:

```yaml
    - call: moovit.route_to_coordinates   # needs coordinates: saved places only
      if: "destination.saved"
    - call: moovit.route_in_maps          # anything else, by name
      if: "!destination.saved"
```

## 8. `confirm`, `say`, placeholders and filters

| `confirm` | Behavior |
|---|---|
| `never` | runs immediately (reversible: torch, timer, note) |
| `ambiguous` | asks only when the score is middling or several tools match |
| `always` | always previews and asks (sending a message, deleting, paying) |

Defaults: `never` for `query`, `ambiguous` for `action`. The user can make it stricter in settings.

```yaml
say:
  he: "פתחתי חיפוש ביוטיוב: {query}"
  he.variants: ["מחפשים ביוטיוב: {query}"]       # optional variety
  he.fail: "לא מצאתי את יוטיוב. אפשר לחפש בדפדפן."
```

Placeholders: `{param}`, `{param.field}`, `{result.field}` (for builtins that return data, or a step's `as` name).
Filters: `|url`, `|digits`, `|intl` (a phone number with its country, "972541234567"; since 0.6), `|upper`, `|lower`, `|hm` (08:00), `|date` (16 בדצמבר), `|relative` (מחר ב-08:00,
ביום שישי), `|day` (the day alone: היום, מחר, ביום שישי, ב-28 בדצמבר; engine 0.3), `|hebdate` (ו׳ בטבת), `|days` (a
`weekdays` value as said: "כל יום ראשון", "בימי חול"), `|default:text`.

Write a prefix letter before a placeholder with a maqaf: `ל-{duration}`. In replies the engine keeps the maqaf only
before digits and non-Hebrew text, as Hebrew is written: "ל-10 דקות", but "לרבע שעה".
An empty value leaves no space of its own in a reply (engine 0.5): "פתחתי ניווט {p.to|default:}." is "פתחתי ניווט." without
one.

The assistant speaks in first-person past ("כיוונתי", "רשמתי", "פתחתי") and stays gender-neutral toward the user.

### 8.1 Follow-ups (`followups`, engine 0.3)

Chips under the result card after the tool succeeded: what people usually ask next. At most 3.

```yaml
followups:
  - label: { he: "להתקשר ל-{contact}" }        # the chip's text; without request it is also the request sent
  - label: { he: "להזכיר גם בערב" }
    request: { he: "להזכיר לי {when|day} בערב {text}" }
    if: "when.hour < 17"                       # optional: shown only when the condition holds
  - label: { he: "עוד משהו לרשימה" }
    request: { he: "להוסיף לרשימת {list}" }
    prefill: true                              # a tap opens the request in the keyboard instead of sending it
```

- Templates use the same names as `say`: params, `result`, steps and `now`. A chip with a placeholder that has no value
  is left out; `|default:` gives an empty one a value. `if` uses the condition language of `steps[].if`.
- The engine reads each request as it will read it when sent: a chip whose request is not understood well enough to
  run, or lacks a required value, is left out. A `prefill` chip is always shown. The chip gets the icon of the tool its
  request is understood as.
- Write labels and requests in the infinitive ("להתקשר", "להוסיף"): the request is shown on the next card as what was
  heard, and the understanding knows the infinitive of every lexicon verb.

### 8.2 Rows (`rows`, engine 0.5)

An answer of several items (calls, lines, departures) is shown as rows under the first sentence of `say`, not as text.
One row for each item of a list in the result:

```yaml
rows:
  each: result.items                          # the list: a field of the result, or of a step (c.items)
  title: { he: "{item.name}" }                # required
  detail: { he: "{item.day} ב-{item.time}" }  # a smaller line under the title
  value: { he: "{item.eta}" }                 # at the row's end, emphasized ("4 דק׳")
  badge: "{item.line}"                        # a short text on a colored tile at the start, such as a line number
  icon: call_missed                           # a Material Symbols name, or a template that gives one
  request: { he: "להתקשר {item.callTo}" }     # a tap sends it, as a follow-up chip does
```

- Templates use the names of `say` and `item`. A row whose title has a placeholder without a value is left out; in the
  other fields such a placeholder leaves the field empty. At most 20 rows.
- `say` stays the whole answer, and only it is spoken: write a head line, up to 3 items and "ועוד N" there.
- A tapped `request` is not checked against the recognizer first, unlike a follow-up: write it so it is understood.

### 8.3 A question at the end (`ask`, engine 0.6)

An answer that people nearly always act on can ask about it: "לחייג לאחת מהן?" after the last calls.

```yaml
ask: { he: "{result.ask}" }     # the names of `say`; with a placeholder without a value nothing is asked
```

- It is about the rows that have a `request`, or without rows about the first follow-up that sends one. A tool with neither
  is an error, unless it has a `prefill` follow-up: then the question asks for the one value that its request lacks. "עוד
  משהו?" with `{ request: { he: "להוסיף פריטים לרשימת {result.list}" }, prefill: true }` adds what is said next, and asks
  again if the tool that ran asks, until "זהו" or "לא". Any words are the value ("להתקשר לרופא"); only a command or a
  question of a few words is a new request.
- It is said after `say` and shown under the rows, and the assistant waits. "כן" sends the only request, or asks which when
  there are more; "השנייה" and "לרונית" pick a row; "לא" ends it. Anything else is a new request.

## 9. `requires` and `fallback`

```yaml
requires:
  apps: [com.waze]                       # all must be installed
  anyApp: [com.google.android.apps.maps, com.waze]
  permissions: [android.permission.CALL_PHONE]
  minSdk: 29
  builtins: [torch.set]                  # builtins this app version must provide
fallback: [navigate.maps, navigate.geo]  # tried in order when this tool can't run
```

A tool whose requirements fail is left out of matching, and shown in the UI with "needs…" and a fix button. Fallback
tools receive the same params, so give them the same param names.

## 10. Examples, negatives and `tests.yaml`

```yaml
examples:
  - "תעיר אותי בשש וחצי"                         # short form: must match this tool
  - text: "תכווני שעון מעורר לרבע לשבע"
    params: { time: "06:45" }                   # expected values; partial is fine
  - text: "תעיר אותי מחר בשבע"
    now: "2026-12-16T22:00"                     # reference time
    params: { time: "07:00" }
negatives:
  - "מה השעה"                                    # must not match this tool
```

A tool's **first three** examples are also what the phone offers to say under "מה אפשר לבקש", in the plural ("תעירו אותי
בשש וחצי"), the first one when it can: make them short, clear and ones that need no "did you mean". What they name (a
contact, an app, a list, a note, an automation, a reminder) is written in their `params` too: the app shows an example
only when all that it names is on the phone, or with a name from the phone in its place ("תתקשרו לאמא" → "תתקשרו לדני").

`phrasings` (optional, engine 0.6) are more requests that people say when they mean this tool, and that the sentences do
not have to match. Only the learned layer reads them: it learns them when the pack is installed, and such a request then
reaches the user as an offer ("התכוונתם ל…?"), never as a run. `ozer test` does not check them. A request that the
sentences match belongs in `examples`.

```yaml
phrasings:
  - "אל תתנו לי לישון אחרי שבע"
  - "יש לי טיסה בחמש, חייבים שאקום"
  - "השכמה בשש"
```

Write them as if different people asked, each in their own words: a question, a wish, a reason and then the request, one
word. Changing only a value or an opening word adds nothing. 40 of them give most of the gain; 200 is the most a tool may
have, because the phone learns them itself.

The layer already knows how people ask for some things that no tool did yet (coffee, email, a taxi, jokes, games, takeaway,
a smart plug). It recognizes such a tool by its first 10 `examples`, so make those the most ordinary requests.

Expected param formats: datetime `"YYYY-MM-DDTHH:MM"`, time `"HH:MM"`, date `"YYYY-MM-DD"`, duration in seconds,
numbers as numbers, enums as their `id`, entities as the spoken text.

`tests.yaml`, for what isn't about one tool:

```yaml
tests:
  - text: "תכוון שעון לשבע ואז תדליק את הפנס"
    plan: { steps: [alarm.set, torch.set] }
  - text: "כל יום בשבע בבוקר תדליק את הפנס אם זה לא שבת"
    plan: { kind: automation, trigger: trigger.time.at, conditions: [not condition.is_shabbat], steps: [torch.set] }
  - context: { lastTool: lists.add }
    text: "ותוסיף גם לחם"
    tool: lists.add
    params: { item: "לחם" }
```

A `plan` checks the compound reading: `kind`, `trigger`, `conditions` and `steps`. A condition said in the negative
("אם זה לא שבת", "אלא אם זה שבת") is written `not <tool id>`.

## 11. Validation rules (`ozer validate`)

| Rule | Severity |
|---|---|
| Schema valid, ids unique, category exists | error |
| Every `{param}` in sentences is in `params`; every required param appears in a sentence or has `ask` | error |
| Every `~verb` and `<rule>` is defined | error |
| `run` points to an existing builtin, an intent has an `action`, steps call existing tools | error |
| A permission a builtin needs is not declared in `permissions` | error |
| `app.query` asks an app written out in `app` and listed in the tool's `requires.apps` or `requires.anyApp` (`app-query`) | error |
| `content.query` reads a provider whose authority is written out in `uri`, not the user's messages, calls, contacts, calendar or settings, with its own args only (`content-query`) | error |
| A tool that sends, calls or deletes, or passes what it read from another app (`app.query`, `content.query`) on to an intent, uses `confirm: always` (`confirm-sensitive`) | warning |
| `engine` starts at the app version that has every builtin the pack runs (`engine-builtin`) | error |
| `engine` starts at the engine that knows every format field the pack uses: `component` needs 0.3.0, a template that is only `{app}` 0.4.0, `prefer: calendar`, `summary`, `rows`, `known` with `automations` or `places`, `as_said` of a `datetime` or a `text`, `{param:rule}` of a text and the `!` of a sentence 0.5.0; `ask` of a tool, the other kinds of `known`, `known_only`, `as_said` of a `time` or of `weekdays`, `{param:rule}` of a place, `{param:4-6}` and `phrasings` 0.6.0 (`engine-feature`) | error |
| `summary` longer than 80 characters (`summary`) | warning |
| At least 3 examples for every tool with `sentences` | error |
| At least 10 examples and 3 negatives for every tool with `sentences` | warning |
| At most 3 `followups` per tool; their templates and conditions are valid | error |
| A `prefill` follow-up without a `request` | warning |
| All examples match and no negative matches (`ozer test`) | error |
| At most 200 `phrasings` per tool, none of them a negative of the tool (`phrasings`) | error |
| `phrasings` of a tool without `sentences`, or one that is written twice or is already an example (`phrasings`) | warning |
| `README.md` exists and mentions every tool | warning |

`ozer validate --strict` (what CI runs) turns every warning into an error.

## 12. Versioning

- Pack `version` is SemVer: sentences and fixes → patch; new tool → minor; renamed tool id or param, or changed
  param type → major.
- `engine` declares the engine versions the pack works with: `>=0.1.0`, `>=0.2.0 <1.0.0`. The app refuses a pack
  that needs a newer engine.
- Start `engine` at the app version that has every builtin the pack runs (the Since column of builtins.md): a pack
  that runs `ringer.set` (0.2) needs `engine: ">=0.2.0"`, or the updater offers it to 0.1 apps, where that tool
  fails. A builtin a tool lists in `requires.builtins` is exempt: older apps leave that tool out.
- `format: ozer-pack/1` changes only when the format itself breaks.
- A pack that uses `followups` or the `|day` filter needs `engine: ">=0.3.0"`: older engines refuse the unknown field.
  The same for `rows`, from `engine: ">=0.5.0"`.
- A pack with a `summary` needs `engine: ">=0.5.0"`: older engines refuse the unknown field. The same for `phrasings`,
  from `engine: ">=0.6.0"`.
- A list item with `known: places` needs `engine: ">=0.5.0"`, and one with `known: shuls` `">=0.6.0"`: in an older engine every
  item must have an `id`.
- A pack whose sentences use `{param!}` or `<rule!>` (sentences.md §5) needs `engine: ">=0.5.0"`: older engines, and
  0.5.0-beta.1, read the `!` as a part of the name and refuse the pack.
- Engine 0.4: an optional param that was not said reaches a builtin as no value, not as the text `{param}` (§7). A
  pack that must also run on older engines writes `"{param|default:}"`.
