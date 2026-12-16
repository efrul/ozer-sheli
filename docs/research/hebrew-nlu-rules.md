> **Research note (planning phase, 2026-12-16).** Written in English by a research agent; claims are tagged as verified/unverified inside. Summarized in Hebrew in the planning docs. Do not treat as final decisions; see `docs/adr/`.

# Rule-based Hebrew intent + slot recognition (offline, Kotlin/Android): research notes

Checked 2026-12-16 against PyPI, Maven Central, raw.githubusercontent.com and HF. "Unverified" = not confirmed from a primary source here. "Tested" = I ran the code.

## 1. Template/grammar systems to borrow from

**hassil 3.13.1** (2026-11-30, Apache-2.0; https://raw.githubusercontent.com/home-assistant/hassil/main/docs/template_syntax.md)
- **Syntax:** `(a|b)`, `[x]` (= `(x|)`), permutations `(a; b)`, `{list}`/`{list:slot}`, `<rule>` expansion rules, inline ranges `{10..100,10:seconds}`, `{@list}` captures.
  - Lists: `in/out` synonyms with `context`/`metadata`; `range` (with `multiplier`, `fractions`); `wildcard: true`.
  - Also: `skip_words`, `requires_context`/`excludes_context`, `required_keywords` prefilter.
- **Matching:** exact after case-fold and punctuation strip. List values go in a trie; range number words come from unicode-rbnf.
- **Ranking:** metadata key → longest non-wildcard `best_slot_name` → fewer wildcards → more literal text → less wildcard text → intent name.
- **Fuzzy history:**
  - 3.1.0 (Jul 2025) added `FuzzyNgramMatcher`: per-intent order-4 Kneser-Ney n-grams trained on sampled templates, slot values replaced through a trie, plus keyword boosts.
  - Home Assistant shipped it as the 2025.9 "fuzzy matcher", English only (https://www.home-assistant.io/blog/2025/10/22/voice-chapter-11).
  - Removed in 3.9/3.10 (Jul 2026); 3.13.1 has no fuzzy code. Where it lives now is unverified.
  - No niqqud or geresh normalization.

**OHF-Voice/intents, Hebrew** (home-assistant-intents 2026.12.1, Apache-2.0; `data/he.json`): 22 intents.
- Prefixes are written attached: `[ה]{name}`, `ב{area}`, `ל{timer_minutes:minutes} דקות`, `[ו]{timer_seconds:seconds}`, `[ש]{timer_name:name}`.
- Verbs are enumerated per gender: `(הדלק|הדליקי|הדלקה|להדליק|תדליק[י])`, `כב[ה|י]`.
- Adjective inflections share one value: פתוח/פתוחה/פתוחים/פתוחות → `open`.
- `skip_words`: אנא, נא, בבקשה, `את[ה] יכול[ה]`, `תוכל[י]`, אפשר.
- This does not cover ASR splits ("ב סלון", "ב-סלון"), spelling variants, or prefixes on wildcards.

**Dicio** (Android/Kotlin, GPL-3.0, app 4.2; https://raw.githubusercontent.com/Stypox/dicio-android/master/README.md)
- **Skill files:** `skill_definitions.yml` declares `specificity` (high/medium/low), sentence ids and typed captures (`string`, and `duration` on master). Per-language `<skill>.yml` files use: `a|b`, `x?`, `(…)`, in-word variations `<e|g?>mail` (useful for inflection), `.name.` captures, and `"word"` for diacritics-sensitive words.
- **Build:** a Gradle plugin compiles the files to Kotlin (`Sentences.Timer[lang]`). A skill is `SkillInfo` + `StandardRecognizerSkill` + `generateOutput()`; `getNextSkills()` gives follow-up context.
- **Score (`StandardScore.kt`):** DP over (construct, position).
  - `2.0·userMatched − 1.1·userWeight + 2.0·refMatched − 1.1·refWeight`. It is linear, so pruning stays optimal.
  - 0..1 score = harmonic mean `2/(uW/uM + rW/rM)`. Captures have weight 0.
- **`SkillRanker`:** HIGH >0.85; otherwise MEDIUM >0.90 or HIGH >0.80; otherwise LOW >0.90, MEDIUM >0.80 or HIGH >0.70; otherwise fallback.
- No Hebrew.

**Others**
- **Adapt** (Apache-2.0; OVOS fork 1.0.9): `.voc`/`.rx` keyword entities with `require`/`optionally`/`one_of`. Confidence = Σ entity confidences ÷ number of tags.
- **Padatious** (neural `.intent`/`.entity`) and **Padacioso** 1.0.0 (regex drop-in), both Apache-2.0. OVOS confidence tiers are 0.85/0.65/0.45.
  - Padacioso's `fuzz=True` is a cheap trick worth copying: it adds template variants with each word replaced by `*`, plus a leading/trailing `*`, at a penalty of ≥0.25.
- **Rhasspy 2** `sentences.ini`: `[opt]`, `(a | b)`, `{tag:value}`, `in:out`, `<rule>`, `$slots`, `(0..100)`, `!int`. `fsticuffs` (FST) skips unknown words; `fuzzywuzzy` compares against all generated sentences.
- **Picovoice Rhino** (proprietary, free tier): `$type:slot`, `@macro`, `[choice]`, `(optional)`, `*`, `pv.*` built-ins. Languages EN/FR/DE/IT/JA/KO/ZH/PT/ES, **no Hebrew**.
- **Snips NLU** 0.20.2 (2020, Apache-2.0, unmaintained): deterministic regex parser (`ignore_stop_words`, `max_queries`) with an ML fallback. No Hebrew.

**Adopt:**
- hassil's YAML model and tie-breaks.
- Dicio's compiled graph, partial-match linear score and specificity tiers.
- Adapt-style keyword prefilter.
- Snips' deterministic-then-ML cascade (stage 2).

## 2. Hebrew morphology for matching

**Normalization** (Unicode categories tested):
1. NFKD, then strip `\p{Mn}` (cantillation U+0591–05AF; points U+05B0–05BD, 05BF, 05C1–05C2, 05C4–05C5, 05C7) and `\p{Cf}` (bidi marks; RLM appears in Google-ASR output).
2. Map Yiddish ligatures װ→וו, ױ→וי, ײ→יי (they don't decompose). Maqaf U+05BE → `-`.
3. Geresh `'`, `’`, `` ` ``, `´` → ׳; gershayim `"`, `“`, `”`, `''` → ״ (between Hebrew letters).
4. Final-letter-folded index key (ך→כ, ם→מ, ן→נ, ף→פ, ץ→צ); keep the surface form.

**Prefixes:**
- Letters ו, ה, ב, כ, ל, מ, ש, typically in the order ו → ש/כש → ב/כ/ל/מ → ה. Fixed exceptions: מש (משהגעתי), לכש.
- Stacks: וה, וב, ול, ומ, וש, כש, וכש, שה, שב, של, מה, מש, כשה, ושה, ושב, ומה, ולכש.
- The article is elided after ב/כ/ל (בבית = ב+ה+בית), so בה…/לה… are almost never prefix+article.
- Before digits and Latin script prefixes take a hyphen: ב-10, ה-20, ל-WhatsApp.

**Safe stripping:**
- Generate splits of ≤3 prefix letters from the allowed stacks and leave a stem of ≥2 letters.
- Accept a split only if the stem is in the vocabulary (template literals, list values, number words, function words) or is digits/Latin.
- Always keep the unsplit reading, with a bonus.
- Traps: בית, בן, לב, לחם, לילה, מים, מה, מי, של, שם, שמש, כל, כלב, כן, הם.
- The ה of hif'il/hitpa'el imperatives is not an article (הדלק, התקשר, הזכר); the infinitive ל belongs to the verb (להזכיר).

**Suffixes: don't strip them; pre-generate the forms instead.**
- Plural ים/ות; dual יים (שעתיים, יומיים, שבועיים, חודשיים, שנתיים, פעמיים); construct ־י/־ת (שעוני, רשימת); gender/number ־ה/־ת/־ית/־ים/־ות.
- Possessive (־י, ־ך…) and object suffixes (תזכירני, העירני) are literary. Speech uses שלי…, לי/אותי.

**Command verb paradigms.** Columns: future 2m/2f/2pl, imperative, infinitive. Also generate ש+future (שתזכיר) and ו- variants.

| meaning | future | imperative | infinitive |
|---|---|---|---|
| remind | תזכיר/תזכירי/תזכירו | הזכר/הזכירי | להזכיר (תזכורת) |
| call | תתקשר/תתקשרי/תתקשרו; תחייג; תצלצל | התקשר/התקשרי; חייג | להתקשר, לחייג |
| send | תשלח/תשלחי/תשלחו | שלח/שלחי | לשלוח |
| turn on | תדליק/תדליקי; תפעיל | הדלק/הדליקי; הפעל | להדליק, להפעיל |
| turn off | תכבה/תכבי/תכבו; תסגור | כבה/כבי; סגור | לכבות, לסגור |
| set alarm | תכוון/תכווני; תקבע; תעיר | כוון; קבע; הער | לכוון, לקבוע, להעיר |
| play/stop | תנגן/תשים; תעצור/תפסיק | נגן/שים; עצור/הפסק | לנגן; לעצור |
| add/delete | תוסיף; תמחק; תבטל | הוסף; מחק; בטל | להוסיף; למחוק; לבטל |

- תזכיר is also 3rd-person feminine.
- After a modal (תוכל, אפשר, בא לי) comes the infinitive; after "אני רוצה ש" comes the future.

**Spelling variation:**
- Ktiv male: the Academy rules were revised in 2017 with more ו/י. Store vocabulary in male spelling.
- Lookup "skeleton" key: delete non-initial ו/י, collapse וו/יי. Examples: כישלון/כשלון, ייתכן/יתכן, מספיק/מספק.
- Abbreviation table, matched with and without ״: ד"ר, ת"א, ב"ש, ד"ש (דרישת שלום), אחה"צ, מוצ"ש, סופ"ש, ש"ח, קמ"ש.
- Geresh marks sounds (ג׳/צ׳/ז׳, which ASR may drop: ג'ירפה/גירפה), numerals (יום ג׳) or abbreviations (וכו׳).

**Libraries and data:**
- **Hspell** 1.4 (2017; C analyzer + spell checker): AGPL-3.0 since 1.2. Unusable in a closed app (http://hspell.ivrix.org.il/).
- **HebMorph** (Java/Lucene, Hspell-based): AGPL-3.0, last release 6.6.1 (2017).
- **MILA:** GPLv3/non-commercial, ~25k lexemes (unverified).
- **YAP** (Go, Apache-2.0; server parser): bundled lexicon terms unverified.
- **UD Hebrew:** HTB CC BY-NC-SA 4.0; IAHLTwiki/IAHLTknesset CC BY-SA 4.0. Mine them offline for inflections.
- **Dicta:** dictabert-seg/-lex/-morph/-joint and tiny-joint (CC BY 4.0), DictaLM-3.0 (Apache-2.0). For offline mining and stage 2.
- **Lucene 10.6.1 / Elasticsearch:** no Hebrew analyzer (checked).
- **Stemming literature:** no established Hebrew light-stemmer paper found; the Arabic light-stemming literature (Larkey et al., SIGIR 2002) is the analogue.

## 3. Fuzzy matching (spelling, ASR)

**Algorithms:**
- Candidates: SymSpell (d≤2) or a BK-tree.
- Ranking: weighted Damerau-Levenshtein (OSA).
- Names and split/merge errors: char 3-gram Dice.
- Use Jaro-Winkler only after prefix stripping: its prefix bonus fights the variable proclitics.
- Short Hebrew words are dense (שם/שן/שמן), so allow d=0 for ≤3 letters, 1 for 4–6, 2 above that. Prefer the literals the template expects at that position over global correction.

**JVM libraries (Maven Central):**

| Library | Version | License | Use |
|---|---|---|---|
| Apache Commons Text | 1.15.0 (Dec 2025) | Apache-2.0 | Levenshtein(threshold), DamerauLevenshtein, JaroWinkler |
| info.debatty java-string-similarity | 2.0.0 (2020) | MIT | `WeightedLevenshtein(CharacterSubstitutionInterface, CharacterInsDelInterface)` for a Hebrew cost matrix; NGram, OSA |
| io.github.mightguy symspell-lib | 6.6.154 (2020) | MIT | pulls commons/slf4j; our own SymSpell is ~150 LOC |
| me.xdrop fuzzywuzzy | 1.4.0 | **GPL-2.0** | avoid |
| commons-codec | 1.23.0 | Apache-2.0 | see below |

Phonetic encoders:
- `DaitchMokotoffSoundex` handles Latin only.
- `BeiderMorseEncoder` has Hebrew-script rules, but tested: its Hebrew codes (משה→`mz1`, כהן→`Kn`) never overlap Latin ones (moshe, koen), so no cross-script matching.
- webtrees `Soundex.php` (GPL-3.0) has a Hebrew Daitch-Mokotoff table.
- No published "Hebrew Soundex" found.

**Confusion costs** (substitution 0.3–0.5):
- כ/ח/ך, כ/ק, ט/ת, ס/ש, א/ע/ה, ב/ו, ג׳/ג, צ׳/צ, ז׳/ז.
- Inserting/deleting ו/י 0.25; final vs non-final 0.
- Phonetic key: {א,ע,ה}→A, {כ,ח,ק}→K, {ט,ת}→T, {ס,ש}→S, {ב,consonantal ו}→V; drop geresh and medial ו/י; dedupe.
- Typed input: detect the wrong layout (QWERTY↔SI-1452: "akuo"→"שלום").

**Observed ASR errors.** Heuristic diff over ivrit.ai leaderboard outputs (huggingface.co/spaces/ivrit-ai/hebrew-transcription-leaderboard; google-speech and the on-device zipformer2-66m-streaming-he, on FLEURS-he and ivrit_ai_eval_d1). Classes, roughly by frequency:
1. **Prefix letter added/dropped:** האתר→אתר, התפתח→שהתפתח, תוך→בתוך.
2. **Ktiv male/haser:** יתכן→ייתכן, כשלונות→כישלונות.
3. **Homophones:** אם→עם, עולמות→אולמות, אשם→השם, בשם→ושם, נפתר→נפטר, שרטונים→סרטונים.
4. **Split/merge:** שלאותן→"של אותן", "ש החוויות".
5. **Digits for spoken numbers** (עשרים→20) with hyphen prefixes (ב-15, ל-200, כ-120, ו-45) and times "7:00".
6. **Latin script** for English words; ד"ר→דוקטור.

Other notes:
- App names need aliases in both scripts: וואטסאפ/ווטסאפ/ווצאפ/WhatsApp, וייז/ווייז/Waze.
- Android: check both `iw` and `he` locale codes (unverified on API 34+).

## 4. Numbers, time, dates, durations

**Sources to port** (no JVM library parses Hebrew dates):
- **Duckling HE** (BSD-3; https://raw.githubusercontent.com/facebook/duckling/main/Duckling/Time/HE/Rules.hs, plus Numeral, Duration, Ordinal, TimeGrain, AmountOfMoney).
  - Covers: weekdays ±הבא/שעבר; בשעה; ורבע/וחצי; רבע/חצי ל; בעוד/תוך/אחרי/לפני + duration; היום/מחר/אתמול; part-of-day; רבע/חצי/שלושת רבעי שעה.
  - Gaps: מחרתיים, שלשום, construct forms (שלושת), duals (שעתיים, מאתיים, אלפיים), Hebrew calendar. Its `mm/dd` uses **US order**.
- **dateparser** 1.5.1 (BSD-3) `he.py`: DMY; prefixed months (בינואר); `בעוד N`/`לפני N`; duals; part-of-day. No מחרתיים.
- **OVOS** ovos-number-parser 0.19.13 + ovos-date-parser 0.29.0 (Apache-2.0), `numbers_he.py`/`dates_he.py`. The best reference:
  - Numbers: both genders, construct forms, מאתיים/אלפיים, fractions, ordinals, niqqud stripping.
  - Dates: מחרתיים, שלשום, ב/ל+weekday, רבע ל, part-of-day shift, durations.
  - It detaches only ו/ה; we also need ב/ל/מ/כ.
- **ICU RBNF Hebrew** (android.icu API 24+; tested on ICU4J 79.1): `%spellout-cardinal-{masculine,feminine}`, `-construct-`, `-ordinal-`.
  - Examples: 3000=שלושת אלפים, 200=מאתיים, 12f=שתים עשרה. Lenient parse: "מאתיים וחמישים"=250.
  - **Generate a number-word trie for 0..9999 from all rule sets.**

**Rules to implement:**
- **Cardinals:**
  - Feminine אחת, שתיים/שתי, שלוש…עשר; masculine אחד, שניים/שני, שלושה…עשרה.
  - Teens: אחד עשר, שנים עשר / אחת עשרה, שתים עשרה. Tens: עשרים ו(אחת|אחד).
  - Hundreds and above: מאה, מאתיים, שלוש מאות; אלף, אלפיים, שלושת אלפים; מיליון.
  - Accept either gender with any noun ("שלוש ימים" is common).
  - Handle attached prefixes (בחמש, לשמונה, כעשרים), digits (ב-10, ב10), decimals (שלוש נקודה חמש) and ordinals (ראשון…עשירי; above 10, ה+cardinal).
- **Fractions:** חצי, רבע, שליש, שלושת רבעי, X וחצי/ורבע.
- **Clock:**
  - שמונה וחצי, רבע לשמונה (7:45), עשרה/עשר לתשע (8:50), עשרים לתשע, תשע ועשרה, תשע עשרים וחמש, תשע אפס חמש, 19:30.
  - Hours are feminine (בשתיים).
  - Part of day: בבוקר, לפנות בוקר, בצהריים, אחה"צ, בערב, בלילה, בחצות, הלילה.
  - A bare "בשמונה" means the next occurrence within 12 hours.
- **Relative:** בעוד/עוד/תוך + duration; היום, מחר, מחרתיים, אתמול, שלשום; בשבוע הבא; סופ"ש = Friday–Saturday.
- **Weekdays:** ראשון…שבת; יום ג׳; "בשלישי".
  - Policy: הקרוב = next occurrence; הבא = next occurrence, or the following week if today is that day.
  - Disambiguate "ביום שני" (Monday) vs "שני ימים" (two days).
- **Gregorian dates:** DD/MM, DD.MM, "ה-15 בינואר", "בראשון לחודש"; מרץ/מרס.
- **Hebrew calendar:**
  - Gematria: ט״ו/ט״ז (not יה/יו), ג׳, כ״ט; spoken "חמישה עשר בשבט".
  - Months: תשרי, חשוון/חשון/מרחשוון, כסלו, טבת, שבט, אדר, אדר א׳/ב׳ (ראשון/שני), ניסן, אייר, סיוון/סיון, תמוז, אב/מנחם אב, אלול.
  - Years: תשפ״ז=5787.
  - Named days: ראש חודש (can be 2 days), ער״ש, מוצ״ש, ערב חג.
  - Holidays: חנוכה, ט״ו בשבט, פורים, פסח, ל״ג בעומר, שבועות, תשעה באב, ראש השנה, יום כיפור, סוכות, יום העצמאות.
- **Durations:** שנייה…שנים including duals (שעתיים, יומיים, שבועיים, חודשיים, שנתיים); רבע/חצי/שלושת רבעי שעה, שעה וחצי, "שעה ועשר דקות".

## 5. Hebrew calendar and calculator on JVM/Android

- **KosherJava zmanim 3.1.0** (2026-11-03; https://repo1.maven.org/maven2/com/kosherjava/zmanim/maven-metadata.xml), LGPL-2.1, ~130 KB, no dependencies.
  - 3.x is Java 11 on `java.time`: needs API 26+ or desugaring. 2.5.0 (2023) is Java 8 / `Calendar`.
  - `JewishDate(y, m, d).getLocalDate()` converts (NISSAN=1…ADAR_II=13).
  - `JewishCalendar`: `getYomTovIndex`, `isErevYomTov`, `isRoshChodesh`, `getDayOfChanukah`, `getDayOfOmer`, `getParshah`/`getSpecialShabbos`, `getDafYomiBavli`, `setInIsrael` (Israel vs diaspora), `setUseModernHolidays`.
  - `ZmanimCalendar.getCandleLighting()` defaults to 18 minutes.
  - `HebrewDateFormatter` formats only, no parser: `formatHebrewNumber(15)`="ט״ו". Tested: 2026-12-16 = ו׳ טבת תשפ״ז.
- **android.icu.util.HebrewCalendar** (API 24+): 0-based months, ADAR_1=5 skipped in non-leap years. Conversion only.
  - `NumberFormat` for `he@numbers=hebr` formats and **parses** gematria (tested: "ל״ג"→33, "ה׳תשפ״ז"→5787). ASCII `"` breaks parsing, so normalize to ״ first.
  - Prefer the built-in android.icu over the 15 MB ICU4J jar.
- **Calculator:**
  - **exp4j 0.4.8** (Apache-2.0, 77 KB, Java 6 bytecode).
  - **EvalEx 3.8.0** (Apache-2.0, Java 11 + java.time).
  - **mXparser** 6.2.0 has been dual-licensed since 5.0 (2022), and commercial use needs a paid licence: avoid.
  - Map Hebrew operators: ועוד/פלוס→+, פחות/מינוס→−, כפול→×, חלקי→÷, בחזקת→^, שורש→sqrt.
- **Units:** a hand-rolled table, including כוס/כף/כפית. Indriya 2.2.4 (BSD-3) is heavy; Android fit unverified.

## 6. Lexical resources and fillers

| Resource | License | Notes |
|---|---|---|
| Hebrew WordNet via OMW (`omwn/omw-data/wns/heb`) | permissive Univ. Haifa notice | 5,448 synsets, 6,872 lemmas, vocalized |
| kaikki.org Hebrew (wiktextract, 2026-10-30) | CC BY-SA 4.0/GFDL | 14,397 words; synonym/inflection coverage unverified |
| stopwords-iso/stopwords-he | MIT | 193 words |
| gidim/HebrewStopWords | no license | 500 frequent Tapuz words |
| @cspell/dict-he 4.0.7 | AGPLv3 | avoid |
| roni5604/hebrew-words-db | CC0 (per awesome-hebrew-nlp) | 67k forms; licence and quality unverified |

- I found no open Hebrew thesaurus; curate synonyms by hand.
- **Don't use generic stop-word lists:** they contain לא, אל, עד, לפני, אחרי, כש, עוד.

Fillers are skippable at weight 0.1 rather than deleted:
- **Politeness:** בבקשה, נא, אנא, תודה.
- **Modals** (infinitive follows): תוכל/תוכלי/תוכלו, אתה יכול/את יכולה, היית יכול, אפשר, אני רוצה, אני צריך/צריכה, בא לי, אני מבקש/ת.
- **ש-prefaces** (future follows): אני רוצה ש, תדאג ש.
- **Light verbs:** תעשה/תעשי לי, תן/תני לי.
- **Discourse:** אממ, אה, אהה, נו, טוב, אוקיי, בסדר, יאללה/יאלה, בוא/בואי, שמע/תקשיב, כאילו, רגע, אז, פשוט, רק, היי, wake word.

## Recommendations for our design

**Pipeline:**
1. **Normalize** (§2), keeping an offset map. Expand abbreviations. Split ב-10 / ב10 / ל-WhatsApp. Tag digits, times, phone numbers and Latin tokens.
2. **Lattice:** for each token, add the surface form, validated prefix splits, joins and splits with neighbouring tokens that are in the vocabulary, RBNF and digit number readings, and the skeleton key. Mark fillers skippable.
3. **Fuzzy correction**, only for out-of-vocabulary nodes: SymSpell over skeleton keys, then weighted Damerau-Levenshtein, top 3 with cost. Contacts and apps use 3-gram Dice plus Hebrew↔Latin transliteration aliases.
4. **Template matching:** a compiled Dicio-style graph, with DP over the lattice using Dicio's linear score.
   - matched weight = weight × (1 − fuzzy cost) − 0.05 per prefix split;
   - fillers weigh 0.1; wildcards have reference weight 0;
   - harmonic 0..1 score, Dicio specificity thresholds, hassil tie-breaks.
5. **Typed slot parsers:** number, duration, datetime (reference time + policies), Hebrew date, contact, app. Called on candidate spans and memoized. Ports of OVOS/Duckling logic plus KosherJava.
6. **Compound splitting** when the best single parse scores below 0.85:
   - Connectors: ואז, ואחר כך, אחרי זה, ולאחר מכן, וגם, ו+command-verb (ותשלח).
   - Conditionals: כש/כאשר/ברגע ש/אם/בכל פעם ש/עד ש.
   - DP over ≤3 segments; score = mean of segment scores − 0.05 per split. Output a sequence or a trigger→action plan. Never split inside a wildcard.
7. **Output** the top-N parses and log misses as stage-2 data.

**Template syntax** (hassil YAML + Hebrew operators):

```yaml
language: he
verbs:   # ~verb = fut 2m/2f/2pl + imp + inf + ש+fut + ו+any
  remind: {fut: [תזכיר, תזכירי, תזכירו], imp: [הזכר, הזכירי, הזכירו], inf: [להזכיר]}
  call:   {fut: [תתקשר, תתקשרי, תחייג], imp: [התקשר, חייג], inf: [להתקשר, לחייג]}
lists:
  contact: {source: runtime, match: fuzzy+phonetic}
  app: {values: [{in: "(וואטסאפ|ווטסאפ|ווצאפ|whatsapp)", out: com.whatsapp}]}
intents:
  SetReminder:
    specificity: high
    sentences:
      - "~remind [לי] {datetime:when} [ש|ל]{text:what}"
      - "~remind [לי] [ש|ל]{text:what} {datetime:when}"
      - "(קבע|צור) תזכורת {datetime:when} [על|ל]{text:what}"
  Call:
    specificity: high
    sentences: ["~call ל{contact:who} [ב{app:via}]"]
```

- `ל{x}` matches לאמא, ל-אמא and "ל אמא" through the lattice. `[ה]` is auto-allowed before nouns.
- `{text:…}` is a wildcard.
- `(a; b)`, `<rule>` and in/out lists work as in hassil.

**Worked examples:**
- "אממ תוכל בבקשה להזכיר לי מחר בשמונה לקנות חלב":
  - אממ, תוכל and בבקשה are skipped as fillers; להזכיר matches `~remind` as an infinitive.
  - when = tomorrow 08:00 (the next occurrence).
  - what = "לקנות חלב".
- "כשאני מגיע הביתה תשלח לאמא בווטסאפ שאני בדרך":
  - The single parse scores below 0.85, so the input is split into the כש clause and the command starting at תשלח.
  - Result: trigger `ArriveLocation(home)` → action `SendMessage(contact=אמא, app=com.whatsapp, text="אני בדרך")`.
  - בווטסאפ is read as ב + an app alias.

**Libraries:**
- **Use:**
  - android.icu (HebrewCalendar, RBNF, gematria, Normalizer2).
  - KosherJava 3.1.0 (LGPL-2.1, with desugaring) or 2.5.0.
  - Commons Text 1.15.0 (Apache-2.0).
  - java-string-similarity 2.0.0 (MIT).
  - Our own SymSpell (or symspell-lib, MIT).
  - exp4j 0.4.8 (Apache-2.0).
- **Port with attribution:** hassil and the he intents (Apache-2.0), OVOS Hebrew parsers (Apache-2.0), Duckling HE (BSD-3), dateparser `he.py` (BSD-3).
- **Reference only (copyleft):** Dicio (GPL-3.0), Hspell/HebMorph (AGPL-3.0), Hebcal (GPL-2.0+), fuzzywuzzy-java (GPL-2.0).
- **Offline data:** OMW Hebrew, kaikki (CC BY-SA), UD IAHLT (CC BY-SA), Dicta (CC BY 4.0).

## Sources (primary files checked)
- hassil: https://raw.githubusercontent.com/home-assistant/hassil/main/CHANGELOG.md and https://pypi.org/project/hassil/ (3.5.0 and 3.13.1 sources)
- Hebrew intents: https://pypi.org/project/home-assistant-intents/ (`data/he.json`) and https://raw.githubusercontent.com/OHF-Voice/intents/main/sentences/he/_common.yaml
- Dicio:
  - scoring: https://raw.githubusercontent.com/Stypox/dicio-android/master/skill/src/main/java/org/dicio/skill/standard/StandardScore.kt
  - ranking: https://raw.githubusercontent.com/Stypox/dicio-android/master/app/src/main/kotlin/org/stypox/dicio/eval/SkillRanker.kt
  - sentence language: https://raw.githubusercontent.com/Stypox/dicio-sentences-compiler/master/README.md
  - skill structure: https://dicio.stypox.org/adding_skill.html
- Rhino: https://picovoice.ai/docs/tips/syntax-cheat-sheet/
- OVOS:
  - Padatious tiers: https://openvoiceos.github.io/ovos-technical-manual/padatious_pipeline
  - packages: https://pypi.org/project/ovos-number-parser/, https://pypi.org/project/ovos-date-parser/
- Snips: https://snips-nlu.readthedocs.io/en/latest/api.html
- Duckling Hebrew rules: https://raw.githubusercontent.com/facebook/duckling/main/Duckling/Rules/HE.hs
- dateparser: https://pypi.org/project/dateparser/ (`data/date_translation_data/he.py`)
- ICU Hebrew number rules: https://raw.githubusercontent.com/unicode-org/icu/main/icu4c/source/data/rbnf/he.txt
- KosherJava: https://repo1.maven.org/maven2/com/kosherjava/zmanim/3.1.0/zmanim-3.1.0.pom
- android.icu Hebrew calendar: https://developer.android.com/reference/android/icu/util/HebrewCalendar
- HebMorph licence: https://raw.githubusercontent.com/synhershko/HebMorph/master/LICENSE
- UD Hebrew: https://raw.githubusercontent.com/UniversalDependencies/UD_Hebrew-IAHLTwiki/master/LICENSE.txt
- Dicta models: https://huggingface.co/api/models?author=dicta-il
- Hebrew WordNet (OMW): https://raw.githubusercontent.com/omwn/omw-data/main/wns/heb/LICENSE
- kaikki Hebrew: https://kaikki.org/dictionary/Hebrew/
- Stop words: https://raw.githubusercontent.com/stopwords-iso/stopwords-he/master/stopwords-he.txt
- webtrees Soundex: https://raw.githubusercontent.com/fisharebest/webtrees/main/app/Soundex.php
- Elasticsearch language analyzers: https://www.elastic.co/docs/reference/text-analysis/analysis-lang-analyzer
- mXparser licence: https://mathparser.org/mxparser-license/
- Maven Central metadata: Commons Text, Commons Codec, java-string-similarity, symspell-lib, exp4j, EvalEx, mXparser, ICU4J, Lucene
