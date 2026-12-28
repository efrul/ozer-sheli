# Writing Hebrew sentences (`ozer-sentences/1`)

Snapshot of `docs/nlu/stage1-rules.md` §1–§3 (engine 0.1). Inside the repo that spec wins if they differ.

## Contents

1. What the matcher does for you
2. Template syntax
3. Verbs (`~verb`)
4. Rules (`<rule>`), lists and fillers
5. Slots: typed vs free text
6. Hebrew pitfalls
7. How matches are scored
8. A worked example

## 1. What the matcher does for you

Every request goes through normalization before matching, so templates stay short:

- Niqqud, cantillation and direction marks (RLM/LRM from speech recognition) are removed; geresh and gershayim are
  unified (`'` → `׳`, `"` → `״`).
- Final letters compare equal to regular ones (ך=כ, ם=מ, ן=נ, ף=פ, ץ=צ). Full and defective spelling compare equal
  for fuzzy matching (כישלון=כשלון).
- Prefix letters are split off when the remaining stem is known: ו, ה, ב, כ, ל, מ, ש and combinations (וה, וב, כש,
  וכש, שה, של…). Words that only look prefixed are protected (בית, לחם, מים, שמש, כלב…).
- Fillers can be skipped anywhere: "בבקשה", "תוכל", "אממ", "יאללה", "אני רוצה ש", "רגע".
- Numbers in words get a numeric reading ("שלוש וחצי" = 3.5), and digits are tokenized with their prefix
  ("ב-10" → ב + 10). Times (`7:30`) and phone numbers (`054-1234567`) are single tokens.
- Fuzzy matching forgives small spelling and speech errors on words the template expects at that point: כ/ח/ך, כ/ק,
  ט/ת, ס/ש, א/ע/ה, ב/ו cost little; a missing or extra ו/י costs little; words of up to 3 letters must match exactly.

So: **don't** write `[ה]פנס`, `[ו]תדליק`, "בבקשה", punctuation, or spelling variants of the same word. Do write real
synonyms ("פנס", "אור", "פלאש") and real word-order variants.

## 2. Template syntax

| Syntax | Meaning | Example |
|---|---|---|
| `word` | a literal word (fuzzy, with prefix handling) | `שעון` |
| `(a\|b\|c d)` | alternatives; each alternative is a sequence | `(תעיר\|הער) אותי` |
| `[a]`, `[a\|b]` | optional | `[שעון] [מעורר]` |
| `{param}` | a slot; its type comes from the tool's `params` | `{time}` |
| `ל{param}` | a prefix glued to a slot: matches "לאמא", "ל-אמא", "ל אמא" | `ל{contact}` |
| `[ל\|ב]{param}` | an optional choice of glued prefixes | `[ל\|ב]{time}` |
| `{param:rule}` | a text whose first word (or first two, "יום הולדת") is one of the rule's, which stays in the value (engine ≥0.5.0); a `text` or a `place` param | `{title:event_noun}` |
| `{param:4-6}` | a whole number of four to six digits (engine ≥0.6.0); an `integer` param | `{line:1-3} {code:3-6}` |
| `~verb` | every form of a verb from the lexicon | `~remind` |
| `<rule>` | a named sub-pattern from the global or the pack's lexicon | `<alarm_word>` |
| `{param!}`, `<rule!>` | must be said: without the value or the words there is no match (§5, engine 0.5) | `{work!} {place}` |

A prefix glued to a **word or rule** (not a slot) is written as a separate token, because the matcher splits it off
the input: `(ב|עם) <waze>` matches "בוויז", "ב-waze" and "עם וויז".

## 3. Verbs (`~verb`)

A verb entry lists the forms people use to address the assistant:

```yaml
lexicon:
  he:
    verbs:
      play:
        fut: [תנגן, תנגני, תנגנו]      # 2nd person future: masculine, feminine, plural
        imp: [נגן, נגני, נגנו]         # imperative
        inf: [לנגן]                    # infinitive: "אפשר לנגן", "אני רוצה לנגן"
```

`~play` then matches all of them, and also ש + future ("שתנגן") through the prefix splitter.

