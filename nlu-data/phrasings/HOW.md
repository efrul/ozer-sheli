# Writing Hebrew requests for a phone assistant

For an AI tool or a person that writes the lines of `tools.jsonl`. You get, for each action: its id, title, description,
values, the examples that it already has, and the neighbouring actions.

The assistant (offline, Android, Hebrew) has actions. For each action we need many different ways in which real Israelis
would ask for it. A small classifier on the phone learns from them, and is then tested on requests that people wrote.
So what counts is variety that sounds like people, not neat sentences.

## What to write

For every action, 42 new requests, in this mix:

- 20 short ones, 1 to 4 words, as typed or barked at a phone: the thing alone ("פקקים"), a verb and the thing ("תראי
  פקקים"), a value ("תור לספר מחר"). Many without a verb ("בהירות מקסימום"), and 2 with a typing mistake or a missing
  space ("חפשבגוגל").
- 9 everyday commands. Mix who is addressed: masculine (תדליק), feminine (תדליקי), plural (תדליקו), imperative (הדלק),
  infinitive (להדליק). Use different verbs for the same thing, also slang verbs.
- 6 indirect: a wish, a need, a polite or roundabout question ("אני רוצה ש…", "בא לי…", "יש מצב ש…", "אפשר…", "אני חייב…").
- 4 that describe the situation or the goal and do not name the action ("חשוך פה" for the torch), when it is still clear
  that this action is what is wanted.
- 3 as speech recognition writes them: no punctuation, numbers in words, a small hearing or spelling mistake.

Change everything between lines: the opening word, the verb, the noun for the thing, the word order, the length, the
values. Two lines that differ only in the value or in the gender of the verb count as one, so do not write such pairs.

Values are everyday and varied: names, places, shops, songs, dishes, tasks, hours, dates, amounts. No real private people,
and phone numbers that end in 1234567.

Do not repeat the examples that the action already has. A request must fit this action and not a neighbouring one. If you
cannot find 42 honest ones for a narrow action, write fewer; do not pad.

## Requests that no action fits

`none.txt` holds what the assistant cannot serve at all: small talk, half sentences that were not meant for it, and things
that only another service does ("order me a taxi", "turn on the boiler"). A general question is not one of them ("how do I
get wine out of a shirt", "how high is Everest"): a web search answers it, so it belongs to `web.search`. Before you write a
line there, ask of each action whether a person would be content with it.

## Values

Mark the words of each value, exactly as said and without a joining letter (ל, ב, ה, מ) that is not part of it. Values
of a fixed list (`enum`) are not marked. People often leave some out, and so should you:

```json
{"tool": "reminders.create", "text": "תזכירי לי מחר בערב להחזיר את הספר לספרייה", "values": {"when": "מחר בערב", "text": "להחזיר את הספר לספרייה"}}
{"tool": "lists.add", "text": "חסר לנו נייר טואלט", "values": {"items": "נייר טואלט"}}
```

## Rules

- Do not open `nlu-data/benchmark/` and do not search the web: the test requests are there, and seeing them spoils the test.
- Write the lines yourself, from your own knowledge of how people talk. Do not generate them with a script, templates or
  word lists.