Verbs in the global lexicon (`nlu-data/he/verbs.yaml`; check the file for the current list) include: `remind`, `set`,
`set_alarm`, `wake`, `call`, `dial`, `send`, `write`, `add`, `put`, `remove`, `delete`, `open`, `close`, `turn_on`,
`turn_off`, `navigate`, `drive`, `play`, `stop`, `pause`, `show`, `tell`, `say`, `search`, `find`, `calculate`,
`convert`, `count`, `cancel`, `undo`, `repeat`, `check`, `mark`, `create`, `save`, `note`, `remember`, `read`, `start`,
`raise`, `lower`.

When a verb is missing, define it in your pack's `lexicon.he.verbs` rather than spelling out forms in every template.
A pack's lexicon is visible only to its own templates, and an entry named like a global one extends that one instead
of defining a new one. So give pack-local verbs and rules specific names (`order_taxi`, `moovit`).

## 4. Rules (`<rule>`), lists and fillers

- **Rules** name a sub-pattern you reuse: `youtube: "(יוטיוב|יו טיוב|יוטוב|youtube)"`, then `<youtube>` in templates.
  Rules may use the full syntax, including optional parts and other rules.
- **Lists** (for `enum` params) map synonyms to a fixed id. Put every way people say the value, including English and
  transliteration: `wifi: [וויפי, ווי פיי, wifi, אינטרנט אלחוטי]`. The tool receives the id.
- **Fillers** in a pack's lexicon are skippable words for that pack's tools only (e.g. "דחוף" for reminders). Global
  fillers already cover politeness and hesitation.
- **Two words that only count together** are written as one: `(הדרך|המסלול) הכי מהירהלהגיע` matches "הדרך הכי מהירה להגיע",
  and not "הדרך הכי מהירה להירדם". A long template still scores high when one of its words is missing (§7), so a last word
  that decides what the request means should not stand alone.

## 5. Slots: typed vs free text

Typed slots parse their own Hebrew and score better, so use them whenever the value has a shape:

| Type | Understands |
|---|---|
| `time` | "שבע", "7:30", "שבע וחצי", "רבע לשמונה", "בשמונה בערב", "בצהריים" |
| `duration` | "עשר דקות", "רבע שעה", "שעה וחצי", "90 שניות", "דקה"; a number alone, up to 180, is minutes ("טיימר 15") |
| `date` | "מחר", "מחרתיים", "ביום שישי", "ב-25 בדצמבר", "בעוד שבוע" |
| `datetime` | a date and a time together, or relative: "בעוד עשרים דקות", "מחר בשמונה" |
| `number`, `percent` | digits and number words, masculine and feminine ("שלוש", "שלושה"), "חצי" |
| `enum` | the synonyms in its list |
| `contact`, `app`, `place`, `list` | a short span of text, resolved at run time |

A free `text` slot takes whatever is left between its neighbors, so:
- Anchor it with literal words on at least one side, preferably both: `~remind [לי] {when} {text}` works because
  `when` is typed; `{text}` alone would match every request.
- Never put two free slots next to each other (`{contact} {text}`): separate them with a literal word or a prefix
  (`ל{contact} [ש]{text}`).
- Prefer a typed slot at one end of a free one, so the boundary is unambiguous.
- Where from and where to are said in either order, so write both in the sentence:
  `(מ{origin} ל{destination}|ל{destination} מ{origin})`. From engine 0.6 the name of a place ends before the start of a
  trip ("ליבנה | מאשקלון"), by a list of places (`nlu-data/he/places.yaml`), and a name such as "קריית מלאכי" stays
  whole. A start that the tool can do without is `[מ{origin}]`, and is read only when its מ is said.

A slot or a word that was not said is skipped at a cost, and the assistant asks for it: "תזכיר לי לקנות חלב" has no time.
That is wrong when the missing part is what says which tool this is and free text stands next to it: `~open [את] {work}
{place}` would read "תפתח את הדלת" as an unnamed book with the place "הדלת". Mark such a part with `!`, from engine 0.5:
- `{work!}`: no value from the list, no match.
- `<in_library!>`, with `in_library: "(ב|עם) (ספרייה|הספרייה)"`: none of the rule's words or prefixes is skipped.
- Don't mark a value the assistant can ask for. A pack that uses the mark needs `engine: ">=0.5.0"`; 0.5.0-beta.1 and
  older refuse it.

One exception, from engine 0.4: a template that is only an `app` slot, `"{app}"`, matches a request that is exactly the
name of an installed app ("מחשבון", "וואטסאפ בבקשה", "המצלמה") and nothing else. Only fillers and punctuation may come
with the name. `core.apps` uses it so that an app's name alone opens it; a pack that writes one needs
`engine: ">=0.4.0"`, because an older engine reads it as free text that takes any short request.

## 6. Hebrew pitfalls

- **Gender and number of the user's address.** People say תדליק, תדליקי, תדליקו, הדלק, הדליקי, and "להדליק" after
  "אפשר". `~verb` covers this; when writing a literal verb, list all of them.
- **Gender of number words.** "שלוש דקות" vs "שלושה ימים": the number parser reads both; don't list numbers in
  templates.
- **Imperative ה is not the article.** הדלק, התקשר, הזכר start with ה as part of the verb; the splitter knows not to
  remove it.
- **"של" and "שם" are words, not ש + stem.** They're protected; don't try to work around them.
- **Speech-recognition output** has spaced prefixes ("ב סלון"), English words for app names ("WhatsApp", "Waze"),
  digits instead of words, and dropped or added ו/י. Put examples of each in `examples`; the matcher already handles
  the patterns, the examples prove it.
- **Questions vs commands.** "כמה סוללה יש" is a query; "תכבה את הפנס" is an action; "מה השעה" belongs to no
  alarm tool. Keep near misses like these in `negatives`.
- **Conditional markers.** "כש…", "אם…", "אחרי ש…" make a request an automation; the engine splits them off. Don't put
  them in an action tool's templates.

## 7. How matches are scored

The score is the harmonic mean of how much of the request was explained and how much of the template was found:

```text
userCoverage = matchedUserWeight / totalUserWeight
refCoverage  = matchedRefWeight  / totalRefWeight
score        = 2 / (1/userCoverage + 1/refCoverage)
```

A template word that was not said counts 1.0 on the template side and a slot 0.5, unless it is marked with `!`: then there
is no match. An exact word weighs 1.0; a fuzzy match weighs 1.0 minus its cost; a skipped filler counts 0.1 on the
input side; an unknown skipped word costs a full 1.0; text captured in a free slot counts on neither side; a
recognized typed slot gets a 0.5 bonus on both sides. Ties go to: the higher score, then fewer free-text slots, then
less free text, then more literal words, then the more specific tool.

What this means when writing:
- Templates that are mostly free text score well on everything, which is why they steal requests. Anchor them.
- An optional word you add only helps when people actually say it; otherwise it changes nothing.
- Leave outside `[ ]` at least one word that says which tool it is. A request in which only the optional parts, question
  words ("מתי", "כמה"), names and an hour were found is not taken as this tool's, so `[~check] [לי] אוטובוס ל{place}`
  does not match "תבדוק את רשימת המטלות".
- When two tools compete for a request, add it as a negative to the wrong one and a more specific template to the
  right one, then run `ozer test` on both packs.

## 8. A worked example

Request forms collected first:

```text
תשים ביוטיוב שירים של עומר אדם · תחפשי ביוטיוב מתכון לשקשוקה · אפשר לחפש ביו טיוב איך מחליפים צמיג
יוטיוב הרצאות על בינה מלאכותית · תחפש לי סרטונים של חתולים ב-YouTube
```

Templates that cover them without overreaching:

```yaml
lexicon:
  he:
    rules:
      youtube: "(יוטיוב|יו טיוב|יוטוב|youtube)"
tools:
  - id: youtube.search
    params:
      query: { type: text, required: true, ask: { he: "מה לחפש ביוטיוב?" } }
    sentences:
      he:
        - "~search [לי] (ב|עם) <youtube> [את] {query}"
        - "~search [לי] [את] {query} (ב|עם) <youtube>"
        - "(שים|תשים|תשימי|תשימו) [לי] (ב|עם) <youtube> {query}"
        - "<youtube> {query}"
```

"אפשר לחפש" is covered by `~search` (its infinitive) plus the filler "אפשר". "תפתח את יוטיוב" does not match: no
`~search` and no `{query}`, so it stays with `apps.open`, and goes into `negatives` to prove it.
